package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import net.minecraft.nbt.CompoundTag;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The graph the montage editor's preview runs — {@code Slot(previewSlot) → Output}, Persona's
 * preview instance with its {@code SetMontagePreviewSlot}. Kept apart from the viewport panel so
 * the server-side tests can build it: the panel is a client class through and through.
 *
 * <p>Root motion from montages, as the game's default graph has it — so the montage's travel is
 * extracted and handed to the driver, and whether the body follows it is the viewport's Process
 * Root Motion setting ({@code AnimationBlueprintComponent.setPreviewInPlace}), not something baked
 * into the graph. It used to be baked in as Ignore, which made every montage lunge on the spot with
 * no way to see it move.
 */
public final class MontagePreviewGraph {

    private MontagePreviewGraph() {
    }

    public static CompoundTag buildIr(String slot) {
        IRNode output = new IRNode(UUID.randomUUID(), NodeTypeIds.OUTPUT_POSE, Map.of());
        IRNode slotNode = new IRNode(UUID.randomUUID(), NodeTypeIds.SLOT, Map.of("slotName", slot));
        IRGraph graph = new IRGraph(IRGraph.CURRENT_VERSION, IRGraph.ANIMGRAPH, List.of(output, slotNode),
                List.of(new IRWire(slotNode.id(), "pose", output.id(), "result")), List.of(), Map.of(),
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, List.of());
        return AnimGraphIRCodec.write(graph);
    }
}
