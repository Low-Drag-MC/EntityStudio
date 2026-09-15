package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FootPlacementNode;
import com.lowdragmc.entitystudio.core.ik.Plane3;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What Foot Placement did to each foot</b> — Unreal's {@code DrawDebug}
 * ({@code a.AnimNode.FootPlacement.Debug}): the FK foot in blue, the IK foot where the node put it
 * coloured by its plant — red planted, orange replanted, green free — a line from it down to the
 * plant plane, and on the plane the unplant circle (and the replant circle inside it) that decide
 * when a planted foot lets go. A leg the node could not resolve draws nothing.
 */
public class FootPlacementGizmo implements IComponentGizmo<AnimationBlueprintComponent> {

    public static final String KIND = "es.gizmo.foot_placement";

    private static final int FK = 0xFF5A8CFF;
    private static final int PLANTED = 0xFFFF5A5A;
    private static final int REPLANTED = 0xFFFFA040;
    private static final int UNPLANTED = 0xFF6AFF6A;
    private static final float CROSS = 0.04f;
    private static final int SEGMENTS = 24;

    @Override
    public void draw(AnimationBlueprintComponent component, ESObject owner, GizmoContext context) {
        AnimGraphInstance instance = component.instance();
        if (instance == null) {
            return;
        }
        List<FootPlacementNode> nodes = instance.nodesOf(FootPlacementNode.class);
        if (nodes.isEmpty()) {
            return;
        }
        List<Pair<Vector3f, Vector3f>> fk = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> planted = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> replanted = new ArrayList<>();
        List<Pair<Vector3f, Vector3f>> unplanted = new ArrayList<>();
        Plane3 plane = new Plane3();
        for (FootPlacementNode node : nodes) {
            var bound = node.bound(instance);
            float unplantRadius = node.settings().plantSettings.unplantRadius;
            float replantRadius = unplantRadius * node.settings().plantSettings.replantRadiusRatio;
            if (bound.isPelvisValid()) {
                // the pelvis as the animation had it, and where the feet put it — Unreal's blue and green points
                cross(fk, bound.pelvisIn(new Vector3f()));
                cross(unplanted, bound.pelvisOut(new Vector3f()));
            }
            for (int i = 0; i < bound.legCount(); i++) {
                var leg = bound.leg(i);
                if (!leg.isValid()) {
                    continue;
                }
                cross(fk, leg.fkFoot(new Vector3f()));
                List<Pair<Vector3f, Vector3f>> into = switch (leg.plantType()) {
                    case Planted -> planted;
                    case Replanted -> replanted;
                    case Unplanted -> unplanted;
                };
                Vector3f foot = leg.correctedFoot(new Vector3f());
                cross(into, foot);
                leg.plantPlane(plane);
                Vector3f onPlane = plane.intersect(foot, new Vector3f(0f, -1f, 0f), new Vector3f());
                into.add(new Pair<>(new Vector3f(foot), new Vector3f(onPlane)));
                circle(planted, onPlane, plane, unplantRadius);
                if (node.settings().plantSettings.replantRadiusRatio < 1f) {
                    circle(replanted, onPlane, plane, replantRadius);
                }
            }
        }
        if (fk.isEmpty()) {
            return;
        }
        var buffer = context.lines();
        context.poseStack().pushPose();
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, fk, FK);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, planted, PLANTED);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, replanted, REPLANTED);
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, unplanted, UNPLANTED);
        context.poseStack().popPose();
    }

    private static void cross(List<Pair<Vector3f, Vector3f>> into, Vector3f at) {
        into.add(new Pair<>(new Vector3f(at).sub(CROSS, 0f, 0f), new Vector3f(at).add(CROSS, 0f, 0f)));
        into.add(new Pair<>(new Vector3f(at).sub(0f, CROSS, 0f), new Vector3f(at).add(0f, CROSS, 0f)));
        into.add(new Pair<>(new Vector3f(at).sub(0f, 0f, CROSS), new Vector3f(at).add(0f, 0f, CROSS)));
    }

    /** A circle of {@code radius} about {@code center} lying in {@code plane}. */
    private static void circle(List<Pair<Vector3f, Vector3f>> into, Vector3f center, Plane3 plane, float radius) {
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
                into.add(new Pair<>(previous, point));
            }
            previous = point;
        }
    }

    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}
