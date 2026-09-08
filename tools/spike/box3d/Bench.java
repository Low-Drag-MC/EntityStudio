import com.github.xpenatan.box3d.B3;
import com.github.xpenatan.box3d.B3Capsule;
import com.github.xpenatan.box3d.B3CastOutput;
import com.github.xpenatan.box3d.B3Collision;
import com.github.xpenatan.box3d.B3Vec3;
import com.github.xpenatan.box3d.JBox3DLoader;

/**
 * Spike: is jBox3D usable as a stateless narrow phase, and what does one query cost?
 *
 * Measures the same ray-vs-capsule test twice — once through the native binding, once in plain
 * Java — on identical inputs, and checks the two agree before believing either number.
 */
public class Bench {

    static final int WARMUP = 200_000;
    static final int ITERS = 2_000_000;

    public static void main(String[] args) throws Exception {
        long t0 = System.nanoTime();
        final boolean[] loaded = {false};
        final Throwable[] error = {null};
        JBox3DLoader.init((ok, t) -> { loaded[0] = ok; error[0] = t; });
        double loadMs = (System.nanoTime() - t0) / 1e6;
        System.out.println("native load: ok=" + loaded[0] + "  " + String.format("%.1f", loadMs) + " ms");
        if (error[0] != null) { error[0].printStackTrace(); return; }
        if (!loaded[0]) { System.out.println("FAILED TO LOAD"); return; }
        System.out.println("box3d version: " + B3.GetVersionMajor() + "." + B3.GetVersionMinor()
                + "." + B3.GetVersionRevision() + "   doublePrecision=" + B3.IsDoublePrecision());

        // a capsule roughly the size of a dragon tail segment, in blocks
        B3Vec3 c1 = new B3Vec3(0f, 0f, 0f);
        B3Vec3 c2 = new B3Vec3(0f, 0f, 2f);
        B3Capsule capsule = new B3Capsule(c1, c2, 0.35f);
        B3Vec3 origin = new B3Vec3(0f, 0f, 0f);
        B3Vec3 translation = new B3Vec3(0f, 0f, 0f);

        // ---- correctness: the two implementations must agree before either number means anything
        int agree = 0, disagree = 0;
        for (int i = 0; i < 1000; i++) {
            float ox = -3f + (i % 40) * 0.15f;
            float oy = -1f + (i % 17) * 0.12f;
            float len = 6f;
            translation.Set(0f, 0f, len);
            origin.Set(ox, oy, -3f);
            B3CastOutput out = B3Collision.RayCastCapsule(capsule, origin, translation, 1f);
            boolean nativeHit = out.GetHit();
            float t = rayCapsule(ox, oy, -3f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 2f, 0.35f);
            boolean javaHit = t >= 0f && t <= len;
            if (nativeHit == javaHit) agree++; else disagree++;
        }
        System.out.println("agreement on 1000 rays: agree=" + agree + " disagree=" + disagree);

        // ---- native throughput
        double nativeNs = timeNative(capsule, origin, translation);
        // ---- java throughput
        double javaNs = timeJava();

        System.out.println(String.format("native RayCastCapsule + GetHit + GetFraction : %6.1f ns/op", nativeNs));
        System.out.println(String.format("plain java ray-capsule                       : %6.1f ns/op", javaNs));
        System.out.println(String.format("ratio native/java                            : %6.2fx", nativeNs / javaNs));

        // ---- allocation per call
        com.sun.management.ThreadMXBean tb =
                (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().getId();
        long before = tb.getThreadAllocatedBytes(id);
        float sink = 0f;
        for (int i = 0; i < 100_000; i++) {
            origin.Set(-3f + (i % 40) * 0.15f, -1f + (i % 17) * 0.12f, -3f);
            translation.Set(0f, 0f, 6f);
            B3CastOutput out = B3Collision.RayCastCapsule(capsule, origin, translation, 1f);
            if (out.GetHit()) sink += out.GetFraction();
        }
        long after = tb.getThreadAllocatedBytes(id);
        System.out.println(String.format("allocation: %.1f bytes per native query   (sink=%.3f)",
                (after - before) / 100_000.0, sink));
    }

    static double timeNative(B3Capsule capsule, B3Vec3 origin, B3Vec3 translation) {
        float sink = 0f;
        for (int i = 0; i < WARMUP; i++) sink += one(capsule, origin, translation, i);
        long t = System.nanoTime();
        for (int i = 0; i < ITERS; i++) sink += one(capsule, origin, translation, i);
        long dt = System.nanoTime() - t;
        if (sink == 12345.678f) System.out.println("unreachable");
        return (double) dt / ITERS;
    }

    static float one(B3Capsule capsule, B3Vec3 origin, B3Vec3 translation, int i) {
        origin.Set(-3f + (i % 40) * 0.15f, -1f + (i % 17) * 0.12f, -3f);
        translation.Set(0f, 0f, 6f);
        B3CastOutput out = B3Collision.RayCastCapsule(capsule, origin, translation, 1f);
        return out.GetHit() ? out.GetFraction() : 0f;
    }

    static double timeJava() {
        float sink = 0f;
        for (int i = 0; i < WARMUP; i++) sink += oneJava(i);
        long t = System.nanoTime();
        for (int i = 0; i < ITERS; i++) sink += oneJava(i);
        long dt = System.nanoTime() - t;
        if (sink == 12345.678f) System.out.println("unreachable");
        return (double) dt / ITERS;
    }

    static float oneJava(int i) {
        float ox = -3f + (i % 40) * 0.15f;
        float oy = -1f + (i % 17) * 0.12f;
        float t = rayCapsule(ox, oy, -3f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 2f, 0.35f);
        return t >= 0f && t <= 6f ? t / 6f : 0f;
    }

    /** Ray vs capsule, direction assumed unit length. Returns distance along the ray or -1. */
    static float rayCapsule(float ox, float oy, float oz, float dx, float dy, float dz,
                            float ax, float ay, float az, float bx, float by, float bz, float r) {
        float bax = bx - ax, bay = by - ay, baz = bz - az;
        float oax = ox - ax, oay = oy - ay, oaz = oz - az;
        float baba = bax * bax + bay * bay + baz * baz;
        float bard = bax * dx + bay * dy + baz * dz;
        float baoa = bax * oax + bay * oay + baz * oaz;
        float rdoa = dx * oax + dy * oay + dz * oaz;
        float oaoa = oax * oax + oay * oay + oaz * oaz;
        float a = baba - bard * bard;
        float b = baba * rdoa - baoa * bard;
        float c = baba * oaoa - baoa * baoa - r * r * baba;
        float h = b * b - a * c;
        if (h >= 0f) {
            float t = (-b - (float) Math.sqrt(h)) / a;
            float y = baoa + t * bard;
            if (y > 0f && y < baba) return t;
            float ocx = y <= 0f ? oax : ox - bx;
            float ocy = y <= 0f ? oay : oy - by;
            float ocz = y <= 0f ? oaz : oz - bz;
            b = dx * ocx + dy * ocy + dz * ocz;
            c = ocx * ocx + ocy * ocy + ocz * ocz - r * r;
            h = b * b - c;
            if (h > 0f) return -b - (float) Math.sqrt(h);
        }
        return -1f;
    }
}
