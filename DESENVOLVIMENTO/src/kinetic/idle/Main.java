package kinetic.idle;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Locale;
import me.zed_0xff.zombie_buddy.Exposer;
import zombie.GameTime;
import zombie.characters.CharacterStat;
import zombie.characters.IsoPlayer;
import zombie.characters.BodyDamage.BodyPart;
import zombie.characters.BodyDamage.BodyDamage;
import zombie.inventory.InventoryItem;
import zombie.inventory.types.WeaponType;
import zombie.characters.Moodles.Moodles;
import zombie.network.GameClient;
import zombie.network.GameServer;
import zombie.scripting.objects.MoodleType;

/** Engine adapter for IdleDirector. Plays idles through the vanilla "ext" state (Ext + EventDoExt). */
public final class Main {
    public static volatile boolean enabled = true, failed;
    public static final String VERSION = "0.8.6";
    public static final IdleDirector director = new IdleDirector(System.nanoTime());
    public static final StateReactions reactions = new StateReactions(System.nanoTime() ^ 0x5eed);
    private static final StateReactions.In rin = new StateReactions.In();
    private static final ArrayList<StateReactions.Wound> wounds = new ArrayList<>();
    public static String reaction = "-";
    public static String reason = "waiting", status = "";
    private static IsoPlayer player;
    private static volatile boolean forceNext;

    public static void main(String[] args) {
        Exposer.exposeClass(Main.class, "KineticIdles");
        System.out.println("[KINETIC IDLE] " + VERSION + " - idle director (" + IdleDirector.CATALOG.length + " idles, state idles: cold/tired/hungry/sick/wet) + hands on knees when exhausted (endurance moodle 3+) + holding wounds");
    }

    public static boolean toggle() { enabled = !enabled; director.interrupt(); return enabled; }
    public static void configure(boolean on, double frequency) {
        enabled = on;
        // frequency: 0.5 = half as often, 2 = twice as often
        double f = Math.max(0.25, Math.min(4, frequency));
        IdleDirector.firstMin = 12 / f; IdleDirector.firstMax = 30 / f;
        IdleDirector.nextMin = 18 / f; IdleDirector.nextMax = 45 / f;
        director.interrupt();
        System.out.println("[KINETIC IDLE] options: " + (on ? "ON" : "OFF") + ", frequency x" + f);
    }
    /** Lua (Mod Options): the two state reactions. */
    public static void configureReactions(boolean recover, boolean wound) {
        StateReactions.recoverEnabled = recover;
        StateReactions.woundEnabled = wound;
        System.out.println("[KINETIC IDLE] reactions: hands on knees " + recover + ", hold wounds " + wound);
    }
    /** Lua (Mod Options), v0.6.0: state idles (shiver when cold, yawn when tired...). */
    public static void configureStateIdles(boolean on) {
        IdleDirector.stateIdles = on;
        System.out.println("[KINETIC IDLE] state idles " + (on ? "ON" : "OFF"));
    }
    private static volatile String forceId;
    /** Debug (no key bound since v0.5.1): play the mocap test idle at the next eligible frame. */
    public static void playTest() { forceId = "KIN_Mocap01"; }
    /** Debug: play one at the next eligible frame. */
    public static void playNow() { forceNext = true; }

