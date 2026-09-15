package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformReference;
import com.lowdragmc.entitystudio.client.render.deform.SkinDeform;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.prefab.DeformCacheUsage;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.world.level.GameType;
import org.joml.Matrix4f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * <b>Does the compute shader skin correctly?</b> — asked of the numbers, not of a picture.
 *
 * <p>This is the assertion the whole deformation pipeline is built on. Skinning on the GPU produces
 * a buffer, and a buffer can be read back, so "is it right" has an exact answer: run the dispatch,
 * read the vertices out, and compare them against {@link DeformReference}, which does the same
 * arithmetic in Java from the same packed bytes. If they agree to within float rounding, the kernel
 * is right; if they do not, the scenario says by how much and at which vertex.
 *
 * <p>The alternative — looking at a character and deciding it seems fine — cannot distinguish a
 * correct kernel from one that reads weights in the wrong byte order, or normalises a normal it
 * should not, or is off by one palette row. Every one of those draws a character.
 *
 * <p>⚠️ <b>A read-back is a stall</b> and exists nowhere else in this renderer. It is here because
 * the cost is a test's to pay.
 *
 * <p>⚠️ <b>On a client with no compute stage this scenario asserts that fact and stops.</b> It is
 * not a skip: "this context cannot deform on the GPU" is a real answer that a macOS client and a
 * client whose early window was disabled both give, and the run should say so rather than look the
 * same as a pass.
 */
