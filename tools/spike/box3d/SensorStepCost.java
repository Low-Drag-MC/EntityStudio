import com.github.xpenatan.box3d.B3;
import com.github.xpenatan.box3d.B3Body;
import com.github.xpenatan.box3d.B3BodyDef;
import com.github.xpenatan.box3d.B3Filter;
import com.github.xpenatan.box3d.B3Quat;
import com.github.xpenatan.box3d.B3SensorEvents;
import com.github.xpenatan.box3d.B3ShapeDef;
import com.github.xpenatan.box3d.B3Sphere;
import com.github.xpenatan.box3d.B3Vec3;
import com.github.xpenatan.box3d.B3World;
import com.github.xpenatan.box3d.B3WorldDef;
import com.github.xpenatan.box3d.JBox3DLoader;

/**
 * What one Step costs with N volumes that all report overlaps — the number "on by default" rests
 * on. Volumes are laid out as a crowd of bodies, 12 per body in a 1.5-block cluster (a character's
 * hurt boxes), bodies 3 blocks apart, and every volume is moved every tick as a real pose would.
 */
public class SensorStepCost {

    public static void main(String[] args) {
        final boolean[] loaded = {false};
        JBox3DLoader.init((ok, t) -> { loaded[0] = ok; if (t != null) t.printStackTrace(); });
        if (!loaded[0]) { System.out.println("FAILED TO LOAD"); return; }

        for (int bodies : new int[]{10, 50, 200, 500}) {
            for (boolean events : new boolean[]{false, true}) {
                run(bodies, 12, events);
            }
        }
    }

    static void run(int bodies, int perBody, boolean events) {
        B3WorldDef def = new B3WorldDef();
        def.SetGravity(new B3Vec3(0f, 0f, 0f));
        def.SetEnableSleep(false);
        def.SetEnableContinuous(false);
        B3World world = new B3World(def);
        int n = bodies * perBody;
        B3Body[] all = new B3Body[n];
        float[] bx = new float[n];
        float[] bz = new float[n];
        int side = (int) Math.ceil(Math.sqrt(bodies));
        for (int b = 0; b < bodies; b++) {
            float cx = (b % side) * 3f;
            float cz = (b / side) * 3f;
            for (int k = 0; k < perBody; k++) {
                int i = b * perBody + k;
                B3BodyDef bd = new B3BodyDef();
                bd.SetType(B3.KinematicBody());
                all[i] = world.CreateBody(bd);
                bx[i] = cx + (k % 3) * 0.4f;
                bz[i] = cz + (k / 3) * 0.3f;
                B3ShapeDef sd = new B3ShapeDef();
                B3Filter f = new B3Filter();
                f.SetCategoryBits(1L);
                f.SetMaskBits(~0L);
                sd.SetFilter(f);
                sd.SetIsSensor(true);
                sd.SetEnableSensorEvents(events);
                all[i].CreateSphereShape(sd, new B3Sphere(new B3Vec3(0f, 0f, 0f), 0.25f));
            }
        }
        B3Vec3 p = new B3Vec3();
        B3Quat q = new B3Quat(0f, 0f, 0f, 1f);
        int warm = 60;
        int ticks = 400;
        long moveNs = 0;
        long stepNs = 0;
        long eventsSeen = 0;
        for (int t = 0; t < warm + ticks; t++) {
            float wobble = (float) Math.sin(t * 0.3) * 0.2f;
            long a = System.nanoTime();
            for (int i = 0; i < n; i++) {
                p.Set(bx[i] + wobble, 1f, bz[i]);
                all[i].SetTransform(p, q);
            }
            long b = System.nanoTime();
            world.Step(1f / 20f, 1);
            B3SensorEvents ev = world.GetSensorEvents();
            long c = System.nanoTime();
            if (t >= warm) {
                moveNs += b - a;
                stepNs += c - b;
                eventsSeen += ev.GetBeginCount() + ev.GetEndCount();
            }
        }
        System.out.println(String.format(
                "%4d bodies x %2d = %5d volumes  events=%-5s  move %7.1f us/tick  step %7.1f us/tick  (%d events)",
                bodies, perBody, n, events, moveNs / 1000.0 / ticks, stepNs / 1000.0 / ticks, eventsSeen));
    }
}