    /** OnExit of IsoPlayer.updateExt (runs every frame for every player). */
    public static void afterUpdateExt(IsoPlayer p) {
        if (p != IsoPlayer.players[0] || failed) return;
        try {
            if (player != p) { player = p; director.interrupt(); reactions.reset(); }
            String block = gate(p);
            // Test keys: zombies in view do not block a forced idle (Viewpoint shows far ones).
            if ((forceId != null || forceNext) && block != null && block.startsWith("zombies")) block = null;
            if (block != null && (forceId != null || forceNext)) {
                System.out.println("[KINETIC IDLE] test key: cannot play now (" + block + ")");
                forceId = null; forceNext = false;
            }
            double dt = GameTime.getInstance().getRealworldSecondsSinceLastUpdate();
            // State reactions first: they also need the ticks where the gate is closed
            // (running, our own ext playing) and they win over ordinary fidgets.
            if (react(p, dt, block)) return;
            if (block != null) {
                reason = block;
                // Our own idle in progress is not an interruption of the idle stretch.
                if (!"ext".equals(p.getCurrentActionContextStateName())) director.interrupt();
                return;
            }
            EnumSet<IdleDirector.Tag> ctx = context(p);
            String id = forceId != null ? forceId : forceNext ? director.pickNow(ctx) : director.update(dt, true, ctx);
            forceNext = false; forceId = null;
            reason = String.format(Locale.ROOT, "idle, next in %.0fs", director.secondsUntilNext());
            if (id != null) play(p, id);
        } catch (Throwable t) {
            failed = true;
            status = "ERROR: " + t;
            System.out.println("[KINETIC IDLE] disabled: " + t);
            t.printStackTrace();
        }
    }

    /** @return true when a reaction started this tick (no ordinary fidget then). */
    static boolean react(IsoPlayer p, double dt, String block) {
        String state = p.getCurrentActionContextStateName();
        rin.dt = dt;
        rin.moving = p.isPlayerMoving() || p.pressedMovement(false);
        rin.running = p.isRunning();
        rin.sprinting = p.isSprinting();
        rin.idleOk = enabled && block == null;
        rin.inExt = "ext".equals(state);
        rin.danger = p.getStats().numVisibleZombies > 0 || p.getStats().numChasingZombies > 0;
        rin.endurance = p.getStats().get(CharacterStat.ENDURANCE);
        rin.exhaustion = p.getMoodles().getMoodleLevel(MoodleType.ENDURANCE);
        InventoryItem r = p.getPrimaryHandItem(), l = p.getSecondaryHandItem();
        rin.rightFree = r == null;
        rin.leftFree = l == null;
        rin.twoHanded = (r != null && (r == l || r.isTwoHandWeapon() || r.isRequiresEquippedBothHands()))
                || (l != null && (l.isTwoHandWeapon() || l.isRequiresEquippedBothHands()));
        rin.wounds = woundList(p);
        StateReactions.Action a = reactions.update(rin);
        switch (a) {
            case PLAY_RECOVER:
                play(p, "KIN_HandsOnKnees");
                reaction = String.format(Locale.ROOT, "maos no joelho %.1fs", reactions.lastHold);
                director.postpone(IdleDirector.nextMin);
                return true;
            case END_RECOVER:
                if (rin.inExt) p.reportEvent("ExtFinishing");   // same event the clips send at their end
                reaction = "recuperado";
                return false;
            case PLAY_WOUND:
                play(p, reactions.woundExt);
                reaction = "segura " + reactions.woundExt;
                director.postpone(IdleDirector.nextMin);
                return true;
            default:
                if (reactions.recovering) reaction = String.format(Locale.ROOT, "maos no joelho, faltam %.1fs", reactions.holdLeft);
                return false;
        }
    }

    /** Injured body parts with a severity score (pain plus the kind of injury). */
    static ArrayList<StateReactions.Wound> woundList(IsoPlayer p) {
        wounds.clear();
        BodyDamage bd = p.getBodyDamage();
        if (bd == null || bd.getBodyParts() == null) return wounds;
        for (BodyPart b : bd.getBodyParts()) {
            if (b == null || b.getType() == null) continue;
            boolean fracture = b.getFractureTime() > 0;
            if (!b.HasInjury() && !fracture) continue;
            double score = 10 + Math.max(0, b.getPain())
                    + (b.bleeding() ? 40 : 0) + (fracture ? 35 : 0) + (b.deepWounded() ? 30 : 0)
                    + (b.bitten() ? 30 : 0) + (b.haveGlass() ? 20 : 0);
            wounds.add(new StateReactions.Wound(b.getType().name(), score));
        }
        return wounds;
    }

