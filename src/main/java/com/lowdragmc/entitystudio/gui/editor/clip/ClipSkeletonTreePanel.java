package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.AdditiveTrackEditor;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Skeleton Tree — the left column's second tab, and Unreal's tab of the same name.
 *
 * <p>The rig comes from the <b>preview</b>, not from the clip: a clip binds to joints by name, late,
 * so it has no skeleton of its own to list (doc 05 §1). Which is also what makes this tab worth
 * having — it is the only place that shows the difference between "this clip animates that joint"
 * and "that joint exists on the rig you are previewing it with", and a clip authored for another
 * rig looks exactly like a broken one until you can see that.
 */
public class ClipSkeletonTreePanel extends UIElement {

    private final ClipEditorState state;
    private final ClipEditorView view;
    private final ClipPreviewPanel preview;
    private final TreeList<JointNode> tree = new TreeList<>();
    private final Label emptyMessage = new Label();

    /** The rig the rows were built from, so a preview model swap rebuilds them and nothing else does. */
    @Nullable
    private Skeleton builtFrom;
    /** Animated joints as of the last build — the highlight has to follow keys being added. */
    private Set<String> animatedWhenBuilt = Set.of();

    public ClipSkeletonTreePanel(ClipEditorState state, ClipEditorView view, ClipPreviewPanel preview) {
        this.state = state;
        this.view = view;
        this.preview = preview;
        addClass("es-clip-skeleton-tree");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });

        emptyMessage.setValue(Component.translatable("es.clip.skeleton.none"));
        emptyMessage.textStyle(style -> style.textColor(ColorPattern.GRAY.color));
        emptyMessage.layout(l -> l.widthPercent(100));

        tree.setNodeUISupplier(node -> {
            UIElement row = new UIElement();
            row.layout(l -> {
                l.flexDirection(dev.vfyjxf.taffy.style.FlexDirection.ROW);
                l.alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER);
                l.gapAll(2);
            });
            Label label = new Label();
            label.setValue(Component.literal(node.getKey()));
            // A joint this clip does not animate is subdued, and says why on hover — Unreal greys a
            // bone the same way and for the same purpose, though on a different question: its rule
            // is "the mesh does not use this bone at this LOD" (`SkeletonTreeBoneItem.cpp:318-337`,
            // `UseSubduedForeground` when not weighted or not required), where the question worth
            // answering in a CLIP editor is "this clip does not touch this bone". A clip authored
            // for another rig otherwise looks exactly like a working one.
            boolean animated = animatedWhenBuilt.contains(node.getKey());
            label.textStyle(style -> style.textColor(
                    animated ? ColorPattern.WHITE.color : ColorPattern.GRAY.color));
            if (!animated) {
                label.style(style -> style.tooltips(
                        Component.translatable("es.clip.skeleton.not_animated")));
            }
            row.addChild(label);
            row.setId("es_clip_joint_" + node.getKey());
            return row;
        });
        // ⚠️ An EMPTY selection is still a click on a bone. TreeList's click handler removes a node
        // that was already selected and then fires this anyway ({@code TreeList.onNodeClicked}), so
        // dropping the empty case would make clicking the bone you are already on do nothing — and
        // that click is exactly how an author gets the Details pane back off a keyframe.
        tree.setOnSelectedChanged(selected -> {
            String joint = selected.stream().findFirst().map(JointNode::getKey)
                    .orElseGet(state::focusedJoint);
            if (joint != null) {
                selectJoint(joint);
            }
        });
        tree.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 1) {
                JointNode hovered = tree.getHoveredNode();
                if (hovered != null) {
                    openMenu(hovered.getKey(), e.x, e.y);
                }
            }
        });

        ScrollerView scroller = new ScrollerView();
        scroller.scrollerStyle(style -> style.mode(ScrollerMode.BOTH));
        scroller.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        scroller.addScrollViewChild(tree);
        scroller.addScrollViewChild(emptyMessage);
        addChild(scroller);

        addEventListener(UIEvents.TICK, e -> rebuildIfRigChanged());
    }

    /** What the tree itself has selected — a test hook; see the click handling above. */
    public java.util.List<String> selectionForTest() {
        return tree.getSelected().stream().map(JointNode::getKey).toList();
    }

    /** Called when the document or the selection moved; only the highlight can be affected. */
    public void refresh() {
        Set<String> animated = state.document.animatedJoints();
        if (!animated.equals(animatedWhenBuilt)) {
            animatedWhenBuilt = animated;
            builtFrom = null;   // force the rows to be rebuilt with the new colouring
        }
    }

    private void rebuildIfRigChanged() {
        Skeleton skeleton = preview.skeleton();
        if (skeleton == builtFrom) {
            return;
        }
        builtFrom = skeleton;
        animatedWhenBuilt = state.document.animatedJoints();
        emptyMessage.setDisplay(skeleton == null);
        tree.setDisplay(skeleton != null);
        if (skeleton == null) {
            tree.setRoot(null);
            return;
        }
        JointNode root = JointNode.rootOf(skeleton);
        tree.setRoot(root);
        if (root != null) {
            tree.expandNode(root);
        }
    }

    /**
     * Focuses a joint, and puts the Details pane back on it.
     *
     * <p>The gizmo follows the focus on its own, because {@link ClipRecorder} watches it — three
     * panels can change the focus and only one of them may drive the gizmo, or they end up
     * disagreeing about what it is on.
     *
     * <p>⚠️ The Details pane does <b>not</b> follow on its own, and that was a bug. It shows whatever
     * was last pushed into it ({@code inspectProperty}), and a keyframe or a notify stays pushed until
     * something replaces it — so picking a bone did nothing visible until the timeline selection had
     * been cleared first. Selecting a bone is a request to look at that bone.
     */
    private void selectJoint(String jointName) {
        state.setFocusedJoint(jointName);
        view.details().inspectDefault();
    }

    private void openMenu(String jointName, float x, float y) {
        var editor = view.getEditor();
        if (editor == null || !state.writable) {
            return;
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        // Opens an EMPTY correction row on the timeline; the record button there is what fills it.
        // The previous version wrote three keys from this menu, which pinned all three axis sets for
        // the whole clip before the author had touched the bone.
        menu.leaf(Icons.ADD_FILE, "es.clip.joint.add_track", () -> {
            state.setFocusedJoint(jointName);
            AdditiveTrackEditor.addJoint(view.timeline(), jointName);
        });
        menu.crossLine();
        // clears the CORRECTION, not the animation: the base curves are the imported animation and
        // deleting them from a tree menu would be an unrecoverable edit behind a two-word label
        menu.leaf(Icons.REMOVE_FILE, "es.clip.joint.clear", () ->
                view.edit("es.clip.edit.clear_joint",
                        () -> state.document.removeAdditiveJoint(jointName)));
        editor.openMenu(this, x, y, menu);
    }

    // ------------------------------------------------------------------ tree model

    /**
     * A joint of the previewed rig. Value-equal over (parent chain, dimension, name) — the
     * {@code ESObjectTreeNode} pattern, and what lets {@link TreeList}'s expansion and selection
     * sets survive the nodes being recreated on every {@code getChildren()}.
     */
    @EqualsAndHashCode
    public static final class JointNode implements ITreeNode<String, Void> {
        @EqualsAndHashCode.Exclude
        private final Skeleton skeleton;
        @EqualsAndHashCode.Exclude
        private final int index;
        @Nullable
        @Getter
        private final JointNode parent;
        @Getter
        private final int dimension;
        @Getter
        private final String key;

        private JointNode(Skeleton skeleton, int index, @Nullable JointNode parent) {
            this.skeleton = skeleton;
            this.index = index;
            this.parent = parent;
            this.dimension = parent == null ? 0 : parent.dimension + 1;
            this.key = skeleton.joint(index).name();
        }

        /** The first parentless joint. A rig with several roots shows the first; none means no rig. */
        @Nullable
        static JointNode rootOf(Skeleton skeleton) {
            for (int i = 0; i < skeleton.jointCount(); i++) {
                if (skeleton.joint(i).parent() < 0) {
                    return new JointNode(skeleton, i, null);
                }
            }
            return null;
        }

        @Override
        public @Nullable Void getContent() {
            return null;
        }

        @Override
        @Nonnull
        public List<JointNode> getChildren() {
            List<JointNode> children = new ArrayList<>();
            for (int i = 0; i < skeleton.jointCount(); i++) {
                if (skeleton.joint(i).parent() == index) {
                    children.add(new JointNode(skeleton, i, this));
                }
            }
            return children;
        }
    }
}
