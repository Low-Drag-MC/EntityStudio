package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBuilder;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BindPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SlotNode;
import org.jetbrains.annotations.Nullable;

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
 *
 * <h2>⚠️ It used to build IR, and that is the point of this class now</h2>
 * Two nodes and one wire is all this needs, and the engine had no way to say that: it built an
 * {@code IRNode} pair, gave them uuids, wired them, serialised the lot to NBT, handed the tag to
 * the component through {@code setLiveIr}, and let it deserialise and run the whole compiler —
 * to connect two Java objects. {@link AnimGraphBuilder} exists so that it does not have to, and
 * this was its first caller.
 */
public final class MontagePreviewGraph {

    private MontagePreviewGraph() {
    }

    /** A blueprint playing whatever the montage player puts into {@code slot}. */
    public static AnimBlueprintSource source(String slot) {
        return (debugInfo, override) -> build(slot, override);
    }

    /** The graph {@link #source} hands over, exposed so a test can ask it what it is. */
    public static CompiledAnimGraph build(String slot, @Nullable RootMotionMode override) {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        builder.rootMotionMode(override != null ? override : RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY);
        // ⚠️ A bind pose underneath, not null. There is no locomotion to blend out of here, but a
        // pose input is non-null by contract — the compiler substitutes a bind pose for an
        // unconnected one rather than leaving a hole, and SlotNode's child walk assumes it.
        builder.mainRoot(new OutputPoseNode(
                new SlotNode(slot, new BindPoseNode(), builder.nextStateSlot()), builder.nextStateSlot()));
        return builder.build();
    }
}
