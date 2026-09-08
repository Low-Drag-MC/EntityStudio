import com.github.xpenatan.box3d.B3;
import com.github.xpenatan.box3d.B3Capsule;
import com.github.xpenatan.box3d.B3Collision;
import com.github.xpenatan.box3d.B3LocalManifold;
import com.github.xpenatan.box3d.B3Transform;
import com.github.xpenatan.box3d.B3Vec3;
import com.github.xpenatan.box3d.JBox3DLoader;

/**
 * Does a query in a tick loop leak native memory?
 *
 * The IDL marks every Collide* as NEW_OBJECT while the casts are [Value] temporaries, so the two
 * should behave differently — and one of them would be a leak in a per-tick hit test.
 */
public class Bench3 {

    public static void main(String[] args) {
        final boolean[] loaded = {false};
        JBox3DLoader.init((ok, t) -> { loaded[0] = ok; if (t != null) t.printStackTrace(); });
        if (!loaded[0]) { System.out.println("FAILED TO LOAD"); return; }

        B3Capsule a = new B3Capsule(new B3Vec3(0f, 0f, 0f), new B3Vec3(0f, 0f, 2f), 0.35f);
        B3Capsule b = new B3Capsule(new B3Vec3(0f, 0f, 0f), new B3Vec3(0.8f, 0f, 0f), 0.25f);
        B3Transform btoa = new B3Transform();
        B3Vec3 origin = new B3Vec3(0f, 0f, 0f);
        B3Vec3 translation = new B3Vec3(0f, 0f, 6f);

        System.out.println("native bytes at start        : " + B3.GetByteCount());

        // 1. casts, the [Value] path
        for (int i = 0; i < 200_000; i++) {
            origin.Set(-3f + (i % 40) * 0.15f, -1f + (i % 17) * 0.12f, -3f);
            B3Collision.RayCastCapsule(a, origin, translation, 1f);
        }
        System.out.println("after 200k RayCastCapsule    : " + B3.GetByteCount());

        // 2. manifolds, the NEW_OBJECT path
        int points = 0;
        for (int i = 0; i < 200_000; i++) {
            btoa.GetP().Set(0.3f + (i % 16) * 0.01f, 0f, 0.5f);
            B3LocalManifold m = B3Collision.CollideCapsules(4, a, b, btoa);
            if (m != null) points += m.GetPointCount();
        }
        System.out.println("after 200k CollideCapsules   : " + B3.GetByteCount() + "   (contact points=" + points + ")");

        System.gc();
        Thread.yield();
        try { Thread.sleep(300); } catch (InterruptedException ignored) { }
        System.gc();
        System.out.println("after System.gc()            : " + B3.GetByteCount());
    }
}
