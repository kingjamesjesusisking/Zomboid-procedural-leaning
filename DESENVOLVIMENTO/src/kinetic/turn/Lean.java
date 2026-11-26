/*
 * Decompiled with CFR 0.152.
 */
package kinetic.turn;

import kinetic.turn.TurnController;

public final class Lean {
    public static double rollPerAccel = Math.toRadians(2.6);
    public static double pitchPerAccel = Math.toRadians(1.8);
    public static double idleRollPerYawRate = Math.toRadians(2.2);
    public static double maxRoll = Math.toRadians(13.0);
    public static double maxPitch = Math.toRadians(8.0);
    public static double frequencyHz = 1.7;
    public static double damping = 0.78;
    public static double firstPersonScale = 0.55;
    public static double kinematicShare = 0.6;
    public static double idleYawSaturation = 3.0;
    public static double maxCourseRate = 6.0;
    public static double courseMinSpeed = 0.5;
    public static double spinFrom = 4.0;
    public static double spinFull = 9.0;
    public static double twistFrom = Math.toRadians(35.0);
    public static double twistFull = Math.toRadians(65.0);
    public static double gapFrom = Math.toRadians(100.0);
    public static double gapFull = Math.toRadians(150.0);
    public static double guardFloor = 0.15;
    public static double guardDownTau = 0.04;
    public static double guardUpTau = 0.3;
    public static double maxSlew = Math.toRadians(200.0);
    public static double yawJump = Math.toRadians(60.0);
    public static int preset = 2;
    private static final double VELOCITY_TAU = 0.07;
    private static final double ACCEL_TAU = 0.1;
    private static final double TELEPORT_SPEED = 15.0;
    private static final double MAX_ACCEL = 12.0;
    private boolean primed;
    private boolean coursePrimed;
    private double lastX;
    private double lastY;
    private double lastAngle;
    private double lastCourse;
    private double vx;
    private double vy;
    private double ax;
    private double ay;
    private double yawRate;
    private double courseRate;
    private double springRoll;
    private double springPitch;
    private double rollVel;
    private double pitchVel;
    public double roll;
    public double pitch;
    public double bodyRoll, bodyPitch;
    public double targetRoll;
    public double targetPitch;
    public double speed;
    public double guard = 1.0;
    public boolean neutral;
    public long yawJumps;

    public static void applyPreset(int n) {
        preset = Math.max(1, Math.min(3, n));
        double[][] dArrayArray = new double[][]{{0.6, 8.0, 5.0, 1.9, 0.82}, {1.0, 13.0, 8.0, 1.7, 0.78}, {1.45, 18.0, 11.0, 1.5, 0.72}};
        double[] dArray = dArrayArray[preset - 1];
        rollPerAccel = Math.toRadians(2.6 * dArray[0]);
        pitchPerAccel = Math.toRadians(1.8 * dArray[0]);
        idleRollPerYawRate = Math.toRadians(2.2 * dArray[0]);
        maxRoll = Math.toRadians(dArray[1]);
        maxPitch = Math.toRadians(dArray[2]);
        frequencyHz = dArray[3];
        damping = dArray[4];
    }

    /** Same strength selector as torso lean: Weak/Medium/Strong = 2/4/6 degrees. */
    public static double bodyMaxAngle() {
        return Math.toRadians(2.0 * Math.max(1, Math.min(3, preset)));
    }

    /** Clear only visual offsets, preserving travel filters and neutral calibration. */
    public void clearTilt() {
        bodyRoll = bodyPitch = roll = pitch = targetRoll = targetPitch = 0.0;
        springRoll = springPitch = rollVel = pitchVel = 0.0;
    }

    public static String presetName() {
        return preset == 1 ? "WEAK" : (preset == 3 ? "STRONG" : "MEDIUM");
    }

    public void reset() {
        this.bodyRoll = this.bodyPitch = 0.0;
        this.coursePrimed = false;
        this.primed = false;
        this.courseRate = 0.0;
        this.yawRate = 0.0;
        this.ay = 0.0;
        this.ax = 0.0;
        this.vy = 0.0;
        this.vx = 0.0;
        this.pitchVel = 0.0;
        this.rollVel = 0.0;
        this.springPitch = 0.0;
        this.springRoll = 0.0;
        this.speed = 0.0;
        this.targetPitch = 0.0;
        this.targetRoll = 0.0;
        this.pitch = 0.0;
        this.roll = 0.0;
        this.guard = 1.0;
        this.neutral = false;
    }

