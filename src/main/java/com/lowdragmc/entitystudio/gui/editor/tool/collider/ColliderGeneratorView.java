package com.lowdragmc.entitystudio.gui.editor.tool.collider;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.gen.CollisionGenerator;
import com.lowdragmc.entitystudio.core.collision.gen.Fit;
import com.lowdragmc.entitystudio.core.collision.gen.TriangleSoup;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.PrefabSession;
import com.lowdragmc.entitystudio.gui.editor.prefab.ColliderGizmo;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.gui.editor.tool.EditorTool;
import com.lowdragmc.entitystudio.gui.editor.tool.EditorTools;
import com.lowdragmc.entitystudio.gui.editor.tool.ToolContext;
import com.lowdragmc.entitystudio.gui.editor.tool.ToolView;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import net.minecraft.Util;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

/**
 * The collider generator: its choices, what they make of the selection — drawn in the viewport before anything is
 * written — and the button that writes it, as one step to undo.
 *
 * <p>The fitting runs off the render thread, again whenever the selection, a choice or the meshes under the targets
 * change; a run overtaken by a newer one stops at its next mesh, or its next cut. The targets are the objects selected
 * in the Hierarchy — several with Ctrl, Shift or Ctrl+A, say what a search for {@code -grass} left — and nothing
 * selected is the whole prefab, which is what an imported scene wants.
 *
 * <p>What it made is listed object by object, as the Hierarchy shows them. A row's box leaves its object and everything
 * under it out of what the button writes, and out of the drawing; the boxes are kept, by object, for as long as the
 * view stays on one prefab, so a choice changed or an object moved keeps them. Rows picked in the list are drawn in
 * dark blue, with
 * everything under them, and the rest faded.
 */
final class ColliderGeneratorView extends ToolView {

    /** Not the colliders' own green or the selection's amber: these are not colliders yet. */
    private static final int PREVIEW = 0xFF4FC3F7;
    /** A picked row's, against {@link #PREVIEW}. */
    private static final int PICKED = 0xFF2962FF;
    /** Everything else while a row is picked. */
    private static final int FADED = 0x404FC3F7;

    private final ColliderGeneratorSettings settings;
    private final Label heading = new Label();
    private final Inspector inspector = new Inspector();
    /** The Hierarchy's own list, so a scene of 1700 objects scrolls as the Hierarchy does: only what shows is drawn. */
    private final ScrollerView list = new ScrollerView();

    private final TreeList<Node> rows = new TreeList<>();
    private final Button apply = new Button();

    /**
     * The objects whose box is off: they and everything under them are left out. By object, while the view stays on one
     * prefab: the view outlives the prefab it was on, and a closed imported scene's thousand objects went on being held.
     */
    private final Set<ESObject> leftOut = Collections.newSetFromMap(new IdentityHashMap<>());
    /** The objects the button writes for now: under the targets, and under no box that is off. */
    private final Set<ESObject> written = Collections.newSetFromMap(new IdentityHashMap<>());
    /** The objects under the picked rows, drawn in {@link #PICKED}. */
    private final Set<ESObject> picked = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Each row's text, to grey when its object is left out. */
    private final Map<ESObject, TextElement> rowTexts = new IdentityHashMap<>();

    /** Bumped by every run, so a run can tell it has been overtaken. */
    private final AtomicInteger runs = new AtomicInteger();
    /** A run's result, handed from its thread to the next tick. */
    @Nullable
    private volatile Plan arrived;
    /** What is shown and what the button writes. */
    @Nullable
    private Plan plan;
    /** The choices and targets the last run was started for. */
    @Nullable
    private Object startedFor;
    /** The renderers whose mesh was not loaded when the last run started. */
    private final List<MeshRendererComponent> waiting = new ArrayList<>();

    private final BiConsumer<PoseStack, MultiBufferSource> preview = this::drawPreview;

    @Nullable
    private PrefabSceneAdapter previewingOn;

