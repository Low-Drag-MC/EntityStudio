package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode.Layer;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The <b>layers</b> of a Layered Blend Per Bone node, as a list you add to, remove from and
 * re-order — Unreal's {@code BlendPoses}/{@code LayerSetup}/{@code BlendMasks} arrays, which is what
 * a layer stack is.
 *
 * <p>Adding a row adds a {@code blendN}/{@code weightN} pin pair to the node; removing one takes a
 * pair away and slides the layers below it up, wires and all. That happens in
 * {@link LayeredBlendPerBoneEditorNode#setLayers}, which is handed the whole new list — the list is
 * the source of truth for how many layers there are, so there is nothing else to keep in step.
 *
 * <h2>⚠️ What this replaces</h2>
 *
 * <p>An {@code int} option labelled <i>Layers</i> that the author typed a number into. Two things
 * were wrong with it. It is not what Unreal does — there is no such number anywhere in
 * {@code AnimNode_LayeredBoneBlend}, the arrays are the count. And it did not even work: nothing in
 * the node toolkit re-defines a node when an option's value changes, and that option had no
 * configurator of its own to do it, so typing {@code 3} left the node with one pin pair until the
 * graph was next re-opened.
 *
 * <p>Each row is the layer's own editor: the bones it names ({@link BranchFilterConfigurator}) in
 * branch-filter mode, or the mask it names in blend-mask mode — the two halves of Unreal's
 * {@code ELayeredBoneBlendMode}, and only ever the one the mode selects, so a row cannot offer to
 * edit something the compiler will not read.
 */
public class LayerListConfigurator extends ArrayConfiguratorGroup<Layer> {

    public LayerListConfigurator(LayeredBlendPerBoneEditorNode node) {
        super("es.node.option.layers", false,
                // Read from the node every time. The options are the single source of truth and a
                // cached list would be a second one to drift from them.
                node::layers,
                (get, set) -> layerConfigurator(node, get, set),
                true);
        setAddDefault(() -> new Layer(LayeredBlendPerBoneEditorNode.NEW_LAYER, List.of(), ""));
        setCanAdd(true);
        // ⚠️ The last layer cannot be removed. A node with no layers is a node that passes its base
        // pose through, which the compiler reports as an error — an author who wants that should
        // delete the node, not be left with one that looks fine and refuses to compile.
        setCanRemove(layer -> node.layerCount() > 1);
        setCanReorder(true);
        setOnUpdate(node::setLayers);
        // There is one layer list on a node, so these names are unique; the per-layer bone lists
        // below repeat and are addressed by row.
        addButton.setId("es_layer_add");
        removeButton.setId("es_layer_remove");
    }

    private static Configurator layerConfigurator(LayeredBlendPerBoneEditorNode node,
                                                  Supplier<Layer> get, Consumer<Layer> set) {
        Configurator row;
        if (node.usesBlendMasks()) {
            row = ConfiguratorLayouts.shrinkLabel(BlendProfileOptions.selector(
                    "es.node.option.blend_mask", node,
                    () -> get.get().mask(),
                    name -> set.accept(get.get().withMask(name)),
                    BlendProfileMode.BLEND_MASK));
        } else {
            row = new BranchFilterConfigurator(node,
                    () -> get.get().bones(),
                    bones -> set.accept(get.get().withBones(bones)));
        }
        // ⚠️ Which layer this row is. Without it a two-layer node draws two headers both reading
        // "Bones" and nothing anywhere says which of Blend 0 / Blend 1 either belongs to. The number
        // is the row's own index, so a re-order renumbers it — the group rebuilds a row whose layer
        // changed, which is exactly when the label is stale.
        int index = get.get().origin();
        if (index >= 0) {
            row.setLabel(Component.translatable(node.usesBlendMasks()
                    ? "es.node.option.blend_mask.layer" : "es.node.option.branch_filter.layer",
                    index));
        }
        return row;
    }
}
