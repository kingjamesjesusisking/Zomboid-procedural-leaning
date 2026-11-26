package kinetic.turn;

/**
 * v0.4.1: makes an additive bone layer idempotent (pure, unit-tested).
 *
 * The engine does NOT rebuild the bones from the animation on every hook call (standing
 * turns, in particular). A layer that just multiplies its offset onto the bones then adds
 * it again on top of last frame's result: the load posture bent forward without end while
 * turning in place. The guard remembers, per bone, the matrix before and after our write.
 * On the next call, if EVERY guarded bone still holds exactly what we wrote, the pose was
 * not rebuilt: our old offset is taken out (bones set back to "before") before the new one
 * goes on. If any bone differs, the animation (or another layer) wrote it: nothing to undo.
 * Matrices are compared bit-for-bit, so a rebuilt pose can never be mistaken for ours.
 */
public final class StaleGuard {
    private final float[][] before, after;
    private boolean armed;
    public long undone;

    public StaleGuard(int bones) { before = new float[bones][16]; after = new float[bones][16]; }

    /** @param current current matrices of the guarded bones (null entries = bone missing, skipped)
     *  @return true if `current` was restored to the pre-write state */
    public boolean undoIfStale(float[][] current) {
        if (!armed) return false;
        armed = false;
        for (int i = 0; i < before.length; i++) {
            if (current[i] == null) continue;
            for (int k = 0; k < 16; k++)
                if (Float.floatToRawIntBits(current[i][k]) != Float.floatToRawIntBits(after[i][k])) return false;
        }
        for (int i = 0; i < before.length; i++) if (current[i] != null) System.arraycopy(before[i], 0, current[i], 0, 16);
        undone++;
        return true;
    }

    /** Call with the matrices right before our write... */
    public void rememberBefore(float[][] current) {
        for (int i = 0; i < before.length; i++) if (current[i] != null) System.arraycopy(current[i], 0, before[i], 0, 16);
    }

    /** ...and right after it. */
    public void rememberAfter(float[][] current) {
        for (int i = 0; i < after.length; i++) if (current[i] != null) System.arraycopy(current[i], 0, after[i], 0, 16);
        armed = true;
    }

    /** Nothing of ours is on the bones (layer off this frame, or a new skeleton). */
    public void forget() { armed = false; }
}
