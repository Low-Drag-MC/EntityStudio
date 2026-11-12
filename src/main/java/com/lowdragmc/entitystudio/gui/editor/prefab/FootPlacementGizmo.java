package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FootPlacementNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FootPlacementOutline;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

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
        for (FootPlacementNode node : nodes) {
            var bound = node.bound(instance);
            // ⚠️ The lines themselves come from FootPlacementOutline, which the world's F3+B view
            // ({@code FootPlacementOutlines}) also draws: an author who learns these colours here
            // has to be able to read them on a body standing on a real slab, and two copies of the
            // geometry would have drifted the first time either was touched.
            FootPlacementOutline.edges(node, bound, (part, line) -> {
                List<Pair<Vector3f, Vector3f>> into =
                        switch (part) {
                            case FK -> fk;
                            case PLANTED -> planted;
                            case REPLANTED -> replanted;
                            case UNPLANTED -> unplanted;
                        };
                into.add(new Pair<>(new Vector3f(line[0], line[1], line[2]), new Vector3f(line[3], line[4], line[5])));
            });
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

    @Override
    public VoxelShape pickShape(AnimationBlueprintComponent component) {
        return Shapes.empty();
    }
}
