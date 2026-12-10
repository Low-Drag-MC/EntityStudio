package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.prefab.PerspectivePass;
import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.client.runtime.ESMountRenderer;
import com.lowdragmc.entitystudio.gui.editor.example.FirstPersonExample;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.VanillaHands;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FirstPersonRender;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * {@code /es example first_person} worn (doc 67 §8's acceptance): a sword and a shield in the hands, seen from the
 * front, left-handed, and from inside the head.
 */
@LDLRegisterClient(
        name = "es_first_person_example",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FirstPersonExampleScenario implements UIScenario {

    private static final String NAME = "McManFirstPerson";
    private static final String MOUNT = "body";
    private static final String PREFAB = "es.fpx_prefab";

    private static final String SWORD_RIGHT = "item minecraft:diamond_sword x1 @thirdperson_righthand";
    private static final String SHIELD_LEFT = "item minecraft:shield x1 @thirdperson_lefthand";
    private static final String SWORD_LEFT = "item minecraft:diamond_sword x1 @thirdperson_lefthand";
    private static final String SHIELD_RIGHT = "item minecraft:shield x1 @thirdperson_righthand";

    private static final String DOWN = "es.fpx_down";
    private static final String ITEMS_OVER_BODY = "es.fpx_items_over_body";
    private static final String ITEMS_ALONE = "es.fpx_items_alone";
    private static final String UNBLOCKED = "es.fpx_unblocked";
    private static final String WALL = "es.fpx_wall";
    /** A sword and a shield on the screen are tens of thousands of pixels at this window; an idle sway a handful. */
    private static final int SEEN = 1500;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "camera")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the example", ctx -> {
            ResourceLocation prefab = FirstPersonExample.install(NAME).prefabRef();
            ctx.put(PREFAB, prefab);
            ctx.log("prefab " + prefab);
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.setGameMode(GameType.SURVIVAL).server("stand level, a sword and a shield in hand", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
        });
        // the camera on the body is put out in front of the face: a body left turned by the scenarios before put it
        // 50° wide of the wall it is to stop at
        EsUiTest.faceBodyAlongTheView(s);
        s.server("wear it", sc -> {
                    var player = sc.player();
                    ResourceLocation prefab = sc.get(PREFAB);
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    player.createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "es mount @s " + MOUNT + " " + prefab + " replace");
                })
                .timeoutMs(15_000)
                .waitUntil(
                        "the body reaches this client",
                        ctx -> runtime(ctx) != null && runtime(ctx).instance(MOUNT) != null)
                // the harness hides the GUI, and with it Minecraft's hands and the first-person layer
                .step("show the GUI, as a player has it", ctx -> ctx.mc().options.hideGui = false);
        s.teardown("hide it again for everybody else", ctx -> {
            ctx.mc().options.hideGui = true;
            VanillaDrawing.recordDraws(false);
            ctx.mc().options.mainHand().set(HumanoidArm.RIGHT);
            ctx.mc().options.broadcastOptions();
        });

        s.group("from the front, the items are in its hands", g -> {
            g.step("look at it from the front", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_FRONT));
            g.settleMs(600).step("record what it draws", ctx -> VanillaDrawing.recordDraws(true));
            g.settleMs(300).check("the sword in the right hand, the shield in the left", ctx -> {
                Set<String> drawn = drawn(ctx);
                return drawn.contains(SWORD_RIGHT) && drawn.contains(SHIELD_LEFT);
            });
            g.screenshot("fpx_01_front");
            g.step("turn the view a quarter round it", ctx -> turn(ctx, 90f));
            g.settleMs(400).screenshot("fpx_01_side");
            g.step("and back", ctx -> turn(ctx, 0f));
        });

        s.group("left-handed, the hands swap", g -> {
            g.step("main hand: left", ctx -> {
                ctx.mc().options.mainHand().set(HumanoidArm.LEFT);
                ctx.mc().options.broadcastOptions();
            });
            g.timeoutMs(5_000)
                    .waitUntil("the body is left-handed", ctx -> ctx.mc().player.getMainArm() == HumanoidArm.LEFT);
            g.step("record anew", ctx -> VanillaDrawing.recordDraws(true));
            g.settleMs(300).check("the sword in the left hand, the shield in the right", ctx -> {
                Set<String> drawn = drawn(ctx);
                return drawn.contains(SWORD_LEFT) && drawn.contains(SHIELD_RIGHT);
            });
            g.screenshot("fpx_02_front_left_handed");
            g.step("main hand: right again", ctx -> {
                ctx.mc().options.mainHand().set(HumanoidArm.RIGHT);
                ctx.mc().options.broadcastOptions();
            });
            g.timeoutMs(5_000)
                    .waitUntil("right-handed again", ctx -> ctx.mc().player.getMainArm() == HumanoidArm.RIGHT);
        });

        s.group("in first person, out of its head", g -> {
            g.step("first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
            g.settleMs(600).check("the head's camera places the frame", ctx -> {
                CameraComponent placed = ESCameraDriver.placedCamera();
                return placed != null
                        && placed.owner() != null
                        && placed.owner().name().equals(FirstPersonExample.CAMERA);
            });
            g.check("at Minecraft's eye height, in front of the head's centre at the face", ctx -> {
                double forward = forward(ctx);
                double up = fromEyes(ctx).y;
                return Math.abs(up) < 0.06 && forward > 0.1 && forward < 0.35;
            });
            g.check(
                    "the body is drawn over the view",
                    ctx -> ESMountRenderer.drawsAnyIn(studio(ctx), PerspectivePass.FIRST_PERSON_LAYER)
                            && runtime(ctx).drawnRecently());
            g.step("record anew", ctx -> VanillaDrawing.recordDraws(true));
            g.settleMs(300).check("the hand bones' items are left to Minecraft", ctx -> drawn(ctx).stream()
                    .noneMatch(line -> line.startsWith("item ")));
            g.screenshot("fpx_03_first_person_ahead");
            g.step("look down", ctx -> {
                LocalPlayer player = ctx.mc().player;
                player.setXRot(70f);
                player.xRotO = 70f;
            });
            g.settleMs(400).screenshot("fpx_04_first_person_down");
        });

        // The body is nearer the eyes than the items Minecraft places on the screen. Drawn over it, they show as
        // much of themselves as with no body at all; behind it, the chest takes a bite out of them.
        s.group("looking down, Minecraft's items are over the body", g -> {
            itemPixels(g, ITEMS_OVER_BODY);
            g.step(
                    "hide the body in first person",
                    ctx -> mesh(ctx).perspectiveSettings().firstPerson = FirstPersonRender.HIDE);
            g.settleMs(300);
            itemPixels(g, ITEMS_ALONE);
            g.check("as much of them is seen as with no body", ctx -> {
                int over = ctx.get(ITEMS_OVER_BODY);
                int alone = ctx.get(ITEMS_ALONE);
                ctx.log(over + " item pixels over the body, " + alone + " with none");
                return alone > SEEN && over >= alone * 0.9;
            });
            g.step("the body again", ctx -> mesh(ctx).perspectiveSettings().firstPerson = FirstPersonRender.LAYER);
            g.step("look ahead", ctx -> {
                LocalPlayer player = ctx.mc().player;
                player.setXRot(0f);
                player.xRotO = 0f;
            });
        });

        // a head leans out of the body's box in a swing; against a wall the camera on it would see through
        s.group("a camera on its object stops at a wall", g -> {
            g.step(
                    "put it two blocks out in front of the face",
                    ctx -> camera(ctx).owner().transform().localPosition(0f, FirstPersonExample.EYES_ABOVE_NECK, -2f));
            g.settleMs(300).step("nothing in the way: remember how far out it is", ctx -> {
                ctx.put(UNBLOCKED, forward(ctx));
                LocalPlayer player = ctx.mc().player;
                ctx.require("facing south, where the wall goes", Math.abs(Mth.wrapDegrees(player.getYRot())) < 1f);
                Vec3 eyes = player.getEyePosition();
                // the block whose near face is more than the body's half width out, so it is not in the body's box
                ctx.put(WALL, BlockPos.containing(eyes.x, eyes.y, Math.floor(eyes.z + 0.3) + 1));
            });
            g.server("a wall in front of the face", sc -> sc.level()
                    .setBlockAndUpdate(sc.<BlockPos>get(WALL), Blocks.STONE.defaultBlockState()));
            g.timeoutMs(5_000).waitUntil("this client has it", ctx -> ctx.level()
                    .getBlockState(ctx.<BlockPos>get(WALL))
                    .is(Blocks.STONE));
            g.settleMs(200).check("it stops at the wall's face", ctx -> {
                double face = ctx.<BlockPos>get(WALL).getZ() - ctx.mc().player.getEyePosition().z;
                double unblocked = ctx.get(UNBLOCKED);
                double forward = forward(ctx);
                ctx.log(String.format(
                        Locale.ROOT,
                        "out %.3f with nothing in the way; the face %.3f; now %.3f",
                        unblocked,
                        face,
                        forward));
                // short of it by more than the near plane's 0.05, or the picture shows what is behind it
                return unblocked > face + 0.1 && forward < face - 0.05 && forward > face - 0.25;
            });
            g.server("take the wall away", sc -> sc.level()
                    .setBlockAndUpdate(sc.<BlockPos>get(WALL), Blocks.AIR.defaultBlockState()));
            g.step("and the camera back to the face", ctx -> camera(ctx)
                    .owner()
                    .transform()
                    .localPosition(0f, FirstPersonExample.EYES_ABOVE_NECK, -FirstPersonExample.EYES_FORWARD));
        });

        s.teardownServer("take the body off and empty the hands", sc -> {
            BlockPos wall = sc.get(WALL);
            if (wall != null) {
                sc.level().setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
            }
            var player = sc.player();
            var source = player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            player.setGameMode(GameType.CREATIVE);
        });
    }

    /** How many pixels Minecraft's items take up on the screen: the picture with them, against the one without. */
    private static void itemPixels(ScenarioBuilder g, String into) {
        g.step("the items on", ctx -> camera(ctx).vanillaHands = VanillaHands.ITEMS_ONLY);
        g.settleMs(300).step("remember the picture", ctx -> ctx.put(DOWN, EsUiTest.screenSnapshot()));
        g.step("the items off", ctx -> camera(ctx).vanillaHands = VanillaHands.NONE);
        g.settleMs(300)
                .step(
                        "count what went",
                        ctx -> ctx.put(into, EsUiTest.pixelsDiffering(ctx.get(DOWN), EsUiTest.screenSnapshot(), 24)));
        g.step("the items on again", ctx -> camera(ctx).vanillaHands = VanillaHands.ITEMS_ONLY);
    }

    /** Where the frame's camera is, from the player's eyes. */
    private static Vec3 fromEyes(TestContext ctx) {
        return ctx.mc()
                .gameRenderer
                .getMainCamera()
                .getPosition()
                .subtract(ctx.mc().player.getEyePosition());
    }

    /** How far the frame's camera is in front of the player's eyes, along where the player faces. */
    private static double forward(TestContext ctx) {
        Vec3 fromEyes = fromEyes(ctx);
        double forward =
                fromEyes.dot(Vec3.directionFromRotation(0f, ctx.mc().player.getYRot()));
        ctx.log(String.format(
                Locale.ROOT, "camera %s from the eyes: %.3f up, %.3f forward", fromEyes, fromEyes.y, forward));
        return forward;
    }

    private static SkinnedMeshRendererComponent mesh(TestContext ctx) {
        ESObject root = runtime(ctx).instance(MOUNT).root();
        return root.getComponentInChildren(SkinnedMeshRendererComponent.class);
    }

    private static void turn(TestContext ctx, float yaw) {
        LocalPlayer player = ctx.mc().player;
        player.setYRot(yaw);
        player.yRotO = yaw;
    }

    private static CameraComponent camera(TestContext ctx) {
        return ESCameraDriver.placedCamera();
    }

    private static Set<String> drawn(TestContext ctx) {
        Set<String> drawn = VanillaDrawing.recordedDraws();
        ctx.log("drawn " + drawn);
        return drawn;
    }

    private static ESEntityRuntime runtime(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? null : ESEntityRuntime.of(player);
    }

    private static IESEntity studio(TestContext ctx) {
        return (IESEntity) ctx.mc().player;
    }
}
