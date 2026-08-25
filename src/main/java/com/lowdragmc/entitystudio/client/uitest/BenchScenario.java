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

/**
 * The performance bench of design doc 08 §6.
 *
 * <p>Its job is to produce numbers, not to pass: the only assertions are sanity ones (the entities
 * exist, the profiler saw frames). Doc 08 §6.2's targets were written before anything had been
 * measured and say so; this is what replaces them with measurements. Read the report's log lines,
 * not its check count.
 *
 * <p>Slow, so it is worth excluding from a sweep:
 * {@code gradlew runClient -PldTest=group:entitystudio -PldTestExclude=es_bench}.
 */
@LDLRegisterClient(name = "es_bench", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BenchScenario implements UIScenario {

    private static final int[] TIERS = {1, 100, 500, 1000, 2000};
    private static final String LAST_SAMPLE = "last_sample";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "bench", "perf").guiScale(2)
                .scenarioTimeoutMs(600_000)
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
                        sc -> sc.player().setGameMode(GameType.CREATIVE));
    }

    private static void benchTier(ScenarioBuilder s, int count) {
        s.group("N = " + count, g -> {
            EsUiTest.esCommand(g, "clear");
            g.server("spawn " + count, sc -> sc.server().getCommands().performPrefixedCommand(
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es bench " + sc.get(EsFixtures.SUBJECT_PREFAB) + " \""
                            + sc.<String>get(EsFixtures.LOCOMOTION_ABP) + "\" " + count));
            // let every animator build and the frame rate settle before the window opens
            g.settleMs(2500).step("warm up", ctx -> {
            });
            g.settleMs(3000).step("start the profiler", ctx -> StudioProfiler.start());
            g.step("read the window", ctx -> {
                StudioProfiler.Sample sample = ctx.put(LAST_SAMPLE, StudioProfiler.sampleAndReset());
                // ⚠️ BOTH sides of the tick clock, and the server's is the one that matters most:
                // it is the whole cost of this mod on a dedicated server, and until 2026-08-25
                // nothing measured it at all. A single-player run pumps trees on two threads, so
                // these are two separate windows rather than one shared total.
                StudioProfiler.TickSample serverTicks = StudioProfiler.sampleTicksAndReset(false);
                StudioProfiler.TickSample clientTicks = StudioProfiler.sampleTicksAndReset(true);
                StudioProfiler.stop();
                ctx.log("N=" + count + " tick -> " + serverTicks);
                ctx.log("N=" + count + " tick -> " + clientTicks);
                ctx.attach("serverTicks", String.valueOf(serverTicks));
                ctx.attach("clientTicks", String.valueOf(clientTicks));
                // normalised by ENTITY count, not by draw calls: with instancing one call covers a
                // whole group, so a per-draw figure would flatter the result instead of describing it
                double each = Math.max(1.0, sample.entities());
                ctx.log("N=" + count + " -> " + sample
                        + " | per entity: eval=" + Math.round(sample.evalMsPerFrame() / each * 1000)
                        + "us skin=" + Math.round(sample.skinMsPerFrame() / each * 1000)
                        + "us submit=" + Math.round(sample.submitMsPerFrame() / each * 1000) + "us");
                ctx.attach("N", String.valueOf(count));
                ctx.attach("sample", String.valueOf(sample));
            });
            g.screenshot("bench_" + count);
        });
    }

}