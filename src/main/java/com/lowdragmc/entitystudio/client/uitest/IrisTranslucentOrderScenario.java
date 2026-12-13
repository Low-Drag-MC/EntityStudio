package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;

/**
 * <b>What blends is drawn farthest first under a shader pack too</b> (doc 77 §8.15.2): the pack's batch
 * ({@code IrisBatch}) orders its groups, and the subjects within one, as the batcher without a pack does.
 *
 * <p>Under a pack a see-through pass writes depth as its shader says (doc 77 §8.15), so the upper of two stacked panes,
 * queued first and drawn first, would hide the lower one outright from above. Drawn farthest first, the lower one shows
 * through: the middle of the frame differs with the lower one shown and hidden. Frame against frame, as every pack
 * scenario judges, never against a colour.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_translucent_order verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_translucent_order",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisTranslucentOrderScenario implements UIScenario {

    private static final String WITH = "es.iris_translucent_order.with";
    private static final long DAY = 6000;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        s.teardown("take the see-through things back out of the library", EsFixtures::removeSeeThroughStack);
        PackScenes.requirePack(s);

        s.step(
                "author see-through things over one another, the upper one first",
                ctx -> ctx.put(EsFixtures.SEE_THROUGH_STACK_PREFAB, EsFixtures.createSeeThroughStackPrefab()));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("in the air at noon, the stack spawned", sc -> {
                    PackScenes.lift(sc, DAY);
                    PackScenes.spawnAndFrame(
                            sc,
                            sc.<ResourceLocation>get(EsFixtures.SEE_THROUGH_STACK_PREFAB)
                                    .toString(),
                            6.0);
                })
                .timeoutMs(20_000)
                .waitUntil("it reaches the client", ctx -> PackScenes.renderer(ctx, "Sandwich") != null);
        EsUiTest.frameSubject(s, 0, EsFixtures.STACK_TOP + 4 - 1.62, 0, 0f, 90f);

        // two panes in materials of their own: two groups; one material but for the tint: one group of two subjects
        lowerShowsThrough(s, "Red", "Blue", "two groups");
        lowerShowsThrough(s, "TintRed", "TintBlue", "one group");
    }

    private static void lowerShowsThrough(ScenarioBuilder s, String upper, String lower, String what) {
        PackScenes.change(s, "show " + upper + " over " + lower, ctx -> {
            for (String name : new String[] {"Red", "Blue", "TintRed", "TintBlue", "Sandwich", "PlainSandwich"}) {
                PackScenes.visible(ctx, name, name.equals(upper) || name.equals(lower));
            }
        });
        PackScenes.waitUntilStill(s, what + " shown");
        s.step("remember the middle with " + lower, ctx -> ctx.put(WITH, middle()));
        PackScenes.change(s, "hide " + lower, ctx -> PackScenes.visible(ctx, lower, false));
        PackScenes.waitUntilStill(s, lower + " hidden");
        s.check(what + ": from above, " + lower + " shows through " + upper, ctx -> {
            int[] with = ctx.get(WITH);
            int[] without = middle();
            int difference = 0;
            for (int c = 0; c < 3; c++) {
                difference = Math.max(difference, Math.abs(with[c] - without[c]));
            }
            ctx.log(String.format(
                    "the middle with %s = (%d, %d, %d), without = (%d, %d, %d)",
                    lower, with[0], with[1], with[2], without[0], without[1], without[2]));
            return difference > PackScenes.TOLERANCE;
        });
    }

    /** The mean colour of a few points round the middle of the frame, where both panes lie. */
    private static int[] middle() {
        int[] sum = new int[3];
        double[] offsets = {-0.03, 0, 0.03};
        for (double dx : offsets) {
            for (double dy : offsets) {
                int[] pixel = WorldUIPixels.pixelAt(0.5 + dx, 0.5 + dy);
                for (int c = 0; c < 3; c++) {
                    sum[c] += pixel[c];
                }
            }
        }
        for (int c = 0; c < 3; c++) {
            sum[c] /= offsets.length * offsets.length;
        }
        return sum;
    }
}
