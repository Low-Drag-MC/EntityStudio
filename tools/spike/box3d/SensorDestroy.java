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
 * Does destroying a body end the overlaps it was part of? Two cases: the visitor goes, and the
 * sensor goes. The answer decides whether a released volume can leave its End to Box3D or has to
 * say it itself.
 */
public class SensorDestroy {

    static B3World world;

    static B3Body sphere(float x) {
        B3BodyDef bd = new B3BodyDef();
        bd.SetType(B3.KinematicBody());
        B3Body body = world.CreateBody(bd);
        body.SetTransform(new B3Vec3(x, 0f, 0f), new B3Quat(0f, 0f, 0f, 1f));
        B3ShapeDef sd = new B3ShapeDef();
        B3Filter f = new B3Filter();
        f.SetCategoryBits(1L);
        f.SetMaskBits(~0L);
        sd.SetFilter(f);
        sd.SetIsSensor(true);
        sd.SetEnableSensorEvents(true);
        body.CreateSphereShape(sd, new B3Sphere(new B3Vec3(0f, 0f, 0f), 0.5f));
        return body;
    }

    static void step(String label) {
        world.Step(1f / 20f, 1);
        B3SensorEvents ev = world.GetSensorEvents();
        System.out.println(String.format("%-40s begin=%d end=%d", label, ev.GetBeginCount(), ev.GetEndCount()));
    }

    public static void main(String[] args) {
        final boolean[] loaded = {false};
        JBox3DLoader.init((ok, t) -> { loaded[0] = ok; if (t != null) t.printStackTrace(); });
        if (!loaded[0]) { System.out.println("FAILED TO LOAD"); return; }
        B3WorldDef def = new B3WorldDef();
        def.SetGravity(new B3Vec3(0f, 0f, 0f));
        def.SetEnableSleep(false);
        world = new B3World(def);

        B3Body a = sphere(0f);
        B3Body b = sphere(0.3f);
        step("A and B placed together");
        b.Destroy();
        step("B destroyed");
        step("next tick");

        B3Body c = sphere(10f);
        B3Body d = sphere(10.3f);
        step("C and D placed together");
        c.Destroy();
        step("C destroyed");
        step("next tick");
    }
}
