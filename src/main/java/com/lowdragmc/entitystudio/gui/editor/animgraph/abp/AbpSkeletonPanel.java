package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AbpRig;
import com.lowdragmc.entitystudio.gui.editor.animgraph.DraggedRigItem;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.entitystudio.gui.editor.skeleton.BoneTreeNode;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>The rig this blueprint is authored against</b>, beside the graph that names its bones.
 *
 * <p>Two lists: the bone hierarchy, and the blend profiles the rig carries. Which rig is
 * {@link AbpRig}'s answer — Target Skeleton, else the Preview Model's, else none, in which case this
 * pane says so rather than showing an empty tree.
 *
 * <h2>What it is for</h2>
 *
 * <p>Bone names and blend profile names are <b>strings in node options</b>, resolved against a rig
 * only at bind time. Before this pane, an author writing a Layered Blend Per Bone had no way to see
 * what the rig was called or what tables it had: the names were typed from memory, and a typo
 * produced a layer that contributes nothing, a graph that compiles clean, and no message anywhere.
 *
 * <p>So: right-click copies a name, and a row can be <b>dragged</b> onto the option that wants it
 * ({@link DraggedRigItem}). Selecting a profile tints the bone rows with the weights it gives them,
 * which is the same readout the skeleton editor's viewport draws and the only way to answer "does
 * this mask cover the whole arm" without leaving the graph.
 */
public class AbpSkeletonPanel extends UIElement {

    private static final int TEXT = 0xFFDCDCDC;
    private static final int TEXT_DIM = 0xFF9A9A9A;
    private static final int TEXT_STRONG = 0xFFFFFFFF;
    /** Weight 0 in the selected profile — the same cold/hot pair the skeleton editor's viewport uses. */
    private static final int COLD = 0xFF3A4A6A;
    private static final int HOT = 0xFF5AE08A;

    private final AnimationBlueprint blueprint;
    private final Label source = new Label();
    private final Label empty = new Label();
    private final UIElement body = new UIElement();
    private final TreeList<BoneTreeNode> bones = new TreeList<>();
    /** ⚠️ Filters the bone list — the library holds rigs of several hundred joints.
     *  See {@link BoneTreeNode}; this pane already pushed its table list off the bottom
     *  of itself on a 25-bone fox. */
    private final TextField boneSearch = new TextField();
    /** Long-lived, so it is not torn down while the filter above it has the keyboard. */
    private final UIElement noMatch = note(Component.translatable("es.skeleton.search.none"));
    /** What the rows were last filtered by. */
    private String queriedBy = "";
    /**
     * ⚠️ A {@link TreeList} even though it is a flat list, because that is what carries a drag:
     * {@code setDragPayloadFactory} is the established way an item leaves a panel in this editor
     * ({@code AbpOutlinerPanel}, {@code HierarchyView}), and a hand-rolled row would need a drag
     * source of its own to do the one thing this pane exists for.
     */
    private final TreeList<ProfileNode> profiles = new TreeList<>();

    /** The rig the rows were built from, so nothing rebuilds until the blueprint points elsewhere. */
    @Nullable
    private Skeleton built;
    /** ⚠️ null, not a magic string — see {@code LiveRowList}; a raw NUL makes the file binary. */
    @Nullable
    private String builtSignature;
    /** The profile whose weights tint the bone rows, or null. */
    @Nullable
    private String selectedProfile;
    /** True while {@link #rebuild} is replacing the lists — see the selection listener. */
    private boolean rebuilding;
    /** The pane's scroll view — the tables sit below the whole bone list. */
    private ScrollerView scroller;
    /** The table the bone rows were last tinted by, so a change of pick re-tints only them. */
    @Nullable
    private String tintedBy;

    public AbpSkeletonPanel(AnimationBlueprint blueprint) {
        this.blueprint = blueprint;
        addClass("es-abp-skeleton");
        layout(l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));

        source.textStyle(style -> style.textColor(TEXT_DIM));
        source.layout(l -> l.widthPercent(100).paddingHorizontal(2));
        addChild(source);

