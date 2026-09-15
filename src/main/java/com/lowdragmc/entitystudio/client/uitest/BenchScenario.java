package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * The performance bench of design doc 08 §6.
 *
 * <p>Its job is to produce numbers, not to pass: the only assertions are sanity ones (the entities
 * exist, the profiler saw frames). Doc 08 §6.2's targets were written before anything had been
 * measured and say so; this is what replaces them with measurements. Read the report's log lines,
 * not its check count.
 *
 * <p>⚠️ <b>Not in the {@code entitystudio} group</b>, for the same reason {@code es_spark} is not:
 * it is a tool, not a check. It spawns two thousand animated subjects across five tiers in six
 * configurations twice over, which is twenty minutes a sweep spends to assert that entities exist —
 * and a sweep is run to find out what broke, not to produce numbers nobody reads. Run it when the
 * numbers are the question: {@code gradlew runClient -PldTest=es_bench}.
 */
@LDLRegisterClient(name = "es_bench", group = "entitystudio_tools", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BenchScenario implements UIScenario {

    private static final int[] TIERS = {1, 100, 500, 1000, 2000};

    /**
     * The <b>other</b> north star: a few high-detail characters, rather than a crowd of a small one.
     *
     * <p>⚠️ Added 2026-09-15 because the render sweep had exactly one scene behind it and that scene
     * answered only half the question. Fifteen hundred copies of a 1728-vertex, 25-bone fox says what
     * happens to a crowd; it says nothing at all about ten to fifty twenty-thousand-vertex,
     * hundred-bone characters, which is the case the deformation path is supposed to be <i>for</i>.
     * A policy tuned on one of those two is a policy tuned on a coin flip.
     */
    private static final int[] DETAIL_TIERS = {10, 25, 50};

    /**
     * Which models the detail tiers use, and why two.
     *
     * <p>{@code withered} is the extreme on both axes that matter — 20760 vertices and <b>117
     * joints</b>, where the vertex-shader path uploads 356 texels per instance per frame against the
     * deformation path's 6. {@code amy} has the most triangles (24564) but middling vertices (13836)
     * and joints (65).
     *
     * <p>⚠️ Two of them <b>on purpose</b>: with only the first, a win could be credited to either
     * "the vertices were reused" or "the palette was not uploaded", and those two suggest completely
     * different policies. Two points with different vertex-to-joint ratios separate them.
     */
    private static final String[] DETAIL_MODELS = {"withered", "amy"};

    private static final String LAST_SAMPLE = "last_sample";

    /** Where the camera stood before this scenario lifted it thirty blocks. */
    private static final String CAMERA_HOME = "es.bench_camera_home";
    /** The frame cap and vsync setting this scenario took off, to put back. */
    private static final String FPS_LIMIT = "es.bench_fps_limit";
    private static final String VSYNC = "es.bench_vsync";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "bench", "perf", "tool").guiScale(2)
                // three configurations per tier, twice each, plus a pool-size sweep at the top tier
                // — which is the only way to get a before and an after off one machine on one day
                .scenarioTimeoutMs(1_800_000)
                // a bench frame at 2000 entities is not a fast frame; the default would trip on the
                // spawn step alone
                .defaultTimeoutMs(30_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200).step("author the locomotion blueprint", ctx ->
                        ctx.put(EsFixtures.LOCOMOTION_ABP, EsFixtures.createWalkRunBlueprint()))
                .settleMs(1200).step("author the subject prefab", ctx ->
                        ctx.put(EsFixtures.SUBJECT_PREFAB, EsFixtures.createSubjectPrefab()))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        // What one subject is made of, so the per-entity numbers below mean something. Asked of the
        // RESOLVER by reference rather than of the component: a component resolves through its
        // tree's owner, and a tree instantiated here for measurement is not on an entity, so
        // it has none and every mesh() came back null. This line reported "0 submeshes, 0 vertices"
        // for every run since contexts arrived — a benchmark whose subject is nothing.
        s.step("report what one subject costs to draw",
                ctx -> reportSubject(ctx, ctx.get(EsFixtures.SUBJECT_PREFAB)));

        // ⚠️⚠️⚠️ TAKE THE FRAME CAP OFF FIRST, or most of this measures the cap. Minecraft ships at
        // 120 fps with vsync on, and at that ceiling the first run of the render sweep reported
        // 119.9 against 119.8 for four of its five tiers — two numbers that say nothing except that
        // both paths had time to spare. A benchmark that is allowed to finish early is a benchmark
        // whose answer is "120".
        s.step("take the frame cap off", ctx -> {
            var options = ctx.mc().options;
            ctx.put(FPS_LIMIT, options.framerateLimit().get());
            ctx.put(VSYNC, options.enableVsync().get());
            options.framerateLimit().set(260);   // 260 is vanilla's "unlimited"
            options.enableVsync().set(false);
            ctx.log("frame cap: " + ctx.get(FPS_LIMIT) + " fps, vsync " + ctx.get(VSYNC)
                    + " -> unlimited, vsync off");
        });

        // Spectator and airborne, exactly as the world scenario: the grid is spawned relative to the
        // caller, and a camera standing in it measures a different scene than one looking at it.
        s.setGameMode(GameType.SPECTATOR)
                .server("lift the camera off the ground", sc -> {
                    var player = sc.player();
                    sc.put(CAMERA_HOME, player.position());
                    player.connection.teleport(player.getX(), player.getY() + 30, player.getZ(), 0f, 0f);
                });

        for (int count : TIERS) {
            benchTier(s, count);
        }

        // ⚠️⚠️ And back down to eye level for the detail tiers, which is not a cosmetic difference.
        // Thirty blocks up, a 1.8-block character is a few pixels tall and URO throttles it to the
        // bottom tier — so the first run of these had fifty "high-detail characters" that were
        // neither detailed on screen nor animating every frame, and their dispatches came and went
        // in lockstep as the whole grid skipped an evaluation together. The case being measured is
        // "a few large characters filling the screen", and that is a camera standing in front of
        // them.
        s.server("put the camera back at eye level", sc -> {
            Vec3 home = sc.get(CAMERA_HOME);
            if (home != null) {
                sc.player().connection.teleport(home.x, home.y + 2, home.z, 0f, 0f);
            }
        });

        // and the other end of the question: a few large characters rather than many small ones
        for (String model : DETAIL_MODELS) {
            s.step("author the " + model + " prefab", ctx -> ctx.put(detailKey(model),
                    EsFixtures.createDetailSubjectPrefab(model, "Detail" + model)));
            s.step("report what one " + model + " costs to draw",
                    ctx -> reportSubject(ctx, ctx.get(detailKey(model))));
            for (int count : DETAIL_TIERS) {
                detailTier(s, model, count);
            }
        }

        s.check("the bench produced measurements", ctx -> {
            StudioProfiler.Sample sample = ctx.get(LAST_SAMPLE);
            return sample != null && sample.frames() > 0;
        });

        s.teardownServer("clear the bench", sc -> sc.server().getCommands().performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es clear"))
                .teardownServer("put the player back in creative",
                        sc -> sc.player().setGameMode(GameType.CREATIVE))
                // ⚠️ And back where they were standing. This scenario lifts the camera thirty
                // blocks and nothing put it down, so every scenario after it in a full run began
                // with its player in the air — and the ones that spawn their subject relative to the
                // caller therefore dropped it from a height. Cheap to leave wrong, and impossible to
                // attribute afterwards: what it produces is a subject that is falling when the
                // assertion expected it to be standing.
                .teardownServer("and back where they were standing", sc -> {
                    Vec3 home = sc.get(CAMERA_HOME);
                    if (home != null) {
                        sc.player().connection.teleport(home.x, home.y, home.z, 0f, 0f);
                    }
                })
                // ⚠️ And the frame cap back on, for the same reason the camera goes back: the
                // options this touched are the client's, not the scenario's, and every scenario
                // after it in a run would otherwise render as fast as it can — which is a different
                // machine load for all of them, and reads as their own timings drifting.
                .teardown("put the frame cap back", ctx -> {
                    Integer limit = ctx.get(FPS_LIMIT);
                    Boolean vsync = ctx.get(VSYNC);
                    if (limit != null) {
                        ctx.mc().options.framerateLimit().set(limit);
                    }
                    if (vsync != null) {
                        ctx.mc().options.enableVsync().set(vsync);
                    }
                });
    }

    /**
     * The three configurations every tier is measured in, so "how much did the optimisation buy" is
     * a number from one run of one scene rather than a comparison across two builds on two days.
     *
     * <p>⚠️ Measured <b>in this order and in one window each</b>. Anything else — two builds, two
     * sessions, a remembered figure from last week — compares the machine's mood as much as the
     * code, and this project has a scar from exactly that (a distance assertion that went red three
     * times for being run on a busy computer).
     */
    private record Mode(String name, boolean updateRate, boolean parallel, int workers,
                        @org.jetbrains.annotations.Nullable Boolean deform) {
        Mode(String name, boolean updateRate, boolean parallel) {
            this(name, updateRate, parallel, 0, null);
        }

        Mode(String name, boolean updateRate, boolean parallel, int workers) {
            this(name, updateRate, parallel, workers, null);
        }

        void apply() {
            com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate.setEnabled(updateRate);
            com.lowdragmc.entitystudio.client.runtime.ESAnimParallel.setWorkerCount(workers);
            com.lowdragmc.entitystudio.client.runtime.ESAnimParallel.setEnabled(parallel);
            // null puts the ordinary rule back, which is what every mode above this axis wants
            com.lowdragmc.entitystudio.client.render.deform.DeformPolicy.forceDeform(deform);
        }
    }

    /**
     * Pool sizes, swept at the heaviest tier only.
     *
     * <p>⚠️ <b>Because more threads once made the frame rate worse.</b> Kept in the bench rather
     * than settled once: the right number depends on the machine, and the last time it was assumed
     * rather than measured the assumption was wrong twice — first "all but one core", then a
     * {@code ForkJoinPool} that turned out to run eight slices on one thread.
     */
    private static final Mode[] WORKER_SWEEP = {
            new Mode("workers=2", true, true, 2),
            new Mode("workers=4", true, true, 4),
            new Mode("workers=8", true, true, 8),
            new Mode("workers=16", true, true, 16),
    };

    private static final Mode[] MODES = {
            new Mode("baseline", false, false),
            new Mode("uro", true, false),
            new Mode("uro+parallel", true, true),
    };

    /**
     * <b>The two ways a skinned subject can get its vertices</b> — the question doc 35 exists to
     * answer, measured on one machine in one window instead of argued from first principles.
     *
     * <p>They draw the same picture, so nothing else here can tell them apart:
     *
     * <ul>
     *   <li>{@code vertex-skinned} deforms in the vertex shader as it draws — no extra VRAM, and it
     *       redoes the work for every vertex of every pass. Its per-instance upload carries a whole
     *       bone palette: five texels plus three per bone.
     *   <li>{@code compute} deforms once into a pool and draws from it — one dispatch per <i>mesh</i>
     *       per frame however large the crowd (and subjects whose bones did not move are skipped
     *       outright), sixteen bytes of VRAM per vertex per subject, and six texels an instance.
     * </ul>
     *
     * <p>⚠️ Run at <b>every</b> tier, because the answer is a function of N: the pool's cost grows
     * with the crowd and the vertex shader's cost grows with passes. One number at one crowd size
     * would be the shape of the answer mistaken for the answer.
     */
    private static final Mode[] RENDER_SWEEP = {
            new Mode("render=vertex-skinned", true, true, 0, Boolean.FALSE),
            new Mode("render=compute", true, true, 0, Boolean.TRUE),
    };

    /** Where a detail model's prefab id is stashed — one key per model. */
    private static String detailKey(String model) {
        return "es.bench_detail_prefab." + model;
    }

    /**
     * What one subject is made of, so the per-entity numbers below mean something.
     *
     * <p>⚠️ Asked of the <b>resolver</b> by reference rather than of the component: a component
     * resolves through its tree's owner, and a tree instantiated here for measurement is not on an
     * entity, so it has none and every {@code mesh()} came back null. This line reported "0
     * submeshes, 0 vertices" for every run since contexts arrived — a benchmark whose subject is
     * nothing.
     */
    private static void reportSubject(TestContext ctx, ResourceLocation prefab) {
        var resolver = PrefabAssets.of(true);
        var tree = resolver.instantiate(prefab);
        if (tree == null) {
            ctx.log("subject: the prefab did not resolve");
            return;
        }
        int[] totals = new int[3];
        tree.forEachInSubtree(object -> {
            MeshRendererBase renderer = object.getComponent(MeshRendererBase.class);
            if (renderer == null || renderer.meshName().isEmpty()) {
                return;
            }
            var mesh = resolver.mesh(renderer.meshName());
            if (mesh != null) {
                for (int i = 0; i < mesh.submeshCount(); i++) {
                    totals[0] += mesh.submesh(i).vertexCount();
                    totals[1]++;
                }
                // the joint count is what the vertex-shader path pays per instance per frame:
                // five texels plus three per joint, against the deformation path's six flat
                totals[2] = Math.max(totals[2], mesh.skinJointCount());
            }
        });
        ctx.require("the bench subject has no geometry — it would measure nothing", totals[1] > 0);
        ctx.log("subject " + prefab + ": " + totals[1] + " submeshes, " + totals[0] + " vertices, "
                + totals[2] + " joints -> per-instance upload "
                + (totals[2] > 0 ? 5 + totals[2] * 3 : 5) + " texels vertex-skinned vs 6 deformed");
    }

    /**
     * One detail tier: a handful of large characters, measured on the two render paths only.
     *
     * <p>⚠️ The animation modes are <b>not</b> swept here. This tier exists to compare two ways of
     * drawing, and running it through the URO and parallel axes as well would quadruple its cost to
     * re-answer a question the crowd tiers already answer better.
     */
    private static void detailTier(ScenarioBuilder s, String model, int count) {
        s.group(model + " x " + count, g -> {
            EsUiTest.esCommand(g, "clear");
            // ⚠️ From the SAME absolute spot every tier, not from wherever the last one left the
            // camera. The grid is laid out relative to the caller, so a camera that drifted would
            // put each tier at a different distance and the three would not be comparable — and the
            // drift is silent, because every tier still renders something.
            g.server("stand at the mark", sc -> {
                Vec3 home = sc.get(CAMERA_HOME);
                if (home != null) {
                    sc.player().connection.teleport(home.x, home.y + 2, home.z, 0f, 0f);
                }
            });
            g.server("spawn " + count + " " + model, sc -> sc.server().getCommands()
                    .performPrefixedCommand(sc.player().createCommandSourceStack()
                                    .withPermission(4).withSuppressedOutput(),
                            "es bench " + sc.get(detailKey(model)) + " \"\" " + count));
            // ⚠️⚠️ Then back far enough that the WHOLE grid is in front of the camera. The grid sits
            // four blocks ahead and up to six to either side, so a camera left at the spawn mark has
            // half of the fifty subjects outside its own field of view — which does not make them
            // free (this renderer submits without culling) but does make the scene something other
            // than the one being described. Ten blocks, fixed, so the three tiers stay comparable.
            g.server("stand back far enough to see all " + count, sc -> {
                Vec3 home = sc.get(CAMERA_HOME);
                if (home != null) {
                    sc.player().connection.teleport(home.x, home.y + 2, home.z - 10, 0f, 0f);
                }
            });
            g.settleMs(4000).step("warm up", ctx -> {
            });
            // twice, and the second is the one to read — see benchTier
            for (int pass = 1; pass <= 2; pass++) {
                for (Mode mode : RENDER_SWEEP) {
                    benchMode(g, count, mode, pass);
                }
            }
            // ⚠️ THE MEASUREMENT IS ONLY MEANINGFUL IF THE BONES ARE MOVING. A character whose clip
            // turned out to be a still pose skips its dispatch entirely, so the compute path would
            // report a number it could never reach in a real scene — and nothing on screen or in the
            // fps would say so. This is that assertion, and it is why the counter exists.
            //
            // ⚠️⚠️ POLLED, not read once. The counters are per-frame, and a grid of subjects at one
            // distance shares a URO tier — so on an evaluation frame every one of them dispatches
            // and on the frames between every one of them skips, in lockstep. Read once, this said
            // "50 deformed" or "0 deformed" depending on which frame it landed on. What it needs to
            // establish is that dispatches happen at all.
            g.waitUntil(model + " was actually animating", ctx -> {
                int deformed = com.lowdragmc.entitystudio.client.render.deform.DeformScheduler
                        .dispatchedLastFrame();
                if (deformed > 0) {
                    ctx.log("    " + deformed + " deformed on this frame, "
                            + com.lowdragmc.entitystudio.client.render.deform.DeformScheduler
                                    .skippedLastFrame() + " skipped as unmoved");
                }
                return deformed > 0;
            });
            g.step("restore the defaults", ctx -> MODES[MODES.length - 1].apply());
            g.screenshot("bench_" + model + "_" + count);
        });
    }

    private static void benchTier(ScenarioBuilder s, int count) {
        s.group("N = " + count, g -> {
            EsUiTest.esCommand(g, "clear");
            g.server("spawn " + count, sc -> sc.server().getCommands().performPrefixedCommand(
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es bench " + sc.get(EsFixtures.SUBJECT_PREFAB) + " \""
                            + sc.<String>get(EsFixtures.LOCOMOTION_ABP) + "\" " + count));
            // ⚠️ Long, and it has to be. Trees are built on the entity tick, so at two thousand
            // subjects the spawn is still resolving blueprints seconds later — and that cost lands
            // in whichever window is open. A 3.7 s warm-up reported the server tick at 280 ms
            // against 2.4 ms one tier down, which is a benchmark measuring its own setup.
            g.settleMs(6000).step("warm up", ctx -> {
            });
            // ⚠️ TWICE, and the second pass is the one to read. Modes run in sequence, and a
            // sequence measured once flatters whichever ran last: the frames counted in equal
            // windows climbed 69 → 96 → 109 → 122 across one tier's modes, which is the JIT warming
            // up, not the configurations differing. Running the list again once everything is hot
            // makes the ordering bias visible instead of silently crediting it to the last mode.
            for (int pass = 1; pass <= 2; pass++) {
                for (Mode mode : MODES) {
                    benchMode(g, count, mode, pass);
                }
            }
            // the render axis at every tier, and after the modes above so it runs hot — twice, for
            // the reason the modes above run twice, and then one more: with the frame cap off a
            // single hitch inside a three-second window moves the average by a factor of two. One
            // run reported N=1000 at 82 fps and N=2000 at 90, which is not a thing that can be true.
            for (int pass = 1; pass <= 2; pass++) {
                for (Mode mode : RENDER_SWEEP) {
                    benchMode(g, count, mode, pass);
                }
            }
            if (count == TIERS[TIERS.length - 1]) {
                for (Mode mode : WORKER_SWEEP) {
                    benchMode(g, count, mode, 2);
                }
            }
            g.step("restore the defaults", ctx -> MODES[MODES.length - 1].apply());
            g.screenshot("bench_" + count);
        });
    }

    private static void benchMode(ScenarioBuilder g, int count, Mode mode, int pass) {
        // switched, then given a second to settle before the window opens: the first frames after
        // turning update rates on are all forced full ones (nothing had been drawn at the new
        // setting), and counting those would report the baseline twice
        g.step("configure " + mode.name() + " #" + pass, ctx -> mode.apply());
        g.settleMs(1200).step("start the profiler (" + mode.name() + " #" + pass + ")",
                ctx -> StudioProfiler.start());
        g.settleMs(3000).step("read the window (" + mode.name() + " #" + pass + ")", ctx -> {
            StudioProfiler.Sample sample = ctx.put(LAST_SAMPLE, StudioProfiler.sampleAndReset());
            // ⚠️ BOTH sides of the tick clock, and the server's is the one that matters most:
            // it is the whole cost of this mod on a dedicated server, and until 2026-08-25
            // nothing measured it at all. A single-player run pumps trees on two threads, so
            // these are two separate windows rather than one shared total.
            StudioProfiler.TickSample serverTicks = StudioProfiler.sampleTicksAndReset(false);
            StudioProfiler.TickSample clientTicks = StudioProfiler.sampleTicksAndReset(true);
            StudioProfiler.stop();
            // reported once per tier, from the LAST window: the tick clock is untouched by any of
            // these modes, and by then the scene has had the longest to settle
            if (mode == MODES[MODES.length - 1] && pass == 2) {
                ctx.log("N=" + count + " tick -> " + serverTicks);
                ctx.log("N=" + count + " tick -> " + clientTicks);
                ctx.attach("serverTicks", String.valueOf(serverTicks));
                ctx.attach("clientTicks", String.valueOf(clientTicks));
            }
            // normalised by ENTITY count, not by draw calls: with instancing one call covers a
            // whole group, so a per-draw figure would flatter the result instead of describing it
            double each = Math.max(1.0, sample.entities());
            ctx.log("N=" + count + " #" + pass + " [" + mode.name() + "] -> " + sample
                    + " | per entity: pass=" + Math.round(sample.passMsPerFrame() / each * 1000)
                    + "us skin=" + Math.round(sample.skinMsPerFrame() / each * 1000)
                    + "us submit=" + Math.round(sample.submitMsPerFrame() / each * 1000) + "us");
            // ⚠️ And WHICH PATH those microseconds were spent on, because the two render the same
            // picture and the sample above cannot tell them apart. A run that reports the compute
            // mode as no faster is meaningless unless it also says the compute mode was taken.
            ctx.log("    last frame: deformed="
                    + com.lowdragmc.entitystudio.client.render.RenderPaths.lastFrame(
                            com.lowdragmc.entitystudio.client.render.RenderPath.COMPUTE_DEFORMED)
                    + " vsSkinned=" + com.lowdragmc.entitystudio.client.render.RenderPaths.lastFrame(
                            com.lowdragmc.entitystudio.client.render.RenderPath.VERTEX_SKINNED)
                    + " rigid=" + com.lowdragmc.entitystudio.client.render.RenderPaths.lastFrame(
                            com.lowdragmc.entitystudio.client.render.RenderPath.RIGID)
                    + " cpu=" + com.lowdragmc.entitystudio.client.render.RenderPaths.lastFrame(
                            com.lowdragmc.entitystudio.client.render.RenderPath.CPU)
                    + " calls=" + com.lowdragmc.entitystudio.client.render.RenderPaths.drawCallsLastFrame()
                    + " | deformed=" + com.lowdragmc.entitystudio.client.render.deform.DeformScheduler
                            .dispatchedLastFrame()
                    + " in " + com.lowdragmc.entitystudio.client.render.deform.DeformScheduler
                            .dispatchCallsLastFrame() + " dispatch(es)"
                    + " skipped=" + com.lowdragmc.entitystudio.client.render.deform.DeformScheduler
                            .skippedLastFrame()
                    + " | pool " + com.lowdragmc.entitystudio.client.render.deform.DeformScheduler.pool().used()
                    + "/" + com.lowdragmc.entitystudio.client.render.deform.DeformScheduler.pool().capacity()
                    + " verts in " + com.lowdragmc.entitystudio.client.render.deform.DeformScheduler.pool()
                            .slotCount() + " slot(s)"
                    + ", mesh VRAM " + com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache.gpuBytes()
                    + "B");
            ctx.attach("N", String.valueOf(count));
            ctx.attach("sample:" + mode.name() + "#" + pass, String.valueOf(sample));
        });
    }

}