    static String gate(IsoPlayer p) {
        if (!enabled) return "OFF";
        // v0.7.0: same local Ext path as vanilla fidgets, so MP clients play them too (never a server).
        String mp = kinetic.turn.Net.localBlock();
        if (mp != null) return mp;
        if (p.isDead() || p.isAsleep() || p.getVehicle() != null) return "dead/sleep/vehicle";
        if (!"idle".equals(p.getCurrentActionContextStateName())) return "state: " + p.getCurrentActionContextStateName();
        if (p.isPlayerMoving() || p.isJustMoved() || p.pressedMovement(false)) return "moving";
        if (p.isAiming() || p.isAttacking() || p.isSneaking()) return "aim/attack/sneak";
        if (p.isSitOnGround() || p.isSitting() || p.isOnFloor() || p.isGrappling() || p.isBeingGrappled()) return "special pose";
        if (!p.getCharacterActions().isEmpty() || p.getPath2() != null) return "action/path";
        if (p.getAdvancedAnimator() == null || !p.getAdvancedAnimator().containsAnyIdleNodes()) return "no idle node";
        if (p.getStats().numVisibleZombies > 0 || p.getStats().numChasingZombies > 0) return "zombies around";
        return null;
    }

    static EnumSet<IdleDirector.Tag> context(IsoPlayer p) {
        EnumSet<IdleDirector.Tag> s = EnumSet.noneOf(IdleDirector.Tag.class);
        Moodles m = p.getMoodles();
        if (m == null) return s;
        // v0.6.1: tired idles (yawn, stretch, rub eyes) only from level 2 up ("Tired" / "Moderate
        // Exertion"). Level 1 came after any short jog and made the survivor yawn all the time.
        if (m.getMoodleLevel(MoodleType.TIRED) >= 2 || m.getMoodleLevel(MoodleType.ENDURANCE) >= 2) s.add(IdleDirector.Tag.TIRED);
        if (m.getMoodleLevel(MoodleType.HYPERTHERMIA) > 0) s.add(IdleDirector.Tag.HOT);
        if (m.getMoodleLevel(MoodleType.HYPOTHERMIA) > 0) s.add(IdleDirector.Tag.COLD);
        if (m.getMoodleLevel(MoodleType.STRESS) > 0 || m.getMoodleLevel(MoodleType.PANIC) > 0) s.add(IdleDirector.Tag.STRESSED);
        if (m.getMoodleLevel(MoodleType.HEAVY_LOAD) > 0) s.add(IdleDirector.Tag.HEAVY_LOAD);
        if (m.getMoodleLevel(MoodleType.PAIN) > 0) s.add(IdleDirector.Tag.PAIN);
        // v0.6.0 state idles
        if (m.getMoodleLevel(MoodleType.WET) > 0) s.add(IdleDirector.Tag.WET);
        if (m.getMoodleLevel(MoodleType.HUNGRY) > 1) s.add(IdleDirector.Tag.HUNGRY);      // "Hungry" and worse, not "Peckish"
        if (m.getMoodleLevel(MoodleType.SICK) > 0) s.add(IdleDirector.Tag.SICK);
        if (m.getMoodleLevel(MoodleType.BORED) > 1) s.add(IdleDirector.Tag.BORED);
        if (m.getMoodleLevel(MoodleType.PANIC) > 1) s.add(IdleDirector.Tag.PANIC);
        WeaponType w = WeaponType.getWeaponType(p);
        if (w == WeaponType.HEAVY || w == WeaponType.CHAINSAW) s.add(IdleDirector.Tag.HEAVY_WEAPON);
        return s;
    }

    /** Same two calls vanilla uses for moodle fidgets (IsoPlayer.updateExt). */
    static void play(IsoPlayer p, String id) {
        p.setVariable("Ext", id);
        p.reportEvent("EventDoExt");
        status = "played " + id + " (#" + director.played + ")";
        System.out.println("[KINETIC IDLE] " + status);
    }

    public static String info() {
        return "IDLES " + VERSION + " " + (enabled ? "ON" : "OFF") + " | " + reason + " | " + status + " | reacao: " + reaction
                + String.format(Locale.ROOT, " | esforco %.1fs", reactions.exertion);
    }
}
