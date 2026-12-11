package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.SortedMeshes;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshSortMode;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.pipeline.RenderTarget;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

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
@LDLRegisterClient(
        name = "es_static_mesh",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StaticMeshScenario implements UIScenario {

    /** How many copies the crowd is. Enough that one draw call for all of them is a claim. */
    private static final int CROWD = 24;

    private static final String RIGID_BEFORE = "rigid_before";
    private static final String CALLS_BEFORE = "calls_before";
    private static final String BYTES_BEFORE = "bytes_before";
    /** Where a sorted prop was last ordered from, so a later step can prove it changed. */
    private static final String SORTED_FROM = "sorted_from";

    private static final String BOX_ALONE = "box_alone";
    private static final String BOX_DEPTH = "box_depth";
    private static final String WITH_BLUE = "with_blue";

    /** The blue box's top seen from six blocks is tens of thousands of pixels; a stray edge is not. */
    private static final int BLUE_BOX_PIXELS = 2000;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "world")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    /** An obj with two materials, written into the source library by the scenario itself. */
    private static final String PROP_OBJ =
            """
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

    private static final String PROP_MTL =
            """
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
        s.settleMs(600)
                .step("drop an obj into the source library", ctx -> {
                    var dir = SourceCache.sourcesDir();
                    try {
                        Files.createDirectories(dir.toPath());
                        Files.writeString(new File(dir, "es_prop.obj").toPath(), PROP_OBJ);
                        Files.writeString(new File(dir, "es_prop.mtl").toPath(), PROP_MTL);
                    } catch (IOException e) {
                        throw new IllegalStateException("could not write the obj into " + dir, e);
                    }
                    var source = SourceModel.create("es_prop.obj");
                    var issues = SourceCache.ensureParsed(source);
                    ctx.log("import issues: " + issues);
                    ctx.put(OBJ_SOURCE, source);
                })
                .settleMs(600);

        s.group("an obj imports as static geometry, and the prefab says so", g -> g.check(
                                "it imported without an error", ctx -> {
                                    var source = (SourceModel) ctx.get(OBJ_SOURCE);
                                    var dir = SourceCache.cacheDir(source.uuid());
                                    var meshes = new File(dir, "mesh").list();
                                    ctx.log("cached meshes: " + Arrays.toString(meshes));
                                    return meshes != null && meshes.length == 1;
                                })
                        .check("the prefab it built carries a plain mesh renderer, not a skinned one", ctx -> {
                            var source = (SourceModel) ctx.get(OBJ_SOURCE);
                            var root = new ESObject("probe");
                            var model = PrefabBuilder.instantiate(root, source);
                            ctx.require("the builder produced a tree", model != null);
                            var rigid = model.getComponentInChildren(MeshRendererComponent.class);
                            var skinned = model.getComponentInChildren(SkinnedMeshRendererComponent.class);
                            ctx.log("rigid renderer = " + (rigid != null) + ", skinned = " + (skinned != null));
                            // ⚠️ Both halves. Before this, EVERY import produced a skinned renderer — a
                            // static model then bound no bones, said so once in the log, and drew its bind
                            // pose for ever, which for a model with no bones looks exactly like working.
                            return rigid != null && skinned == null;
                        })
                        .check("with a material slot per usemtl", ctx -> {
                            var source = (SourceModel) ctx.get(OBJ_SOURCE);
                            var root = new ESObject("probe");
                            var model = PrefabBuilder.instantiate(root, source);
                            var rigid =
                                    model == null ? null : model.getComponentInChildren(MeshRendererComponent.class);
                            ctx.log("materials: " + (rigid == null ? null : Arrays.toString(rigid.materials())));
                            return rigid != null && rigid.materials().length == 2;
                        }))
                // ⚠️ And take it out again. This scenario writes into the shared source library, and
                // a run leaves that library seeded into every later shard — a source nobody expected
                // is the shape of failure this suite has already spent an evening on
                // ({@code entitystudio-env-traps}: do not leave things in runs/client).
                .step("take the obj back out of the library", ctx -> {
                    var source = (SourceModel) ctx.get(OBJ_SOURCE);
                    SourceCache.remove(source);
                    new File(SourceCache.sourcesDir(), "es_prop.mtl").delete();
                });

        s.settleMs(400)
                .step(
                        "author a prop with no skeleton",
                        ctx -> ctx.log("prefab " + ctx.put(EsFixtures.PROP_PREFAB, EsFixtures.createPropPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SPECTATOR).server("lift the camera off the ground", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY() + 20, player.getZ(), 0f, 0f);
        });

        s.server("spawn one prop", sc -> {
                    ResourceLocation prefab = sc.get(EsFixtures.PROP_PREFAB);
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .timeoutMs(20_000)
                .waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .settleMs(600);

        s.step("start counting from here", ctx -> RenderPaths.resetTotals()).settleMs(400);

        // ⚠️ Everything below reads the counters as a DIFFERENCE, or as a global invariant — never
        // as "the scene contains only my subject". Scenarios share a client inside a shard, so a
        // character another scenario left standing is drawn in these frames too, and an assertion
        // like "nothing was deformed this frame" is about that client rather than about this prop.
        // It passed alone and failed in a shard, which is the tell.
        s.group("a prop is rigid geometry on the GPU", g -> g.check("it was drawn, and as rigid geometry", ctx -> {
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
                            ctx.log("meshes resident = " + MeshRenderCache.size() + ", " + MeshRenderCache.gpuBytes()
                                    + " bytes");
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
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    for (int i = 1; i < CROWD; i++) {
                        sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
                    }
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .settleMs(1200);

        s.settleMs(400);

        s.group("a crowd of identical props costs one more draw, not " + CROWD, g -> g.check(
                                "every copy is drawn, and as rigid geometry", ctx -> {
                                    int grew = RenderPaths.lastFrame(RenderPath.RIGID) - (int) ctx.get(RIGID_BEFORE);
                                    ctx.log("rigid sections per frame grew by " + grew + " for " + (CROWD - 1)
                                            + " more props");
                                    // one section each, and a copy or two may be culled while the camera settles
                                    return grew >= CROWD - 3;
                                })
                        .check("while the draw calls barely moved", ctx -> {
                            int grew = RenderPaths.drawCallsLastFrame() - (int) ctx.get(CALLS_BEFORE);
                            ctx.log("draw calls per frame grew by " + grew + " (an unbatched path would grow by "
                                    + (CROWD - 1) + ")");
                            // A difference rather than an absolute: whatever else the shard is drawing was
                            // being drawn before the crowd arrived too, so it cancels. This is the whole
                            // claim of instancing, and it is the only form of it a shared client can make.
                            return grew <= 2;
                        })
                        .check("and one copy of the geometry serves all of them", ctx -> {
                            long grew = MeshRenderCache.gpuBytes() - (long) ctx.get(BYTES_BEFORE);
                            ctx.log("resident mesh bytes grew by " + grew + " for " + (CROWD - 1) + " more props ("
                                    + MeshRenderCache.size() + " meshes resident)");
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
                })
                .settleMs(600);

        s.group("with instancing off, every copy costs its own call", g -> g.check(
                                "the draw calls grew with the crowd", ctx -> {
                                    int grew = RenderPaths.drawCallsLastFrame() - (int) ctx.get(CALLS_BEFORE);
                                    ctx.log("draw calls per frame grew by " + grew
                                            + " (batched, the same crowd grew by at most 2)");
                                    return grew >= CROWD - 3;
                                })
                        .check(
                                "and they are still rigid geometry, not a CPU fallback",
                                ctx -> RenderPaths.total(RenderPath.CPU) == 0))
                .screenshot("82_static_crowd_unbatched");

        s.step("and back on", ctx -> forEachProp(ctx, r -> r.setGpuInstancing(true)));

        // --------------------------------------------------------------- depth sorting
        //
        // ⚠️ On a TRANSLUCENT, TWO-SIDED cube and nothing else. Opaque geometry is settled by the
        // depth buffer, and a culled convex shape never shows two of its own surfaces through each
        // other — on either of those, a correct sort and no sort are the same picture, and a test
        // over them would pass with the feature deleted.

        EsUiTest.clearSubjects(s);
        s.step(
                        "author a see-through prop",
                        ctx -> ctx.put(EsFixtures.GLASS_PROP_PREFAB, EsFixtures.createGlassPropPrefab()))
                .server("spawn it", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es spawn " + sc.get(EsFixtures.GLASS_PROP_PREFAB)))
                .timeoutMs(20_000)
                .waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .settleMs(800);

        s.group(
                "sorting is off by default and costs nothing",
                g -> g.check("no subject holds a sorted copy", ctx -> {
                    ctx.log("sorted copies resident = " + SortedMeshes.size());
                    return SortedMeshes.size() == 0;
                }));

        s.step("turn depth sorting on", ctx -> {
                    int changed = forEachProp(ctx, r -> r.setSortMode(MeshSortMode.DISTANCE));
                    ctx.require("found the prop to change", changed > 0);
                    RenderPaths.resetTotals();
                })
                .settleMs(800);

        s.group("a sorted prop keeps its own triangle order", g -> g.check("it took a sorted copy", ctx -> {
                            ctx.log("sorted copies resident = " + SortedMeshes.size());
                            return SortedMeshes.size() > 0;
                        })
                        .check("and left the instanced batch to do it", ctx -> {
                            // the whole reason the two settings cannot both be honoured: an instanced draw
                            // shares one index buffer and this subject needs its own
                            ctx.log("paths: " + RenderPaths.summary());
                            return RenderPaths.total(RenderPath.RIGID) > 0 && RenderPaths.total(RenderPath.CPU) == 0;
                        })
                        // ⚠️ The order it sorted FROM, not just that it sorted: the sort key is the camera
                        // in the prop's own space, and a transform that dropped the rotation or used world
                        // coordinates would still produce a buffer, still draw, and still be wrong. This is
                        // the cheapest thing that can tell those apart.
                        .check("from somewhere, in the prop's own space", ctx -> {
                            var from = sortedFromAnyProp(ctx);
                            ctx.log("sorted from model-space " + from);
                            return from != null && from.isFinite();
                        }))
                .screenshot("83_sorted_prop");

        s.step("remember where it sorted from", ctx -> ctx.put(SORTED_FROM, sortedFromAnyProp(ctx)));
        // ⚠️ BACKWARDS ALONG THE VIEW, not sideways. The prop is spawned in front of the player and
        // a teleport that keeps the yaw but moves across it puts the prop out of shot — it then
        // stops being drawn, stops asking for a sorted order, and the check reads the stale one and
        // fails for a reason that has nothing to do with sorting. Which is what the first version
        // of this step did.
        s.server("back the camera away from it", sc -> {
                    var player = sc.player();
                    var facing = Vec3.directionFromRotation(0f, player.getYRot());
                    player.connection.teleport(
                            player.getX() - facing.x * 5,
                            player.getY(),
                            player.getZ() - facing.z * 5,
                            player.getYRot(),
                            player.getXRot());
                })
                .settleMs(800);

        s.group("moving the camera re-sorts it", g -> g.check("it is still on screen to be sorted", ctx -> {
                    ctx.log("rigid sections last frame = " + RenderPaths.lastFrame(RenderPath.RIGID));
                    return RenderPaths.lastFrame(RenderPath.RIGID) > 0;
                })
                .check("and the order was rebuilt from the new viewpoint", ctx -> {
                    var from = sortedFromAnyProp(ctx);
                    ctx.log("now sorted from " + from + " (was " + ctx.get(SORTED_FROM) + ")");
                    return from != null && !from.equals(ctx.get(SORTED_FROM));
                }));

        s.step("turn it back off", ctx -> forEachProp(ctx, r -> r.setSortMode(MeshSortMode.NONE)));

        // --------------------------------------------------------------- what cannot batch waits for the batch
        //
        // A section that cannot join a group and blends is drawn by the flush, after the opaque groups, where it was
        // queued (doc 79 §6.3). Drawn when it was reached, the pane went out before the box under it: writing depth,
        // it hid the box; not writing it, the box was painted over it. Only the picture tells, so the picture is read:
        // the box alone first, which is what proves the camera is on it.

        EsUiTest.clearSubjects(s);
        s.step(
                        "author a red box under a half see-through pane, the pane first",
                        ctx -> ctx.put(EsFixtures.GLASS_OVER_BOX_PREFAB, EsFixtures.createGlassOverBoxPrefab()))
                .server("spawn it", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(source, "es spawn " + sc.get(EsFixtures.GLASS_OVER_BOX_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .timeoutMs(20_000)
                .waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .settleMs(400);
        // straight down from above the pane: eye height is 1.62
        EsUiTest.frameSubject(s, 0, 8 - 1.62, 0, 0f, 90f);
        // The pane is an opaque shader its material makes blend, and such a pass writes no depth (DrawMaterial
        // #depthWrite): written, it stood in for the box in everything reading depth after it — the water behind it, a
        // deferred light. Read mid-frame, once the level's entities are drawn: by the end of the frame the hand and the
        // GUI have cleared it.
        float[] depthAtMiddle = {Float.NaN};
        Consumer<RenderLevelStageEvent> depthProbe = event -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
                depthAtMiddle[0] = depthAtMiddle();
            }
        };
        s.teardown("stop reading the depth", ctx -> {
            NeoForge.EVENT_BUS.unregister(depthProbe);
            DrawMaterial.writeDepthForMasks(false);
        });
        s.step(
                        "read the depth mid-frame",
                        ctx -> NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, depthProbe))
                .settleMs(600)
                .step("hide the pane", ctx -> ctx.require("found the pane", setVisible(ctx, "Pane", false)))
                .step("read the box alone", ctx -> ctx.put(BOX_ALONE, WorldUIPixels.pixelAt(0.5, 0.5)))
                .check("the camera is on the red box", ctx -> {
                    int[] box = ctx.get(BOX_ALONE);
                    ctx.log("box alone = " + Arrays.toString(box));
                    return box[0] > box[1] + 40 && box[0] > box[2] + 40;
                })
                .step("keep the box's depth", ctx -> ctx.put(BOX_DEPTH, depthAtMiddle[0]))
                .check("something nearer than the far plane is there", ctx -> {
                    float box = ctx.get(BOX_DEPTH);
                    ctx.log("depth at the middle, the box alone = " + box);
                    return box > 0f && box < 1f;
                })
                .settleMs(600)
                .step("show the pane", ctx -> ctx.require("found the pane", setVisible(ctx, "Pane", true)))
                .check("the box shows through the pane, and the pane over it", StaticMeshScenario::boxThroughPane)
                .screenshot("90_glass_over_box")
                .check("the see-through pane left the box's depth as it was", ctx -> {
                    float box = ctx.get(BOX_DEPTH);
                    ctx.log("with the pane = " + depthAtMiddle[0] + ", the box alone = " + box);
                    return Math.abs(depthAtMiddle[0] - box) < 1e-6f;
                })
                // what proves the probe could have seen it: the same pane made to write, as an editor's picking does
                .settleMs(300)
                .step("make every pass write depth", ctx -> DrawMaterial.writeDepthForMasks(true))
                .check("written, the pane's depth is nearer than the box's", ctx -> {
                    float box = ctx.get(BOX_DEPTH);
                    ctx.log("the pane written = " + depthAtMiddle[0] + ", the box alone = " + box);
                    return depthAtMiddle[0] < box - 1e-5f;
                })
                .step("and back", ctx -> DrawMaterial.writeDepthForMasks(false))
                .step("stop reading the depth", ctx -> NeoForge.EVENT_BUS.unregister(depthProbe));

        // the blue box beside them, in a group of its own after or before the red box's: drawn with the red box's
        // texture, what it adds to the picture would be red
        s.step("remember the frame with the blue box", ctx -> ctx.put(WITH_BLUE, EsUiTest.screenSnapshot()))
                .settleMs(600)
                .step("hide the blue box", ctx -> ctx.require("found the blue box", setVisible(ctx, "BlueBox", false)))
                .check("what the blue box drew was blue", StaticMeshScenario::blueBoxWasBlue)
                .settleMs(600)
                .step("show the blue box", ctx -> ctx.require("found the blue box", setVisible(ctx, "BlueBox", true)));

        // the pane in a group as well: a blended group goes out after every group free to go in any order
        s.settleMs(600)
                .step("let the pane join a group", ctx -> {
                    int[] found = {0};
                    forEachProp(ctx, renderer -> {
                        if ("Pane".equals(renderer.owner().name())) {
                            renderer.setGpuInstancing(true);
                            found[0]++;
                        }
                    });
                    ctx.require("found the pane", found[0] > 0);
                })
                .check("grouped, the box still shows through the pane", StaticMeshScenario::boxThroughPane)
                .screenshot("91_glass_over_box_grouped");

        s.teardown("take the see-through props back out of the library", ctx -> {
            EsFixtures.removeGlassProp(ctx);
            EsFixtures.removeGlassOverBox(ctx);
        });
    }

    /** Shows or hides the object of that name in every subject's tree; false when there was none. */
    private static boolean setVisible(TestContext ctx, String name, boolean visible) {
        int[] found = {0};
        forEachProp(ctx, renderer -> {
            if (name.equals(renderer.owner().name())) {
                renderer.owner().setVisible(visible);
                found[0]++;
            }
        });
        return found[0] > 0;
    }

    /** The level's depth at the middle of the frame, read from the main target while the level is being drawn. */
    private static float depthAtMiddle() {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        int bound = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        float[] depth = new float[1];
        GL11.glReadPixels(main.width / 2, main.height / 2, 1, 1, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, depth);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, bound);
        return depth[0];
    }

    private static boolean boxThroughPane(TestContext ctx) {
        int[] box = ctx.get(BOX_ALONE);
        int[] through = WorldUIPixels.pixelAt(0.5, 0.5);
        ctx.log("through the pane = " + Arrays.toString(through) + ", box alone = " + Arrays.toString(box));
        // still red: the box is under the pane, not hidden by it; and paler: the pane is over it, not painted over by
        // it
        return through[0] > through[1] + 20 && through[1] > box[1] + 20;
    }

    /** Of the pixels hiding the blue box changed, nearly all were blue: what it drew, it drew in its own texture. */
    private static boolean blueBoxWasBlue(TestContext ctx) {
        int[] with = ctx.get(WITH_BLUE);
        int[] without = EsUiTest.screenSnapshot();
        if (with.length != without.length) {
            ctx.log("the frame changed size between the two");
            return false;
        }
        int changed = 0;
        int blue = 0;
        for (int i = 0; i < with.length; i++) {
            if (!PackScenes.differs(with[i], without[i])) {
                continue;
            }
            changed++;
            int p = with[i];
            if (PackScenes.blue(p) > PackScenes.red(p) + 40 && PackScenes.blue(p) > PackScenes.green(p) + 40) {
                blue++;
            }
        }
        ctx.log("hiding the blue box changed " + changed + " pixels, " + blue + " of them blue");
        return changed > BLUE_BOX_PIXELS && blue > changed * 0.9;
    }

    /** Where any spawned prop was last sorted from, in its own model space. */
    @Nullable
    private static Vector3f sortedFromAnyProp(TestContext ctx) {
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
                var from = SortedMeshes.sortedFrom(renderer);
                if (from != null) {
                    return from;
                }
            }
        }
        return null;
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