        empty.textStyle(style -> style.textColor(TEXT_DIM)
                .textWrap(TextWrap.WRAP).adaptiveWidth(false).adaptiveHeight(true));
        empty.setValue(Component.translatable("es.abp.skeleton.none"));
        empty.layout(l -> l.widthPercent(100).paddingAll(4));
        addChild(empty);

        bones.setNodeUISupplier(this::boneRow);
        // ⚠️ All three. A payload factory alone carries nothing: setDraggable is what makes the rows
        // a drag SOURCE, and without the refused reorder validator a drag inside the tree would be
        // read as "move this bone", which a bone hierarchy has no business allowing. AbpOutlinerPanel
        // sets the same three, and leaving two of them off is why the first drag did nothing at all.
        bones.setDraggable(true)
                .setReorderValidator(request -> false)
                .setDragPayloadFactory(node -> DraggedRigItem.bone(node.getKey()));
        bones.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 1) {
                BoneTreeNode hovered = bones.getHoveredNode();
                if (hovered != null) {
                    copyMenu(hovered.getKey(), "es.abp.skeleton.copy_bone", e.x, e.y);
                }
            }
        });
        boneSearch.setId("es_abp_bone_search");
        boneSearch.style(style -> style.tooltips(
                Component.translatable("es.skeleton.search.tip")));
        boneSearch.layout(l -> l.widthPercent(100).flexShrink(0).marginVertical(1));
        profiles.addClass("es-skeleton-list");
        profiles.setFlattenRoot(true);   // a flat list; the root is a container, not a row
        profiles.setNodeUISupplier(this::profileRow);
        profiles.setDraggable(true)
                .setReorderValidator(request -> false)
                .setDragPayloadFactory(node -> node.profile() == null ? null
                        : DraggedRigItem.profile(node.getKey(), node.profile().mode()));
        profiles.setOnSelectedChanged(selected -> {
            // ⚠️⚠️ Not while rebuilding. setRoot() below clears the tree's selection and fires this,
            // which is the tree being rebuilt and NOT the author deselecting anything. Left
            // unguarded it did both of the things it could do wrong: it wiped the profile the
            // author had just clicked, and it re-entered refresh() -> rebuild() from inside
            // rebuild(), so the inner pass re-added the two lists to a body the outer pass was
            // still filling and the next addChild threw "Cannot add the same child twice" — a hard
            // crash on the first click of a blend mask in this pane.
            if (rebuilding) {
                return;
            }
            // ⚠️⚠️ The tree's selection IS the state — no "clicked the same one again, so turn it
            // off" toggle. One click delivers this callback TWICE (observed: picked=UpperBody
            // was=null, then picked=UpperBody was=UpperBody), so a toggle keyed on equality turned
            // itself straight back off and picking a table appeared to do nothing at all. A second
            // event of one click and a second click are indistinguishable here; the tree already
            // knows what is selected, so it is the one that gets to say.
            selectedProfile = selected.stream().findFirst().map(ProfileNode::getKey).orElse(null);
            refresh();
        });
        profiles.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 1) {
                ProfileNode hovered = profiles.getHoveredNode();
                if (hovered != null) {
                    copyMenu(hovered.getKey(), "es.abp.skeleton.copy_profile", e.x, e.y);
                }
            }
        });
        profiles.layout(l -> l.widthPercent(100));

        body.layout(l -> l.widthPercent(100).flex(1).flexDirection(FlexDirection.COLUMN));
        scroller = new ScrollerView();
        scroller.scrollerStyle(style -> style.mode(ScrollerMode.BOTH));
        scroller.layout(l -> l.widthPercent(100).flex(1));
        scroller.addScrollViewChild(body);
        addChild(scroller);

        addEventListener(UIEvents.TICK, e -> refresh());
        refresh();
    }

    // ------------------------------------------------------------------ staying in step

    /**
     * Rebuilds when the rig or the selected profile changes.
     *
     * <p>Cheap on a quiet tick: {@link AbpRig#of} is two map lookups, and the signature is the rig's
     * identity plus one name.
     */
    public void refresh() {
        Skeleton rig = AbpRig.of(blueprint);
        String signature = rig == null ? "-"
                : System.identityHashCode(rig) + "/" + rig.profiles().keySet();
        if (rig == built && signature.equals(builtSignature)) {
            // ⚠️⚠️ Picking a table re-tints the bones and rebuilds NOTHING else. It used to be part
            // of the signature, so a click rebuilt the whole pane — which replaced the profile tree
            // underneath the very click that was still being delivered, and the second delivery
            // read the name as already selected and toggled it straight back off. The table
            // therefore lit up for one frame and went out, and the same rebuild-inside-a-click was
            // what threw "Cannot add the same child twice".
            // ⚠️ Typing in the filter must NOT go through rebuild(): that clears `body` and adds
            // its children back, and the filter field is one of them — so the box being typed in
            // would be torn down and rebuilt on every character. Only the rows change.
            if (!java.util.Objects.equals(selectedProfile, tintedBy)
                    || !boneQuery().equals(queriedBy)) {
                tintedBy = selectedProfile;
                queriedBy = boneQuery();
                showBones(rig);
                showNoMatch(rig);
            }
            return;
        }
        built = rig;
        builtSignature = signature;
        tintedBy = selectedProfile;
        queriedBy = boneQuery();
        rebuild(rig);
    }

    /** Says so when the filter matches nothing, rather than leaving an empty tree unexplained. */
    private void showNoMatch(@Nullable Skeleton rig) {
        noMatch.setDisplay(rig != null && !boneQuery().isEmpty()
                && !BoneTreeNode.matchesAnything(rig, boneQuery()));
    }

    /** What is typed in the bone filter, never null. */
    private String boneQuery() {
        return boneSearch.getValue() == null ? "" : boneSearch.getValue();
    }

    /** (Re)builds just the bone rows, which are what carry the tint. */
    private void showBones(@Nullable Skeleton rig) {
        if (rig == null) {
            return;
        }
        BoneTreeNode root = BoneTreeNode.rootOf(rig, boneQuery());
        bones.setRoot(root);
        if (root != null) {
            // the whole rig: a tree that opens showing two rows makes a 25-bone rig look like a
            // two-bone one, and this pane exists to be read at a glance
            bones.expandAllNodesIf(root, node -> true);
        }
    }

    private void rebuild(@Nullable Skeleton rig) {
        rebuilding = true;
        try {
            rebuildInternal(rig);
        } finally {
            rebuilding = false;
        }
    }

    private void rebuildInternal(@Nullable Skeleton rig) {
        boolean has = rig != null;
        empty.setDisplay(!has);
        body.setDisplay(has);
        source.setDisplay(has);
        body.clearAllChildren();
        if (!has) {
            return;
        }
        source.setValue(Component.translatable("es.abp.skeleton.source", AbpRig.nameOf(blueprint)));
        // ⚠️ Re-validated: a profile selected on one rig is not a profile on the next one, and a
        // stale name would tint every bone by a table that is no longer there.
        if (selectedProfile != null && rig.profile(selectedProfile) == null) {
            selectedProfile = null;
        }

        body.addChild(header(Component.translatable("es.abp.skeleton.bones", rig.jointCount())));
        body.addChild(boneSearch);
        showBones(rig);
        body.addChild(noMatch);
        showNoMatch(rig);
        bones.layout(l -> l.widthPercent(100));
        body.addChild(bones);

        body.addChild(header(Component.translatable("es.abp.skeleton.profiles",
                rig.profiles().size())));
        if (rig.profiles().isEmpty()) {
            // ⚠️ Emptied, not just left out of `body`. Without this the TreeList keeps the PREVIOUS
            // rig's nodes: the pane draws the "none" note while profilesForTest() still answers with
            // the old rig's table names — a test hook that stays green about rows nobody can see.
            profiles.setRoot(null);
            body.addChild(note(Component.translatable("es.abp.skeleton.profiles.none")));
        } else {
            ProfileNode profileRoot = ProfileNode.rootOf(rig);
            profiles.setRoot(profileRoot);
            profiles.expandAllNodesIf(profileRoot, node -> true);
            // the tree's own selection went with the old root; put it back so the row that is
            // tinting the bones still looks like the one that is
            if (selectedProfile != null && profileRoot != null) {
                for (ProfileNode node : profileRoot.getChildren()) {
                    if (selectedProfile.equals(node.getKey())) {
                        profiles.setSelected(java.util.List.of(node), false);
                    }
                }
            }
            body.addChild(profiles);
        }
        body.addChild(note(Component.translatable("es.abp.skeleton.drag_hint")));
    }

    private static UIElement header(Component text) {
        Label label = new Label();
        label.setValue(text);
        label.textStyle(style -> style.textColor(TEXT_STRONG));
        label.layout(l -> l.widthPercent(100).paddingHorizontal(2).paddingVertical(2));
        return label;
    }

    private static UIElement note(Component text) {
        Label label = new Label();
        label.setValue(text);
        label.textStyle(style -> style.textColor(TEXT_DIM)
                .textWrap(TextWrap.WRAP).adaptiveWidth(false).adaptiveHeight(true));
        label.layout(l -> l.widthPercent(100).paddingHorizontal(2).paddingVertical(1));
        return label;
    }

    // ------------------------------------------------------------------ rows

    private UIElement boneRow(BoneTreeNode node) {
        String bone = node.getKey();
        UIElement row = new UIElement();
        row.addClass("es-skeleton-bone-row");
        row.setId("es_abp_bone_" + bone);
        row.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(3);
        });
        // when a profile is selected, the swatch says what that table gives this bone — the same
        // readout the skeleton editor paints its viewport with, so the two cannot disagree
        Skeleton rig = built;
        BlendProfile profile = rig == null || selectedProfile == null ? null : rig.profile(selectedProfile);
        if (profile != null) {
            float weight = profile.scaleOf(bone);
            UIElement swatch = new UIElement();
            swatch.addClass("es-skeleton-swatch");
            swatch.layout(l -> l.width(6).height(6));
            swatch.style(style -> style.backgroundTexture(new ColorRectTexture(tint(weight))));
            row.addChild(swatch);
        }
        Label label = new Label();
        label.setValue(Component.literal(bone));
        label.textStyle(style -> style.textColor(TEXT));
        row.addChild(label);
        return row;
    }

    private static int tint(float weight) {
        float t = weight < 0f ? 0f : Math.min(weight, 1f);
        return 0xFF000000
                | (channel(COLD, 16, HOT, t) << 16)
                | (channel(COLD, 8, HOT, t) << 8)
                | channel(COLD, 0, HOT, t);
    }

    private static int channel(int cold, int shift, int hot, float t) {
        int a = (cold >>> shift) & 0xFF;
        int b = (hot >>> shift) & 0xFF;
        return Math.round(a + (b - a) * t);
    }

    private UIElement profileRow(ProfileNode node) {
        BlendProfile profile = node.profile();
        if (profile == null) {
            return new UIElement();   // the flattened root, which is never drawn
        }
        boolean selected = profile.name().equals(selectedProfile);
        UIElement row = new UIElement();
        row.addClass("es-skeleton-list-row");
        if (selected) {
            row.addClass("es-selected");
        }
        row.setId("es_abp_profile_" + profile.name());
        row.layout(l -> {
            l.widthPercent(100);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
            l.paddingHorizontal(2);
            l.minHeight(14);
        });
        row.style(style -> style.tooltips(Component.translatable(
                selected ? "es.abp.skeleton.profile.covers" : "es.abp.skeleton.drag_hint")));

        Label name = new Label();
        name.setValue(Component.literal(profile.name()));
        name.textStyle(style -> style.textColor(selected ? TEXT_STRONG : TEXT));
        name.layout(l -> l.flex(1).minWidth(0));
        name.setOverflowVisible(false);
        row.addChild(name);

        Label mode = new Label();
        mode.setValue(Component.translatable(profile.mode().translationKey()));
        mode.textStyle(style -> style.textColor(TEXT_DIM).adaptiveWidth(true));
        mode.layout(l -> l.flexShrink(0).paddingHorizontal(2));
        row.addChild(mode);

        Label count = new Label();
        count.setValue(Component.translatable("es.abp.skeleton.profile.entries",
                profile.entries().size()));
        count.textStyle(style -> style.textColor(TEXT_DIM).adaptiveWidth(true));
        count.layout(l -> l.flexShrink(0));
        row.addChild(count);
        return row;
    }

    /** Right-click → copy, because a name that cannot be typed wrong is the point of this pane. */
    private void copyMenu(String text, String labelKey, float x, float y) {
        var editor = getEditor();
        if (editor == null) {
            return;
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.leaf(Icons.COPY, labelKey, () -> {
            net.minecraft.client.Minecraft.getInstance().keyboardHandler.setClipboard(text);
        });
        editor.openMenu(this, x, y, menu);
    }

    @Nullable
    private com.lowdragmc.lowdraglib2.editor.ui.Editor getEditor() {
        UIElement element = this;
        while (element != null) {
            if (element instanceof com.lowdragmc.lowdraglib2.editor.ui.Editor editor) {
                return editor;
            }
            element = element.getParent();
        }
        return null;
    }

    // ------------------------------------------------------------------ test hooks

    /** The rig this pane is showing, or null — a test hook. */
    @Nullable
    public Skeleton rigForTest() {
        return built;
    }

    /** Every bone with a row on screen — a test hook, read off the tree and not off the rig. */
    public List<String> bonesForTest() {
        return bones.getNodeUIs().keySet().stream().map(BoneTreeNode::getKey).sorted().toList();
    }

    /** The profile names with a row on screen — a test hook, read off the tree's own rows. */
    /**
     * Scrolls the pane to a normalized position — a test hook. The tables are at the bottom,
     * below every bone.
     *
     * <p>⚠️ Not by sending wheel events: twelve of those over this pane landed on the dock splitter
     * behind it and collapsed the graph editor beside it to zero width, which broke every later step
     * for a reason that had nothing to do with what was being tested.
     */
    public void scrollForTest(float normalized) {
        // ⚠️ scrollValue() takes a DELTA on the normalized position, not a position, so passing an
        // absolute there moved it nowhere at all.
        scroller.verticalScroller.setNormalizedValue(normalized);
    }

    /** The table currently tinting the bone list, or null — a test hook. */
    @Nullable
    public String selectedProfileForTest() {
        return selectedProfile;
    }

    public List<String> profilesForTest() {
        return profiles.getNodeUIs().keySet().stream()
                .filter(node -> node.profile() != null)
                .map(ProfileNode::getKey).sorted().toList();
    }

    /** What a drag off this bone would carry — a test hook for the drop targets. */
    public DraggedRigItem dragBoneForTest(String bone) {
        return DraggedRigItem.bone(bone);
    }

    // ------------------------------------------------------------------ tree model


    /**
     * One blend profile of the rig, as a tree node.
     *
     * <p>Flat: a root that {@code setFlattenRoot} hides, and one child per table. It is a tree only
     * because {@link TreeList} is what carries a drag in this editor.
     */
    @EqualsAndHashCode
    public static final class ProfileNode implements ITreeNode<String, BlendProfile> {
        @EqualsAndHashCode.Exclude
        private final Skeleton skeleton;
        @Nullable
        @EqualsAndHashCode.Exclude
        private final BlendProfile profile;
        @Nullable
        @Getter
        private final ProfileNode parent;
        @Getter
        private final int dimension;
        @Getter
        private final String key;

        private ProfileNode(Skeleton skeleton, @Nullable BlendProfile profile,
                            @Nullable ProfileNode parent) {
            this.skeleton = skeleton;
            this.profile = profile;
            this.parent = parent;
            this.dimension = parent == null ? 0 : parent.dimension + 1;
            this.key = profile == null ? "" : profile.name();
        }

        static ProfileNode rootOf(Skeleton skeleton) {
            return new ProfileNode(skeleton, null, null);
        }

        @Nullable
        public BlendProfile profile() {
            return profile;
        }

        @Override
        public @Nullable BlendProfile getContent() {
            return profile;
        }

        @Override
        @Nonnull
        public List<ProfileNode> getChildren() {
            if (profile != null) {
                return List.of();
            }
            List<ProfileNode> children = new ArrayList<>();
            for (BlendProfile each : skeleton.profiles().values()) {
                children.add(new ProfileNode(skeleton, each, this));
            }
            return children;
        }
    }
}
