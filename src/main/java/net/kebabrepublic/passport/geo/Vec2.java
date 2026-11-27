package net.kebabrepublic.passport.geo;

/** A point on the horizontal (x, z) plane. */
public record Vec2(double x, double z) {

    public Vec2 add(Vec2 o) {
        return new Vec2(x + o.x, z + o.z);
    }

    public Vec2 sub(Vec2 o) {
        return new Vec2(x - o.x, z - o.z);
    }

    public Vec2 scale(double f) {
        return new Vec2(x * f, z * f);
    }

    public double dot(Vec2 o) {
        return x * o.x + z * o.z;
    }

    public double length() {
        return Math.sqrt(x * x + z * z);
    }

    public double distance(Vec2 o) {
        return sub(o).length();
    }

    public Vec2 normalized() {
        double len = length();
        return len < 1e-9 ? new Vec2(0, 0) : new Vec2(x / len, z / len);
    }

    /** Closest point to {@code p} on segment a-b. */
    public static Vec2 closestOnSegment(Vec2 a, Vec2 b, Vec2 p) {
        Vec2 ab = b.sub(a);
        double lenSq = ab.dot(ab);
        if (lenSq < 1e-12) {
            return a;
        }
        double t = Math.max(0, Math.min(1, p.sub(a).dot(ab) / lenSq));
        return a.add(ab.scale(t));
    }
}
