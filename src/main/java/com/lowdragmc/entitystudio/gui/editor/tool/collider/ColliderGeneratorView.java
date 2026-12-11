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
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
 * <p>The fitting runs off the render thread, again whenever the selection, a choice or the meshes under the target
 * change; a run overtaken by a newer one stops at its next mesh, or its next cut. Nothing selected is the whole prefab,
 * which is what an imported scene wants.
 */
final class ColliderGeneratorView extends ToolView {

    /** Not the colliders' own green or the selection's amber: these are not colliders yet. */
    private static final int PREVIEW = 0xFF4FC3F7;

    private final ColliderGeneratorSettings settings;
    private final Label heading = new Label();
    private final Inspector inspector = new Inspector();
    private final UIElement rows = new UIElement();
    private final Button apply = new Button();

    /** Bumped by every run, so a run can tell it has been overtaken. */
    private final AtomicInteger runs = new AtomicInteger();
    /** A run's result, handed from its thread to the next tick. */
    @Nullable
    private volatile Plan arrived;
    /** What is shown and what the button writes. */
    @Nullable
    private Plan plan;
    /** The choices and target the last run was started for. */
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
        rows.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
            l.flexDirection(FlexDirection.COLUMN);
            l.paddingAll(4);
        });
        rows.setId("es_collider_generator_rows");
        apply.setText("es.tool.collider_generator.apply")
                .setOnClick(e -> apply())
                .setId("es_collider_generator_apply");
        apply.style(style -> style.tooltips(Component.translatable("es.tool.collider_generator.apply.tips")));
        apply.layout(l -> {
            l.widthPercent(100);
            l.flexShrink(0);
            l.marginTop(2);
        });
        addChildren(heading, inspector, apply, rows);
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
     * given another mesh under the target changes what a press of the button would write.
     */
    private Key key() {
        PrefabSession session = context.prefab();
        ESObject target = target(session);
        ColliderGeneratorSettings.Choices choices = settings.choices();
        List<Source> sources = new ArrayList<>();
        if (target != null) {
            sources(target, choices.children(), sources);
        }
        return new Key(session, target, choices, sources);
    }

    private record Key(
            @Nullable PrefabSession session,
            @Nullable ESObject target,
            ColliderGeneratorSettings.Choices choices,
            List<Source> sources) {}

    /**
     * One static Mesh Renderer under the target: whose, which mesh it names, and whether a rigid body already holds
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

    @Nullable
    private ESObject target(@Nullable PrefabSession session) {
        if (session == null) {
            return null;
        }
        ESObject selected = session.selected();
        return selected != null ? selected : session.root();
    }

    // ---- a run ----

    /** One mesh to fit: whose, which, its triangles copied off, and how many blocks a unit of it is. */
    private record Job(ESObject object, AssetRef mesh, CollisionMesh triangles, double scale, boolean moving) {}

    /** What one mesh became; {@code moving} as its job was. */
    private record Item(
            ESObject object,
            AssetRef mesh,
            CollisionMesh triangles,
            double scale,
            boolean moving,
            CollisionGenerator.Result result) {}

    /**
     * A run's result: the target, what each mesh became, and the choices it was made with — the ones the button
     * writes, whatever the rows say by the time it is pressed.
     */
    private record Plan(
            int run,
            ESObject target,
            List<Item> items,
            List<ESObject> unloaded,
            ColliderGeneratorSettings.Choices choices,
            boolean failed) {}

    private void start() {
        int run = runs.incrementAndGet();
        Key key = key();
        startedFor = key;
        waiting.clear();
        plan = null;
        stopPreview();
        rows.clearAllChildren();
        apply.setActive(false);
        ESObject target = key.target;
        if (key.session == null || target == null) {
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
            listUnloaded(unloaded);
            return;
        }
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
                    items.add(new Item(job.object, job.mesh, job.triangles, job.scale, job.moving, result));
                }
            } catch (RuntimeException | StackOverflowError e) {
                EntityStudio.LOGGER.error("[es] the collider generator could not fit a mesh", e);
                failed = true;
            }
            if (runs.get() == run) {
                arrived = new Plan(run, target, items, unloaded, choices, failed);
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
        rows.clearAllChildren();
        if (finished.failed) {
            heading.setText(Component.translatable("es.tool.collider_generator.failed"));
            return;
        }
        int colliders = 0;
        for (Item item : finished.items) {
            colliders += item.result.mesh() ? 1 : item.result.fits().size();
        }
        heading.setText(Component.translatable(
                finished.choices.children()
                        ? "es.tool.collider_generator.target"
                        : "es.tool.collider_generator.target_only",
                finished.target.name(),
                finished.items.size(),
                colliders));
        for (Item item : finished.items) {
            addRow(
                    Component.translatable(
                            "es.tool.collider_generator.row",
                            item.object.name(),
                            describe(item.result),
                            blocks(item.result.error() * item.scale),
                            blocks(item.result.tolerance() * item.scale)),
                    item.result.error() > item.result.tolerance() ? ColorPattern.YELLOW.color : -1);
        }
        listUnloaded(finished.unloaded);
        apply.setActive(!finished.items.isEmpty());
        startPreview(finished);
    }

    private void listUnloaded(List<ESObject> unloaded) {
        for (ESObject object : unloaded) {
            addRow(
                    Component.translatable("es.tool.collider_generator.unloaded", object.name()),
                    ColorPattern.LIGHT_GRAY.color);
        }
    }

    private void addRow(Component text, int colour) {
        Label row = new Label();
        row.setText(text);
        row.textStyle(style -> {
            style.textWrap(TextWrap.WRAP).adaptiveHeight(true).adaptiveWidth(false);
            if (colour != -1) {
                style.textColor(colour);
            }
        });
        row.layout(l -> l.widthPercent(100));
        rows.addChild(row);
    }

    /** "Box", "Convex Hull × 3", "Mesh, both sides". */
    private static Component describe(CollisionGenerator.Result result) {
        if (result.mesh()) {
            return Component.translatable(
                    result.twoSided() ? "es.tool.collider_generator.mesh_two_sided" : kindKey(EsShape.Kind.MESH));
        }
        Map<EsShape.Kind, Integer> counts = new EnumMap<>(EsShape.Kind.class);
        for (Fit fit : result.fits()) {
            counts.merge(fit.kind(), 1, Integer::sum);
        }
        Component out = null;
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

    private void drawPreview(PoseStack poseStack, MultiBufferSource buffers) {
        VertexConsumer lines = buffers.getBuffer(ESRenderTypes.gizmoLines());
        for (Outline outline : outlines) {
            poseStack.pushPose();
            poseStack.mulPose(outline.object.transform().localToWorld());
            RenderBufferUtils.drawEdges(poseStack, lines, outline.edges, PREVIEW);
            poseStack.popPose();
        }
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
        Plan written = plan;
        PrefabSession session = context.prefab();
        if (written == null || written.failed || session == null) {
            return;
        }
        if (!key().equals(startedFor)) {
            // the prefab changed under it since; what it would write is no longer what it shows
            start();
            return;
        }
        List<GeneratedColliders.ObjectColliders> objects = new ArrayList<>();
        for (Item item : written.items) {
            List<Placed> placed = placements(item);
            for (Placed each : placed) {
                // the outline's triangles are not the collider's to keep: it reads its own from the mesh asset
                each.shape.collisionMesh = null;
            }
            // what no rigid body moves is scenery: static, free while it stands still
            objects.add(new GeneratedColliders.ObjectColliders(item.object, placed, !item.moving));
        }
        GeneratedColliders edit = new GeneratedColliders(
                objects, written.choices.replace(), written.choices.rigidBody() ? written.target : null, () -> {
                    session.prefabs.overridesChanged();
                });
        session.editor.historyView.pushHistory(
                Component.translatable("es.tool.collider_generator.history"), edit.action());
        // the plan stays, button and all: after an undo, pressing it again writes the same again
        heading.setText(Component.translatable("es.tool.collider_generator.applied", edit.count()));
    }
}