    public void block(double d) {
        this.bodyRoll *= Math.exp(-Math.max(0.0, d) / 0.08);
        this.bodyPitch *= Math.exp(-Math.max(0.0, d) / 0.08);
        this.coursePrimed = false;
        this.primed = false;
        this.courseRate = 0.0;
        this.yawRate = 0.0;
        this.ay = 0.0;
        this.ax = 0.0;
        this.vy = 0.0;
        this.vx = 0.0;
        this.targetPitch = 0.0;
        this.targetRoll = 0.0;
        this.neutral = false;
        if (d > 0.0 && d <= 0.25) {
            this.spring(d);
            this.output(d);
        } else {
            this.reset();
        }
    }

    public void update(double d, double d2, double d3, double d4, double d5) {
        this.update(d, d2, d3, d4, d5, 0.0, 0.0, 0.0);
    }

    public void update(double d, double d2, double d3, double d4, double d5, double d6, double d7, double d8) {
        double d9;
        double d10;
        double d11;
        double d12;
        double d13;
        double d14;
        double d15;
        if (!(d > 0.0 && !(d > 0.25) && Double.isFinite(d2) && Double.isFinite(d3) && Double.isFinite(d4))) {
            return;
        }
        if (!Double.isFinite(d6)) {
            d6 = 0.0;
        }
        if (!Double.isFinite(d7)) {
            d7 = 0.0;
        }
        if (!Double.isFinite(d8)) {
            d8 = 0.0;
        }
        if (!this.primed) {
            this.lastX = d2;
            this.lastY = d3;
            this.lastAngle = d4;
            this.primed = true;
            return;
        }
        double d16 = (d2 - this.lastX) / d;
        double d17 = (d3 - this.lastY) / d;
        double d18 = TurnController.difference(this.lastAngle, d4);
        this.lastX = d2;
        this.lastY = d3;
        this.lastAngle = d4;
        if (Math.abs(d18) > yawJump) {
            this.rotateState(d18);
            d18 = 0.0;
            ++this.yawJumps;
        }
        double d19 = d18 / d;
        if (Math.hypot(d16, d17) > 15.0) {
            d16 = this.vx;
            d17 = this.vy;
        }
        double d20 = 1.0 - Math.exp(-d / 0.07);
        double d21 = 1.0 - Math.exp(-d / 0.1);
        double d22 = this.vx;
        double d23 = this.vy;
        this.vx += (d16 - this.vx) * d20;
        this.vy += (d17 - this.vy) * d20;
        this.ax += ((this.vx - d22) / d - this.ax) * d21;
        this.ay += ((this.vy - d23) / d - this.ay) * d21;
        this.yawRate += (d19 - this.yawRate) * d21;
        this.speed = Math.hypot(this.vx, this.vy);
        if (this.speed > courseMinSpeed) {
            d15 = Math.atan2(this.vy, this.vx);
            d14 = this.coursePrimed ? TurnController.difference(this.lastCourse, d15) / d : 0.0;
            this.courseRate += (Lean.clamp(d14, maxCourseRate) - this.courseRate) * d21;
            this.lastCourse = d15;
            this.coursePrimed = true;
        } else {
            this.courseRate -= this.courseRate * d21;
            this.coursePrimed = false;
        }
        d15 = this.ax;
        d14 = this.ay;
        if (this.speed > courseMinSpeed) {
            d13 = this.vx / this.speed;
            d12 = this.vy / this.speed;
            d11 = this.speed * -this.courseRate;
            d15 = this.ax * (1.0 - kinematicShare) + d11 * d12 * kinematicShare;
            d14 = this.ay * (1.0 - kinematicShare) + d11 * -d13 * kinematicShare;
        }
        d13 = Math.cos(d4);
        d12 = Math.sin(d4);
        d11 = Lean.clamp(d15 * d13 + d14 * d12, 12.0);
        double d24 = Lean.clamp(d15 * d12 - d14 * d13, 12.0);
        double d25 = rollPerAccel * d24;
        // Turning in place must not generate a lateral banking target.
        d25 *= Lean.smooth(0.10, 0.35, this.speed);
        d10 = Math.abs(this.yawRate);
        d9 = (1.0 - 0.75 * Lean.smooth(spinFrom, spinFull, d10)) * (1.0 - 0.6 * Lean.smooth(twistFrom, twistFull, Math.abs(d7))) * (1.0 - 0.6 * Lean.clamp01(d8)) * (1.0 - 0.6 * Lean.smooth(gapFrom, gapFull, Math.abs(d6)));
        double d26 = (d9 = Math.max(guardFloor, d9)) < this.guard ? guardDownTau : guardUpTau;
        this.guard += (d9 - this.guard) * (1.0 - Math.exp(-d / d26));
        this.targetRoll = Lean.clamp(d25 * d5, maxRoll);
        this.targetPitch = Lean.clamp(pitchPerAccel * d11 * d5, maxPitch);
        this.neutral = this.speed < 0.1 && d10 < 0.2 && Math.abs(d7) < Math.toRadians(5.0) && d8 < 0.01 && Math.abs(d6) < Math.toRadians(5.0);
        // Direction follows measured travel, not the mouse or acceleration.
        double fade = smooth(0.10, 0.55, this.speed);
        double amount = Math.toRadians(Math.min(2.0, 0.40 + 0.32 * this.speed)) * Math.max(1, Math.min(3, preset)) * fade;
        double forward = this.speed > 1e-6 ? (this.vx*d13 + this.vy*d12)/this.speed : 0;
        double left = this.speed > 1e-6 ? (this.vx*d12 - this.vy*d13)/this.speed : 0;
        double safe = (1-smooth(gapFrom,gapFull,Math.abs(d6))) * (1-clamp01(d8));
        double k = 1-Math.exp(-d/0.16);
        this.bodyPitch += (amount*forward*safe*d5-this.bodyPitch)*k;
        this.bodyRoll += (amount*left*safe*d5-this.bodyRoll)*k;
        this.spring(d);
        this.output(d);
    }

