package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The skeleton tree of the physics asset editor — UE's: bones, the body on a bone, its shapes and the joint it hangs by.
 * The joints show (UE hides them until its filter shows them) and so does every bone: a Minecraft rig has few, and a bone
 * without a body is where one is added. A bone is dimmed when it has no body; a filter leaves only the bones with bodies.
 * Selecting here selects in the viewport and the Details pane, and the other way round.
 */
public class PhysicsTreePanel extends UIElement {

    private static final int TEXT = 0xFFDCDCDC;
    private static final int TEXT_DIM = 0xFF8A8A8A;
    private static final int WARNING = 0xFFE8C14A;

    private final PhysicsAssetEditorState state;
    private final Supplier<@Nullable Skeleton> rig;
    private final TreeList<PhysicsTreeNode> tree = new TreeList<>();
    private final TextField search = new TextField();
    private final Toggle onlyBodies = new Toggle();

    /** What the rows were built from: a rebuild loses expansion, so only these force one */
    @Nullable
    private Skeleton builtRig;

    @Nullable
    private String builtQuery;

    private boolean builtOnlyBodies;
    private boolean built;
    private int syncedSelection = -1;
    /** Set while this panel moves the tree's selection itself, so the tree telling it back is not taken as a click */
    private boolean syncing;

    public PhysicsTreePanel(PhysicsAssetEditorState state, Supplier<@Nullable Skeleton> rig) {
        this.state = state;
        this.rig = rig;
        addClass("es-physics-tree");
        layout(l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));

        search.setId("es_physics_tree_search");
        search.style(style -> style.tooltips(Component.translatable("es.physics.tree.search.tips")));
        search.layout(l -> l.widthPercent(100).flexShrink(0).marginBottom(2));
        addChild(search);

        onlyBodies.setText("es.physics.tree.only_bodies");
        onlyBodies.setId("es_physics_tree_only_bodies");
        onlyBodies.style(style -> style.tooltips(Component.translatable("es.physics.tree.only_bodies.tips")));
        onlyBodies.layout(l -> l.widthPercent(100).flexShrink(0).marginBottom(2));
        addChild(onlyBodies);