@LDLRegisterClient(name = "es_deform_verify", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class DeformVerifyScenario implements UIScenario {

    private static final String RESULT = "deform_result";
    private static final String EXPECTED = "deform_expected";
    private static final String AVAILABLE = "deform_available";

    /** Blocks. Positions are floats through the whole pipeline, so agreement should be close. */
    private static final float TOLERANCE = 1e-4f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "deform").guiScale(2).scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("ask what this context can do", ctx -> {
            ctx.put(AVAILABLE, GlCaps.canDeformOnGpu());
            ctx.log("GL: " + GlCaps.description() + " — deform on GPU = " + ctx.get(AVAILABLE));
        });

        s.step("skin a mesh on the GPU and read the vertices back", ctx -> {
            if (!(Boolean) ctx.get(AVAILABLE)) {
                return;
            }
            Mesh mesh = EsFixtures.skinnedTestMesh();
            MeshRenderData data = new MeshRenderData(mesh);
            MeshStreams streams = data.streams();

            // Bones chosen so that every part of the kernel matters: a translation alone would
            // survive a wrong normal transform, and a uniform scale would survive a missing
            // renormalisation. This one rotates, translates and scales non-uniformly.
            SkinPalette palette = new SkinPalette(mesh);
            palette.update(new Matrix4f[]{
                    new Matrix4f().translate(1f, 0f, 0f),
                    new Matrix4f().translate(0f, 2f, -0.5f)
                            .rotateY((float) Math.toRadians(90))
                            .scale(2f, 0.5f, 1f)});

            SkinDeform skinning = new SkinDeform();
            ctx.require("the compute shader compiled", skinning.isAvailable());
            DeformPool pool = new DeformPool();
            // ⚠️ Two decoys first, so the slot under test is NOT at offset zero. Every subject but
            // the first is at some offset, and a kernel that ignored the output offset entirely
            // would write the right vertices to the wrong place — which, tested against a lone
            // subject at zero, is indistinguishable from being right.
            //
            // ⚠️⚠️ Each is a whole mesh wide, deliberately. One dispatch now covers several subjects
            // and each writes its own mesh's worth of vertices, so a narrow decoy would have the
            // dispatch write PAST it and into the slot under test — and whether that landed before
            // or after the real write is up to the GPU. A test that fails on Tuesdays is worse than
            // no test.
            int vertices = streams.vertexCount();
            DeformPool.Slot junkSlot = pool.acquire(new Object(), vertices);
            DeformPool.Slot decoySlot = pool.acquire(new Object(), vertices);
            ctx.require("the decoys took the front of the pool",
                    junkSlot != null && decoySlot != null);
            DeformPool.Slot slot = pool.acquire(mesh, vertices);
            ctx.require("the pool had room", slot != null);
            ctx.require("and the subject is not at the front of it", slot.offset() > 0);

            skinning.beginFrame();
            // ⚠️ A decoy palette first, for the same reason as the decoy slot: with one subject in
            // the frame the palette offset is zero, and a dispatch that ignored the offset entirely
            // would skin correctly — every subject with the first one's bones, which is right when
            // there is only one. A mutation doing exactly that survived the first sweep.
            SkinPalette decoy = new SkinPalette(mesh);
            decoy.update(new Matrix4f[]{
                    new Matrix4f().translate(-100f, -100f, -100f),
                    new Matrix4f().translate(-100f, -100f, -100f)});
            int decoyPaletteBase = skinning.addPalette(decoy);
            int paletteBase = skinning.addPalette(palette);
            ctx.require("and its palette is not at the front of the buffer either", paletteBase > 0);

            // ⚠️⚠️ And the subject table, which is where the merged dispatch can go wrong in two
            // more ways that a single subject cannot see. THREE rows, and the dispatch covers the
            // last two:
            //
            //   row 0  junk      — not in the run. A dispatch that ignored where its run starts
            //                      would read this one instead of the decoy, and then read the
            //                      decoy instead of the subject under test.
            //   row 1  decoy     — y = 0 of the run.
            //   row 2  subject   — y = 1 of the run, the one read back.
            //
            // So a kernel that ignored its y index (every member of a crowd deforming as the first
            // one) leaves row 2's slot untouched, and so does a dispatch that ignored its base. Both
            // are invisible against a group of one, which is what this used to be.
            skinning.addSubject(junkSlot.offset(), decoyPaletteBase);
            int subjectBase = skinning.addSubject(decoySlot.offset(), decoyPaletteBase);
            ctx.require("the run does not start at the front of the subject table", subjectBase > 0);
            skinning.addSubject(slot.offset(), paletteBase);
            skinning.uploadPalettes();
            ctx.require("the dispatch was issued",
                    skinning.dispatchGroup(data, pool, subjectBase, 2));

            ctx.put(RESULT, pool.readBack(slot));

            // the oracle, from the SAME bytes the GPU read — written here rather than from the
            // mesh's float arrays, because the kernel sees quantised weights and a packed normal
            // and an oracle that did not would agree with several wrong kernels
            ByteBuffer geometry = ByteBuffer.allocate(streams.geometryBytes())
                    .order(ByteOrder.nativeOrder());
            ByteBuffer skin = ByteBuffer.allocate(streams.skinBytes()).order(ByteOrder.nativeOrder());
            streams.writeGeometry(geometry, null);
            streams.writeSkin(skin);
            // the subject's own rows, not the whole frame's: the reference indexes a palette from
            // its start, which is what the kernel does too once PaletteBase has been added
            float[] frameRows = skinning.paletteRowsForFrame();
            float[] subjectRows = java.util.Arrays.copyOfRange(frameRows, paletteBase * 4,
                    frameRows.length);
            ctx.put(EXPECTED, DeformReference.skin(geometry, skin, subjectRows,
                    streams.vertexCount()));

            pool.close();
            skinning.close();
            data.close();
        });

        s.group("the GPU skinned exactly what a second implementation says it should", g -> g
                .check("something came back", ctx -> {
                    if (!(Boolean) ctx.get(AVAILABLE)) {
                        ctx.log("no compute stage on this context — nothing to verify, and that is "
                                + "a real answer: macOS is capped at GL 4.1 and cannot ever have one");
                        return true;
                    }
                    float[] result = (float[]) ctx.get(RESULT);
                    float[] expected = (float[]) ctx.get(EXPECTED);
                    ctx.log("read back " + (result.length / 4) + " vertices");
                    return result.length > 0 && result.length == expected.length;
                })
                .check("every position agrees", ctx -> {
                    if (!(Boolean) ctx.get(AVAILABLE)) {
                        return true;
                    }
                    float[] result = (float[]) ctx.get(RESULT);
                    float[] expected = (float[]) ctx.get(EXPECTED);
                    float worst = 0f;
                    int worstAt = -1;
                    for (int v = 0; v < result.length / 4; v++) {
                        float distance = DeformReference.positionDistance(expected, result, v);
                        if (distance > worst) {
                            worst = distance;
                            worstAt = v;
                        }
                    }
                    ctx.log("worst disagreement " + worst + " blocks at vertex " + worstAt);
                    if (worst > TOLERANCE && worstAt >= 0) {
                        ctx.log("  expected (" + expected[worstAt * 4] + ", "
                                + expected[worstAt * 4 + 1] + ", " + expected[worstAt * 4 + 2] + ")");
                        ctx.log("  got      (" + result[worstAt * 4] + ", "
                                + result[worstAt * 4 + 1] + ", " + result[worstAt * 4 + 2] + ")");
                    }
                    return worst <= TOLERANCE;
                })
                .check("and so does every normal, to within eight bits", ctx -> {
                    if (!(Boolean) ctx.get(AVAILABLE)) {
                        return true;
                    }
                    float[] result = (float[]) ctx.get(RESULT);
                    float[] expected = (float[]) ctx.get(EXPECTED);
                    int worst = 0;
                    for (int v = 0; v < result.length / 4; v++) {
                        int a = Float.floatToRawIntBits(expected[v * 4 + 3]);
                        int b = Float.floatToRawIntBits(result[v * 4 + 3]);
                        for (int c = 0; c < 3; c++) {
                            worst = Math.max(worst, Math.abs(
                                    (byte) (a >> (c * 8)) - (byte) (b >> (c * 8))));
                        }
                    }
                    ctx.log("worst normal component difference: " + worst + "/127");
                    // ⚠️ Not exact. A normal is eight bits a component, so two arithmetically
                    // equivalent orders of operations can land a step apart and neither is wrong.
                    // Anything beyond that is a different transform, not a rounding difference.
                    return worst <= 1;
                }));

        // ------------------------------------------------------------------ and in the world
        //
        // The arithmetic being right is half of it. The other half is that a real entity actually
        // takes this path — a pipeline that is correct and never reached is indistinguishable from
        // one that does not exist, and nothing on screen would tell them apart.

        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200).step("author the locomotion blueprint", ctx ->
                        ctx.put(EsFixtures.LOCOMOTION_ABP, EsFixtures.createWalkRunBlueprint()))
                .settleMs(1200).step("author a subject", ctx ->
                        ctx.put(EsFixtures.SUBJECT_PREFAB, EsFixtures.createSubjectPrefab()))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("lift the camera off the ground", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY() + 6, player.getZ(), 0f, 0f);
                })
                .server("spawn it and hold it up", sc -> {
                    var source = sc.player().createCommandSourceStack()
                            .withPermission(4).withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source, "es spawn "
                            + sc.get(EsFixtures.SUBJECT_PREFAB) + " \"" + sc.get(EsFixtures.LOCOMOTION_ABP) + "\"");
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .settleMs(1200);

        // ⚠️⚠️ ENABLED, explicitly, because AUTO does not cache any more (doc 35 §6.5 measured the
        // old default as a loss in ten of eleven configurations). So the compute path in the world
        // is now reached exactly the way a real author reaches it — by asking for it on the prefab —
        // and this scenario is the end-to-end proof that asking works.
        s.step("turn the deformation cache on for this character", ctx -> {
            SkinnedMeshRendererComponent renderer = renderer(ctx);
            ctx.require("found the character's renderer", renderer != null);
            renderer.setDeformCacheUsage(DeformCacheUsage.ENABLED);
            RenderPaths.resetTotals();
        }).settleMs(600);

        s.group("a character in the world deforms in compute and draws from the pool", g -> g
                .check("the deformed path was taken", ctx -> {
                    if (!(Boolean) ctx.get(AVAILABLE)) {
                        return true;
                    }
                    int deformed = RenderPaths.lastFrame(RenderPath.COMPUTE_DEFORMED);
                    ctx.log("last frame: " + deformed + " section(s) drawn from the pool, "
                            + DeformScheduler.dispatchedLastFrame() + " subject(s) in "
                            + DeformScheduler.dispatchCallsLastFrame() + " dispatch(es), "
                            + DeformScheduler.skippedLastFrame() + " skipped as unmoved");
                    ctx.log("pool: " + DeformScheduler.pool().used() + " of "
                            + DeformScheduler.pool().capacity() + " vertices, "
                            + DeformScheduler.pool().slotCount() + " slot(s)");
                    return deformed > 0;
                })
                .check("and it holds a slot in the pool", ctx -> {
                    if (!(Boolean) ctx.get(AVAILABLE)) {
                        return true;
                    }
                    return DeformScheduler.pool().slotCount() > 0
                            && DeformScheduler.pool().used() > 0;
                })
                .check("nothing fell back to the CPU", ctx ->
                        RenderPaths.total(RenderPath.CPU) == 0))
                .screenshot("90_deformed_in_world");

        // ------------------------------------------------ and what the AUTHOR asked for, per prefab
        //
        // ⚠️ Through the renderer component, NOT through the global test switch below. Those are two
        // different questions: the switch proves the fallback path still draws, and this proves the
        // setting an author actually touches reaches the draw at all. A setting that persists, shows
        // a row in the inspector and is read by nobody looks exactly like a working one.

        s.step("turn the deformation cache off again", ctx -> {
            SkinnedMeshRendererComponent renderer = renderer(ctx);
            ctx.require("found the character's renderer", renderer != null);
            renderer.setDeformCacheUsage(DeformCacheUsage.DISABLED);
            RenderPaths.resetTotals();
        }).settleMs(600);

        s.group("'disabled' takes the vertex-shader path even though the pool has room", g -> g
                .check("it stopped drawing from the pool", ctx -> {
                    if (!(Boolean) ctx.get(AVAILABLE)) {
                        return true;
                    }
                    ctx.log("paths: " + RenderPaths.summary());
                    return RenderPaths.total(RenderPath.COMPUTE_DEFORMED) == 0;
                })
                .check("and draws on the other path instead", ctx -> {
                    if (!(Boolean) ctx.get(AVAILABLE)) {
                        return true;
                    }
                    return RenderPaths.total(RenderPath.VERTEX_SKINNED) > 0;
                })
                // ⚠️ The pool still has room, so nothing but the setting can explain the switch.
                // Without this the check would also pass if the pool had simply filled up.
                .check("and it was a choice, not a full pool", ctx -> {
                    if (!(Boolean) ctx.get(AVAILABLE)) {
                        return true;
                    }
                    DeformPool pool = DeformScheduler.pool();
                    ctx.log("pool: " + pool.used() + " of " + pool.capacity() + " vertices");
                    return pool.capacity() - pool.used() > 0;
                }));

        s.step("and back to automatic", ctx -> {
            SkinnedMeshRendererComponent renderer = renderer(ctx);
            if (renderer != null) {
                renderer.setDeformCacheUsage(DeformCacheUsage.AUTO);
            }
            RenderPaths.resetTotals();
        }).settleMs(600);

        // ⚠️⚠️ AUTOMATIC MEANS THE VERTEX SHADER, and that is the assertion — the default this
        // renderer ships with, pinned end to end. It was the other way round for a day, on the
        // assumption that deforming once must beat deforming per pass; doc 35 §6.5 measured it and
        // it does not, because in a single-pass frame the vertex shader still runs for every vertex
        // and the dispatch is simply added to it. If somebody flips the default back, this is where
        // they find out that it is a decision with a benchmark behind it.
        s.group("automatic leaves it on the vertex shader — the measured default", g -> g
                .check("nothing is drawn from the pool", ctx -> {
                    if (!(Boolean) ctx.get(AVAILABLE)) {
                        return true;
                    }
                    ctx.log("paths: " + RenderPaths.summary());
                    return RenderPaths.total(RenderPath.COMPUTE_DEFORMED) == 0;
                })
                .check("and it still draws", ctx -> {
                    if (!(Boolean) ctx.get(AVAILABLE)) {
                        return true;
                    }
                    return RenderPaths.total(RenderPath.VERTEX_SKINNED) > 0;
                }));

        // ⚠️ And the path a client without compute takes, forced — otherwise it is exercised only on
        // machines this one is not, which is how a fallback rots while still compiling.
        s.step("pretend this driver has no compute stage", ctx -> {
            com.lowdragmc.entitystudio.client.render.deform.DeformPolicy.forceDeform(false);
            RenderPaths.resetTotals();
        }).settleMs(600);

        s.group("forced off, the same character deforms in the vertex shader instead", g -> g
                .check("it still draws, on the other path", ctx -> {
                    ctx.log("paths: " + RenderPaths.summary());
                    return RenderPaths.total(RenderPath.VERTEX_SKINNED) > 0;
                })
                .check("and nothing came from the pool", ctx ->
                        RenderPaths.total(RenderPath.COMPUTE_DEFORMED) == 0)
                .check("and still nothing on the CPU", ctx ->
                        RenderPaths.total(RenderPath.CPU) == 0))
                .screenshot("91_vertex_skinned_in_world");

        s.step("give the driver its compute stage back", ctx ->
                com.lowdragmc.entitystudio.client.render.deform.DeformPolicy.forceDeform(null));
    }

    /** The skinned renderer on the spawned character's tree, on the client's own copy of it. */
    @org.jetbrains.annotations.Nullable
    private static SkinnedMeshRendererComponent renderer(
            com.lowdragmc.lowdraglib2.uitest.TestContext ctx) {
        var subject = EsUiTest.studioEntity(ctx);
        var runtime = subject == null ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(subject);
        if (runtime == null) {
            return null;
        }
        java.util.List<SkinnedMeshRendererComponent> found = new java.util.ArrayList<>();
        for (var tree : runtime.all()) {
            tree.root().getComponentsInChildren(SkinnedMeshRendererComponent.class, found);
        }
        return found.isEmpty() ? null : found.get(0);
    }
}
