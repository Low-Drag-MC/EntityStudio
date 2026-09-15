package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * <b>Geometry with no skeleton, drawn properly.</b>
 *
 * <p>The case the renderer could not do. A mesh with no joint influences used to be handed a skinned
 * renderer by the importer, find no bones, say so once in the log and then fall all the way back to
 * re-submitting every one of its vertices through a vanilla buffer, every frame, for ever. It drew —
 * that is the problem. A prop looks exactly the same on the slow path as on the fast one, so nothing
 * about a screenshot, a frame count or a check total could tell the two apart, and nothing did.
 *
 * <p>So the assertions here are about <b>which path</b> and <b>how many calls</b>, not about what is
 * on screen. The screenshot is evidence that something was drawn at all; {@link RenderPaths} is the
 * evidence that it was drawn the way it was meant to be.
 *
 * <p>The subject is built in code ({@link EsFixtures#createPropPrefab}) because the asset library
 * contains no static model — every mesh in it is skinned, which is exactly why this went unnoticed.
 */
@LDLRegisterClient(name = "es_static_mesh", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StaticMeshScenario implements UIScenario {

    /** How many copies the crowd is. Enough that one draw call for all of them is a claim. */
    private static final int CROWD = 24;

    private static final String RIGID_BEFORE = "rigid_before";
    private static final String CALLS_BEFORE = "calls_before";
    private static final String BYTES_BEFORE = "bytes_before";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "world").guiScale(2).scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    /** An obj with two materials, written into the source library by the scenario itself. */
    private static final String PROP_OBJ = """
            # written by es_static_mesh
            mtllib es_prop.mtl
            v -0.5 0 -0.5
            v  0.5 0 -0.5
            v  0.5 1 -0.5
            v -0.5 1 -0.5
            vt 0 0
            vt 1 0
            vt 1 1
            vt 0 1
            usemtl panel
            f 1/1 2/2 3/3 4/4
            usemtl edge
            f 4/4 3/3 2/2 1/1
            """;

    private static final String PROP_MTL = """
            newmtl panel
            Kd 0.9 0.3 0.2

            newmtl edge
            Kd 0.2 0.3 0.9
            """;

    private static final String OBJ_SOURCE = "obj_source";

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        // ---------------------------------------------------------------- an obj, imported for real
        //
        // Through the same call the drag-and-drop and the file dialog both end at, because what is
        // under test is not the parser (that has its own tests) but whether a model with no rig
        // survives the whole path: library, cache, prefab, renderer.
        s.settleMs(600).step("drop an obj into the source library", ctx -> {
            var dir = com.lowdragmc.entitystudio.gui.editor.importer.SourceCache.sourcesDir();
            try {
                java.nio.file.Files.writeString(new java.io.File(dir, "es_prop.obj").toPath(), PROP_OBJ);
                java.nio.file.Files.writeString(new java.io.File(dir, "es_prop.mtl").toPath(), PROP_MTL);
            } catch (java.io.IOException e) {
                throw new IllegalStateException("could not write the obj into " + dir, e);
            }
            var source = com.lowdragmc.entitystudio.gui.editor.importer.SourceModel.create("es_prop.obj");
            var issues = com.lowdragmc.entitystudio.gui.editor.importer.SourceCache.ensureParsed(source);
            ctx.log("import issues: " + issues);
            ctx.put(OBJ_SOURCE, source);
        }).settleMs(600);

        s.group("an obj imports as static geometry, and the prefab says so", g -> g
                .check("it imported without an error", ctx -> {
                    var source = (com.lowdragmc.entitystudio.gui.editor.importer.SourceModel)
                            ctx.get(OBJ_SOURCE);
                    var dir = com.lowdragmc.entitystudio.gui.editor.importer.SourceCache
                            .cacheDir(source.uuid());
                    var meshes = new java.io.File(dir, "mesh").list();
                    ctx.log("cached meshes: " + java.util.Arrays.toString(meshes));
                    return meshes != null && meshes.length == 1;
                })
                .check("the prefab it built carries a plain mesh renderer, not a skinned one", ctx -> {
                    var source = (com.lowdragmc.entitystudio.gui.editor.importer.SourceModel)
                            ctx.get(OBJ_SOURCE);
                    var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("probe");
                    var model = com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder
                            .instantiate(root, source);
                    ctx.require("the builder produced a tree", model != null);
                    var rigid = model.getComponentInChildren(
                            com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent.class);
                    var skinned = model.getComponentInChildren(
                            com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent.class);
                    ctx.log("rigid renderer = " + (rigid != null) + ", skinned = " + (skinned != null));
                    // ⚠️ Both halves. Before this, EVERY import produced a skinned renderer — a
                    // static model then bound no bones, said so once in the log, and drew its bind
                    // pose for ever, which for a model with no bones looks exactly like working.
                    return rigid != null && skinned == null;
                })
                .check("with a material slot per usemtl", ctx -> {
                    var source = (com.lowdragmc.entitystudio.gui.editor.importer.SourceModel)
                            ctx.get(OBJ_SOURCE);
                    var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("probe");
                    var model = com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder
                            .instantiate(root, source);
                    var rigid = model == null ? null : model.getComponentInChildren(
                            com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent.class);
                    ctx.log("materials: " + (rigid == null ? null
                            : java.util.Arrays.toString(rigid.materials())));
                    return rigid != null && rigid.materials().length == 2;
                }))
                // ⚠️ And take it out again. This scenario writes into the shared source library, and
                // a run leaves that library seeded into every later shard — a source nobody expected
                // is the shape of failure this suite has already spent an evening on
                // ({@code entitystudio-env-traps}: do not leave things in runs/client).
                .step("take the obj back out of the library", ctx -> {
                    var source = (com.lowdragmc.entitystudio.gui.editor.importer.SourceModel)
                            ctx.get(OBJ_SOURCE);
                    com.lowdragmc.entitystudio.gui.editor.importer.SourceCache.remove(source);
                    new java.io.File(com.lowdragmc.entitystudio.gui.editor.importer.SourceCache
                            .sourcesDir(), "es_prop.mtl").delete();
                });

        s.settleMs(400).step("author a prop with no skeleton", ctx ->
                        ctx.log("prefab " + ctx.put(EsFixtures.PROP_PREFAB,
                                EsFixtures.createPropPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR)
                .server("lift the camera off the ground", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY() + 20, player.getZ(), 0f, 0f);
                });

        s.server("spawn one prop", sc -> {
            ResourceLocation prefab = sc.get(EsFixtures.PROP_PREFAB);
            var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
            sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
        }).waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .settleMs(600);

        s.step("start counting from here", ctx -> RenderPaths.resetTotals())
                .settleMs(400);

        // ⚠️ Everything below reads the counters as a DIFFERENCE, or as a global invariant — never
        // as "the scene contains only my subject". Scenarios share a client inside a shard, so a
        // character another scenario left standing is drawn in these frames too, and an assertion
        // like "nothing was deformed this frame" is about that client rather than about this prop.
        // It passed alone and failed in a shard, which is the tell.
        s.group("a prop is rigid geometry on the GPU", g -> g
                .check("it was drawn, and as rigid geometry", ctx -> {
                    ctx.log("paths: " + RenderPaths.summary());
                    return RenderPaths.total(RenderPath.RIGID) > 0;
                })
                .check("and nothing was re-submitted through a vanilla buffer", ctx -> {
                    int cpu = RenderPaths.total(RenderPath.CPU);
                    ctx.log("immediate-mode submissions = " + cpu);
                    // The fault this scenario exists for, and a global invariant rather than a fact
                    // about this prop: nothing this mod draws should be on that path, so whatever
                    // else the shard left in the world has to be off it too.
                    return cpu == 0;
                })
                .check("its geometry was uploaded once and is shared", ctx -> {
                    ctx.log("meshes resident = " + MeshRenderCache.size()
                            + ", " + MeshRenderCache.gpuBytes() + " bytes");
                    return MeshRenderCache.size() >= 1;
                })
                .step("remember what one prop costs per frame", ctx -> {
                    ctx.put(RIGID_BEFORE, RenderPaths.lastFrame(RenderPath.RIGID));
                    ctx.put(CALLS_BEFORE, RenderPaths.drawCallsLastFrame());
                    ctx.put(BYTES_BEFORE, MeshRenderCache.gpuBytes());
                    ctx.log("one prop: " + ctx.get(RIGID_BEFORE) + " rigid section(s) in "
                            + ctx.get(CALLS_BEFORE) + " call(s) that frame");
                }))
                .screenshot("80_static_prop");

        s.server("spawn " + (CROWD - 1) + " more of the same prop", sc -> {
            ResourceLocation prefab = sc.get(EsFixtures.PROP_PREFAB);
            var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            for (int i = 1; i < CROWD; i++) {
                sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
            }
            sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
        }).settleMs(1200);

        s.settleMs(400);

        s.group("a crowd of identical props costs one more draw, not " + CROWD, g -> g
                .check("every copy is drawn, and as rigid geometry", ctx -> {
                    int grew = RenderPaths.lastFrame(RenderPath.RIGID) - (int) ctx.get(RIGID_BEFORE);
                    ctx.log("rigid sections per frame grew by " + grew
                            + " for " + (CROWD - 1) + " more props");
                    // one section each, and a copy or two may be culled while the camera settles
                    return grew >= CROWD - 3;
                })
                .check("while the draw calls barely moved", ctx -> {
                    int grew = RenderPaths.drawCallsLastFrame() - (int) ctx.get(CALLS_BEFORE);
                    ctx.log("draw calls per frame grew by " + grew
                            + " (an unbatched path would grow by " + (CROWD - 1) + ")");
                    // A difference rather than an absolute: whatever else the shard is drawing was
                    // being drawn before the crowd arrived too, so it cancels. This is the whole
                    // claim of instancing, and it is the only form of it a shared client can make.
                    return grew <= 2;
                })
                .check("and one copy of the geometry serves all of them", ctx -> {
                    long grew = MeshRenderCache.gpuBytes() - (long) ctx.get(BYTES_BEFORE);
                    ctx.log("resident mesh bytes grew by " + grew + " for " + (CROWD - 1)
                            + " more props (" + MeshRenderCache.size() + " meshes resident)");
                    // ⚠️ A difference, not a total: whatever else the shard loaded is resident too,
                    // and an absolute figure would be asserting something about the other scenarios.
                    // The bench's 1744 foxes once held 132 MB of VRAM for 76 KB of geometry, each
                    // with a private copy of the same vertices; this is that not happening.
                    return grew == 0L;
                }))
                .screenshot("81_static_crowd");

        // ------------------------------------------------------ and the author can turn it off
        //
        // ⚠️ Asserted as the inverse of the claim above: the same crowd, one switch, and the draw
        // calls that refused to grow now grow by one per copy. A setting like this is otherwise
        // invisible — both pictures are identical.

        s.step("turn GPU instancing off on every copy", ctx -> {
            int changed = forEachProp(ctx, renderer -> renderer.setGpuInstancing(false));
            ctx.require("found the props to change", changed >= CROWD - 3);
            ctx.log("turned instancing off on " + changed + " renderer(s)");
        }).settleMs(600);

        s.group("with instancing off, every copy costs its own call", g -> g
                .check("the draw calls grew with the crowd", ctx -> {
                    int grew = RenderPaths.drawCallsLastFrame() - (int) ctx.get(CALLS_BEFORE);
                    ctx.log("draw calls per frame grew by " + grew
                            + " (batched, the same crowd grew by at most 2)");
                    return grew >= CROWD - 3;
                })
                .check("and they are still rigid geometry, not a CPU fallback", ctx ->
                        RenderPaths.total(RenderPath.CPU) == 0))
                .screenshot("82_static_crowd_unbatched");

        s.step("and back on", ctx -> forEachProp(ctx, r -> r.setGpuInstancing(true)));
    }

    /** Applies something to every prop's renderer on the client's own copy of the trees. */
    private static int forEachProp(TestContext ctx, Consumer<MeshRendererComponent> action) {
        int changed = 0;
        for (var entity : EsUiTest.studioEntities(ctx)) {
            var runtime = ESEntityRuntime.of(entity);
            if (runtime == null) {
                continue;
            }
            List<MeshRendererComponent> found = new ArrayList<>();
            for (var tree : runtime.all()) {
                tree.root().getComponentsInChildren(MeshRendererComponent.class, found);
            }
            for (MeshRendererComponent renderer : found) {
                action.accept(renderer);
                changed++;
            }
        }
        return changed;
    }
}
