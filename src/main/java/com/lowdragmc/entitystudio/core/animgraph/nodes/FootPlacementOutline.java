package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.ik.Plane3;
import org.joml.Vector3f;

import java.util.function.BiConsumer;

/**
 * <b>The lines that say what Foot Placement did</b>, built once and drawn by both viewers.
 *
 * <p>Unreal's {@code DrawDebug} ({@code a.AnimNode.FootPlacement.Debug}) in geometry form: the FK
 * foot the animation asked for, the IK foot the node settled on coloured by its plant, the drop
 * from it to the plant plane, and on that plane the unplant circle (with the replant circle inside
 * it when they differ) that decide when a planted foot lets go. The pelvis gets the same pair —
 * where the animation had it, where the feet pulled it to.
 *
 * <p><b>Why it is a class and not a method on the gizmo.</b> The editor's preview and the world
 * ({@code FootPlacementOutlines}, F3+B) have to draw the <i>same</i> picture or the debug view is
 * lying about the thing it is there to explain: an author who learns the colours in the blueprint
 * has to be able to read them on a body in a world. {@code ChainOutline} is here for the same
 * reason and set the pattern.
 *
 * <p>Everything is in <b>component space</b>, which is the space the node works in — except
 * {@link Part#GROUND}, which is the probe's world-space impact and is emitted separately for that
 * reason (see {@link #ground}).
 */
public final class FootPlacementOutline {

    /** What a line is, so each viewer can colour it its own way — and identically. */
    public enum Part {
        /** The pose as it came in: the FK feet and the FK pelvis. */
        FK,
        /** An IK foot the node has locked to the ground. */
        PLANTED,
        /** One it let go of and caught again this frame. */
        REPLANTED,
        /** One that is free to follow the animation, and the pelvis as the feet left it. */
        UNPLANTED
    }

    private static final float CROSS = 0.04f;
    private static final int SEGMENTS = 24;

    private FootPlacementOutline() {
    }

    /**
     * Every line of one node's state, as {@code (part, {x1,y1,z1,x2,y2,z2})} in component space.
     *
     * <p>A leg the node could not resolve contributes nothing — a drawing of a bone that is not
     * there would be a drawing of zeros at the rig's origin, which reads as "the solver sent my
     * foot to the middle of the body".
     */
    public static void edges(FootPlacementNode node, FootPlacementNode.Bound bound,
                             BiConsumer<Part, float[]> out) {
        float unplantRadius = node.settings().plantSettings.unplantRadius;
        float replantRadius = unplantRadius * node.settings().plantSettings.replantRadiusRatio;
        Plane3 plane = new Plane3();
        if (bound.isPelvisValid()) {
            cross(out, Part.FK, bound.pelvisIn(new Vector3f()));
            cross(out, Part.UNPLANTED, bound.pelvisOut(new Vector3f()));
        }
        for (int i = 0; i < bound.legCount(); i++) {
            FootPlacementNode.Leg leg = bound.leg(i);
            if (!leg.isValid()) {
                continue;
            }
            cross(out, Part.FK, leg.fkFoot(new Vector3f()));
            Part part = switch (leg.plantType()) {
                case Planted -> Part.PLANTED;
                case Replanted -> Part.REPLANTED;
                case Unplanted -> Part.UNPLANTED;
            };
            Vector3f foot = leg.correctedFoot(new Vector3f());
            cross(out, part, foot);
            leg.plantPlane(plane);
            Vector3f onPlane = plane.intersect(foot, new Vector3f(0f, -1f, 0f), new Vector3f());
            segment(out, part, foot, onPlane);
            circle(out, Part.PLANTED, onPlane, plane, unplantRadius);
            if (node.settings().plantSettings.replantRadiusRatio < 1f) {
                circle(out, Part.REPLANTED, onPlane, plane, replantRadius);
            }
        }
    }

    /**
     * Where each leg's probe met the ground, in <b>world</b> space, for the legs that found any.
     *
     * <p>⚠️ Separate from {@link #edges} because it is the one reading that is not in the rig's
     * frame, and because it is the first question anybody asks of a foot that did not lift onto a
     * step: <i>did the trace find that block at all?</i> A leg with no ground under it draws
     * nothing here, and that absence is the answer.
     */
    public static void ground(FootPlacementNode.Bound bound, BiConsumer<Part, float[]> out) {
        for (int i = 0; i < bound.legCount(); i++) {
            FootPlacementNode.Leg leg = bound.leg(i);
            if (!leg.isValid() || !leg.groundFound()) {
                continue;
            }
            Vector3f at = leg.impact(new Vector3f());
            // a flat square lying on the impact, so it reads as a patch of ground rather than as a
            // point floating near one
            float r = 0.15f;
            Vector3f a = new Vector3f(at.x - r, at.y, at.z - r);
            Vector3f b = new Vector3f(at.x + r, at.y, at.z - r);
            Vector3f c = new Vector3f(at.x + r, at.y, at.z + r);
            Vector3f d = new Vector3f(at.x - r, at.y, at.z + r);
            segment(out, Part.UNPLANTED, a, b);
            segment(out, Part.UNPLANTED, b, c);
            segment(out, Part.UNPLANTED, c, d);
            segment(out, Part.UNPLANTED, d, a);
        }
    }

    private static void cross(BiConsumer<Part, float[]> out, Part part, Vector3f at) {
        out.accept(part, new float[]{at.x - CROSS, at.y, at.z, at.x + CROSS, at.y, at.z});
        out.accept(part, new float[]{at.x, at.y - CROSS, at.z, at.x, at.y + CROSS, at.z});
        out.accept(part, new float[]{at.x, at.y, at.z - CROSS, at.x, at.y, at.z + CROSS});
    }

    private static void segment(BiConsumer<Part, float[]> out, Part part, Vector3f from, Vector3f to) {
        out.accept(part, new float[]{from.x, from.y, from.z, to.x, to.y, to.z});
    }

    /** A circle of {@code radius} about {@code center} lying in {@code plane}. */
    private static void circle(BiConsumer<Part, float[]> out, Part part, Vector3f center, Plane3 plane,
                               float radius) {
        if (radius <= 0f) {
            return;
        }
        Vector3f n = new Vector3f(plane.normal);
        Vector3f a = Math.abs(n.y) < 0.9f ? new Vector3f(0f, 1f, 0f) : new Vector3f(1f, 0f, 0f);
        a.cross(n).normalize();
        Vector3f b = new Vector3f(n).cross(a).normalize();
        Vector3f previous = null;
        for (int i = 0; i <= SEGMENTS; i++) {
            double angle = 2.0 * Math.PI * i / SEGMENTS;
            Vector3f point = new Vector3f(center)
                    .fma((float) (radius * Math.cos(angle)), a)
                    .fma((float) (radius * Math.sin(angle)), b);
            if (previous != null) {
                segment(out, part, previous, point);
            }
            previous = point;
        }
    }
}
