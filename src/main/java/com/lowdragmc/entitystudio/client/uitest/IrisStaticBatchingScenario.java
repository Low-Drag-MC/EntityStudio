package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.prefab.StaticBatches;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CloudStatus;

/**
 * <b>Under a shader pack, static batching draws what drawing every part on its own draws</b> (doc 86 §4.6): the prop
 * of {@link StaticBatchingScenario}, its shadows among it, drawn with the batch off, on and off again, each picture
 * taken once the pack's frames stand still. The batch moves no more pixels than the same picture drawn twice does;
 * the shadow pass draws the blocks that cast a shadow and not the one that casts none.
 */
@LDLRegisterClient(
        name = "es_iris_static_batching",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisStaticBatchingScenario implements UIScenario {

    private static final String PLACED = "es.iris_static_batching.placed";
    private static final String BATCHING_WAS = "es.iris_static_batching.batching_was";
    private static final String CLOUDS_WAS = "es.iris_static_batching.clouds_was";
    private static final String OFF = "es.iris_static_batching.off";
    private static final String BARE = "es.iris_static_batching.bare";
    private static final String OFF_AGAIN = "es.iris_static_batching.off_again";
    private static final String ON = "es.iris_static_batching.on";
    private static final String OFF_AFTER = "es.iris_static_batching.off_after";
    /** Blocks that cast a shadow: all but the one of the two cubes that cast none. */
    private static final int CASTING = StaticBatchingScenario.BLOCKS - 1;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "iris").guiScale(2).scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        PackScenes.requirePack(s);
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        s.teardown("the prop gone, the switch and the clouds as they were", ctx -> {
            LocalPrefabs.destroy(ctx.get(PLACED));
            Boolean batching = ctx.get(BATCHING_WAS);
            ESClientConfig.setStaticBatching(batching == null || batching);
            CloudStatus clouds = ctx.get(CLOUDS_WAS);
            if (clouds != null) {
                ctx.mc().options.cloudStatus().set(clouds);
            }
        });
        s.teardown("the prop's assets out of the library", StaticBatchingScenario::removeAssets);
        EsUiTest.clearSubjects(s);

        StaticBatchingScenario.upIntoTheSky(s);
        s.settleMs(2000).step("the batch off, no clouds; the prop held up before the camera", ctx -> {
            ctx.log("pack '" + IrisCompat.packName() + "', shadows entities " + PackScenes.packShadowsEntities());
            ctx.put(BATCHING_WAS, ESClientConfig.staticBatching());
            ESClientConfig.setStaticBatching(false);
            ctx.put(CLOUDS_WAS, ctx.mc().options.cloudStatus().get());
            ctx.mc().options.cloudStatus().set(CloudStatus.OFF);
            StaticBatchingScenario.writeAssets(ctx);
            ctx.put(PLACED, StaticBatchingScenario.place(ctx, 0f));
        });
        StaticBatchingScenario.waitResolved(s, PLACED);
        shoot(s, "drawn part by part", OFF);
        s.step(
                "the prop hidden",
                ctx -> StaticBatchingScenario.tree(ctx, PLACED).root().setVisible(false));
        shoot(s, "the sky alone", BARE);
        s.step(
                "the prop shown",
                ctx -> StaticBatchingScenario.tree(ctx, PLACED).root().setVisible(true));
        shoot(s, "drawn part by part again", OFF_AGAIN);

        s.step("the batch on", ctx -> ESClientConfig.setStaticBatching(true));
        StaticBatchingScenario.waitLive(s, "merged", PLACED, StaticBatchingScenario.PARTS, 1);
        s.check("every block drawn, in the shadow pass those that cast a shadow", ctx -> {
            int drawn = StaticBatches.drawnLastFrame();
            int expected = StaticBatchingScenario.BLOCKS + (PackScenes.packShadowsEntities() ? CASTING : 0);
            ctx.log("blocks drawn last frame " + drawn + ", expected " + expected);
            return drawn == expected;
        });
        shoot(s, "merged", ON);
        s.step("the batch off", ctx -> ESClientConfig.setStaticBatching(false));
        shoot(s, "drawn part by part once more", OFF_AFTER);

        // on the prop alone, its edges left out: the pack's clouds drift across the sky behind it
        s.check("the prop in the picture; merged, it moves no more of it than drawing it twice does", ctx -> {
            boolean[] prop = PackScenes.inner(ctx, PackScenes.mask(ctx.get(OFF), ctx.get(BARE)), 2);
            int covered = PackScenes.count(prop);
            int noise = Math.max(differing(ctx, prop, OFF, OFF_AGAIN), differing(ctx, prop, OFF_AGAIN, OFF_AFTER));
            int merged = Math.max(differing(ctx, prop, OFF_AGAIN, ON), differing(ctx, prop, ON, OFF_AFTER));
            int allowed = Math.max(2 * noise, covered / 200);
            ctx.log("the prop covers " + covered + " pixel(s) inside its edges; drawn twice the same way " + noise
                    + " of them moved; merged against not " + merged + " (at most " + allowed + "); the whole"
                    + " screen: " + EsUiTest.pixelsDiffering(ctx.get(OFF_AGAIN), ctx.get(ON), PackScenes.TOLERANCE)
                    + " merged against not, "
                    + EsUiTest.pixelsDiffering(ctx.get(OFF), ctx.get(OFF_AGAIN), PackScenes.TOLERANCE)
                    + " twice the same way");
            return covered > 20_000 && merged <= allowed;
        });
    }

    private static void shoot(ScenarioBuilder s, String what, String key) {
        PackScenes.waitUntilStill(s, what);
        s.step(what + ": the picture", ctx -> ctx.put(key, EsUiTest.screenSnapshot()));
    }

    /** Pixels of the mask the two pictures differ in. */
    private static int differing(TestContext ctx, boolean[] mask, String a, String b) {
        int[] one = ctx.get(a), two = ctx.get(b);
        boolean[] moved = PackScenes.mask(one, two);
        int count = 0;
        for (int i = 0; i < mask.length && i < moved.length; i++) {
            if (mask[i] && moved[i]) {
                count++;
            }
        }
        return count;
    }
}