    private void rotateState(double d) {
        double d2 = Math.cos(d);
        double d3 = Math.sin(d);
        double bp=bodyPitch, br=bodyRoll;
        bodyPitch=bp*d2-br*d3; bodyRoll=bp*d3+br*d2;
        double d4 = this.springPitch;
        double d5 = this.springRoll;
        this.springPitch = d4 * d2 - d5 * d3;
        this.springRoll = d4 * d3 + d5 * d2;
        d4 = this.pitchVel;
        d5 = this.rollVel;
        this.pitchVel = d4 * d2 - d5 * d3;
        this.rollVel = d4 * d3 + d5 * d2;
        d4 = this.pitch;
        d5 = this.roll;
        this.pitch = d4 * d2 - d5 * d3;
        this.roll = d4 * d3 + d5 * d2;
    }

    private void spring(double d) {
        double d2 = Math.PI * 2 * frequencyHz;
        int n = Math.max(1, (int)Math.ceil(d / 0.004166666666666667));
        double d3 = d / (double)n;
        for (int i = 0; i < n; ++i) {
            this.rollVel += (d2 * d2 * (this.targetRoll - this.springRoll) - 2.0 * damping * d2 * this.rollVel) * d3;
            this.springRoll += this.rollVel * d3;
            this.pitchVel += (d2 * d2 * (this.targetPitch - this.springPitch) - 2.0 * damping * d2 * this.pitchVel) * d3;
            this.springPitch += this.pitchVel * d3;
        }
        this.springRoll = Lean.clamp(this.springRoll, maxRoll * 1.15);
        this.springPitch = Lean.clamp(this.springPitch, maxPitch * 1.15);
        if (Double.isNaN(this.springRoll) || Double.isNaN(this.springPitch)) {
            this.reset();
        }
    }

    private void output(double d) {
        double d2 = this.springRoll * this.guard;
        double d3 = this.springPitch * this.guard;
        double d4 = Math.max(maxRoll, maxPitch) * 1.15;
        double d5 = Math.hypot(d2, d3);
        if (d5 > d4) {
            d2 *= d4 / d5;
            d3 *= d4 / d5;
        }
        double d6 = maxSlew * d;
        this.roll += Math.max(-d6, Math.min(d6, d2 - this.roll));
        this.pitch += Math.max(-d6, Math.min(d6, d3 - this.pitch));
        this.roll = Lean.clamp(this.roll, maxRoll * 1.15);
        this.pitch = Lean.clamp(this.pitch, maxPitch * 1.15);
        if (Double.isNaN(this.roll) || Double.isNaN(this.pitch)) {
            this.reset();
        }
    }

    static double smooth(double d, double d2, double d3) {
        double d4 = Lean.clamp01((d3 - d) / (d2 - d));
        return d4 * d4 * (3.0 - 2.0 * d4);
    }

    static double clamp01(double d) {
        return Math.max(0.0, Math.min(1.0, d));
    }

    static double clamp(double d, double d2) {
        return Math.max(-d2, Math.min(d2, d));
    }
}

