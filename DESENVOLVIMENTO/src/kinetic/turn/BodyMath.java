/*
 * Decompiled with CFR 0.152.
 */
package kinetic.turn;

public final class BodyMath {
    private BodyMath() {
    }

    public static double[] v(double d, double d2, double d3) {
        return new double[]{d, d2, d3};
    }

    public static double[] add(double[] dArray, double[] dArray2) {
        return BodyMath.v(dArray[0] + dArray2[0], dArray[1] + dArray2[1], dArray[2] + dArray2[2]);
    }

    public static double[] sub(double[] dArray, double[] dArray2) {
        return BodyMath.v(dArray[0] - dArray2[0], dArray[1] - dArray2[1], dArray[2] - dArray2[2]);
    }

    public static double[] mul(double[] dArray, double d) {
        return BodyMath.v(dArray[0] * d, dArray[1] * d, dArray[2] * d);
    }

    public static double dot(double[] dArray, double[] dArray2) {
        return dArray[0] * dArray2[0] + dArray[1] * dArray2[1] + dArray[2] * dArray2[2];
    }

    public static double len(double[] dArray) {
        return Math.sqrt(BodyMath.dot(dArray, dArray));
    }

    public static double[] cross(double[] dArray, double[] dArray2) {
        return BodyMath.v(dArray[1] * dArray2[2] - dArray[2] * dArray2[1], dArray[2] * dArray2[0] - dArray[0] * dArray2[2], dArray[0] * dArray2[1] - dArray[1] * dArray2[0]);
    }

    public static boolean finite(double[] dArray) {
        for (double d : dArray) {
            if (!Double.isNaN(d) && !Double.isInfinite(d)) continue;
            return false;
        }
        return true;
    }

    public static double[] unit(double[] dArray) {
        double d = BodyMath.len(dArray);
        if (!(d > 1.0E-9) || Double.isInfinite(d)) {
            return null;
        }
        return BodyMath.mul(dArray, 1.0 / d);
    }

    public static double[] rotate(double[] dArray, double[] dArray2, double d) {
        double d2 = Math.cos(d);
        double d3 = Math.sin(d);
        double d4 = BodyMath.dot(dArray2, dArray);
        double[] dArray3 = BodyMath.cross(dArray2, dArray);
        return BodyMath.v(dArray[0] * d2 + dArray3[0] * d3 + dArray2[0] * d4 * (1.0 - d2), dArray[1] * d2 + dArray3[1] * d3 + dArray2[1] * d4 * (1.0 - d2), dArray[2] * d2 + dArray3[2] * d3 + dArray2[2] * d4 * (1.0 - d2));
    }

    public static double[] axisAngle(double[] dArray, double[] dArray2) {
        double[] dArray3 = BodyMath.unit(dArray);
        double[] dArray4 = BodyMath.unit(dArray2);
        if (dArray3 == null || dArray4 == null) {
            return null;
        }
        double[] dArray5 = BodyMath.cross(dArray3, dArray4);
        double d = BodyMath.len(dArray5);
        double d2 = Math.max(-1.0, Math.min(1.0, BodyMath.dot(dArray3, dArray4)));
        if (d < 1.0E-9) {
            double[] dArray6;
            if (d2 > 0.0) {
                double[] dArray7 = new double[4];
                dArray7[0] = 1.0;
                dArray7[1] = 0.0;
                dArray7[2] = 0.0;
                dArray6 = dArray7;
                dArray7[3] = 0.0;
            } else {
                dArray6 = null;
            }
            return dArray6;
        }
        return new double[]{dArray5[0] / d, dArray5[1] / d, dArray5[2] / d, Math.atan2(d, d2)};
    }

    public static double[][] twoBone(double[] dArray, double[] dArray2, double[] dArray3, double[] dArray4, double[] dArray5) {
        double d = BodyMath.len(BodyMath.sub(dArray2, dArray));
        double d2 = BodyMath.len(BodyMath.sub(dArray3, dArray2));
        double[] dArray6 = BodyMath.sub(dArray4, dArray);
        double d3 = BodyMath.len(dArray6);
        if (!(d > 1.0E-6 && d2 > 1.0E-6 && d3 > 1.0E-6 && BodyMath.finite(dArray4))) {
            return null;
        }
        double[] dArray7 = BodyMath.mul(dArray6, 1.0 / d3);
        double d4 = Math.max(Math.abs(d - d2) + 1.0E-5, Math.min(d3, (d + d2) * 0.999999));
        double d5 = (d * d - d2 * d2 + d4 * d4) / (2.0 * d4);
        double d6 = Math.sqrt(Math.max(0.0, d * d - d5 * d5));
        double[] dArray8 = BodyMath.sub(dArray5, BodyMath.mul(dArray7, BodyMath.dot(dArray5, dArray7)));
        double[] dArray9 = BodyMath.unit(dArray8);
        if (dArray9 == null && (dArray9 = BodyMath.unit(BodyMath.sub(BodyMath.sub(dArray2, dArray), BodyMath.mul(dArray7, BodyMath.dot(BodyMath.sub(dArray2, dArray), dArray7))))) == null) {
            return null;
        }
        double[] dArray10 = BodyMath.add(BodyMath.add(dArray, BodyMath.mul(dArray7, d5)), BodyMath.mul(dArray9, d6));
        double[] dArray11 = BodyMath.add(dArray, BodyMath.mul(dArray7, d4));
        return new double[][]{dArray10, dArray11};
    }

    public static double leanTilt(double d, double d2, double d3) {
        if (!(d2 > 1.0E-6) || Double.isNaN(d)) {
            return -1.0;
        }
        if (d <= 0.0) {
            return 0.0;
        }
        double d4 = Math.atan2(d, d2);
        return d4 <= d3 ? d4 : -1.0;
    }
}

