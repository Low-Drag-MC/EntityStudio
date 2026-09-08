import com.github.xpenatan.box3d.B3;
import com.github.xpenatan.box3d.B3Capsule;
import com.github.xpenatan.box3d.B3Collision;
import com.github.xpenatan.box3d.B3LocalManifold;
import com.github.xpenatan.box3d.B3Transform;
import com.github.xpenatan.box3d.B3Vec3;
import com.github.xpenatan.box3d.JBox3DLoader;

/**
 * How much of a native query is the JNI boundary and how much is the maths?
 *
 * A trivial call gives the boundary; a manifold gives an op with real work behind it. The gap
 * between them is what decides whether a given operation is worth crossing for.
 */
public class Bench2 {

    static final int WARMUP = 200_000;
    static final int ITERS = 2_000_000;

    public static void main(String[] args) {
        final boolean[] loaded = {false};
        JBox3DLoader.init((ok, t) -> { loaded[0] = ok; if (t != null) t.printStackTrace(); });
        if (!loaded[0]) { System.out.println("FAILED TO LOAD"); return; }

        // 1. the boundary alone: a native call that does one comparison
        float sink = 0f;
        for (int i = 0; i < WARMUP; i++) sink += B3.MinFloat(i, i + 1);
        long t = System.nanoTime();
        for (int i = 0; i < ITERS; i++) sink += B3.MinFloat(i, i + 1);
        double trivialNs = (System.nanoTime() - t) / (double) ITERS;

        // 2. the same shape of call in plain java, so the boundary is the only difference
        for (int i = 0; i < WARMUP; i++) sink += Math.min(i, i + 1);
        t = System.nanoTime();
        for (int i = 0; i < ITERS; i++) sink += Math.min(i, i + 1);
        double javaTrivialNs = (System.nanoTime() - t) / (double) ITERS;

        // 3. a heavier native op: capsule-capsule manifold (GJK/SAT + contact points)
        B3Capsule a = new B3Capsule(new B3Vec3(0f, 0f, 0f), new B3Vec3(0f, 0f, 2f), 0.35f);
        B3Capsule b = new B3Capsule(new B3Vec3(0f, 0f, 0f), new B3Vec3(1.5f, 0f, 0f), 0.25f);
        B3Transform btoa = new B3Transform();
        int hits = 0;
        for (int i = 0; i < WARMUP / 4; i++) hits += manifold(a, b, btoa, i);
        t = System.nanoTime();
        for (int i = 0; i < ITERS / 4; i++) hits += manifold(a, b, btoa, i);
        double manifoldNs = (System.nanoTime() - t) / (double) (ITERS / 4);

        System.out.println(String.format("native trivial call (B3.MinFloat) : %6.1f ns/op", trivialNs));
        System.out.println(String.format("java   trivial call (Math.min)    : %6.1f ns/op", javaTrivialNs));
        System.out.println(String.format("=> JNI boundary                   : %6.1f ns/op", trivialNs - javaTrivialNs));
        System.out.println(String.format("native CollideCapsules (manifold) : %6.1f ns/op   (points seen=%d)", manifoldNs, hits));
        if (sink == 12345.678f) System.out.println("unreachable");
    }

    static int manifold(B3Capsule a, B3Capsule b, B3Transform btoa, int i) {
        btoa.GetP().Set(0.4f + (i % 16) * 0.02f, 0f, 0.5f);
        B3LocalManifold m = B3Collision.CollideCapsules(4, a, b, btoa);
        return m == null ? 0 : m.GetPointCount();
    }
}
