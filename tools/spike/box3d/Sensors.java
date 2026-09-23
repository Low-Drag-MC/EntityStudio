import com.github.xpenatan.box3d.B3;
import com.github.xpenatan.box3d.B3Body;
import com.github.xpenatan.box3d.B3BodyDef;
import com.github.xpenatan.box3d.B3Filter;
import com.github.xpenatan.box3d.B3Quat;
import com.github.xpenatan.box3d.B3QueryFilter;
import com.github.xpenatan.box3d.B3RayResult;
import com.github.xpenatan.box3d.B3SensorEvents;
import com.github.xpenatan.box3d.B3Shape;
import com.github.xpenatan.box3d.B3ShapeDef;
import com.github.xpenatan.box3d.B3Sphere;
import com.github.xpenatan.box3d.B3Vec3;
import com.github.xpenatan.box3d.B3World;
import com.github.xpenatan.box3d.B3WorldDef;
import com.github.xpenatan.box3d.JBox3DLoader;

import java.util.HashMap;
import java.util.Map;

/**
 * Can Box3D hand us overlap begin/end the way Unreal's broadphase does, and under which flags?
 * Every case sits at its own x so no two cases can see each other. All bodies are kinematic,
 * as every ES volume is.
 */
public class Sensors {

    static B3World world;
    static final Map<Long, B3Body> BODY = new HashMap<>();
    static final Map<Long, String> NAME = new HashMap<>();

    static B3Shape sphere(String name, float x, boolean sensor, boolean events) {
        B3BodyDef bd = new B3BodyDef();
        bd.SetType(B3.KinematicBody());
        B3Body body = world.CreateBody(bd);
        body.SetTransform(new B3Vec3(x, 0f, 0f), new B3Quat(0f, 0f, 0f, 1f));
        B3ShapeDef sd = new B3ShapeDef();
        B3Filter f = new B3Filter();
        f.SetCategoryBits(1L);
        f.SetMaskBits(~0L);
        sd.SetFilter(f);
        sd.SetIsSensor(sensor);
        sd.SetEnableSensorEvents(events);
        B3Shape s = body.CreateSphereShape(sd, new B3Sphere(new B3Vec3(0f, 0f, 0f), 0.5f));
        BODY.put(s.GetId(), body);
        NAME.put(s.GetId(), name);
        return s;
    }

    static void move(B3Shape s, float x) {
        BODY.get(s.GetId()).SetTransform(new B3Vec3(x, 0f, 0f), new B3Quat(0f, 0f, 0f, 1f));
    }

    static void step(String label) {
        world.Step(1f / 20f, 4);
        B3SensorEvents ev = world.GetSensorEvents();
        StringBuilder sb = new StringBuilder(String.format("%-44s", label));
        for (int i = 0; i < ev.GetBeginCount(); i++) {
            sb.append(" +[" + NAME.get(ev.GetBeginEvent(i).GetSensorShapeId()) + " sees "
                    + NAME.get(ev.GetBeginEvent(i).GetVisitorShapeId()) + "]");
        }
        for (int i = 0; i < ev.GetEndCount(); i++) {
            sb.append(" -[" + NAME.get(ev.GetEndEvent(i).GetSensorShapeId()) + " lost "
                    + NAME.get(ev.GetEndEvent(i).GetVisitorShapeId()) + "]");
        }
        if (ev.GetBeginCount() + ev.GetEndCount() == 0) {
            sb.append(" (nothing)");
        }
        System.out.println(sb);
    }

    static String ray(float x) {
        B3QueryFilter q = new B3QueryFilter();
        q.SetCategoryBits(~0L);
        q.SetMaskBits(~0L);
        B3RayResult r = world.CastRayClosest(new B3Vec3(x, 5f, 0f), new B3Vec3(0f, -10f, 0f), q);
        return r.GetHit() ? NAME.get(r.GetShapeId()) : "nothing";
    }

    public static void main(String[] args) {
        final boolean[] loaded = {false};
        JBox3DLoader.init((ok, t) -> { loaded[0] = ok; if (t != null) t.printStackTrace(); });
        if (!loaded[0]) { System.out.println("FAILED TO LOAD"); return; }

        B3WorldDef def = new B3WorldDef();
        def.SetGravity(new B3Vec3(0f, 0f, 0f));
        def.SetEnableSleep(false);
        world = new B3World(def);

        // A: sensor WITHOUT events + solid visitor WITH events
        sphere("A.sensor-noEvents", 0f, true, false);
        sphere("A.solid-events", 0.3f, false, true);
        // B: sensor WITH events + solid visitor WITHOUT events
        sphere("B.sensor-events", 10f, true, true);
        sphere("B.solid-noEvents", 10.3f, false, false);
        // C: sensor WITH events + solid visitor WITH events
        B3Shape cSensor = sphere("C.sensor-events", 20f, true, true);
        B3Shape cSolid = sphere("C.solid-events", 20.3f, false, true);
        // D: two sensors, both WITH events
        sphere("D.sensor1-events", 30f, true, true);
        sphere("D.sensor2-events", 30.3f, true, true);
        // E: two SOLIDS, both with events (no sensor anywhere)
        sphere("E.solid1-events", 40f, false, true);
        sphere("E.solid2-events", 40.3f, false, true);

        step("tick 1: everything placed");
        step("tick 2: nothing moved");
        move(cSolid, 25f);
        step("tick 3: C visitor walked out");
        move(cSolid, 20.3f);
        step("tick 4: C visitor walked back in");
        BODY.get(cSolid.GetId()).Disable();
        step("tick 5: C visitor disabled");
        BODY.get(cSolid.GetId()).Enable();
        step("tick 6: C visitor re-enabled");
        BODY.get(cSensor.GetId()).Disable();
        step("tick 7: C SENSOR disabled, visitor inside");
        BODY.get(cSensor.GetId()).Enable();
        step("tick 8: C sensor re-enabled");

        System.out.println("ray at x=40 (solids only)  : " + ray(40f));
        System.out.println("ray at x=10 (sensor first) : " + ray(10f));
    }
}
