package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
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
    private static final String LAST_SAMPLE = "last_sample";

    /** Where the camera stood before this scenario lifted it thirty blocks. */
    private static final String CAMERA_HOME = "es.bench_camera_home";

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
        s.step("report what one subject costs to draw", ctx -> {
            var resolver = PrefabAssets.of(true);
            var tree = resolver.instantiate(ctx.get(EsFixtures.SUBJECT_PREFAB));
            if (tree == null) {
                ctx.log("subject: the prefab did not resolve");
                return;
            }
            int[] totals = new int[2];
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
                }
            });
            ctx.require("the bench subject has no geometry — it would measure nothing",
                    totals[1] > 0);
            ctx.log("subject: " + totals[1] + " submeshes, " + totals[0] + " vertices");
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
            // the render axis at every tier, and after the modes above so it runs hot
            for (Mode mode : RENDER_SWEEP) {
                benchMode(g, count, mode, 2);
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