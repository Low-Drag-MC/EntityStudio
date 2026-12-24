package com.lowdragmc.entitystudio.client.fx.surface;

import com.google.common.collect.MapMaker;
import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.photon.client.fx.IEffectExecutor;
import java.util.Map;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * How high a body is as it is drawn now, and the line round it seen from above: round all of it, or what of it is between
 * two heights. One to an effect, for all the emitters that ask for the same.
 */
final class BodyOutline implements Edges {

    private static final Vector3fc UP = new Vector3f(0f, 1f, 0f);
    private static final Vector3fc X = new Vector3f(1f, 0f, 0f);
    private static final Vector3fc Z = new Vector3f(0f, 0f, 1f);

    /** Those of effects somebody else plays: Photon's own editor. */
    private static final Map<IEffectExecutor, BodyOutline> OTHERS =
            new MapMaker().weakKeys().makeMap();

    private final Cut cut = new Cut();
    private final TightLine line = new TightLine();
    /** The way the body faces in this tick. */
    private final Vector3f faces = new Vector3f();
    /** The way it faces as the line is measured. */
    private final Vector3f facing = new Vector3f();

    private float turnCos = 1f;
    private float turnSin;
    private final Vector2f place = new Vector2f();

    @Nullable
    private BodySurface surface;

    private int moment = BodySurfaces.NEVER;
    private float from;
    private float to;
    private float low;
    private float high;
    private float size;
    private float off = Float.NaN;

    private BodyOutline() {}

    static void clear() {
        OTHERS.clear();
    }

    /**
     * That of {@code surface}, {@code executor}'s, from its share {@code from} of its height to that of {@code to}; all of
     * it when it has nothing between them.
     */
    static BodyOutline of(@Nullable IEffectExecutor executor, BodySurface surface, float from, float to) {
        BodyOutline outline;
        if (executor instanceof PhotonFxExecutor ours) {
            outline = ours.keep(BodyOutline.class, BodyOutline::new);
        } else {
            outline = executor == null ? new BodyOutline() : OTHERS.computeIfAbsent(executor, key -> new BodyOutline());
        }
        if (!surface.equals(outline.surface)
                || outline.moment != BodySurfaces.moment()
                || outline.from != from
                || outline.to != to) {
            outline.find(surface, from, to);
            BodySurfaces.facing(executor, 1f, outline.faces);
            Vector3fc faced = surface.faced();
            outline.facing.set(faced == null ? outline.faces : faced);
            outline.turnTo(null);
        }
        return outline;
    }

    /** Has it be round the body as it would be facing {@code way}; null for as it does in this tick. */
    void turnTo(@Nullable Vector3fc way) {
        Vector3fc to = way == null ? faces : way;
        turnCos = facing.x * to.x() + facing.z * to.z();
        turnSin = facing.x * to.z() - facing.z * to.x();
    }

    private void find(BodySurface surface, float from, float to) {
        this.surface = surface;
        this.moment = BodySurfaces.moment();
        this.from = from;
        this.to = to;
        off = Float.NaN;
        low = Float.POSITIVE_INFINITY;
        high = Float.NEGATIVE_INFINITY;
        surface.edges(this);
        if (!(high >= low)) {
            low = 0f;
            high = 0f;
        }
        size = BodySurfaces.sizeOf(surface);
        surface.edges(cut.begin(UP, height(from), height(to), X, Z));
        if (cut.size() == 0) {
            surface.edges(cut.begin(UP, low, high, X, Z));
        }
        line.take(cut);
    }

    @Override
    public void edge(float ax, float ay, float az, float bx, float by, float bz) {
        if (Float.isFinite(ay + by)) {
            low = Math.min(low, Math.min(ay, by));
            high = Math.max(high, Math.max(ay, by));
        }
    }

    boolean isEmpty() {
        return line.isEmpty();
    }

    /** How high above the origin of the surface its {@code share} of the body's height is. */
    float height(float share) {
        return Mth.lerp(share, low, high);
    }

    /** The other way round: from 0 at its feet to 1 at its top. */
    float share(float height) {
        return high > low ? Mth.clamp((height - low) / (high - low), 0f, 1f) : 0f;
    }

    float size() {
        return size;
    }

    float length(float off) {
        lay(off);
        return line.length();
    }

    /**
     * A place on the line {@code off} outside the body.
     *
     * @param turn  how much of the way round, from where the body faces to its right
     * @param point set to it, measured from the origin of the surface, but for its height
     * @param out   set to the way out of the body there, level
     */
    void at(float off, float turn, Vector3f point, Vector3f out) {
        lay(off);
        line.at(turn * line.length(), place);
        point.x = place.x;
        point.z = place.y;
        place.sub(line.middle());
        out.set(place.x, 0f, place.y);
        if (out.lengthSquared() > 1e-8f) {
            out.normalize();
        } else {
            out.set(facing);
        }
        turn(point);
        turn(out);
    }

    private void turn(Vector3f place) {
        float x = place.x;
        place.x = x * turnCos - place.z * turnSin;
        place.z = x * turnSin + place.z * turnCos;
    }

    private void lay(float off) {
        if (this.off != off) {
            this.off = off;
            line.round(off, facing.x, facing.z);
        }
    }
}
