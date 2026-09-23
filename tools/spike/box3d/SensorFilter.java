import com.github.xpenatan.box3d.*;

/** Do sensor events respect category/mask? Two event-enabled sensors, one pair filtered out. */
public class SensorFilter {
    static B3World world;

    static B3Shape sensor(float x, long category, long mask) {
        B3BodyDef bd = new B3BodyDef();
        bd.SetType(B3.KinematicBody());
        B3Body body = world.CreateBody(bd);
        body.SetTransform(new B3Vec3(x, 0f, 0f), new B3Quat(0f, 0f, 0f, 1f));
        B3ShapeDef sd = new B3ShapeDef();
        B3Filter f = new B3Filter();
        f.SetCategoryBits(category);
        f.SetMaskBits(mask);
        sd.SetFilter(f);
        sd.SetIsSensor(true);
        sd.SetEnableSensorEvents(true);
        return body.CreateSphereShape(sd, new B3Sphere(new B3Vec3(0f, 0f, 0f), 0.5f));
    }

    public static void main(String[] args) {
        final boolean[] loaded = {false};
        JBox3DLoader.init((ok, t) -> { loaded[0] = ok; if (t != null) t.printStackTrace(); });
        if (!loaded[0]) { System.out.println("FAILED TO LOAD"); return; }
        B3WorldDef def = new B3WorldDef();
        def.SetGravity(new B3Vec3(0f, 0f, 0f));
        world = new B3World(def);
        long HURT = 1L, TRIGGER = 2L;
        // a hurt box that ignores its own channel, and another one — should NOT pair
        sensor(0f, HURT, ~HURT);
        sensor(0.3f, HURT, ~HURT);
        // a trigger and a hurt box that both answer each other — SHOULD pair
        sensor(10f, TRIGGER, ~0L);
        sensor(10.3f, HURT, ~HURT);
        // one-sided: trigger wants hurt, hurt box ignores trigger — Box2D rule says NO
        sensor(20f, TRIGGER, ~0L);
        sensor(20.3f, HURT, HURT);
        world.Step(1f / 20f, 1);
        B3SensorEvents ev = world.GetSensorEvents();
        System.out.println("begin events: " + ev.GetBeginCount());
        for (int i = 0; i < ev.GetBeginCount(); i++) {
            System.out.println("  sensor " + ev.GetBeginEvent(i).GetSensorShapeId() + " sees "
                    + ev.GetBeginEvent(i).GetVisitorShapeId());
        }
    }
}
