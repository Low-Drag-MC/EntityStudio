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
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * Skeleton Tree — the left column's second tab, and Unreal's tab of the same name.
 *
 * <p>The rig comes from the <b>preview</b>, not from the clip: a clip binds to joints by name, late,
 * so it has no skeleton of its own to list (doc 05 §1). Which is also what makes this tab worth
 * having — it is the only place that shows the difference between "this clip animates that joint"
 * and "that joint exists on the rig you are previewing it with", and a clip authored for another
 * rig looks exactly like a broken one until you can see that.
 *
 * <p>The tree itself is the {@link SkeletonTreePanel} every editor shares — filter, drag, expanded
 * rig; what this tab adds is the colouring ({@link #rowColour}), the click that focuses a bone, and
 * a menu that adds a correction track.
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
                        label.style(style -> style.tooltips(
                                Component.translatable("es.clip.skeleton.not_weighted")));
                    } else if (!animated) {
                        label.style(style -> style.tooltips(
                                Component.translatable("es.clip.skeleton.not_animated")));
                    }
                })
                // ⚠️ An EMPTY selection is still a click on a bone — the tree removes a node that
                // was already selected and reports null — so clicking the bone you are already on
                // still puts the Details pane back on it, which is how an author gets it back off a
                // keyframe.
                .onSelect(joint -> {
                    String pick = joint != null ? joint : state.focusedJoint();
                    if (pick != null) {
                        selectJoint(pick);
                    }
                })
                // clicking where there is no bone lets go of the one there was — the viewport then
                // draws no rig, which is the only way to see the model unobstructed again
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
     *   <li><b>Dark</b> — <i>nothing is skinned to this bone</i>. Unreal's own rule for greying a
     *       bone in its skeleton tree: {@code !bWeightedBone} (no vertex gives it a non-zero weight)
     *       or {@code !bRequiredBone} → {@code UseSubduedForeground}
     *       ({@code SkeletonTreeBoneItem.cpp:290-337}). This is the one that answers "这根骨头有用
     *       吗" — an exporter's helper, an IK target, a leftover from another rig.</li>
     *   <li><b>Grey</b> — skinned, but <i>this clip does not animate it</i>. Not a question Unreal's
     *       tree asks, and worth asking here: a clip authored for another rig otherwise looks
     *       exactly like a working one. It is still perfectly reasonable to add a correction on
     *       one — which is why it is grey rather than dark.</li>
     *   <li><b>White</b> — skinned and animated.</li>
     * </ul>
     *
     * <p>⚠️ An <b>empty</b> weighted set means "no skinned mesh is being previewed at all", not
     * "no bone is weighted" — an animation-only import, or a rig shown before its meshes resolve.
     * Greying the entire tree for that would be a confident wrong answer, so the question is skipped.
     */
    private static int rowColour(boolean weighted, boolean animated) {
        if (!weighted) {
            return ColorPattern.DARK_GRAY.color;
        }
        return animated ? ColorPattern.WHITE.color : ColorPattern.GRAY.color;
    }

    /** What the tree itself has selected — a test hook; see the click handling above. */
    public java.util.List<String> selectionForTest() {
        return tree.selectionForTest();
    }

    /** The shared tree, for a test that drags a row off it. */
    public SkeletonTreePanel tree() {
        return tree;
    }

    /** Called when the document or the selection moved; only the highlight can be affected. */
    public void refresh() {
        Set<String> animated = state.document.animatedJoints();
        if (!animated.equals(animatedWhenBuilt)) {
            animatedWhenBuilt = animated;
            tree.invalidateRows();   // the rows are rebuilt with the new colouring
        }
    }

    /** True when the previewed meshes skin to this joint — a test hook; see {@link #rowColour}. */
    public boolean isWeightedForTest(String jointName) {
        return preview.weightedJoints().contains(jointName);
    }

    private void tick() {
        // ⚠️ The rig and the meshes do not resolve on the same frame. Watching only the skeleton
        // meant the tree could be built while nothing was skinned yet, and every bone would stay
        // "no mesh is skinned to this" for the life of the tab. The weighted set is cached against
        // the rows that used it, so asking every tick is a reference compare after the first.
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
}
