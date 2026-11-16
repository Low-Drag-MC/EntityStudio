package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.gui.editor.example.FirstPersonExample;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * {@code /es example first_person} used (doc 67 §6.5): eating, drawing a bow and blocking, read by the Animation
 * Blueprint from Minecraft's item state through Enum Constants and Equals, posing the arms; and the controls walking at a
 * fifth of the speed, with no sprint, while an item is in use. Both prefabs: Minecraft's items in first person, then
 * the hand bones' own.
 *
 * <p>What is measured is what the graph wrote and where the hand bones went: an arm the pose turns lifts its hand. The
 * screenshots are for looking at.
 */
@LDLRegisterClient(
        name = "es_first_person_items",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FirstPersonItemsScenario implements UIScenario {

    private static final String NAME = "McManFirstPerson";
    private static final String MOUNT = "body";
    private static final String PREFAB = "es.fpi_prefab";
    private static final String HANDS = "es.fpi_hands";
    private static final String RESTING = "es.fpi_resting";
    private static final String FROM = "es.fpi_from";
    private static final String DRAWN = "es.fpi_drawn";

    /**
     * How far a hand rises, in the rig's units, for an arm the pose turned through most of a right angle (eating, the
     * bow): an idle sway is a few hundredths.
     */
    private static final float LIFTED = 0.3f;

    /** The same for the block's half-raised arm: its hand rises about a fifth (measured 0.21). */
    private static final float HALF_LIFTED = 0.12f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "camera")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the example, both prefabs", ctx -> {
            FirstPersonExample.Built built = FirstPersonExample.install(NAME);
            ctx.put(PREFAB, built.prefabRef());
            ctx.put(HANDS, built.handsRef());
            ctx.log("prefabs " + built.prefabRef() + ", " + built.handsRef());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        s.setGameMode(GameType.SURVIVAL);
        wear(s, PREFAB);
        s.step("show the GUI, as a player has it", ctx -> ctx.mc().options.hideGui = false);
        s.teardown("let go of the keys, hide the GUI", ctx -> {
            use(ctx, false);
            ctx.mc().options.keyUp.setDown(false);
            ctx.mc().options.keySprint.setDown(false);
            ctx.mc().options.hideGui = true;
            VanillaDrawing.recordDraws(false);
        });

        s.group("eating lifts the hand the apple is in to the mouth", g -> {
            hold(g, new ItemStack(Items.GOLDEN_APPLE, 64), ItemStack.EMPTY);
            from(g, CameraType.THIRD_PERSON_FRONT);
            restingHands(g);
            g.step("eat", ctx -> use(ctx, true));
            g.timeoutMs(3_000).waitUntil("the graph says the right hand eats", ctx -> graphBool(ctx, "EatRight"));
            g.check("and the right hand is up", ctx -> lifted(ctx, FirstPersonExample.RIGHT_HAND) > LIFTED);
            g.screenshot("fpi_a_eat_front");
            g.step("look out of it", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
            g.settleMs(300).screenshot("fpi_a_eat_inside");
            g.step("stop", ctx -> use(ctx, false));
            g.timeoutMs(3_000).waitUntil("the hand goes back down", ctx -> !graphBool(ctx, "EatRight"));
        });

        s.group("drawing a bow holds both arms out", g -> {
            hold(g, new ItemStack(Items.BOW), new ItemStack(Items.ARROW, 64));
            from(g, CameraType.THIRD_PERSON_FRONT);
            restingHands(g);
            g.step("draw", ctx -> use(ctx, true));
            g.timeoutMs(3_000).waitUntil("the graph says aim", ctx -> graphBool(ctx, "Aim"));
            g.check(
                    "and both hands are out",
                    ctx -> lifted(ctx, FirstPersonExample.RIGHT_HAND) > LIFTED
                            && lifted(ctx, FirstPersonExample.LEFT_HAND) > LIFTED);
            g.screenshot("fpi_a_bow_front");
            g.step("look out of it", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
            g.settleMs(300).screenshot("fpi_a_bow_inside");
        });

        // Minecraft's rule, the fifth of the speed written in the example's script from ordinary nodes (InputExample);
        // that no sprint starts is the mover's own rule. Asked for a sprint both times, so the free walk is a sprint
        s.group("with the bow drawn it walks at a fifth and starts no sprint", g -> {
            g.step("walk forward, asking to sprint", ctx -> {
                ctx.mc().options.keySprint.setDown(true);
                ctx.mc().options.keyUp.setDown(true);
            });
            g.settleMs(400)
                    .step("from here", ctx -> ctx.put(FROM, ctx.mc().player.position()));
            g.settleMs(1000)
                    .check("not sprinting while it draws", ctx -> !sprinting(ctx))
                    .step("how far, drawn", ctx -> ctx.put(DRAWN, travelled(ctx)));
            g.step("let the bow go", ctx -> use(ctx, false));
            g.settleMs(600)
                    .step("from here", ctx -> ctx.put(FROM, ctx.mc().player.position()));
            // a fifth of a walk against a sprint, 1.3 walks: about 0.15. Minecraft's own 0.2 on top of the script's
            // would make it 0.03, so the bounds tell the rule applied once from twice
            g.settleMs(1000).check("free, it sprints, about seven times as far", ctx -> {
                double drawn = ctx.<Double>get(DRAWN);
                double free = travelled(ctx);
                ctx.log(String.format(Locale.ROOT, "%.2f blocks drawn, %.2f free: %.3f", drawn, free, drawn / free));
                return sprinting(ctx) && drawn / free > 0.08 && drawn / free < 0.3;
            });
            g.step("stop walking", ctx -> {
                ctx.mc().options.keyUp.setDown(false);
                ctx.mc().options.keySprint.setDown(false);
            });
        });

        s.group("blocking holds the shield across the chest", g -> {
            hold(g, ItemStack.EMPTY, ItemStack.EMPTY);
            g.server("a shield in the off hand", sc -> sc.player()
                    .setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD)));
            from(g, CameraType.THIRD_PERSON_FRONT);
            restingHands(g);
            g.step("block", ctx -> use(ctx, true));
            g.timeoutMs(3_000).waitUntil("the graph says the left arm blocks", ctx -> graphBool(ctx, "BlockLeft"));
            g.check("and the left hand is up", ctx -> lifted(ctx, FirstPersonExample.LEFT_HAND) > HALF_LIFTED);
            g.screenshot("fpi_a_block_front");
            g.step("look out of it", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
            g.settleMs(300).screenshot("fpi_a_block_inside");
            g.step("stop", ctx -> use(ctx, false));
        });

        // the second prefab: the hand bones' items in first person, Minecraft's hands off
        s.group("with the hand bones' own items, what is held is seen in their hands from inside", g -> {
            g.server("take the first off", sc -> sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es unmount @s " + MOUNT));
        });
        wear(s, HANDS);
        s.group("drawing a bow with the hand bones' own items", g -> {
            hold(g, new ItemStack(Items.BOW), new ItemStack(Items.ARROW, 64));
            g.step("look out of it", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
            g.step("record what it draws", ctx -> VanillaDrawing.recordDraws(true));
            g.step("draw", ctx -> use(ctx, true));
            g.timeoutMs(3_000).waitUntil("the graph says aim", ctx -> graphBool(ctx, "Aim"));
            g.settleMs(300)
                    .check(
                            "the bow is drawn in the right hand bone, from inside",
                            ctx -> VanillaDrawing.recordedDraws().stream()
                                    .anyMatch(line -> line.startsWith("item minecraft:bow")))
                    .screenshot("fpi_b_bow_inside");
            g.step("stop", ctx -> use(ctx, false));
        });
        s.group("eating with the hand bones' own items", g -> {
            hold(g, new ItemStack(Items.GOLDEN_APPLE, 64), ItemStack.EMPTY);
            g.step("eat", ctx -> use(ctx, true));
            g.timeoutMs(3_000).waitUntil("the graph says the right hand eats", ctx -> graphBool(ctx, "EatRight"));
            g.settleMs(300).screenshot("fpi_b_eat_inside");
            g.step("stop", ctx -> use(ctx, false));
        });
        s.group("blocking with the hand bones' own items", g -> {
            hold(g, ItemStack.EMPTY, ItemStack.EMPTY);
            g.server("a shield in the off hand", sc -> sc.player()
                    .setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD)));
            g.step("block", ctx -> use(ctx, true));
            g.timeoutMs(3_000).waitUntil("the graph says the left arm blocks", ctx -> graphBool(ctx, "BlockLeft"));
            g.settleMs(300).screenshot("fpi_b_block_inside");
            g.step("stop", ctx -> use(ctx, false));
        });

        s.teardownServer("take it off and empty the hands", sc -> {
            var player = sc.player();
            var source = player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            player.getInventory().clearContent();
            player.setGameMode(GameType.CREATIVE);
        });
    }

    // ---- the body ----

    private static void wear(ScenarioBuilder s, String which) {
        s.server("stand level and wear " + which, sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                    ResourceLocation prefab = sc.get(which);
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    player.createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "es mount @s " + MOUNT + " " + prefab + " replace");
                })
                .timeoutMs(15_000)
                .waitUntil("the body reaches this client", ctx -> body(ctx) != null && blueprint(ctx) != null);
    }

    /** The main hand and, in the inventory's first free slot, what goes with it (arrows for a bow). */
    private static void hold(ScenarioBuilder g, ItemStack main, ItemStack spare) {
        g.server("hold " + main, sc -> {
            var player = sc.player();
            player.getInventory().clearContent();
            player.setItemInHand(InteractionHand.MAIN_HAND, main.copy());
            if (!spare.isEmpty()) {
                player.getInventory().add(spare.copy());
            }
        });
        g.timeoutMs(3_000)
                .waitUntil(
                        "this client holds it",
                        ctx -> ItemStack.isSameItem(ctx.mc().player.getMainHandItem(), main)
                                || main.isEmpty()
                                        && ctx.mc().player.getMainHandItem().isEmpty());
    }

    private static void from(ScenarioBuilder g, CameraType type) {
        g.step("look from " + type, ctx -> ctx.mc().options.setCameraType(type));
    }

    /** Where both hands are with nothing in use, to measure a pose's lift from. */
    private static void restingHands(ScenarioBuilder g) {
        g.settleMs(500).step("where the hands rest", ctx -> {
            Map<String, Float> resting = new LinkedHashMap<>();
            resting.put(FirstPersonExample.RIGHT_HAND, height(ctx, FirstPersonExample.RIGHT_HAND));
            resting.put(FirstPersonExample.LEFT_HAND, height(ctx, FirstPersonExample.LEFT_HAND));
            ctx.put(RESTING, resting);
            ctx.log("resting " + resting);
        });
    }

    /** How far {@code joint} has risen since {@link #restingHands}, in the rig's units. */
    private static float lifted(TestContext ctx, String joint) {
        float now = height(ctx, joint);
        float rest = ctx.<Map<String, Float>>get(RESTING).get(joint);
        ctx.log(String.format(Locale.ROOT, "%s at %.3f, resting %.3f", joint, now, rest));
        return now - rest;
    }

    /** A joint's height in the tree, up the body. */
    private static float height(TestContext ctx, String joint) {
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(body(ctx).root(), byName);
        Matrix4f inTree = byName.get(joint).transform().localToWorld();
        return inTree.m31();
    }

    private static void use(TestContext ctx, boolean down) {
        var key = ctx.mc().options.keyUse.getKey();
        KeyMapping.set(key, down);
        if (down) {
            KeyMapping.click(key);
        }
    }

    private static boolean graphBool(TestContext ctx, String variable) {
        AnimationBlueprintComponent blueprint = blueprint(ctx);
        var instance = blueprint == null ? null : blueprint.instance();
        int slot = instance == null ? -1 : instance.paramIndex(variable);
        return slot >= 0 && instance.getParam(slot) > 0.5f;
    }

    private static boolean sprinting(TestContext ctx) {
        CharacterMovementComponent mover = body(ctx).root().getComponentInChildren(CharacterMovementComponent.class);
        return mover != null && mover.isSprinting();
    }

    /** Horizontal distance since {@code FROM}. */
    private static double travelled(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        Vec3 from = ctx.get(FROM);
        return Math.hypot(player.getX() - from.x, player.getZ() - from.z);
    }

    @Nullable
    private static PrefabInstance body(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        ESEntityRuntime runtime = player == null ? null : ESEntityRuntime.of(player);
        return runtime == null ? null : runtime.instance(MOUNT);
    }

    @Nullable
    private static AnimationBlueprintComponent blueprint(TestContext ctx) {
        PrefabInstance body = body(ctx);
        return body == null ? null : body.root().getComponentInChildren(AnimationBlueprintComponent.class);
    }
}
