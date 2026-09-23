import com.github.xpenatan.box3d.B3;
import com.github.xpenatan.box3d.B3Body;
import com.github.xpenatan.box3d.B3BodyDef;
import com.github.xpenatan.box3d.B3Filter;
import com.github.xpenatan.box3d.B3OverlapResultCallbackEm;
import com.github.xpenatan.box3d.B3QueryFilter;
import com.github.xpenatan.box3d.B3Quat;
import com.github.xpenatan.box3d.B3SensorEvents;
import com.github.xpenatan.box3d.B3ShapeDef;
import com.github.xpenatan.box3d.B3ShapeProxy;
import com.github.xpenatan.box3d.B3Sphere;
import com.github.xpenatan.box3d.B3Vec3;
import com.github.xpenatan.box3d.B3Vec3Array;
import com.github.xpenatan.box3d.B3World;
import com.github.xpenatan.box3d.B3WorldDef;
import com.github.xpenatan.box3d.JBox3DLoader;

/**
 * The cost model the collision design rests on, measured on the shape a real level has: many hurt
 * boxes that nobody watches, a few triggers and blades that report overlaps.
 *
 * <ul>
 *   <li>hurt boxes: 12 per body, moved every tick, category HURT, mask excludes HURT;</li>
 *   <li>blades: one per five bodies, moved every tick, category ATTACK, events on;</li>
 *   <li>triggers: twenty static spheres of radius 2, category TRIGGER, events on;</li>
 *   <li>queries: one hundred sphere overlaps per tick, radius 1, looking for HURT.</li>
 * </ul>
 *
 * Each configuration is run with the hurt boxes' sensor events off (the proposed default) and on.
 */
public class MixedCost {

    static final long HURT = 1L;
    static final long ATTACK = 2L;
    static final long TRIGGER = 4L;

    static int reported;

    public static void main(String[] args) {
        final boolean[] loaded = {false};
        JBox3DLoader.init((ok, t) -> { loaded[0] = ok; if (t != null) t.printStackTrace(); });
        if (!loaded[0]) { System.out.println("FAILED TO LOAD"); return; }
        for (int bodies : new int[]{50, 200, 500}) {
            for (boolean hurtEvents : new boolean[]{false, true}) {
                run(bodies, hurtEvents);
            }
        }
    }

    static B3Body body(B3World world) {
        B3BodyDef bd = new B3BodyDef();
        bd.SetType(B3.KinematicBody());
        return world.CreateBody(bd);
    }

    static void sphere(B3Body body, long category, long mask, boolean events, float radius) {
        B3ShapeDef sd = new B3ShapeDef();
        B3Filter f = new B3Filter();
        f.SetCategoryBits(category);
        f.SetMaskBits(mask);
        sd.SetFilter(f);
        sd.SetIsSensor(true);
        sd.SetEnableSensorEvents(events);
        body.CreateSphereShape(sd, new B3Sphere(new B3Vec3(0f, 0f, 0f), radius));
    }

    static void run(int bodies, boolean hurtEvents) {
        B3WorldDef def = new B3WorldDef();
        def.SetGravity(new B3Vec3(0f, 0f, 0f));
        def.SetEnableSleep(false);
        def.SetEnableContinuous(false);
        B3World world = new B3World(def);
        int side = (int) Math.ceil(Math.sqrt(bodies));
        int hurtCount = bodies * 12;
        B3Body[] hurt = new B3Body[hurtCount];
        float[] hx = new float[hurtCount];
        float[] hz = new float[hurtCount];
        for (int b = 0; b < bodies; b++) {
            float cx = (b % side) * 3f;
            float cz = (b / side) * 3f;
            for (int k = 0; k < 12; k++) {
                int i = b * 12 + k;
                hurt[i] = body(world);
                hx[i] = cx + (k % 3) * 0.4f;
                hz[i] = cz + (k / 3) * 0.3f;
                sphere(hurt[i], HURT, ~HURT, hurtEvents, 0.25f);
            }
        }
        int bladeCount = Math.max(1, bodies / 5);
        B3Body[] blades = new B3Body[bladeCount];
        for (int i = 0; i < bladeCount; i++) {
            blades[i] = body(world);
            sphere(blades[i], ATTACK, HURT, true, 0.3f);
        }
        B3Vec3 p = new B3Vec3();
        B3Quat q = new B3Quat(0f, 0f, 0f, 1f);
        for (int i = 0; i < 20; i++) {
            B3Body trigger = body(world);
            p.Set((i * 7 % side) * 3f, 1f, (i * 3 % side) * 3f);
            trigger.SetTransform(p, q);
            sphere(trigger, TRIGGER, ~0L, true, 2f);
        }

        B3OverlapResultCallbackEm counter = new B3OverlapResultCallbackEm() {
            @Override
            protected boolean ReportShape(long shapeId) {
                reported++;
                return true;
            }
        };
        B3Vec3Array points = new B3Vec3Array(1);
        points.SetValue(0, new B3Vec3(0f, 0f, 0f));
        B3ShapeProxy probe = new B3ShapeProxy(points, 1, 1f);
        B3QueryFilter filter = new B3QueryFilter();
        filter.SetCategoryBits(ATTACK);
        filter.SetMaskBits(HURT);

        int warm = 60;
        int ticks = 300;
        long moveNs = 0;
        long stepNs = 0;
        long queryNs = 0;
        long events = 0;
        reported = 0;
        for (int t = 0; t < warm + ticks; t++) {
            float wobble = (float) Math.sin(t * 0.3) * 0.2f;
            long a = System.nanoTime();
            for (int i = 0; i < hurtCount; i++) {
                p.Set(hx[i] + wobble, 1f, hz[i]);
                hurt[i].SetTransform(p, q);
            }
            for (int i = 0; i < bladeCount; i++) {
                int owner = (i * 5) * 12;
                p.Set(hx[owner] + 0.6f + wobble * 3f, 1.2f, hz[owner]);
                blades[i].SetTransform(p, q);
            }
            long b = System.nanoTime();
            world.Step(1f / 20f, 1);
            B3SensorEvents ev = world.GetSensorEvents();
            int eventCount = ev.GetBeginCount() + ev.GetEndCount();
            long c = System.nanoTime();
            for (int k = 0; k < 100; k++) {
                int owner = (k * 37 % bodies) * 12;
                p.Set(hx[owner], 1f, hz[owner]);
                world.OverlapShapeWithCallback(p, probe, filter, counter);
            }
            long d = System.nanoTime();
            if (t >= warm) {
                moveNs += b - a;
                stepNs += c - b;
                queryNs += d - c;
                events += eventCount;
            }
        }
        System.out.println(String.format(
                "%4d bodies (%5d hurt, %3d blades, 20 triggers) hurtEvents=%-5s  move %7.1f us  step %7.1f us"
                        + "  100 overlaps %6.1f us (%.2f us each)  events/tick %.1f",
                bodies, hurtCount, bladeCount, hurtEvents, moveNs / 1000.0 / ticks, stepNs / 1000.0 / ticks,
                queryNs / 1000.0 / ticks, queryNs / 1000.0 / ticks / 100.0, events / (double) ticks));
    }
}
