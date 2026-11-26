package kinetic.wall;

import java.util.ArrayList;
import java.util.List;

/**
 * Wall geometry on the PZ grid (pure math, unit-tested).
 *
 * PZ walls live on tile EDGES. An edge is a segment in world tile units
 * (x east, y south). Collinear touching edges of the same kind are merged into
 * runs so a hand never "falls off" the seam between two tiles of one wall.
 */
public final class WallMath {
    public static final int WALL = 1, DOOR = 2, WINDOW = 4;

    public static final class Edge {
        public final double x1, y1, x2, y2;
        public final int type;
        public Edge(double x1, double y1, double x2, double y2, int type) {
            this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2; this.type = type;
        }
        boolean horizontal() { return y1 == y2; }
    }

    /** Closest usable wall point seen from the character. */
    public static final class Hit {
        public boolean found;
        public double dist;        // character centre -> wall plane, tiles
        public double px, py;      // closest point on the wall
        public double nx, ny;      // unit normal from the character TOWARD the wall
        public int type;
        void clear() { found = false; dist = Double.MAX_VALUE; }
    }

    private WallMath() { }

    /** Merge collinear, touching edges of the same type into longer runs. */
    public static List<Edge> merge(List<Edge> in) {
        List<Edge> out = new ArrayList<>();
        boolean[] used = new boolean[in.size()];
        for (int i = 0; i < in.size(); i++) {
            if (used[i]) continue;
            Edge e = in.get(i);
            used[i] = true;
            double a = e.horizontal() ? Math.min(e.x1, e.x2) : Math.min(e.y1, e.y2);
            double b = e.horizontal() ? Math.max(e.x1, e.x2) : Math.max(e.y1, e.y2);
            boolean grew = true;
            while (grew) {
                grew = false;
                for (int j = 0; j < in.size(); j++) {
                    if (used[j]) continue;
                    Edge o = in.get(j);
                    if (o.type != e.type || o.horizontal() != e.horizontal()) continue;
                    if (e.horizontal() ? o.y1 != e.y1 : o.x1 != e.x1) continue;
                    double oa = e.horizontal() ? Math.min(o.x1, o.x2) : Math.min(o.y1, o.y2);
                    double ob = e.horizontal() ? Math.max(o.x1, o.x2) : Math.max(o.y1, o.y2);
                    if (oa <= b + 1e-9 && ob >= a - 1e-9) {
                        a = Math.min(a, oa); b = Math.max(b, ob);
                        used[j] = true; grew = true;
                    }
                }
            }
            out.add(e.horizontal() ? new Edge(a, e.y1, b, e.y1, e.type) : new Edge(e.x1, a, e.x1, b, e.type));
        }
        return out;
    }

    /**
     * Nearest wall in a direction cone.
     * @param dirX,dirY   unit query direction (world)
     * @param minDot      cos of the cone half-angle
     * @param endMargin   the touch point must be at least this far from a run's end (tiles)
     * @param typeMask    WALL | DOOR | WINDOW
     */
    public static void nearest(List<Edge> edges, double x, double y, double maxDist,
                               double dirX, double dirY, double minDot, double endMargin, int typeMask, Hit hit) {
        hit.clear();
        for (Edge e : edges) {
            if ((e.type & typeMask) == 0) continue;
            double ex = e.x2 - e.x1, ey = e.y2 - e.y1;
            double len = Math.hypot(ex, ey);
            if (len < 1e-9) continue;
            double ux = ex / len, uy = ey / len;
            double t = (x - e.x1) * ux + (y - e.y1) * uy;     // along the run
            if (t < endMargin || t > len - endMargin) continue;
            double cx = e.x1 + ux * t, cy = e.y1 + uy * t;
            double dx = cx - x, dy = cy - y;
            double d = Math.hypot(dx, dy);
            if (d < 1e-6 || d > maxDist || d >= hit.dist) continue;
            double nx = dx / d, ny = dy / d;
            if (nx * dirX + ny * dirY < minDot) continue;
            hit.found = true; hit.dist = d; hit.px = cx; hit.py = cy; hit.nx = nx; hit.ny = ny; hit.type = e.type;
        }
    }
}