    ColliderGeneratorView(EditorTool tool, ToolContext context) {
        super(tool, context);
        this.settings = EditorTools.settings(tool, ColliderGeneratorSettings::new);
        layout(l -> l.flexDirection(FlexDirection.COLUMN));
        heading.textStyle(
                style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true).adaptiveWidth(false));
        heading.layout(l -> {
            l.widthPercent(100);
            l.paddingAll(4);
        });
        heading.setId("es_collider_generator_heading");
        inspector.layout(l -> {
            l.widthPercent(100);
            l.flexShrink(0);
        });
        inspector.inspect(settings);
        list.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
            l.minHeight(0);
            l.marginTop(2);
        });
        list.setId("es_collider_generator_list");
        // on the heading above the list, not the list, whose every row would pop it up
        heading.style(style -> style.tooltips(Component.translatable("es.tool.collider_generator.list.tips")));
        rows.setSupportMultipleSelection(true)
                .setStaticTree(true)
                .setDoubleClickToExpand(false)
                .setNodeUISupplier(this::row)
                .setOnSelectedChanged(this::pick)
                .setId("es_collider_generator_rows");
        list.addScrollViewChild(rows);
        apply.setText("es.tool.collider_generator.apply")
                .setOnClick(e -> apply())
                .setId("es_collider_generator_apply");
        apply.style(style -> style.tooltips(Component.translatable("es.tool.collider_generator.apply.tips")));
        apply.layout(l -> {
            l.widthPercent(100);
            l.flexShrink(0);
            l.marginTop(2);
        });
        addChildren(heading, inspector, apply, list);
        addEventListener(UIEvents.TICK, e -> follow());
        start();
    }

    @Override
    protected void contextChanged() {
        start();
    }

    @Override
    protected void closed() {
        runs.incrementAndGet();
        stopPreview();
    }

    /** Takes in a finished run, and starts another when a choice has changed since the last one. */
    private void follow() {
        Plan finished = arrived;
        if (finished != null) {
            arrived = null;
            if (finished.run == runs.get()) {
                show(finished);
            }
        }
        if (!key().equals(startedFor) || anyLoaded()) {
            start();
        }
        if (plan != null && previewingOn != null && previewingOn.overlay() != preview) {
            // someone else's overlay took the slot; ours waits for the next run rather than taking it back
            previewingOn = null;
        }
    }

    /**
     * Whether a mesh the last run found not loaded has loaded since. The library loads on its own schedule, so a tool
     * opened with the prefab can start before its meshes are in.
     */
    private boolean anyLoaded() {
        for (MeshRendererComponent renderer : waiting) {
            if (renderer.mesh() != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * What a run depends on. The meshes are part of it: an object added, taken away (an undo brings back a new one) or
     * given another mesh under the targets changes what a press of the button would write.
     */
    private Key key() {
        PrefabSession session = context.prefab();
        ColliderGeneratorSettings.Choices choices = settings.choices();
        List<ESObject> targets = targets(session, choices.children());
        List<Source> sources = new ArrayList<>();
        for (ESObject target : targets) {
            sources(target, choices.children(), sources);
        }
        // several hang from the prefab's root, where they are in the Hierarchy
        ESObject top = targets.size() == 1 ? targets.get(0) : targets.isEmpty() ? null : session.root();
        return new Key(session, top, targets, choices, sources);
    }

    /** {@code top}: the one target, or for several the prefab's root, which the rows hang from. */
    private record Key(
            @Nullable PrefabSession session,
            @Nullable ESObject top,
            List<ESObject> targets,
            ColliderGeneratorSettings.Choices choices,
            List<Source> sources) {}

    /**
     * One static Mesh Renderer under a target: whose, which mesh it names, and whether a rigid body already holds
     * the object's colliders — one there takes no mesh, so its object is given hulls as a moving one is.
     */
    private record Source(ESObject object, MeshRendererComponent renderer, AssetRef mesh, boolean underBody) {}

    /**
     * The static Mesh Renderers under {@code object} that name a mesh. A skinned mesh is left out — it bends, and a body
     * that bends is a physics asset's to give shapes to.
     */
    private static void sources(ESObject object, boolean children, List<Source> out) {
        for (ESComponent component : object.components()) {
            if (component instanceof MeshRendererComponent renderer
                    && !renderer.meshRef().isEmpty()) {
                out.add(new Source(
                        object,
                        renderer,
                        renderer.meshRef(),
                        object.getComponentInParent(RigidBodyComponent.class) != null));
            }
        }
        if (children) {
            for (ESObject child : object.childObjects()) {
                sources(child, true, out);
            }
        }
    }

    /**
     * The objects selected, top to bottom, or the prefab's root when none is. With children, one under another selected
     * one is that one's already, and is left to it so that nothing is fitted twice.
     */
    private static List<ESObject> targets(@Nullable PrefabSession session, boolean children) {
        if (session == null) {
            return List.of();
        }
        List<ESObject> selection = session.selectionInOrder();
        if (selection.isEmpty()) {
            ESObject root = session.root();
            return root == null ? List.of() : List.of(root);
        }
        return children ? tops(selection) : selection;
    }

    /** Those of {@code objects} under none of the others. */
    private static List<ESObject> tops(List<ESObject> objects) {
        Set<ESObject> among = Collections.newSetFromMap(new IdentityHashMap<>());
        among.addAll(objects);
        List<ESObject> out = new ArrayList<>();
        for (ESObject object : objects) {
            if (!under(object, among)) {
                out.add(object);
            }
        }
        return out;
    }

    private static boolean under(ESObject object, Set<ESObject> among) {
        for (ESObject above = object.parent(); above != null; above = above.parent()) {
            if (among.contains(above)) {
                return true;
            }
        }
        return false;
    }

    // ---- a run ----

    /** One mesh to fit: whose, which, its triangles copied off, and how many blocks a unit of it is. */
    private record Job(ESObject object, AssetRef mesh, CollisionMesh triangles, double scale, boolean moving) {}

    /** What one mesh became. */
    private record Item(
            ESObject object, AssetRef mesh, CollisionMesh triangles, double scale, CollisionGenerator.Result result) {}

    /**
     * A run's result: the targets and the row they hang from, what each mesh became, and the choices it was made with —
     * the ones the button writes, whatever the rows say by the time it is pressed.
     */
    private record Plan(
            int run,
            ESObject top,
            List<ESObject> targets,
            List<Item> items,
            List<ESObject> unloaded,
            ColliderGeneratorSettings.Choices choices,
            boolean failed) {}

    private void start() {
        int run = runs.incrementAndGet();
        Key key = key();
        if (!(startedFor instanceof Key before) || before.session != key.session) {
            forget();
        }
        startedFor = key;
        waiting.clear();
        plan = null;
        stopPreview();
        apply.setActive(false);
        ESObject top = key.top;
        Node shown = rows.getRoot();
        if (shown == null || shown.object != top) {
            clearRows();
        } // a new run under the same row keeps its rows up until the run's own come in, instead of blanking the list
        if (key.session == null || top == null) {
            heading.setText(Component.translatable("es.tool.collider_generator.no_prefab"));
            return;
        }
        ColliderGeneratorSettings.Choices choices = key.choices;
        List<Job> jobs = new ArrayList<>();
        List<ESObject> unloaded = new ArrayList<>();
        for (Source source : key.sources) {
            Mesh mesh = source.renderer.mesh();
            if (mesh == null) {
                unloaded.add(source.object);
                waiting.add(source.renderer);
                continue;
            }
            // null for a mesh with no triangles: nothing to stand on
            CollisionMesh triangles = CollisionMesh.of(mesh);
            if (triangles != null) {
                jobs.add(new Job(
                        source.object,
                        source.mesh,
                        triangles,
                        scaleOf(source.object),
                        choices.rigidBody() || source.underBody));
            }
        }
        if (jobs.isEmpty()) {
            heading.setText(Component.translatable("es.tool.collider_generator.nothing"));
            showRows(top, List.of(), unloaded);
            return;
        }
        List<ESObject> targets = key.targets;
        heading.setText(Component.translatable("es.tool.collider_generator.working", jobs.size()));
        Util.backgroundExecutor().execute(() -> {
            List<Item> items = new ArrayList<>(jobs.size());
            boolean failed = false;
            try {
                for (Job job : jobs) {
                    if (runs.get() != run) {
                        return;
                    }
                    TriangleSoup soup = TriangleSoup.of(job.triangles.positions(), job.triangles.indices());
                    CollisionGenerator.Result result = CollisionGenerator.generate(
                            soup, choices.options(job.scale, job.moving), () -> runs.get() != run);
                    items.add(new Item(job.object, job.mesh, job.triangles, job.scale, result));
                }
            } catch (RuntimeException | StackOverflowError e) {
                EntityStudio.LOGGER.error("[es] the collider generator could not fit a mesh", e);
                failed = true;
            }
            if (runs.get() == run) {
                arrived = new Plan(run, top, targets, items, unloaded, choices, failed);
            }
        });
    }

    /** The object's largest stretch in the prefab: how many blocks a unit of its mesh is, as far as it can be one. */
    private static double scaleOf(ESObject object) {
        Vector3f scales =
                ColliderComponent.axisScales(new Matrix4f(object.transform().localToWorld()), new Vector3f());
        return Math.max(scales.x, Math.max(scales.y, scales.z));
    }

    // ---- showing it ----

    private void show(Plan finished) {
        plan = finished;
        clearRows();
        if (finished.failed) {
            heading.setText(Component.translatable("es.tool.collider_generator.failed"));
            return;
        }
        showRows(finished.top, finished.items, finished.unloaded);
        startPreview(finished);
        boxesChanged();
    }

    /** What the button writes now: the heading's count and whether it can be pressed. */
    private void showWhatIsWritten() {
        Plan shown = plan;
        if (shown == null || shown.failed) {
            return;
        }
        int meshes = 0, colliders = 0;
        for (Item item : shown.items) {
            if (written.contains(item.object)) {
                meshes++;
                colliders += item.result.mesh() ? 1 : item.result.fits().size();
            }
        }
        boolean children = shown.choices.children();
        Component said = shown.targets.size() == 1
                ? Component.translatable(
                        children ? "es.tool.collider_generator.target" : "es.tool.collider_generator.target_only",
                        shown.top.name(),
                        meshes,
                        colliders)
                : Component.translatable(
                        children ? "es.tool.collider_generator.targets" : "es.tool.collider_generator.targets_only",
                        shown.targets.size(),
                        meshes,
                        colliders);
        int skipped = shown.items.size() - meshes;
        heading.setText(
                skipped == 0 ? said : Component.translatable("es.tool.collider_generator.skipped", said, skipped));
        apply.setActive(meshes > 0);
    }

    // ---- the rows ----

    /**
     * A row: an object under a target with meshes of its own, or one on the way down to such an object, as the
     * Hierarchy nests them. Equal by object, so the rows picked and unfolded are found again in the next run's tree.
     */
    private static final class Node implements ITreeNode<ESObject, Void> {
        @Nullable
        private final Node parent;

        private final int dimension;
        private final ESObject object;
        private final List<Node> children = new ArrayList<>();
        /** What its own meshes became. */
        private final List<Item> items = new ArrayList<>();
        /** A mesh of its own not loaded yet. */
        private boolean unloaded;
        /** How many meshes it and everything under it have. */
        private int meshes;

        private Node(@Nullable Node parent, ESObject object) {
            this.parent = parent;
            this.dimension = parent == null ? 0 : parent.dimension + 1;
            this.object = object;
        }

        @Override
        public int getDimension() {
            return dimension;
        }

        @Override
        public ESObject getKey() {
            return object;
        }

        @Override
        public @Nullable Void getContent() {
            return null;
        }

        @Override
        public @Nullable Node getParent() {
            return parent;
        }

        @Override
        public List<Node> getChildren() {
            return children;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Node node && node.object == object;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(object);
        }
    }

    /**
     * The rows of what a run made under {@code top}, keeping the rows that were unfolded and picked: the top's own
     * always unfolded.
     */
    private void showRows(ESObject top, List<Item> items, List<ESObject> unloaded) {
        // the rows a run under the same row kept up go now, even when this one has none
        clearRows();
        if (items.isEmpty() && unloaded.isEmpty()) {
            return;
        }
        Node root = new Node(null, top);
        Map<ESObject, Node> nodes = new IdentityHashMap<>();
        nodes.put(top, root);
        for (Item item : items) {
            node(item.object, top, nodes).items.add(item);
        }
        for (ESObject object : unloaded) {
            node(object, top, nodes).unloaded = true;
        }
        count(root);
        rows.setRoot(root);
        rows.expandNode(root);
        unfold(root);
        List<Node> again = new ArrayList<>();
        for (ESObject object : pickedObjects) {
            Node node = nodes.get(object);
            if (node != null && rows.getNodeUIs().containsKey(node)) {
                again.add(node);
            }
        }
        rows.setSelected(again, true);
    }

    /** {@code object}'s row, and the rows down to it from the top's, made as they are first needed. */
    private static Node node(ESObject object, ESObject top, Map<ESObject, Node> nodes) {
        Node made = nodes.get(object);
        if (made != null) {
            return made;
        }
        ESObject parent = object.parent();
        // a source is under the top, so its chain reaches the top's row before it runs out
        Node above = parent == null ? nodes.get(top) : node(parent, top, nodes);
        made = new Node(above, object);
        above.children.add(made);
        nodes.put(object, made);
        return made;
    }

    private static int count(Node node) {
        int meshes = node.items.size();
        for (Node child : node.children) {
            meshes += count(child);
        }
        node.meshes = meshes;
        return meshes;
    }

    /** The rows the last tree had unfolded, unfolded again. */
    private void unfold(Node node) {
        for (Node child : node.children) {
            if (unfolded.contains(child.object)) {
                rows.expandNode(child);
                unfold(child);
            }
        }
    }

    /** Takes the rows away, keeping which were unfolded and picked for the next tree. */
    private void clearRows() {
        if (rows.getRoot() != null) {
            unfolded.clear();
            rows.getExpandedNodes().forEach(node -> unfolded.add(node.object));
            pickedObjects.clear();
            rows.getSelected().forEach(node -> pickedObjects.add(node.object));
        }
        rowTexts.clear();
        rows.setRoot(null);
    }

    private final Set<ESObject> unfolded = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<ESObject> pickedObjects = Collections.newSetFromMap(new IdentityHashMap<>());

    /** Another prefab: nothing of the last one's rows is kept, nor held. */
    private void forget() {
        clearRows();
        leftOut.clear();
        unfolded.clear();
        pickedObjects.clear();
        written.clear();
        picked.clear();
    }

    private UIElement row(Node node) {
        UIElement row = new UIElement().layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.alignItems(AlignItems.CENTER);
            layout.gapAll(2);
            layout.height(10);
            layout.flex(1);
        });
        Toggle box = new Toggle();
        box.noText();
        box.setOn(!leftOut.contains(node.object), false);
        box.setOnToggleChanged(on -> {
            if (on) {
                leftOut.remove(node.object);
            } else {
                leftOut.add(node.object);
            }
            boxesChanged();
        });
        box.layout(layout -> {
            layout.width(8);
            layout.height(8);
            layout.flexShrink(0);
        });
        box.style(style -> style.tooltips(Component.translatable("es.tool.collider_generator.use.tips")));
        // a box ticked is not a row picked
        box.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
        box.addEventListener(UIEvents.DOUBLE_CLICK, UIEvent::stopPropagation);
        box.setId("es_collider_generator_use_" + idOf(node.object));
        TextElement text = new TextElement();
        text.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER))
                .setText(rowText(node))
                .layout(layout -> {
                    layout.heightPercent(100);
                    layout.flex(1);
                })
                .setOverflowVisible(false);
        rowTexts.put(node.object, text);
        colour(node, text);
        row.setId("es_collider_generator_row_" + idOf(node.object));
        return row.addChildren(box, text);
    }

    /** For a UI test, by the object's name. */
    private static String idOf(ESObject object) {
        return object.name().replaceAll("[^A-Za-z0-9_]", "_");
    }

    /** "Cube: Box (off by 0.001, 0.02 allowed)"; for an object with no meshes of its own, how many are under it. */
    private static Component rowText(Node node) {
        String name = node.object.name();
        if (node.items.isEmpty()) {
            return node.unloaded
                    ? Component.translatable("es.tool.collider_generator.unloaded", name)
                    : Component.translatable("es.tool.collider_generator.group", name, node.meshes);
        }
        List<Fit> fits = new ArrayList<>();
        boolean mesh = false, twoSided = false;
        double error = 0, tolerance = 0, worst = Double.NEGATIVE_INFINITY;
        for (Item item : node.items) {
            CollisionGenerator.Result result = item.result;
            fits.addAll(result.fits());
            mesh |= result.mesh();
            twoSided |= result.twoSided();
            // the worst of its meshes, measured against what that mesh was allowed
            double over = (result.error() - result.tolerance()) * item.scale;
            if (over > worst) {
                worst = over;
                error = result.error() * item.scale;
                tolerance = result.tolerance() * item.scale;
            }
        }
        return Component.translatable(
                "es.tool.collider_generator.row",
                name,
                describe(fits, mesh, twoSided),
                blocks(error),
                blocks(tolerance));
    }

    /**
     * Grey when it is left out or still loading, as the Hierarchy greys what is not on screen; yellow when one of its
     * meshes is followed less closely than it should be.
     */
    private void colour(Node node, TextElement text) {
        boolean over = false;
        for (Item item : node.items) {
            over |= item.result.error() > item.result.tolerance();
        }
        text.getTextStyle()
                .textColor(
                        !generated(node) || node.items.isEmpty() && node.unloaded
                                ? ColorPattern.LIGHT_GRAY.color
                                : over ? ColorPattern.YELLOW.color : ColorPattern.WHITE.color);
    }

    /** Whether no box on the way down to it is off. */
    private boolean generated(Node node) {
        for (Node at = node; at != null; at = at.parent) {
            if (leftOut.contains(at.object)) {
                return false;
            }
        }
        return true;
    }

    /** A box ticked or cleared, or a new tree: what is written, the rows' colours, the heading, the drawing. */
    private void boxesChanged() {
        written.clear();
        Node root = rows.getRoot();
        if (root != null) {
            collectWritten(root);
            recolour(root);
        }
        showWhatIsWritten();
    }

    private void collectWritten(Node node) {
        if (leftOut.contains(node.object)) {
            return;
        }
        if (!node.items.isEmpty()) {
            written.add(node.object);
        }
        node.children.forEach(this::collectWritten);
    }

    private void recolour(Node node) {
        TextElement text = rowTexts.get(node.object);
        if (text != null) {
            colour(node, text);
        }
        node.children.forEach(this::recolour);
    }

    /** Rows picked: their objects and everything under them stand out in the drawing. */
    private void pick(Set<Node> chosen) {
        picked.clear();
        for (Node node : chosen) {
            addPicked(node);
        }
    }

    private void addPicked(Node node) {
        picked.add(node.object);
        node.children.forEach(this::addPicked);
    }

    /** "Box", "Convex Hull × 3", "Mesh, both sides", "Box, Mesh" for an object's meshes together. */
    private static Component describe(List<Fit> fits, boolean mesh, boolean twoSided) {
        Component out = mesh
                ? Component.translatable(
                        twoSided ? "es.tool.collider_generator.mesh_two_sided" : kindKey(EsShape.Kind.MESH))
                : null;
        Map<EsShape.Kind, Integer> counts = new EnumMap<>(EsShape.Kind.class);
        for (Fit fit : fits) {
            counts.merge(fit.kind(), 1, Integer::sum);
        }
        for (Map.Entry<EsShape.Kind, Integer> entry : counts.entrySet()) {
            Component part = entry.getValue() == 1
                    ? Component.translatable(kindKey(entry.getKey()))
                    : Component.translatable(
                            "es.tool.collider_generator.count",
                            Component.translatable(kindKey(entry.getKey())),
                            entry.getValue());
            out = out == null ? part : Component.translatable("es.tool.collider_generator.and", out, part);
        }
        return out == null ? Component.empty() : out;
    }

    private static String kindKey(EsShape.Kind kind) {
        return EsShape.Kind.class.getName() + "." + kind.name();
    }

    private static String blocks(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    // ---- the preview ----

    /** The outlines each object's colliders will have, in its own space; worked out once a run. */
    private record Outline(ESObject object, List<Pair<Vector3f, Vector3f>> edges) {}

    private List<Outline> outlines = List.of();

    private void startPreview(Plan shown) {
        PrefabSession session = context.prefab();
        if (session == null) {
            return;
        }
        List<Outline> made = new ArrayList<>();
        for (Item item : shown.items) {
            List<Pair<Vector3f, Vector3f>> edges = new ArrayList<>();
            for (Placed placed : placements(item)) {
                edges.addAll(ColliderGizmo.edges(placed.shape, placed.offset, placed.rotation, item.object));
            }
            made.add(new Outline(item.object, edges));
        }
        outlines = made;
        previewingOn = session.sceneView.adapter;
        previewingOn.setOverlay(preview);
    }

    private void stopPreview() {
        if (previewingOn != null && previewingOn.overlay() == preview) {
            previewingOn.setOverlay(null);
        }
        previewingOn = null;
        outlines = List.of();
    }

    /**
     * What the button writes, nothing left out drawn. With rows picked, theirs on top in dark blue and the rest faded,
     * so a picked object is found among a scene's thousand.
     */
    private void drawPreview(PoseStack poseStack, MultiBufferSource buffers) {
        VertexConsumer lines = buffers.getBuffer(ESRenderTypes.gizmoLines());
        boolean anyPicked = !picked.isEmpty();
        for (Outline outline : outlines) {
            if (written.contains(outline.object) && !(anyPicked && picked.contains(outline.object))) {
                draw(poseStack, lines, outline, anyPicked ? FADED : PREVIEW);
            }
        }
        if (anyPicked) {
            for (Outline outline : outlines) {
                if (written.contains(outline.object) && picked.contains(outline.object)) {
                    draw(poseStack, lines, outline, PICKED);
                }
            }
        }
    }

    private static void draw(PoseStack poseStack, VertexConsumer lines, Outline outline, int colour) {
        poseStack.pushPose();
        poseStack.mulPose(outline.object.transform().localToWorld());
        RenderBufferUtils.drawEdges(poseStack, lines, outline.edges, colour);
        poseStack.popPose();
    }

    // ---- writing it ----

    /** One collider to be: its shape, and where it sits on its object. */
    record Placed(EsShape shape, Vector3f offset, Vector3f rotation) {}

    /** What an item's colliders will be. */
    static List<Placed> placements(Item item) {
        List<Placed> out = new ArrayList<>();
        CollisionGenerator.Result result = item.result;
        if (result.mesh()) {
            EsShape mesh = EsShape.mesh(item.mesh);
            mesh.meshTwoSided = result.twoSided();
            // for the outline: the collider looks its triangles up itself once it is placed
            mesh.collisionMesh = item.triangles;
            out.add(new Placed(mesh, new Vector3f(), new Vector3f()));
            return out;
        }
        for (Fit fit : result.fits()) {
            out.add(new Placed(fit.shape(), fit.offset(), fit.rotationDegrees()));
        }
        return out;
    }

    private void apply() {
        Plan shown = plan;
        PrefabSession session = context.prefab();
        if (shown == null || shown.failed || session == null || written.isEmpty()) {
            return;
        }
        if (!key().equals(startedFor)) {
            // the prefab changed under it since; what it would write is no longer what it shows
            start();
            return;
        }
        List<GeneratedColliders.ObjectColliders> objects = new ArrayList<>();
        for (Item item : shown.items) {
            if (!written.contains(item.object)) {
                continue; // its box, or one above it, is off
            }
            List<Placed> placed = placements(item);
            for (Placed each : placed) {
                // the outline's triangles are not the collider's to keep: it reads its own from the mesh asset
                each.shape.collisionMesh = null;
            }
            objects.add(new GeneratedColliders.ObjectColliders(item.object, placed));
        }
        GeneratedColliders edit = new GeneratedColliders(
                objects,
                shown.choices.replace(),
                settings.buildable,
                shown.choices.rigidBody() ? bodies(shown.targets) : List.of(),
                () -> {
                    session.prefabs.overridesChanged();
                });
        session.editor.historyView.pushHistory(
                Component.translatable("es.tool.collider_generator.history"), edit.action());
        // the plan stays, button and all: after an undo, pressing it again writes the same again
        heading.setText(Component.translatable("es.tool.collider_generator.applied", edit.count()));
    }

    /**
     * The targets a rigid body goes on: each under no other — one under another is part of that one's body — with
     * something written under it, as a body with no colliders would be nothing.
     */
    private List<ESObject> bodies(List<ESObject> targets) {
        List<ESObject> tops = tops(targets);
        Set<ESObject> among = Collections.newSetFromMap(new IdentityHashMap<>());
        among.addAll(tops);
        Set<ESObject> used = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ESObject object : written) {
            for (ESObject at = object; at != null; at = at.parent()) {
                if (among.contains(at)) {
                    used.add(at);
                    break;
                }
            }
        }
        return tops.stream().filter(used::contains).toList();
    }
}