        tree.setSupportMultipleSelection(true);
        tree.setFlattenRoot(true);
        tree.setNodeUISupplier(this::row);
        tree.setSelectableNodeFilter(node -> node.kind() != PhysicsTreeNode.Kind.MISSING);
        tree.setOnSelectedChanged(this::onTreeSelection);
        tree.setOnDoubleClickNode(node -> onFocus.run());
        // a row carries its bone off, as the skeleton editor's do — into a chain's bone lists;
        // never a reorder of the rig
        tree.setDraggable(true)
                .setReorderValidator(request -> false)
                .setDragPayloadFactory(node -> switch (node.kind()) {
                    case BONE, BODY, SHAPE -> DraggedRigItem.bone(node.bone());
                    default -> null;
                });
        // a right click on a row is about that row: selected first if it was not (UE)
        tree.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            PhysicsTreeNode hovered = tree.getHoveredNode();
            if (e.button != 1 || hovered == null) {
                return;
            }
            PhysicsSelection item = selectionOf(hovered);
            if (item != null && !state.isSelected(item)) {
                state.select(item);
            }
            onContextMenu.accept(new float[] {e.x, e.y});
        });

        ScrollerView scroller = new ScrollerView();
        scroller.scrollerStyle(style -> style.mode(ScrollerMode.BOTH));
        scroller.layout(l -> l.widthPercent(100).flex(1).minHeight(0));
        scroller.addScrollViewChild(tree);
        addChild(scroller);

        addEventListener(UIEvents.TICK, e -> tick());
    }

    private Runnable onFocus = () -> {};
    private Consumer<float[]> onContextMenu = at -> {};

    /** What a double-click on a row does — the view frames the selection. */
    public PhysicsTreePanel setOnFocus(Runnable onFocus) {
        this.onFocus = onFocus;
        return this;
    }

    public PhysicsTreePanel setOnContextMenu(Consumer<float[]> onContextMenu) {
        this.onContextMenu = onContextMenu;
        return this;
    }

    public TreeList<PhysicsTreeNode> tree() {
        return tree;
    }

    private void tick() {
        Skeleton skeleton = rig.get();
        String query = search.getValue() == null ? "" : search.getValue();
        boolean filtered = Boolean.TRUE.equals(onlyBodies.getValue());
        List<String> top = topRows(skeleton);
        if (!built
                || skeleton != builtRig
                || !query.equals(builtQuery)
                || filtered != builtOnlyBodies
                || !top.equals(builtTop)) {
            built = true;
            builtRig = skeleton;
            builtQuery = query;
            builtOnlyBodies = filtered;
            builtTop = top;
            syncing = true;
            try {
                PhysicsTreeNode root = PhysicsTreeNode.root(skeleton, state.asset(), query, filtered);
                tree.setRoot(root);
                // bones open, bodies closed: the rig reads at a glance, a body's shapes are one click away
                tree.expandAllNodesIf(
                        root,
                        node -> node.kind() != PhysicsTreeNode.Kind.BODY && node.kind() != PhysicsTreeNode.Kind.SHAPE);
            } finally {
                syncing = false;
            }
            syncedSelection = -1;
            knownBodies = bodyBones();
        }
        Set<String> bodies = bodyBones();
        if (!bodies.equals(knownBodies)) {
            Set<String> added = new LinkedHashSet<>(bodies);
            added.removeAll(knownBodies);
            knownBodies = bodies;
            revealBones(added);
        }
        if (syncedSelection != state.selectionVersion()) {
            syncedSelection = state.selectionVersion();
            showSelection();
        }
    }

    /** The bones that carry a body, as the rows were last brought up to date with */
    private Set<String> knownBodies = Set.of();

    private List<String> builtTop = List.of();

    /**
     * What the flattened top level is made of besides the rig's roots: the bodies off the preview model (with no model, every
     * body). The tree re-checks only rows it shows, and the top level's parent is not shown — so a change here has to
     * rebuild, or a body on a missing bone would never get its group.
     */
    private List<String> topRows(@Nullable Skeleton skeleton) {
        List<String> top = new ArrayList<>();
        for (PhysicsBody body : state.asset().bodies) {
            if (skeleton == null || skeleton.indexOf(body.bone) < 0) {
                top.add(body.bone);
            }
        }
        return top;
    }

    private Set<String> bodyBones() {
        Set<String> bones = new LinkedHashSet<>();
        for (PhysicsBody body : state.asset().bodies) {
            bones.add(body.bone);
        }
        return bones;
    }

    /**
     * Opens the rows of bones that were just given a body. A bone with no child bones is a leaf until then, and a leaf is
     * never expanded — so after Generate the head's and the shins' bodies sat under closed rows, out of sight.
     */
    private void revealBones(Set<String> bones) {
        PhysicsTreeNode root = tree.getRoot();
        if (root == null || bones.isEmpty()) {
            return;
        }
        Map<PhysicsTreeNode.Key, PhysicsTreeNode> nodes = new HashMap<>();
        index(root, nodes);
        syncing = true;
        try {
            for (String bone : bones) {
                PhysicsTreeNode node = nodes.get(new PhysicsTreeNode.Key(PhysicsTreeNode.Kind.BONE, bone, 0));
                if (node != null) {
                    tree.expandNodeAlongPath(node);
                    tree.expandNode(node);
                }
            }
        } finally {
            syncing = false;
        }
    }

    /** The state's selection, onto the rows — and the rows it is on, opened to be seen. */
    private void showSelection() {
        PhysicsTreeNode root = tree.getRoot();
        if (root == null) {
            return;
        }
        Map<PhysicsTreeNode.Key, PhysicsTreeNode> nodes = new HashMap<>();
        index(root, nodes);
        List<PhysicsTreeNode> selected = new ArrayList<>();
        for (PhysicsSelection item : state.selection()) {
            PhysicsTreeNode node = nodes.get(keyOf(item));
            if (node != null) {
                selected.add(node);
            }
        }
        syncing = true;
        try {
            for (PhysicsTreeNode node : selected) {
                tree.expandNodeAlongPath(node);
            }
            tree.setSelected(selected, false);
        } finally {
            syncing = false;
        }
    }

    private static void index(PhysicsTreeNode node, Map<PhysicsTreeNode.Key, PhysicsTreeNode> out) {
        out.putIfAbsent(node.getKey(), node);
        for (PhysicsTreeNode child : node.getChildren()) {
            index(child, out);
        }
    }

    private static PhysicsTreeNode.Key keyOf(PhysicsSelection item) {
        return switch (item) {
            case PhysicsSelection.Bone bone -> new PhysicsTreeNode.Key(PhysicsTreeNode.Kind.BONE, bone.bone(), 0);
            case PhysicsSelection.Body body -> new PhysicsTreeNode.Key(PhysicsTreeNode.Kind.BODY, body.bone(), 0);
            case PhysicsSelection.Shape shape ->
                new PhysicsTreeNode.Key(PhysicsTreeNode.Kind.SHAPE, shape.bone(), shape.index());
            case PhysicsSelection.Constraint constraint ->
                new PhysicsTreeNode.Key(PhysicsTreeNode.Kind.CONSTRAINT, constraint.name(), 0);
        };
    }

    private void onTreeSelection(Set<PhysicsTreeNode> nodes) {
        if (syncing) {
            return;
        }
        List<PhysicsSelection> items = new ArrayList<>();
        for (PhysicsTreeNode node : nodes) {
            PhysicsSelection item = selectionOf(node);
            if (item != null) {
                items.add(item);
            }
        }
        state.select(items);
        // the state's version moved because of us: the tree already shows it
        syncedSelection = state.selectionVersion();
    }

    @Nullable
    private static PhysicsSelection selectionOf(PhysicsTreeNode node) {
        return switch (node.kind()) {
            case BONE -> new PhysicsSelection.Bone(node.bone());
            case BODY -> new PhysicsSelection.Body(node.bone());
            case SHAPE -> new PhysicsSelection.Shape(node.bone(), node.getKey().index());
            case CONSTRAINT -> new PhysicsSelection.Constraint(node.bone());
            default -> null;
        };
    }

    // ------------------------------------------------------------------ rows

    private UIElement row(PhysicsTreeNode node) {
        UIElement row = new UIElement();
        row.addClass("es-physics-tree-row");
        row.layout(l ->
                l.flexDirection(FlexDirection.ROW).alignItems(AlignItems.CENTER).gapAll(3));
        PhysicsTreeNode.Key key = node.getKey();
        switch (key.kind()) {
            case BONE -> {
                row.addChild(label(
                        Component.literal(key.bone()), () -> state.asset().body(key.bone()) != null ? TEXT : TEXT_DIM));
                // follows the asset: the row is not built again when a body is put on its bone
                boolean[] shown = {state.asset().body(key.bone()) != null};
                row.style(style -> style.tooltips(Component.translatable(boneTips(shown[0]))));
                row.addEventListener(UIEvents.TICK, e -> {
                    boolean now = state.asset().body(key.bone()) != null;
                    if (now != shown[0]) {
                        shown[0] = now;
                        row.style(style -> style.tooltips(Component.translatable(boneTips(now))));
                    }
                });
                row.setId("es_physics_bone_" + key.bone());
            }
            case BODY -> {
                row.addChild(swatch(key.bone()));
                // UE dims a body the physical animation profile being edited does not have
                row.addChild(
                        label(Component.literal(key.bone()), () -> inAnimationProfile(key.bone()) ? TEXT : TEXT_DIM));
                row.addChild(boundLabel(() -> bodySummary(key.bone()), TEXT_DIM));
                row.setId("es_physics_body_" + key.bone());
            }
            case SHAPE -> {
                row.addChild(boundLabel(() -> shapeName(key.bone(), key.index()), TEXT)
                        .layout(l -> l.flexShrink(0)));
                row.addChild(boundLabel(() -> shapeSize(key.bone(), key.index()), TEXT_DIM));
                row.setId("es_physics_shape_" + key.bone() + "_" + key.index());
            }
            case CONSTRAINT -> {
                // UE's row: "[ parent -> child ] Constraint" — which way the joint hangs, not its name
                row.addChild(dot(0xFF000000 | PhysicsConstraintDrawer.SWING));
                // and a joint the constraint profile being edited does not have
                Label name = boundLabel(() -> constraintName(key.bone()), TEXT);
                name.layout(l -> l.flexShrink(0));
                followColor(name, () -> inConstraintProfile(key.bone()) ? TEXT : TEXT_DIM);
                row.addChild(name);
                row.addChild(boundLabel(() -> constraintSummary(key.bone()), TEXT_DIM));
                row.style(
                        style -> style.tooltips(Component.translatable("es.physics.tree.constraint.tips", key.bone())));
                row.setId("es_physics_constraint_" + key.bone());
            }
            case MISSING -> {
                row.addChild(label(
                        Component.translatable(
                                "es.physics.tree.missing", node.missing().size()),
                        () -> WARNING));
                row.style(style -> style.tooltips(Component.translatable("es.physics.tree.missing.tips")));
            }
            case ROOT -> {}
        }
        return row;
    }

    private Component constraintName(String name) {
        PhysicsConstraint constraint = state.asset().constraint(name);
        return constraint == null
                ? Component.empty()
                : Component.translatable("es.physics.tree.constraint", constraint.parentBone, constraint.childBone);
    }

    /** How far it turns: the two swings and the twist, as the cone and the fan in the viewport show them. */
    private Component constraintSummary(String name) {
        PhysicsConstraint constraint = state.asset().constraint(name);
        if (constraint == null) {
            return Component.empty();
        }
        ConstraintProfile p = state.shownProfile(constraint);
        Component swing1 = angle(p.swing1Motion, p.swing1Limit), swing2 = angle(p.swing2Motion, p.swing2Limit);
        Component swing = p.swing1Motion == p.swing2Motion
                        && (p.swing1Motion != JointMotion.LIMITED || p.swing1Limit == p.swing2Limit)
                ? swing1
                : Component.translatable("es.physics.tree.constraint.two", swing1, swing2);
        Component twist =
                switch (p.twistMotion) {
                    case LIMITED ->
                        Component.literal(
                                String.format(Locale.ROOT, "%.0f°…%.0f°", p.lowerTwistLimit, p.upperTwistLimit));
                    default -> angle(p.twistMotion, 0);
                };
        return Component.translatable("es.physics.tree.constraint.summary", swing, twist);
    }

    private static Component angle(JointMotion motion, float degrees) {
        return switch (motion) {
            case FREE -> Component.translatable("es.physics.constraint.free");
            case LOCKED -> Component.translatable("es.physics.constraint.locked");
            case LIMITED -> Component.literal(String.format(Locale.ROOT, "%.0f°", degrees));
        };
    }

    private static UIElement dot(int argb) {
        UIElement dot = new UIElement();
        dot.layout(l -> l.width(5).height(5).flexShrink(0));
        dot.style(style -> style.backgroundTexture(new ColorRectTexture(argb)));
        return dot;
    }

    private static String boneTips(boolean hasBody) {
        return hasBody ? "es.physics.tree.bone.tips" : "es.physics.tree.bone.empty.tips";
    }

    /** A row's text in a colour that follows the asset — a bone brightens when a body is put on it. */
    private static Label label(Component text, Supplier<Integer> color) {
        Label label = new Label();
        label.setValue(text);
        // as wide as its text, so what follows it on the row starts after it
        label.textStyle(style -> style.adaptiveWidth(true));
        label.layout(l -> l.flexShrink(0));
        followColor(label, color);
        return label;
    }

    /** The label's colour kept to {@code color}, set only on a change. */
    private static void followColor(Label label, Supplier<Integer> color) {
        int[] shown = {color.get()};
        label.textStyle(style -> style.textColor(shown[0]));
        label.addEventListener(UIEvents.TICK, e -> {
            int now = color.get();
            if (now != shown[0]) {
                shown[0] = now;
                label.textStyle(style -> style.textColor(now));
            }
        });
    }

    private boolean inAnimationProfile(String bone) {
        String current = state.animationProfile();
        PhysicsBody body = state.asset().body(bone);
        return current == null || body == null || body.physicalAnimation.containsKey(current);
    }

    private boolean inConstraintProfile(String name) {
        String current = state.constraintProfile();
        PhysicsConstraint constraint = state.asset().constraint(name);
        return current == null || constraint == null || constraint.profiles.containsKey(current);
    }

    /** Text that follows the asset, after the row's name: the rest of the row, cut off rather than spilling past it. */
    private static Label boundLabel(Supplier<Component> text, int color) {
        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(text));
        label.textStyle(style -> style.textColor(color).adaptiveWidth(true));
        label.layout(l -> l.flexShrink(1).minWidth(0));
        label.setOverflowVisible(false);
        return label;
    }

    /** A dot in the body's colour, the one it is drawn in */
    private UIElement swatch(String bone) {
        UIElement swatch = new UIElement();
        swatch.layout(l -> l.width(6).height(6).flexShrink(0));
        swatch.style(
                style -> style.backgroundTexture(new ColorRectTexture(0xFF000000 | PhysicsBodyDrawer.bodyColor(bone))));
        return swatch;
    }

    private Component bodySummary(String bone) {
        PhysicsBody body = state.asset().body(bone);
        if (body == null) {
            return Component.empty();
        }
        return PhysicsText.counted(
                "es.physics.tree.body.summary",
                body.shapes.size(),
                PhysicsMasses.format(PhysicsMasses.of(body)),
                Component.translatable(EnumAccessor.getEnumDisplayKey(body.physicsType)));
    }

    private Component shapeName(String bone, int index) {
        PhysicsShape shape = shape(bone, index);
        if (shape == null) {
            return Component.empty();
        }
        return shape.name.isEmpty() ? kindName(shape.kind) : Component.literal(shape.name);
    }

    static Component kindName(PhysicsShape.Kind kind) {
        return Component.translatable(EnumAccessor.getEnumDisplayKey(kind));
    }

    private Component shapeSize(String bone, int index) {
        PhysicsShape shape = shape(bone, index);
        if (shape == null) {
            return Component.empty();
        }
        return Component.literal(
                switch (shape.kind) {
                    case SPHERE -> String.format(Locale.ROOT, "r %.2f", shape.radius);
                    case CAPSULE ->
                        String.format(
                                Locale.ROOT, "r %.2f · %.2f", shape.radius, 2 * shape.halfHeight + 2 * shape.radius);
                    case BOX ->
                        String.format(
                                Locale.ROOT,
                                "%.2f × %.2f × %.2f",
                                2 * shape.halfExtents.x,
                                2 * shape.halfExtents.y,
                                2 * shape.halfExtents.z);
                    case CONVEX ->
                        Component.translatable("es.physics.shape.corners", shape.convexPoints.length / 3)
                                .getString();
                    case TAPERED_CAPSULE ->
                        String.format(
                                Locale.ROOT,
                                "r %.2f / %.2f · %.2f",
                                shape.radius,
                                shape.bottomRadius,
                                2 * shape.halfHeight + shape.radius + shape.bottomRadius);
                });
    }

    @Nullable
    private PhysicsShape shape(String bone, int index) {
        PhysicsBody body = state.asset().body(bone);
        return body == null || index >= body.shapes.size() ? null : body.shapes.get(index);
    }
}
