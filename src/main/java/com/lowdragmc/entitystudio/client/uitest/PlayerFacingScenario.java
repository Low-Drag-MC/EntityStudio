package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.movement.turn.TurnMode;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverride;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacing;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacingComponent;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacingComponent.Mode;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The built-in player's facing settings on the real local player</b> (doc 89): keys held through the real input,
 * vanilla moving the body, this client turning it and the server holding it where this client says. Vanilla's way
 * first, as the built-in body comes; then the body set on the server to face its walk — and a teleport and a knock
 * leaving it be — and to face the camera, in third and first person, a locked Turn Window holding it there; then on
 * vanilla's way, Turn Windows opened on this client turning the body to the view and to the keys, which the server
 * takes from it. Last, set to face its walk again with no key held it turns to the last walk, made on vanilla's way;
 * and a riptide spin and an elytra glide leave it to vanilla.
 */
@LDLRegisterClient(
        name = "es_player_facing",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PlayerFacingScenario implements UIScenario {

    /** Where each walk sets off from, facing south. */
    @Nullable
    private static volatile Vec3 home;

    /** Where the body faced before something moved it without the keys. */
    private static volatile float noted;

    /** The window this client opened, to close it in the teardown too should a step fail with it open. */
    @Nullable
    private static volatile TurnOverride window;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.setGameMode(GameType.CREATIVE)
                .server("stand the player on the ground facing south, in daylight", sc -> {
                    var player = sc.player();
                    player.getAbilities().flying = false;
                    player.onUpdateAbilities();
                    home = player.position();
                    command(sc, "time set noon");
                })
                .settleMs(400);
        EsUiTest.esCommand(s, "mount @s body es:player skin");
        // from behind before anything is asked of the blueprint: a body is animated where it is drawn, and the local
        // player in first person is not
        s.step("watch from behind", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK))
                .timeoutMs(15_000)
                .waitUntil(
                        "the body and its facing settings reach this client",
                        ctx -> PlayerFacing.of(ctx.mc().player) != null)
                .timeoutMs(10_000)
                .waitUntil("and its blueprint resolves", ctx -> param(ctx.mc().player, "Base", 0) >= 0f);
        home(s, 0f);
        s.check("the built-in body comes on vanilla's way", ctx -> mode(ctx.mc().player) == Mode.VANILLA)
                .checkServer("on the server too", sc -> mode(sc.player()) == Mode.VANILLA);

        // vanilla's way: walking back, the back is to the walk and the body faces the view
        s.step("hold S", ctx -> HeldKeys.hold(ctx.mc().player, -1f, 0f, false))
                .waitMs(1200)
                .check("on vanilla's way the body is drawn facing the view, walking backward", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    float drawn = player.yBodyRot + bodyTurn(player);
                    ctx.log("vanilla, S: body " + player.yBodyRot + ", drawn " + drawn);
                    return off(drawn, 0f) < 30f && player.getZ() < home.z - 1.0;
                });
        stop(s);
        home(s, 0f);

        // facing the walk
        s.server("set the body to face its walk, on the server", sc -> PlayerFacing.of(sc.player())
                        .setMode(Mode.MOVEMENT))
                .timeoutMs(5_000)
                .waitUntil("the setting reaches this client", ctx -> mode(ctx.mc().player) == Mode.MOVEMENT)
                .step("hold S", ctx -> HeldKeys.hold(ctx.mc().player, -1f, 0f, false))
                .waitMs(1200)
                .check("walking north with the view south, the body turns round to the walk, drawn so", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("movement, S: body " + player.yBodyRot + ", drawn turn " + bodyTurn(player) + ", view "
                            + player.getYRot());
                    return off(player.yBodyRot, 180f) < 20f
                            && Math.abs(bodyTurn(player)) < 5f
                            && off(player.getYRot(), 0f) < 1f;
                })
                .checkServer("and the server's body faces the walk too: its hits come from there", sc -> {
                    sc.log("server body " + sc.player().yBodyRot);
                    return off(sc.player().yBodyRot, 180f) < 30f;
                });
        stop(s);
        s.step("turn the view west, standing", ctx -> look(ctx.mc().player, 90f))
                .waitMs(600)
                .check("standing, the body stays where the walk left it", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("movement, standing, view west: body " + player.yBodyRot);
                    return off(player.yBodyRot, 180f) < 20f;
                })
                .step("hold A", ctx -> HeldKeys.hold(ctx.mc().player, 0f, 1f, false))
                .waitMs(1000)
                .check("A, with the view west, walks south and the body turns to it", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("movement, A: body " + player.yBodyRot + ", view " + player.getYRot());
                    return off(player.yBodyRot, 0f) < 20f && Math.abs(bodyTurn(player)) < 5f;
                })
                .checkServer("on the server too", sc -> {
                    sc.log("server body " + sc.player().yBodyRot);
                    return off(sc.player().yBodyRot, 0f) < 30f;
                });
        stop(s);

        // only the keys turn it: a teleport or a knock moves the body without turning it toward where it went
        s.step("note where the body faces", ctx -> noted = ctx.mc().player.yBodyRot);
        home(s, 0f);
        s.check("⭐ a teleport turns nothing", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("teleported: body " + player.yBodyRot + ", was " + noted);
                    return off(player.yBodyRot, noted) < 3f;
                })
                .server("knock the player east", sc -> {
                    sc.player().knockback(1.0, -1.0, 0.0);
                    sc.player().hurtMarked = true;
                })
                .waitMs(800)
                .check("⭐ knocked east, the body stays where it faced", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("knocked: " + (player.getX() - home.x) + " blocks east, body " + player.yBodyRot);
                    return player.getX() - home.x > 0.5 && off(player.yBodyRot, noted) < 3f;
                })
                .checkServer("on the server too", sc -> {
                    sc.log("server body " + sc.player().yBodyRot);
                    return sc.player().getX() - home.x > 0.5 && off(sc.player().yBodyRot, noted) < 5f;
                });
        stop(s);
        home(s, 0f);

        // first person: the body still faces the walk; only a body drawn in first person would be drawn to the view
        s.step("first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON))
                .check(
                        "the body's own player, in first person, would draw it facing the view",
                        ctx -> PlayerFacing.drawnFacingView(ctx.mc().player))
                .step("hold A", ctx -> HeldKeys.hold(ctx.mc().player, 0f, 1f, false))
                .waitMs(1000)
                .check("in first person the body still faces the walk, east", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("movement, first person, A: body " + player.yBodyRot);
                    return off(player.yBodyRot, -90f) < 20f;
                })
                .checkServer("on the server too", sc -> off(sc.player().yBodyRot, -90f) < 30f);
        stop(s);
        s.server("set it to turn to the walk in first person too", sc -> PlayerFacing.of(sc.player())
                        .setOrientToMovementFirstPerson(true))
                .timeoutMs(5_000)
                .waitUntil(
                        "and this client no longer draws it to the view",
                        ctx -> !PlayerFacing.drawnFacingView(ctx.mc().player))
                .step("third person", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        home(s, 0f);

        // facing the camera
        s.server("set the body to face the camera, on the server", sc -> PlayerFacing.of(sc.player())
                        .setMode(Mode.CAMERA))
                .timeoutMs(5_000)
                .waitUntil("the setting reaches this client", ctx -> mode(ctx.mc().player) == Mode.CAMERA)
                .step("turn the view west and hold D", ctx -> {
                    look(ctx.mc().player, 90f);
                    HeldKeys.hold(ctx.mc().player, 0f, -1f, false);
                })
                .waitMs(1000)
                .check("walking north, the body faces the view, west", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("camera, D: body " + player.yBodyRot + ", drawn turn " + bodyTurn(player));
                    return off(player.yBodyRot, 90f) < 5f && Math.abs(bodyTurn(player)) < 5f && player.getZ() < home.z;
                })
                .checkServer("on the server too", sc -> {
                    sc.log("server body " + sc.player().yBodyRot);
                    return off(sc.player().yBodyRot, 90f) < 10f;
                });
        stop(s);

        // a locked Turn Window over facing the camera holds the body; closed, the camera turns it on from there
        s.step("look south", ctx -> look(ctx.mc().player, 0f))
                .waitMs(1000)
                .check("facing the camera, standing, the body comes round with the view", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("camera, view south: body " + player.yBodyRot);
                    return off(player.yBodyRot, 0f) < 5f;
                })
                .step("open a locked Turn Window on this client", ctx -> {
                    TurnOverride open = TurnOverride.of(TurnMode.LOCKED, TurnOverride.INSTANT);
                    window = open;
                    BodyFacing.pushTurnOverride(ctx.mc().player, open);
                })
                .step("turn the view west", ctx -> look(ctx.mc().player, 90f))
                .waitMs(600)
                .check("⭐ the window holds the body over facing the camera", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("camera, locked window, view west: body " + player.yBodyRot);
                    return off(player.yBodyRot, 0f) < 2f;
                })
                .checkServer("on the server too", sc -> {
                    sc.log("server body " + sc.player().yBodyRot);
                    return off(sc.player().yBodyRot, 0f) < 3f;
                })
                .step("close the window", ctx -> closeWindow(ctx.mc().player))
                .timeoutMs(2_000)
                .waitUntil("the camera turns the body again", ctx -> off(ctx.mc().player.yBodyRot, 90f) < 2f)
                .timeoutMs(3_000)
                .waitUntilServer("and the server's", sc -> off(sc.player().yBodyRot, 90f) < 3f)
                .step("look south again", ctx -> look(ctx.mc().player, 0f))
                .timeoutMs(2_000)
                .waitUntil("the body comes round with it", ctx -> off(ctx.mc().player.yBodyRot, 0f) < 2f);

        // back to vanilla's way
        s.server("back to vanilla's way, on the server", sc -> PlayerFacing.of(sc.player())
                        .setMode(Mode.VANILLA))
                .timeoutMs(5_000)
                .waitUntil("the setting reaches this client", ctx -> mode(ctx.mc().player) == Mode.VANILLA);
        home(s, 0f);

        // a Turn Window on vanilla's way: the body turns to the view while it is open, and the server follows it
        s.step("turn the view west", ctx -> look(ctx.mc().player, 90f))
                .waitMs(600)
                .check("vanilla leaves the standing body within the head's reach, short of the view", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("vanilla, view west: body " + player.yBodyRot);
                    return off(player.yBodyRot, 90f) > 30f;
                })
                .step("open a Turn Window to the view on this client", ctx -> {
                    TurnOverride open = TurnOverride.of(TurnMode.CONTROL_ROTATION, TurnOverride.INSTANT);
                    window = open;
                    BodyFacing.pushTurnOverride(ctx.mc().player, open);
                })
                .timeoutMs(2_000)
                .waitUntil("the body turns to the view", ctx -> off(ctx.mc().player.yBodyRot, 90f) < 1f)
                .timeoutMs(3_000)
                .waitUntilServer("and the server takes the body's angle from this client", sc -> {
                    sc.log("server body " + sc.player().yBodyRot);
                    return off(sc.player().yBodyRot, 90f) < 2f;
                })
                .step("turn the view north-west", ctx -> look(ctx.mc().player, 150f))
                .timeoutMs(2_000)
                .waitUntil("the body goes on with the view", ctx -> off(ctx.mc().player.yBodyRot, 150f) < 1f)
                .timeoutMs(3_000)
                .waitUntilServer("and so does the server's", sc -> off(sc.player().yBodyRot, 150f) < 2f)
                .step("close the window", ctx -> closeWindow(ctx.mc().player))
                .timeoutMs(3_000)
                .waitUntilServer(
                        "the server lets go of the angle this client sent",
                        sc -> Float.isNaN(IESEntity.of(sc.player()).esRootMotionYaw()))
                .check("and this client's body is on vanilla's way again", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("window closed: body " + player.yBodyRot + ", held " + BodyFacing.turnOverride(player));
                    return BodyFacing.turnOverride(player) == null && off(player.yBodyRot, 150f) <= 51f;
                });
        home(s, 0f);

        // a Turn Window after the keys on vanilla's way: D with the view south walks west, and the body turns to the
        // walk, further than vanilla lets it from the view
        s.step("open a Turn Window after the keys on this client", ctx -> {
                    TurnOverride open = TurnOverride.of(TurnMode.MOVEMENT, 360f);
                    window = open;
                    BodyFacing.pushTurnOverride(ctx.mc().player, open);
                })
                .step("hold D", ctx -> HeldKeys.hold(ctx.mc().player, 0f, -1f, false))
                .waitMs(1000)
                .check("⭐ walking west with the view south, the body turns to the walk", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("vanilla, keys window, D: body " + player.yBodyRot + ", view " + player.getYRot());
                    return off(player.yBodyRot, 90f) < 5f
                            && off(player.getYRot(), 0f) < 1f
                            && player.getX() < home.x - 1.0;
                })
                .checkServer("on the server too", sc -> {
                    sc.log("server body " + sc.player().yBodyRot);
                    return off(sc.player().yBodyRot, 90f) < 10f;
                });
        stop(s);
        s.step("close the window", ctx -> closeWindow(ctx.mc().player))
                .timeoutMs(3_000)
                .waitUntilServer(
                        "the server lets go of the angle this client sent",
                        sc -> Float.isNaN(IESEntity.of(sc.player()).esRootMotionYaw()));

        // set to face its walk with no key held, the body turns to the last walk, one made on vanilla's way, not to
        // the keys pushed the last time it faced its walk
        home(s, 0f);
        s.server("set the body to face its walk again", sc -> PlayerFacing.of(sc.player())
                        .setMode(Mode.MOVEMENT))
                .timeoutMs(5_000)
                .waitUntil("the setting reaches this client", ctx -> mode(ctx.mc().player) == Mode.MOVEMENT)
                .step("hold A", ctx -> HeldKeys.hold(ctx.mc().player, 0f, 1f, false))
                .waitMs(1000)
                .check("A with the view south walks east, the body turned to it", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("movement, A: body " + player.yBodyRot);
                    return off(player.yBodyRot, -90f) < 5f;
                });
        stop(s);
        s.server("back to vanilla's way", sc -> PlayerFacing.of(sc.player()).setMode(Mode.VANILLA))
                .timeoutMs(5_000)
                .waitUntil("the setting reaches this client", ctx -> mode(ctx.mc().player) == Mode.VANILLA)
                .timeoutMs(3_000)
                .waitUntilServer(
                        "the server lets go of the angle this client sent",
                        sc -> Float.isNaN(IESEntity.of(sc.player()).esRootMotionYaw()));
        home(s, 0f);
        s.step("hold W", ctx -> HeldKeys.hold(ctx.mc().player, 1f, 0f, false))
                .waitMs(1000)
                .check("on vanilla's way W walks south, facing it", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("vanilla, W: body " + player.yBodyRot + ", " + (player.getZ() - home.z) + " blocks south");
                    return off(player.yBodyRot, 0f) < 5f && player.getZ() > home.z + 1.0;
                });
        stop(s);
        s.step("turn the view west, standing", ctx -> look(ctx.mc().player, 90f))
                .waitMs(400)
                .check("vanilla leaves the body between the walk and the view", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("vanilla, view west: body " + player.yBodyRot);
                    return off(player.yBodyRot, 0f) > 30f && off(player.yBodyRot, 90f) > 30f;
                })
                .server("face its walk, no key held", sc -> PlayerFacing.of(sc.player())
                        .setMode(Mode.MOVEMENT))
                .timeoutMs(5_000)
                .waitUntil("the setting reaches this client", ctx -> mode(ctx.mc().player) == Mode.MOVEMENT)
                .waitMs(600)
                .check("⭐ the body turns to the last walk, south, not east where A last pushed it", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("movement again, no key: body " + player.yBodyRot);
                    return off(player.yBodyRot, 0f) < 5f;
                })
                .checkServer("on the server too", sc -> {
                    sc.log("server body " + sc.player().yBodyRot);
                    return off(sc.player().yBodyRot, 0f) < 10f;
                });

        // a riptide spin is vanilla's to draw: the settings let go of the body while it lasts, then turn it back
        s.server("spin as a riptide trident does", sc -> sc.player()
                        .startAutoSpinAttack(40, 0f, new ItemStack(Items.TRIDENT)))
                .timeoutMs(2_000)
                .waitUntil("this client sees it spin", ctx -> ctx.mc().player.isAutoSpinAttack())
                .waitMs(300)
                .check(
                        "⭐ spinning, the body is vanilla's: no more than 50 from the view, not held at the walk",
                        ctx -> {
                            LocalPlayer player = ctx.mc().player;
                            ctx.log("riptide: body " + player.yBodyRot + ", spinning " + player.isAutoSpinAttack());
                            return player.isAutoSpinAttack() && off(player.yBodyRot, 40f) < 5f;
                        })
                .checkServer(
                        "⭐ and the server lets go of the angle this client sent",
                        sc -> Float.isNaN(IESEntity.of(sc.player()).esRootMotionYaw()))
                .timeoutMs(4_000)
                .waitUntil("the spin ends", ctx -> !ctx.mc().player.isAutoSpinAttack())
                .timeoutMs(2_000)
                .waitUntil(
                        "the settings turn the body back to the last walk",
                        ctx -> off(ctx.mc().player.yBodyRot, 0f) < 2f);

        // an elytra glide is vanilla's to draw too: the body turns toward the glide, within 50 of the view
        s.server("an elytra on, high up, looking west", sc -> {
                    sc.player().setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
                    sc.player().connection.teleport(home.x, home.y + 30, home.z, 90f, 0f);
                })
                .timeoutMs(3_000)
                .waitUntil("this client is up there", ctx -> ctx.mc().player.getY() > home.y + 20)
                .timeoutMs(3_000)
                .waitUntilServer(
                        "and off the ground on the server", sc -> !sc.player().onGround())
                .server("glide", sc -> sc.player().startFallFlying())
                .timeoutMs(3_000)
                .waitUntil("this client glides", ctx -> ctx.mc().player.isFallFlying())
                .waitMs(600)
                .check("⭐ gliding, the body is vanilla's: off the walk, no more than 50 from the view", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    ctx.log("glide: body " + player.yBodyRot + ", gliding " + player.isFallFlying());
                    return player.isFallFlying() && off(player.yBodyRot, 0f) > 30f && off(player.yBodyRot, 90f) <= 51f;
                })
                .checkServer(
                        "⭐ and the server lets go of the angle this client sent",
                        sc -> Float.isNaN(IESEntity.of(sc.player()).esRootMotionYaw()))
                .server("land, the elytra off", PlayerFacingScenario::takeTheElytraOff);
        home(s, 0f);

        s.teardown("give the keys and the camera back", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                closeWindow(player);
                HeldKeys.release(player);
            }
            ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
        });
        s.teardownServer("take the body off", sc -> {
            takeTheElytraOff(sc);
            command(sc, "es unmount @s body");
            sc.player().getAbilities().flying = false;
            sc.player().onUpdateAbilities();
        });
    }

    private static void takeTheElytraOff(ServerContext sc) {
        sc.player().stopFallFlying();
        if (sc.player().getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
            sc.player().setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        }
    }

    /** Let go of the keys and wait for the player to stop. */
    private static void stop(ScenarioBuilder s) {
        s.step("let go", ctx -> HeldKeys.release(ctx.mc().player))
                .timeoutMs(3_000)
                .waitUntil(
                        "the player stops",
                        ctx -> ctx.mc().player.getDeltaMovement().horizontalDistanceSqr() < 1e-4);
    }

    /** Back where the walks set off from, the view at {@code yaw}, the body left as it was. */
    private static void home(ScenarioBuilder s, float yaw) {
        s.server("back to the start", sc -> {
                    Vec3 at = home;
                    sc.player().connection.teleport(at.x, at.y, at.z, yaw, 0f);
                })
                .timeoutMs(3_000)
                .waitUntil(
                        "this client is there",
                        ctx -> ctx.mc().player.position().distanceToSqr(home) < 0.01)
                .waitMs(200);
    }

    private static void closeWindow(LocalPlayer player) {
        TurnOverride open = window;
        if (open != null) {
            window = null;
            BodyFacing.popTurnOverride(player, open);
        }
    }

    /** The view alone: the body is left to whatever turns it. */
    private static void look(LocalPlayer player, float yaw) {
        player.setYRot(yaw);
        player.yRotO = yaw;
        player.setYHeadRot(yaw);
        player.yHeadRotO = yaw;
    }

    @Nullable
    private static Mode mode(@Nullable Player player) {
        PlayerFacingComponent facing = PlayerFacing.of(player);
        return facing == null ? null : facing.mode();
    }

    private static float off(float a, float b) {
        return Math.abs(Mth.wrapDegrees(a - b));
    }

    /** How far the body is drawn from its angle this frame, degrees, as the blueprint was last told. */
    private static float bodyTurn(LocalPlayer player) {
        return -param(player, VanillaPlayerAnimUpdate.BODY_TURN, 1);
    }

    private static float param(@Nullable LocalPlayer player, String name, int component) {
        PrefabInstance instance = player == null ? null : IESEntity.of(player).esInstance(ESMount.BODY);
        ESObject root = instance == null ? null : instance.root();
        AnimationBlueprintComponent animator =
                root == null ? null : root.getComponent(AnimationBlueprintComponent.class);
        AnimGraphInstance graph = animator == null ? null : animator.instance();
        int slot = graph == null ? -1 : graph.paramIndex(name);
        return slot < 0 ? -1f : graph.getParam(slot + component);
    }

    private static void command(ServerContext sc, String command) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }
}
