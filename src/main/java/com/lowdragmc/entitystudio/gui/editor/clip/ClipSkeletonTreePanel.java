package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.AdditiveTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonTreePanel;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.Set;
import net.minecraft.network.chat.Component;

/**
 * Skeleton Tree — the left column's second tab, and Unreal's tab of the same name.
 *
 * <p>The rig comes from the preview, not the clip: a clip binds to joints by name, late, so it has no skeleton of its
 * own to list (doc 05 §1). That is also what makes this tab worth having: it is the only place that shows the
 * difference between "this clip animates that joint" and "that joint exists on the rig you preview it with", and a
 * clip authored for another rig looks exactly like a broken one until you can see that.
 *
 * <p>The tree itself is the {@link SkeletonTreePanel} every editor shares (filter, drag, expanded rig); this tab adds
 * the colouring ({@link #rowColour}), the click that focuses a bone, and a menu that adds a correction track.
 */
public class ClipSkeletonTreePanel extends UIElement {

    private final ClipEditorState state;
    private final ClipEditorView view;
    private final ClipPreviewPanel preview;
    private final SkeletonTreePanel tree;
    private final Label emptyMessage = new Label();

    /** Animated joints as of the last build — the highlight has to follow keys being added. */
    private Set<String> animatedWhenBuilt = Set.of();
    /** Joints the previewed meshes are skinned to, as of the last build. See {@link #rowColour}. */
    private Set<String> weightedWhenBuilt = Set.of();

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

        tree = new SkeletonTreePanel(preview::skeleton, "es_clip_joint_")
                .decorateRows((joint, row, label) -> {
                    boolean weighted = weightedWhenBuilt.isEmpty() || weightedWhenBuilt.contains(joint);
                    boolean animated = animatedWhenBuilt.contains(joint);
                    label.textStyle(style -> style.textColor(rowColour(weighted, animated)));
                    if (!weighted) {
                        label.style(style -> style.tooltips(Component.translatable("es.clip.skeleton.not_weighted")));
                    } else if (!animated) {
                        label.style(style -> style.tooltips(Component.translatable("es.clip.skeleton.not_animated")));
                    }
                })
                // An empty selection is still a click on a bone (the tree deselects a node that was already
                // selected and reports null), so clicking the bone you are on still puts the Details pane back on
                // it, which is how an author gets it back off a keyframe.
                .onSelect(joint -> {
                    String pick = joint != null ? joint : state.focusedJoint();
                    if (pick != null) {
                        selectJoint(pick);
                    }
                })
                // clicking where there is no bone lets go of the one there was: the viewport then draws no rig,
                // the only way to see the model unobstructed again
                .onClear(() -> state.setFocusedJoint(null))
                .clearOnEmptyClickIn(this)
                .menu(this::openMenu);

        ScrollerView scroller = new ScrollerView();
        scroller.scrollerStyle(style -> style.mode(ScrollerMode.BOTH));
        scroller.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        scroller.addScrollViewChild(tree);
        scroller.addScrollViewChild(emptyMessage);
        addChild(scroller);

        addEventListener(UIEvents.TICK, e -> tick());
    }

    /**
     * Three states, two independent questions, one row.
     *
     * <ul>
     *   <li>Dark: nothing is skinned to this bone. Unreal's own rule for greying a bone in its skeleton tree
     *       ({@code FSkeletonTreeBoneItem::GetBoneTextColor}: no vertex gives it a non-zero weight, or it is not
     *       required, means the subdued foreground). It answers "is this bone any use": an exporter's helper, an IK
     *       target, a leftover from another rig.</li>
     *   <li>Grey: skinned, but this clip does not animate it. Not a question Unreal's tree asks, and worth asking
     *       here: a clip authored for another rig otherwise looks exactly like a working one. Adding a correction on
     *       one is still perfectly reasonable, which is why it is grey rather than dark.</li>
     *   <li>White: skinned and animated.</li>
     * </ul>
     *
     * <p>An empty weighted set means no skinned mesh is previewed at all (an animation-only import, or a rig shown
     * before its meshes resolve), not that no bone is weighted. Greying the whole tree for that would be a confident
     * wrong answer, so the question is skipped.
     */
    private static int rowColour(boolean weighted, boolean animated) {
        if (!weighted) {
            return ColorPattern.DARK_GRAY.color;
        }
        return animated ? ColorPattern.WHITE.color : ColorPattern.GRAY.color;
    }

    /** Called when the document or the selection moved; only the highlight can be affected. */
    public void refresh() {
        Set<String> animated = state.document.animatedJoints();
        if (!animated.equals(animatedWhenBuilt)) {
            animatedWhenBuilt = animated;
            tree.invalidateRows(); // the rows are rebuilt with the new colouring
        }
    }

    private void tick() {
        // The rig and the meshes do not resolve on the same frame: watching only the skeleton let the tree be built
        // before anything was skinned, and every bone stayed "no mesh is skinned to this" for the life of the tab.
        // The preview caches the weighted set, so asking every tick is cheap after the first.
        Set<String> weighted = preview.weightedJoints();
        if (!weighted.equals(weightedWhenBuilt)) {
            weightedWhenBuilt = weighted;
            tree.invalidateRows();
        }
        Skeleton skeleton = preview.skeleton();
        emptyMessage.setDisplay(skeleton == null);
    }

    /**
     * Focuses a joint, and puts the Details pane back on it.
     *
     * <p>The gizmo follows the focus on its own, because {@link ClipRecorder} watches it. The Details pane does not:
     * it shows whatever was last pushed into it ({@code inspectProperty}), and a keyframe or notify stays pushed until
     * something replaces it, so picking a bone did nothing visible until the timeline selection was cleared. Selecting
     * a bone is a request to look at that bone.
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
        // Opens an empty correction row on the timeline; posing the bone and pressing Key is what fills it. Writing
        // three keys from this menu pinned all three axis sets for the whole clip before the author touched the bone.
        menu.leaf(Icons.ADD_FILE, "es.clip.joint.add_track", () -> {
            state.setFocusedJoint(jointName);
            AdditiveTrackEditor.addJoint(view.timeline(), jointName);
        });
        menu.crossLine();
        // clears the correction, not the animation: the base curves are the imported animation, and deleting them
        // from a tree menu would be an unrecoverable edit behind a two-word label
        menu.leaf(
                Icons.REMOVE_FILE,
                "es.clip.joint.clear",
                () -> view.edit("es.clip.edit.clear_joint", () -> state.document.removeAdditiveJoint(jointName)));
        editor.openMenu(this, x, y, menu);
    }
}
