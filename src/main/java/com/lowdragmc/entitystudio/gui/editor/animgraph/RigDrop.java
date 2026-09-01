package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;

/**
 * <b>What happens when a bone or a blend profile is dropped on a node.</b>
 *
 * <p>Separate from the view that hit-tests the drop, because the rule is the part worth being sure
 * of and the hit test is a rectangle. What a node accepts:
 *
 * <ul>
 *   <li>a <b>bone</b>, on a Layered Blend Per Bone in <i>branch filter</i> mode → appended to the
 *       layer's bone list;</li>
 *   <li>a <b>mask</b>, on the same node in <i>Blend Mask</i> mode → set as that layer's mask;</li>
 *   <li>anything else → <b>nothing</b>. A bone dropped on a node in mask mode would be written into
 *       an option the compiler does not read in that mode, and a table dropped on a branch filter
 *       would be read as a bone name that no rig has. Both look accepted and do nothing, which is
 *       the class of mistake the Skeleton pane exists to remove rather than to add to.</li>
 * </ul>
 *
 * <p>⚠️ It lands on <b>layer 0</b>. A node body is one drop target and a node has up to eight
 * layers, so there is no honest way to read which was meant; the Details pane is where a specific
 * layer is filled in, and this is the quick gesture.
 */
public final class RigDrop {

    private RigDrop() {
    }

    /** The layer a drop on the node's body goes to; see the class comment. */
    public static final int DEFAULT_LAYER = 0;

    /**
     * Applies the drop, or does nothing.
     *
     * @return true when the node was changed, which is also "this drop was meaningful"
     */
    public static boolean applyTo(@Nullable AnimEditorNode target, @Nullable DraggedRigItem item) {
        if (!(target instanceof LayeredBlendPerBoneEditorNode node) || item == null
                || !(node.getNodeModel() instanceof NodeModel)) {
            return false;
        }
        // ⚠️ Through the layer list, not by rewriting a packed option — a drop must not be able to
        // change how many layers there are, and going the same way the rows go is what guarantees
        // it. setLayers sees the origins unchanged, so it writes the values and leaves the pins be.
        var layers = new ArrayList<>(node.layers());
        var layer = layers.get(DEFAULT_LAYER);
        if (item.isBone()) {
            if (node.usesBlendMasks()) {
                return false;   // this node reads a table, not bones
            }
            var entries = new ArrayList<>(layer.bones());
            entries.add(new BranchFilters.Entry(item.name(), BranchFilters.INCLUDE));
            layers.set(DEFAULT_LAYER, layer.withBones(entries));
            node.setLayers(layers);
            return true;
        }
        if (!node.usesBlendMasks() || !item.isProfileFor(BlendProfileMode.BLEND_MASK)) {
            return false;
        }
        layers.set(DEFAULT_LAYER, layer.withMask(item.name()));
        node.setLayers(layers);
        return true;
    }
}
