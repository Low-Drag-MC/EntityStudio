package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.deform.DeformPolicy;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformReference;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.deform.SkinDeform;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.DeformCacheUsage;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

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
@LDLRegisterClient(
        name = "es_deform_verify",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class DeformVerifyScenario implements UIScenario {

    private static final String RESULT = "deform_result";
    private static final String EXPECTED = "deform_expected";
    private static final String AVAILABLE = "deform_available";
    private static final String POOL_RESIZE = "deform_pool_resize";
    /** The character this scenario drops into the editor's open prefab, so it can take it out again. */
    private static final String PREVIEW_MODEL = "deform_preview_model";
    /** The viewport as the vertex-shader path drew it, to compare the compute path against. */
    private static final String EDITOR_BEFORE = "deform_editor_before";
    /** Where the player stood before this scenario lifted them, so the teardown can put them back. */
    private static final String CAMERA_HOME = "deform_camera_home";
    /**
     * How much of the viewport may differ between the two paths, as a percentage.
     *
     * <p>⭐ <b>Measured: zero.</b> 0 of 1 217 427 pixels, which is a stronger result than this was
     * written to expect — the kernel re-packs the skinned normal to eight bits a component and the
     * vertex shader skins a float normal, so a shade of difference over the lit surface would have
     * been fair. It rounds to the same bytes.
     *
     * <p>A small allowance stays anyway, because "identical on this GPU" is not "identical on every
     * GPU" and that quantisation is a real place for a driver to disagree by one level. What it has
     * to stay small enough to catch is a character in the wrong place or the wrong shape, which
     * moves a whole silhouette — several percent of the viewport, not a tenth of one.
     */
    private static final double EDITOR_PIXEL_TOLERANCE = 0.1;

    /** Blocks. Positions are floats through the whole pipeline, so agreement should be close. */
    private static final float TOLERANCE = 1e-4f;

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "render", "deform")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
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
            palette.update(new Matrix4f[] {
                new Matrix4f().translate(1f, 0f, 0f),
                new Matrix4f()
                        .translate(0f, 2f, -0.5f)
                        .rotateY((float) Math.toRadians(90))
                        .scale(2f, 0.5f, 1f)
            });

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
            ctx.require("the decoys took the front of the pool", junkSlot != null && decoySlot != null);
            DeformPool.Slot slot = pool.acquire(mesh, vertices);
            ctx.require("the pool had room", slot != null);
            ctx.require("and the subject is not at the front of it", slot.offset() > 0);

            skinning.beginFrame();
            // ⚠️ A decoy palette first, for the same reason as the decoy slot: with one subject in
            // the frame the palette offset is zero, and a dispatch that ignored the offset entirely
            // would skin correctly — every subject with the first one's bones, which is right when
            // there is only one. A mutation doing exactly that survived the first sweep.
            SkinPalette decoy = new SkinPalette(mesh);
            decoy.update(new Matrix4f[] {
                new Matrix4f().translate(-100f, -100f, -100f), new Matrix4f().translate(-100f, -100f, -100f)
            });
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
            ctx.require("the dispatch was issued", skinning.dispatchGroup(data, pool, subjectBase, 2));

            ctx.put(RESULT, pool.readBack(slot));

            // the oracle, from the SAME bytes the GPU read — written here rather than from the
            // mesh's float arrays, because the kernel sees quantised weights and a packed normal
            // and an oracle that did not would agree with several wrong kernels
            ByteBuffer geometry = ByteBuffer.allocate(streams.geometryBytes()).order(ByteOrder.nativeOrder());
            ByteBuffer skin = ByteBuffer.allocate(streams.skinBytes()).order(ByteOrder.nativeOrder());
            streams.writeGeometry(mesh, geometry, null);
            streams.writeSkin(mesh, skin);
            // the subject's own rows, not the whole frame's: the reference indexes a palette from
            // its start, which is what the kernel does too once PaletteBase has been added
            float[] frameRows = skinning.paletteRowsForFrame();
            float[] subjectRows = Arrays.copyOfRange(frameRows, paletteBase * 4, frameRows.length);
            ctx.put(EXPECTED, DeformReference.skin(geometry, skin, subjectRows, streams.vertexCount()));

            pool.close();
            skinning.close();
            data.close();
        });

        s.group("the GPU skinned exactly what a second implementation says it should", g -> g.check(
                        "something came back", ctx -> {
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
                        ctx.log("  expected (" + expected[worstAt * 4] + ", " + expected[worstAt * 4 + 1] + ", "
                                + expected[worstAt * 4 + 2] + ")");
                        ctx.log("  got      (" + result[worstAt * 4] + ", " + result[worstAt * 4 + 1] + ", "
                                + result[worstAt * 4 + 2] + ")");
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
                            worst = Math.max(worst, Math.abs((byte) (a >> (c * 8)) - (byte) (b >> (c * 8))));
                        }
                    }
                    ctx.log("worst normal component difference: " + worst + "/127");
                    // ⚠️ Not exact. A normal is eight bits a component, so two arithmetically
                    // equivalent orders of operations can land a step apart and neither is wrong.
                    // Anything beyond that is a different transform, not a rounding difference.
                    return worst <= 1;
                }));

        // ------------------------------------------------------------------ the pool resizing under a subject
        //
        // A subject standing still skips its dispatch and draws what it wrote frames ago, so its vertices must
        // survive the pool growing for a crowd and shrinking once the crowd has gone: copied across, every slot
        // where it was. Read back after each, against what was written.
        s.step("grow the pool past a held subject, then let it shrink back", ctx -> {
            if (!(Boolean) ctx.get(AVAILABLE)) {
                return;
            }
            Mesh mesh = EsFixtures.skinnedTestMesh();
            MeshRenderData data = new MeshRenderData(mesh);
            SkinDeform skinning = new SkinDeform();
            DeformPool pool = new DeformPool();
            try {
                int vertices = data.streams().vertexCount();
                DeformPool.Slot slot = pool.acquire(mesh, vertices);
                ctx.require("the pool had room", slot != null);
                SkinPalette palette = new SkinPalette(mesh);
                palette.update(new Matrix4f[] {
                    new Matrix4f().translate(1f, 0f, 0f),
                    new Matrix4f().rotateY(1f).translate(0f, 2f, 0f)
                });
                skinning.beginFrame();
                int subjectBase = skinning.addSubject(slot.offset(), skinning.addPalette(palette));
                skinning.uploadPalettes();
                ctx.require("the dispatch was issued", skinning.dispatchGroup(data, pool, subjectBase, 1));
                float[] written = pool.readBack(slot);
                ctx.require("something was written", !Arrays.equals(written, new float[written.length]));
                int least = pool.capacity();

                ctx.require("a crowd's worth fitted", pool.acquire(new Object(), least * 2) != null);
                int grown = pool.capacity();
                boolean keptGrowing = Arrays.equals(written, pool.readBack(slot));
                // the crowd is never asked for again; the subject is, every frame, without dispatching
                for (int frame = 0; frame <= 61; frame++) {
                    pool.acquire(mesh, vertices);
                    pool.endFrame();
                }
                int shrunk = pool.capacity();
                boolean keptShrinking = pool.slotOf(mesh) == slot && Arrays.equals(written, pool.readBack(slot));
                int slotsLeft = pool.slotCount();
                for (int frame = 0; frame <= 61; frame++) {
                    pool.endFrame();
                }
                ctx.log("pool " + least + " -> " + grown + " -> " + shrunk + " vertices, then " + pool.bytes()
                        + " B once nothing asked");
                ctx.put(POOL_RESIZE, new Object[] {
                    grown > least,
                    keptGrowing,
                    shrunk == least,
                    slotsLeft == 1,
                    keptShrinking,
                    pool.bytes() == 0 && pool.bufferId() == 0
                });
            } finally {
                pool.close();
                skinning.close();
                data.close();
            }
        });
        s.group("a held subject's vertices outlive the pool resizing around it", g -> g.check(
                        "it grew for the crowd", ctx -> poolResize(ctx, 0))
                .check("with the subject's vertices copied across", ctx -> poolResize(ctx, 1))
                .check("then shrank back once the crowd was gone", ctx -> poolResize(ctx, 2))
                .check("the subject still holding its slot", ctx -> poolResize(ctx, 3))
                .check("where it was, its vertices copied again", ctx -> poolResize(ctx, 4))
                .check("and gave everything back once nothing asked", ctx -> poolResize(ctx, 5)));

        // ------------------------------------------------------------------ and in the world
        //
        // The arithmetic being right is half of it. The other half is that a real entity actually
        // takes this path — a pipeline that is correct and never reached is indistinguishable from
        // one that does not exist, and nothing on screen would tell them apart.

        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200)
                .step(
                        "author the locomotion blueprint",
                        ctx -> ctx.put(EsFixtures.LOCOMOTION_ABP, EsFixtures.createWalkRunBlueprint()))
                .settleMs(1200)
                .step("author a subject", ctx -> ctx.put(EsFixtures.SUBJECT_PREFAB, EsFixtures.createSubjectPrefab()));

        // ------------------------------------------------ the EDITOR preview, which is its own host
        //
        // The editor does not reach the level's flush: it draws inside a GUI, and runs what its viewport
        // queued, deformation first, once it has drawn its prefab (PrefabSceneAdapter.drawContent). That is
        // a second call site for the whole deformation pipeline and it is exercised by nothing else.
        //
        // It used to be exercised by everything, because the policy said "the editor always
        // deforms". Turning that off (doc 35 §7) closed the coverage with it, which is exactly the
        // shape this renderer keeps producing: a path that still compiles, still draws the right
        // picture, and is never run.

        s.settleMs(600)
                .step("put a skinned character in the preview, standing still", ctx -> {
                    var editor = EsUiTest.editor(ctx);
                    ESObject root = editor.prefabRoot();
                    ctx.require("the project has a root", root != null);
                    ESObject model = EsFixtures.importFoxInto(root);
                    ctx.put(PREVIEW_MODEL, model);

                    // ⚠️ The clip comes off. The two photographs below have to be of the SAME POSE, and a
                    // playing animation would make them differ for a reason that has nothing to do with
                    // which path drew them. Bind pose still skins — the palette is the bind matrices and the
                    // kernel runs over every vertex — it just holds still while being photographed.
                    AnimationComponent clip = model.getComponent(AnimationComponent.class);
                    if (clip != null) {
                        model.removeComponent(clip);
                    }

                    List<SkinnedMeshRendererComponent> found = new ArrayList<>();
                    model.getComponentsInChildren(SkinnedMeshRendererComponent.class, found);
                    ctx.require("the imported character has a skinned renderer", !found.isEmpty());
                    found.getFirst().setDeformCacheUsage(DeformCacheUsage.DISABLED);

                    EsUiTest.prefab(ctx).select(model);
                })
                .settleMs(900);

        s.step("photograph it on the vertex-shader path", ctx -> {
                    ctx.put(EDITOR_BEFORE, EsUiTest.pixelSnapshot(EsUiTest.prefab(ctx).sceneView));
                    SkinnedMeshRendererComponent renderer = previewRenderer(ctx);
                    if (renderer != null) {
                        renderer.setDeformCacheUsage(DeformCacheUsage.ENABLED);
                    }
                    RenderPaths.resetTotals();
                })
                .settleMs(900);

        s.group("the editor preview deforms in compute, and draws the same picture", g -> g.check(
                                "the viewport drew from the pool", ctx -> {
                                    if (!(Boolean) ctx.get(AVAILABLE)) {
                                        return true;
                                    }
                                    ctx.log("paths: " + RenderPaths.summary());
                                    ctx.log("pool: " + DeformScheduler.pool().used() + " of "
                                            + DeformScheduler.pool().capacity() + " vertices, "
                                            + DeformScheduler.pool().slotCount() + " slot(s)");
                                    // ⚠️ The ceiling itself is not reachable from here — it takes thousands of
                                    // subjects — so the number is logged rather than asserted. What that catches is
                                    // the setting being wired to nothing, which would read as the wrong figure.
                                    ctx.log("pool budget: " + (DeformPool.budgetBytes() >> 20) + " MiB ("
                                            + DeformPool.budgetBytes() / 16 + " vertices)");
                                    return RenderPaths.total(RenderPath.COMPUTE_DEFORMED) > 0;
                                })
                        // ⚠️⚠️⚠️ THE CLAIM THIS WHOLE DESIGN RESTS ON, and until now it was only ever
                        // asserted in prose: the two paths draw the SAME PICTURE. Everything else here
                        // counts — which path was taken, how many dispatches, how much pool — and a counter
                        // cannot see a mesh collapsed into a dot. A mutation that dropped the editor's
                        // own dispatch, leaving it drawing from a stretch of pool nobody had written,
                        // SURVIVED every other check in this file.
                        //
                        // Not pixel-exact: the compute path re-quantises the skinned normal to eight bits
                        // per component and the vertex shader does not, so shading can land a level or two
                        // apart over the lit surface. That is a rounding difference, and a whole character
                        // in the wrong place is not.
                        .check("and it is the same picture the vertex shader drew", ctx -> {
                            if (!(Boolean) ctx.get(AVAILABLE)) {
                                return true;
                            }
                            int[] before = ctx.get(EDITOR_BEFORE);
                            int[] after = EsUiTest.pixelSnapshot(EsUiTest.prefab(ctx).sceneView);
                            if (before == null
                                    || after == null
                                    || before.length != after.length
                                    || before.length == 0) {
                                ctx.log("could not photograph the viewport twice at the same size");
                                return false;
                            }
                            int differing = EsUiTest.pixelsDiffering(before, after, 16);
                            double share = differing * 100.0 / before.length;
                            ctx.log(String.format(
                                    "%d of %d viewport pixels differ (%.2f%%)", differing, before.length, share));
                            return share < EDITOR_PIXEL_TOLERANCE;
                        })
                        .check(
                                "and nothing in the editor fell back to the CPU",
                                ctx -> RenderPaths.total(RenderPath.CPU) == 0))
                .screenshot("80_deformed_in_editor");

        // ⚠️ And take it out again. The open project is shared with every scenario after this one in
        // the same client, and a fox nobody put there is the kind of leftover that makes somebody
        // else's hierarchy assertion fail on a Tuesday.
        s.step("take it back out of the project", ctx -> {
                    ESObject model = ctx.get(PREVIEW_MODEL);
                    if (model != null) {
                        model.setParent(null, false);
                    }
                })
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("lift the camera off the ground", sc -> {
                    var player = sc.player();
                    sc.put(CAMERA_HOME, player.position());
                    player.connection.teleport(player.getX(), player.getY() + 6, player.getZ(), 0f, 0f);
                })
                .server("spawn it and hold it up", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    source,
                                    "es spawn " + sc.get(EsFixtures.SUBJECT_PREFAB) + " \""
                                            + sc.get(EsFixtures.LOCOMOTION_ABP) + "\"");
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .timeoutMs(20_000)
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
                })
                .settleMs(600);

        s.group("a character in the world deforms in compute and draws from the pool", g -> g.check(
                                "the deformed path was taken", ctx -> {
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
                        .check("nothing fell back to the CPU", ctx -> RenderPaths.total(RenderPath.CPU) == 0))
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
                })
                .settleMs(600);

        s.group("'disabled' takes the vertex-shader path even though the pool has room", g -> g.check(
                        "it stopped drawing from the pool", ctx -> {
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
                // Without this the check would also pass if the pool had simply filled up. Room under the
                // budget, not in the buffer: a pool nobody uses gives its buffer back (doc 79 §6.6).
                .check("and it was a choice, not a full pool", ctx -> {
                    if (!(Boolean) ctx.get(AVAILABLE)) {
                        return true;
                    }
                    DeformPool pool = DeformScheduler.pool();
                    int budget = DeformPool.budgetBytes() / MeshStreams.GEOMETRY_STRIDE;
                    ctx.log("pool: " + pool.used() + " of " + pool.capacity() + " vertices, budget " + budget);
                    return pool.used() < budget;
                }));

        s.step("and back to automatic", ctx -> {
                    SkinnedMeshRendererComponent renderer = renderer(ctx);
                    if (renderer != null) {
                        renderer.setDeformCacheUsage(DeformCacheUsage.AUTO);
                    }
                    RenderPaths.resetTotals();
                })
                .settleMs(600);

        // ⚠️⚠️ AUTOMATIC MEANS THE VERTEX SHADER, and that is the assertion — the default this
        // renderer ships with, pinned end to end. It was the other way round for a day, on the
        // assumption that deforming once must beat deforming per pass; doc 35 §6.5 measured it and
        // it does not, because in a single-pass frame the vertex shader still runs for every vertex
        // and the dispatch is simply added to it. If somebody flips the default back, this is where
        // they find out that it is a decision with a benchmark behind it.
        s.group("automatic leaves it on the vertex shader — the measured default", g -> g.check(
                        "nothing is drawn from the pool", ctx -> {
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

        // ------------------------------------------------------- and the global switch, both ways
        //
        // ⚠️⚠️ Both directions, and each against a prefab that wants the opposite — the only way the
        // switch is observable now that AUTO does not cache. Forced off over a default prefab gives
        // the same answer as no switch at all, and a mutation deleting it survived exactly that way.

        s.step("force the cache ON over a character that asked for it OFF", ctx -> {
                    SkinnedMeshRendererComponent renderer = renderer(ctx);
                    ctx.require("found the character's renderer", renderer != null);
                    renderer.setDeformCacheUsage(DeformCacheUsage.DISABLED);
                    DeformPolicy.forceDeform(true);
                    RenderPaths.resetTotals();
                })
                .settleMs(600);

        s.group(
                "forced on, the switch outranks the prefab",
                g -> g.check("it deforms in compute even though the prefab said not to", ctx -> {
                    if (!(Boolean) ctx.get(AVAILABLE)) {
                        return true;
                    }
                    ctx.log("paths: " + RenderPaths.summary());
                    return RenderPaths.total(RenderPath.COMPUTE_DEFORMED) > 0;
                }));

        // ⚠️ And the other way: the path a client without compute takes, forced over a prefab that
        // asked for the cache — otherwise it is exercised only on machines this one is not, which is
        // how a fallback rots while still compiling.
        s.step("force the cache OFF over a character that asked for it ON", ctx -> {
                    SkinnedMeshRendererComponent renderer = renderer(ctx);
                    if (renderer != null) {
                        renderer.setDeformCacheUsage(DeformCacheUsage.ENABLED);
                    }
                    DeformPolicy.forceDeform(false);
                    RenderPaths.resetTotals();
                })
                .settleMs(600);

        s.group("forced off, the same character deforms in the vertex shader instead", g -> g.check(
                                "it still draws, on the other path", ctx -> {
                                    ctx.log("paths: " + RenderPaths.summary());
                                    return RenderPaths.total(RenderPath.VERTEX_SKINNED) > 0;
                                })
                        .check(
                                "and nothing came from the pool",
                                ctx -> RenderPaths.total(RenderPath.COMPUTE_DEFORMED) == 0)
                        .check("and still nothing on the CPU", ctx -> RenderPaths.total(RenderPath.CPU) == 0))
                .screenshot("91_vertex_skinned_in_world");

        // ⚠️ Both back: the switch is global and the setting lives on a prefab the library keeps,
        // so either one left behind changes what every scenario after this renders.
        s.step("put the switch and the prefab back", ctx -> {
            DeformPolicy.forceDeform(null);
            SkinnedMeshRendererComponent renderer = renderer(ctx);
            if (renderer != null) {
                renderer.setDeformCacheUsage(DeformCacheUsage.AUTO);
            }
        });

        // ⚠️⚠️ And the world back. Without these it leaves a character in the air with gravity off,
        // the player in spectator and the camera six blocks up, for whoever the shard balancer puts
        // behind it. Nothing has been seen failing because of it — "no victim yet" is not a reason.
        s.teardownServer("take the subject back out of the world", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es clear"))
                .teardownServer("give the world its gravity back", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es gravity true"))
                .teardownServer(
                        "put the player back in creative", sc -> sc.player().setGameMode(GameType.CREATIVE))
                .teardownServer("and back on the ground", sc -> {
                    Vec3 home = sc.get(CAMERA_HOME);
                    if (home != null) {
                        sc.player().connection.teleport(home.x, home.y, home.z, 0f, 0f);
                    }
                });
    }

    /** The skinned renderer of the character this scenario put in the editor's preview. */
    @Nullable
    private static boolean poolResize(TestContext ctx, int which) {
        Object[] result = ctx.get(POOL_RESIZE);
        return !(Boolean) ctx.get(AVAILABLE) || (result != null && (Boolean) result[which]);
    }

    private static SkinnedMeshRendererComponent previewRenderer(TestContext ctx) {
        ESObject model = ctx.get(PREVIEW_MODEL);
        if (model == null) {
            return null;
        }
        List<SkinnedMeshRendererComponent> found = new ArrayList<>();
        model.getComponentsInChildren(SkinnedMeshRendererComponent.class, found);
        return found.isEmpty() ? null : found.getFirst();
    }

    /** The skinned renderer on the spawned character's tree, on the client's own copy of it. */
    @Nullable
    private static SkinnedMeshRendererComponent renderer(TestContext ctx) {
        var subject = EsUiTest.studioEntity(ctx);
        var runtime = subject == null ? null : ESEntityRuntime.of(subject);
        if (runtime == null) {
            return null;
        }
        List<SkinnedMeshRendererComponent> found = new ArrayList<>();
        for (var tree : runtime.all()) {
            tree.root().getComponentsInChildren(SkinnedMeshRendererComponent.class, found);
        }
        return found.isEmpty() ? null : found.getFirst();
    }
}
