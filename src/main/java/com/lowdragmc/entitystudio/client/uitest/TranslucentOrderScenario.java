package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.world.level.GameType;

/**
 * <b>What blends is drawn farthest first, and a two-sided see-through mesh its back faces first when its material asks
 * </b> (doc 77 §8.15.2, §8.15.4).
 *
 * <p>Half see-through things over one another, the upper one queued first ({@link
 * EsFixtures#createSeeThroughStackPrefab}). Drawn as queued, the lower one is painted over the upper one, so from above
 * the lower one's colour would be the strongest; drawn farthest first, the near one's is, from above and from below
 * alike. Only the picture tells which went out last, so the picture is read: the middle of the frame, where both lie.
 * From both sides, so a fixed order that happens to be right from one side fails from the other.
 */
@LDLRegisterClient(
        name = "es_translucent_order",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class TranslucentOrderScenario implements UIScenario {

    private static final Set<String> CASES = Set.of("Red", "Blue", "TintRed", "TintBlue", "Sandwich", "PlainSandwich");

    /** How much stronger the colour drawn last is, at least: about 40 is what half over half makes of these. */
    private static final int MARGIN = 15;

    private static final String CALLS_BOTH = "calls_both";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "world")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.clearSubjects(s);
        // a spectator neither falls from above the stack nor stands in the ground under it
        s.setGameMode(GameType.SPECTATOR)
                .step(
                        "author see-through things over one another, the upper one first",
                        ctx -> ctx.put(EsFixtures.SEE_THROUGH_STACK_PREFAB, EsFixtures.createSeeThroughStackPrefab()))
                .server("spawn it", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(source, "es spawn " + sc.get(EsFixtures.SEE_THROUGH_STACK_PREFAB));
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .timeoutMs(20_000)
                .waitUntil("it reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null)
                .settleMs(400);
        s.teardown("take the see-through things back out of the library", EsFixtures::removeSeeThroughStack);

        // two panes in materials of their own: two groups
        s.step("show the red pane over the blue one", ctx -> showOnly(ctx, "Red", "Blue"));
        fromAbove(s);
        s.check("from above, the red pane is over the blue one", ctx -> strongest(ctx, 0, 2))
                .screenshot("10_two_groups_from_above");
        fromBelow(s);
        s.check("from below, the blue pane is over the red one", ctx -> strongest(ctx, 2, 0))
                .screenshot("11_two_groups_from_below");

        // the upper one drawn on its own (instancing off): a loose section among the groups
        s.step(
                "draw the red pane on its own",
                ctx -> ctx.require("found the red pane", forEach(ctx, "Red", r -> {
                    r.setGpuInstancing(false);
                })));
        fromAbove(s);
        s.check("drawn on its own, from above the red pane is still over the blue one", ctx -> strongest(ctx, 0, 2));
        fromBelow(s);
        s.check("and from below under it", ctx -> strongest(ctx, 2, 0));
        s.step("and back into a group", ctx -> forEach(ctx, "Red", r -> r.setGpuInstancing(true)));

        // one material but for the tint: one group of two instances
        s.step("show the tinted panes", ctx -> showOnly(ctx, "TintRed", "TintBlue"));
        fromAbove(s);
        s.step("count the calls with both", ctx -> ctx.put(CALLS_BOTH, RenderPaths.drawCallsLastFrame()))
                .step(
                        "hide the red one",
                        ctx -> forEach(ctx, "TintRed", r -> r.owner().setVisible(false)))
                .settleMs(300)
                .check("the two are one call: one group of two instances", ctx -> {
                    int both = ctx.get(CALLS_BOTH);
                    int one = RenderPaths.drawCallsLastFrame();
                    ctx.log("draw calls with both = " + both + ", with the blue one alone = " + one);
                    return both == one;
                })
                .step(
                        "show it again",
                        ctx -> forEach(ctx, "TintRed", r -> r.owner().setVisible(true)))
                .settleMs(300)
                .check("from above, the red copy is over the blue one", ctx -> strongest(ctx, 0, 2))
                .screenshot("12_one_group_from_above");
        fromBelow(s);
        s.check("from below, the blue copy is over the red one", ctx -> strongest(ctx, 2, 0))
                .screenshot("13_one_group_from_below");

        // one two-sided mesh, its red top authored before its blue bottom: as authored unless its material asks
        s.step("show the sandwich whose material does not draw back then front", ctx -> showOnly(ctx, "PlainSandwich"));
        fromAbove(s);
        s.check("drawn as authored, from above its bottom is over its top", ctx -> strongest(ctx, 2, 0));
        s.step("show the sandwich", ctx -> showOnly(ctx, "Sandwich"));
        fromAbove(s);
        s.check("from above, its top is over its bottom", ctx -> strongest(ctx, 0, 2))
                .screenshot("14_two_sided_from_above");

        // its front faces wound the other way round: each side culled by its own front
        s.step(
                "mirror the sandwich",
                ctx -> forEach(ctx, "Sandwich", r -> r.owner().transform().localScale(-3f, 2f, 3f)));
        fromAbove(s);
        s.check("mirrored, from above its top is still over its bottom", ctx -> strongest(ctx, 0, 2));
        s.step("draw it on its own", ctx -> forEach(ctx, "Sandwich", r -> r.setGpuInstancing(false)));
        fromAbove(s);
        s.check("drawn on its own, from above its top is still over its bottom", ctx -> strongest(ctx, 0, 2));
        s.step(
                "and unmirrored",
                ctx -> forEach(ctx, "Sandwich", r -> r.owner().transform().localScale(3f, 2f, 3f)));
        fromAbove(s);
        s.check("unmirrored and on its own, from above its top is over its bottom", ctx -> strongest(ctx, 0, 2));
    }

    /** Looking straight down at the stack from four blocks over its upper one. */
    private static void fromAbove(ScenarioBuilder s) {
        EsUiTest.frameSubject(s, 0, EsFixtures.STACK_TOP + 4 - 1.62, 0, 0f, 90f);
        s.settleMs(600);
    }

    /** Looking straight up at it from three blocks under its lower one, two over the feet. */
    private static void fromBelow(ScenarioBuilder s) {
        EsUiTest.frameSubject(s, 0, EsFixtures.STACK_TOP - 5 - 1.62, 0, 0f, -90f);
        s.settleMs(600);
    }

    /** The middle of the frame shows channel {@code strong} over channel {@code weak} by {@link #MARGIN}. */
    private static boolean strongest(TestContext ctx, int strong, int weak) {
        int[] middle = WorldUIPixels.pixelAt(0.5, 0.5);
        ctx.log("the middle of the frame = " + Arrays.toString(middle));
        return middle[strong] > middle[weak] + MARGIN;
    }

    private static void showOnly(TestContext ctx, String... names) {
        List<String> shown = List.of(names);
        for (String name : CASES) {
            ctx.require("found " + name, forEach(ctx, name, r -> r.owner().setVisible(shown.contains(name))));
        }
    }

    /** Applies something to the renderer of the object of that name; false when there was none. */
    private static boolean forEach(TestContext ctx, String name, Consumer<MeshRendererComponent> action) {
        int found = 0;
        for (var entity : EsUiTest.studioEntities(ctx)) {
            var runtime = ESEntityRuntime.of(entity);
            if (runtime == null) {
                continue;
            }
            List<MeshRendererComponent> renderers = new ArrayList<>();
            for (var tree : runtime.all()) {
                tree.root().getComponentsInChildren(MeshRendererComponent.class, renderers);
            }
            for (MeshRendererComponent renderer : renderers) {
                if (name.equals(renderer.owner().name())) {
                    action.accept(renderer);
                    found++;
                }
            }
        }
        return found > 0;
    }
}
