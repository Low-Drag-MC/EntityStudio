package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import com.lowdragmc.entitystudio.runtime.player.PlayerMaterials;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate.BaseState;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>The built-in player ({@code es:player}) on the real local player</b>, mounted with {@code skin} so vanilla keeps
 * moving it (doc 71 §11): it builds from what ships in the jar (no library, no dev assets), its blueprint picks the
 * state from vanilla's flags, the wearer's skin settings switch its parts, and each state is photographed from the
 * front for a person to look at.
 */
@LDLRegisterClient(
        name = "es_player_prefab",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PlayerPrefabScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    /** Where the walk set off from, for the server to put the player back: one JVM, the client's step sets it. */
    private static volatile Vec3 walkFrom = Vec3.ZERO;

    /** Where the glide went up from, for the server to land the player: set on the server, read on this client. */
    @Nullable
    private static volatile Vec3 glideFrom;

    @Override
    public void define(ScenarioBuilder s) {
        s.setGameMode(GameType.CREATIVE)
                .server("stand the player on the ground facing south, in daylight", sc -> {
                    var player = sc.player();
                    player.getAbilities().flying = false;
                    player.onUpdateAbilities();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    player.createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "time set noon");
                })
                .settleMs(400);
        // vanilla first, the same items in the same hands, to hold ours against
        s.step("look at the player from the front", ctx -> {
                    ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                    face(ctx, 0f, 0f);
                })
                .settleMs(600)
                .screenshot("00_vanilla");
        equip(s);
        s.screenshot("00_vanilla_items")
                .step("turn the body from the head", ctx -> turnBody(ctx, TURN))
                .settleMs(60)
                .screenshot("00_vanilla_items_turned")
                .step("face front again", ctx -> face(ctx, 0f, 0f));
        wear(s, "minecraft:carved_pumpkin");
        s.screenshot("00_vanilla_pumpkin");
        wear(s, "minecraft:creeper_head");
        s.screenshot("00_vanilla_mob_head");
        sleep(s);
        s.settleMs(800).screenshot("00_vanilla_sleep");
        wake(s);
        s.server("take the items off again", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "clear @s"))
                .settleMs(400);

        EsUiTest.esCommand(s, "mount @s body es:player skin");
        // in front: a body is animated where it is drawn, and the local player in first person is not
        s.timeoutMs(15_000)
                .waitUntil("the tree builds on this client from the jar's assets", ctx -> animator(ctx) != null)
                .timeoutMs(10_000)
                .waitUntil("and its blueprint resolves", ctx -> param(ctx, "Base") >= 0f)
                .settleMs(800);
        // its cape's cloth built and the body drawn a good few frames since: what is asked of the cape next is about
        // frames it was drawn in, not about a cloth still on its way
        int[] drawnFrames = {0};
        long[] lastDrawn = {0};
        s.timeoutMs(10_000).waitUntil("the cape's cloth is built and the body has been drawn twenty frames", ctx -> {
            ClothInstance cloth = cloak(ctx).clothInstance();
            long drawn = ESEntityRuntime.of(ctx.mc().player).lastDrawnNanos();
            if (cloth == null || cloth.simulation() == null || drawn == lastDrawn[0]) {
                return false;
            }
            lastDrawn[0] = drawn;
            return ++drawnFrames[0] >= 20;
        });

        s.group("standing", g -> g.check("the body is standing", ctx -> base(ctx, BaseState.STAND))
                .check(
                        "nothing of ours drives the player: vanilla still moves it",
                        ctx -> ESEntityRuntime.drivingMover(ctx.mc().player) == null)
                // what the debugger opens: read off the body's own library, so a blueprint built in Java or kept only
                // as its runtime half would have no graph to draw
                .check("its blueprint is an asset with graphs, run by the vanilla player update", ctx -> {
                    ESObject root = tree(ctx);
                    CompoundTag blueprint = root == null
                            ? null
                            : root.tree()
                                    .assets()
                                    .get(ESAssetKinds.BLUEPRINT, animator(ctx).blueprintRef());
                    ctx.log("blueprint " + (blueprint == null ? "missing" : blueprint.getAllKeys()));
                    // every variable the update writes reached the running graph (the document declares missing ones
                    // as it is opened, so counting them there would pass whatever the asset held)
                    var instance = animator(ctx).instance();
                    for (var variable : VanillaPlayerAnimUpdate.VARIABLES) {
                        if (instance.paramIndex(variable.name()) < 0) {
                            ctx.log("the running blueprint has no " + variable.name());
                            return false;
                        }
                    }
                    return blueprint != null
                            && blueprint.contains("main")
                            && "es:vanilla_player"
                                    .equals(blueprint
                                            .getList(ESAssetKinds.BLUEPRINT_JAVA_UPDATES_SEGMENT, Tag.TAG_STRING)
                                            .getString(0));
                })
                // doc 72 §9: the cape is cloth, simulated only while it is drawn; a player with no cape costs nothing
                .check("the cape is cloth, and with no cape to draw it is never stepped", ctx -> {
                    SkinnedMeshRendererComponent cloak = cloak(ctx);
                    ClothInstance cloth = cloak.clothInstance();
                    int stepped = steps(ctx);
                    boolean caped = ctx.mc().player.getSkin().capeTexture() != null;
                    ctx.log("cape " + (caped ? "worn" : "none") + ", cloth frames stepped " + stepped);
                    return PlayerModelAssets.CLOAK_CLOTH.equals(cloak.clothRef())
                            && cloth != null
                            && (caped || (stepped == 0 && !cloth.hasResult()));
                })
                .check("the wide arms are shown, the slim ones are not, for a wide skin", ctx -> {
                    boolean slim =
                            ctx.mc().player.getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM;
                    ctx.log("skin is " + (slim ? "slim" : "wide"));
                    return visible(ctx, slim ? "arms_slim" : "arms_wide")
                            && !visible(ctx, slim ? "arms_wide" : "arms_slim");
                })
                .screenshot("01_stand"));

        // a cape drawn is stepped, and stops where nothing draws it as it stands in the level: the cloak drawn with the
        // skin's material, as a player with a cape has it drawn (this account has none, and giving it one would take
        // vanilla's insides). Under an elytra it is the cape's own material that draws nothing: not covered here
        int[] counted = {0};
        float[][] hung = {null};
        float[] swung = {0};
        s.step("draw the cloak with the skin's material, its cloth falling sideways by a gravity of its own", ctx -> {
                    SkinnedMeshRendererComponent cloak = cloak(ctx);
                    cloak.setMaterials(new String[] {PlayerMaterials.materialFor(PlayerMaterials.SKIN)});
                    // across the body, whichever way the model faces: a cloth that runs swings out from where it hung
                    Vector3f side = cloak.owner()
                            .tree()
                            .hostToWorld(new Matrix4f(), 1f)
                            .transformDirection(new Vector3f(1, 0, 0))
                            .normalize();
                    cloak.clothInteractor().enableGravityOverride(side.mul(25).add(0, -10, 0));
                })
                .timeoutMs(10_000)
                .waitUntil("⭐ drawn, its cloth is stepped: the cape swings out from where it first hung", ctx -> {
                    ESAnimParallel.await();
                    ClothInstance cloth = cloak(ctx).clothInstance();
                    if (cloth == null || !cloth.hasResult()) {
                        return false;
                    }
                    float[] at = cloth.positions();
                    if (hung[0] == null || hung[0].length != at.length) {
                        hung[0] = at.clone();
                        return false;
                    }
                    for (int i = 0; i + 2 < at.length; i += 3) {
                        swung[0] = Math.max(
                                swung[0],
                                new Vector3f(at[i], at[i + 1], at[i + 2])
                                        .distance(hung[0][i], hung[0][i + 1], hung[0][i + 2]));
                    }
                    ctx.log("stepped " + steps(ctx) + ", swung up to " + swung[0]);
                    return steps(ctx) >= 30 && swung[0] > 0.15f;
                })
                .step(
                        "the cloth falls by the level's gravity again",
                        ctx -> cloak(ctx).clothInteractor().disableGravityOverride())
                .step("first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON))
                .waitMs(600)
                .step("count its steps", ctx -> counted[0] = steps(ctx))
                .waitMs(800)
                .check("from inside the body nothing draws it: stepped no more", ctx -> {
                    ctx.log("stepped " + counted[0] + " then " + steps(ctx));
                    return steps(ctx) == counted[0];
                })
                .server("survival, for the inventory's doll", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "gamemode survival"))
                .timeoutMs(5_000)
                .waitUntil("survival here too", ctx -> !ctx.mc().player.getAbilities().instabuild)
                .step("the inventory", ctx -> ctx.mc().setScreen(new InventoryScreen(ctx.mc().player)))
                .timeoutMs(5_000)
                .waitUntil("open", ctx -> ctx.mc().screen instanceof InventoryScreen)
                .waitMs(800)
                .check("the doll drawn in it is posed by the screen: it does not wake the cloth", ctx -> {
                    ctx.log("stepped " + counted[0] + " then " + steps(ctx));
                    return steps(ctx) == counted[0];
                })
                .step("close it; the cloak as it was; the view from the front again", ctx -> {
                    ctx.mc().setScreen(null);
                    cloak(ctx).setMaterials(new String[] {RuntimeMaterials.PLAYER_CAPE});
                    ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                })
                .server("creative again", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "gamemode creative"))
                .timeoutMs(5_000)
                .waitUntil("creative here too", ctx -> ctx.mc().player.getAbilities().instabuild);

        s.step(
                        "hide the hat layer in Skin Customisation",
                        ctx -> ctx.mc().options.toggleModelPart(PlayerModelPart.HAT, false))
                .timeoutMs(5_000)
                .waitUntil("the hat layer follows the setting", ctx -> !visible(ctx, "layer_hat"))
                .step("and show it again", ctx -> ctx.mc().options.toggleModelPart(PlayerModelPart.HAT, true))
                .timeoutMs(5_000)
                .waitUntil("and back", ctx -> visible(ctx, "layer_hat"));

        equip(s);
        s.screenshot("02_armour_and_items")
                .step("turn the body from the head", ctx -> turnBody(ctx, TURN))
                .timeoutMs(5_000)
                .waitUntil("the head stays on the view while the body turns", ctx -> {
                    float yaw = param(ctx, "HeadYaw", 1);
                    ctx.log("head turn y " + yaw);
                    return Math.abs(yaw) > 20f;
                })
                .screenshot("03_body_turned_from_head")
                // the head turned off the body nods about its own side, not the body's (which would roll it)
                .step("and look down too", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    player.setXRot(40f);
                    player.xRotO = 40f;
                })
                .timeoutMs(5_000)
                .waitUntil("the head nods 40 degrees and stays level side to side", ctx -> {
                    Map<String, ESObject> byName = new LinkedHashMap<>();
                    ESObject.collectByName(tree(ctx), byName);
                    var head = byName.get("head").transform().localToWorld();
                    var side = head.transformDirection(new Vector3f(1, 0, 0)).normalize();
                    var face = head.transformDirection(new Vector3f(0, 0, 1)).normalize();
                    ctx.log("head side " + side + " face " + face);
                    // the idle's own head moves a few degrees; a roll from pitching about the body's side was 25
                    return Math.abs(side.y) < 0.15f && face.y < -0.5f;
                })
                .step("face front again", ctx -> face(ctx, 0f, 0f));

        // the head slot as vanilla draws it: a helmet is the armour meshes', anything else goes on the head
        s.step("record what reaches the item renderer", ctx -> VanillaDrawing.recordDraws(true))
                .settleMs(200)
                .check("a helmet is not drawn again as an item on the head (the sword in hand is)", ctx -> {
                    var draws = VanillaDrawing.recordedDraws();
                    ctx.log("drawn " + draws);
                    return draws.contains("item minecraft:diamond_sword x1 @thirdperson_righthand")
                            && draws.stream().noneMatch(d -> d.endsWith("@worn_on_head"));
                });
        wear(s, "minecraft:carved_pumpkin");
        s.timeoutMs(5_000)
                .waitUntil("a carved pumpkin is drawn on the head", ctx -> VanillaDrawing.recordedDraws()
                        .contains("item minecraft:carved_pumpkin x1 @worn_on_head"))
                .screenshot("03_pumpkin");
        wear(s, "minecraft:creeper_head");
        s.timeoutMs(5_000)
                .waitUntil("so is a mob head", ctx -> VanillaDrawing.recordedDraws()
                        .contains("item minecraft:creeper_head x1 @worn_on_head"))
                .screenshot("03_mob_head")
                .step("stop recording", ctx -> VanillaDrawing.recordDraws(false));
        s.server("the helmet back on", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "item replace entity @s armor.head with minecraft:iron_helmet"))
                .settleMs(300);

        s.step("look down", ctx -> face(ctx, 0f, 45f))
                .timeoutMs(5_000)
                .waitUntil("the head follows the view (pitch reaches the blueprint)", ctx -> {
                    float pitch = param(ctx, "HeadPitch");
                    ctx.log("head turn x " + pitch);
                    return pitch < -30f;
                })
                .screenshot("04_look_down")
                .step("look up and to the left", ctx -> face(ctx, -40f, -35f))
                .settleMs(500)
                .screenshot("05_look_up_left")
                .step("face front again", ctx -> face(ctx, 0f, 0f));

        // standing, the view turned further than the head goes: the body steps round after it (doc 71 §18)
        stepsRound(s, BaseState.TURN, BaseState.STAND);

        s.step("hold sneak", ctx -> HeldKeys.hold(ctx.mc().player, 0f, 0f, true))
                .timeoutMs(5_000)
                .waitUntil("the body crouches", ctx -> base(ctx, BaseState.SNEAK_STAND))
                .settleMs(500)
                .screenshot("06_sneak");
        stepsRound(s, BaseState.SNEAK_TURN, BaseState.SNEAK_STAND);
        s.step("let go", ctx -> HeldKeys.release(ctx.mc().player)).settleMs(400);

        // standing and moving are two states the body fades between (doc 71 §16)
        s.step("walk ahead", ctx -> {
                    walkFrom = ctx.mc().player.position();
                    HeldKeys.hold(ctx.mc().player, 1f, 0f, false);
                })
                .timeoutMs(3_000)
                .waitUntil("the body moves", ctx -> base(ctx, BaseState.LOCOMOTION))
                .step("stop", ctx -> HeldKeys.release(ctx.mc().player))
                .timeoutMs(3_000)
                .waitUntil("and stands again", ctx -> base(ctx, BaseState.STAND))
                // the steps after this place things around where the player stood
                .server(
                        "back where it set off",
                        sc -> sc.player().connection.teleport(walkFrom.x, walkFrom.y, walkFrom.z, 0f, 0f))
                .settleMs(300);

        // A swing lasts six ticks, and a headless frame here has taken nine (a slow frame, then the ticks it owes): a
        // swing started in one step was over before the next looked. So it swings again whenever the last has ended,
        // until a drawn frame has seen one.
        s.timeoutMs(2_000)
                .waitUntil("the right arm swings", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    if (!player.swinging) {
                        player.swing(InteractionHand.MAIN_HAND);
                    }
                    return param(ctx, "RightAction") == 1f && param(ctx, "RightWeight") == 1f;
                })
                .screenshot("07_swing")
                .settleMs(500);

        s.server("fly", sc -> {
                    var player = sc.player();
                    player.getAbilities().flying = true;
                    player.onUpdateAbilities();
                    player.connection.teleport(player.getX(), player.getY() + 1.5, player.getZ(), 0f, 0f);
                })
                .step("and on this side", ctx -> {
                    ctx.mc().player.getAbilities().flying = true;
                })
                .timeoutMs(5_000)
                .waitUntil("the body flies", ctx -> base(ctx, BaseState.FLY))
                .settleMs(600)
                .screenshot("08_fly")
                .server("land again", sc -> {
                    var player = sc.player();
                    player.getAbilities().flying = false;
                    player.onUpdateAbilities();
                })
                .step("and on this side", ctx -> ctx.mc().player.getAbilities().flying = false)
                .timeoutMs(5_000)
                .waitUntil("the body is back on its feet", ctx -> base(ctx, BaseState.STAND))
                .settleMs(400);

        s.server("get in a boat", sc -> {
                    var player = sc.player();
                    Boat boat = EntityType.BOAT.create(sc.server().overworld());
                    boat.moveTo(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    sc.server().overworld().addFreshEntity(boat);
                    player.startRiding(boat, true);
                })
                .timeoutMs(5_000)
                .waitUntil("the body sits", ctx -> base(ctx, BaseState.RIDE))
                .settleMs(600)
                .screenshot("09_ride")
                .server("get out", sc -> {
                    sc.player().stopRiding();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    sc.player()
                                            .createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "kill @e[type=minecraft:boat]");
                })
                .settleMs(400);

        // seen from the side: the bed runs east, the camera looks north
        sleep(s);
        s.timeoutMs(5_000)
                .waitUntil("the body sleeps", ctx -> base(ctx, BaseState.SLEEP))
                .settleMs(400)
                // the pose itself, not the number asking for it: a blueprint whose list stops short of the sleep
                // pose plays whatever its last one is (it played the rowing one) with Base still asking for sleep
                .check("and lies down: the head as low as the hips", ctx -> {
                    Map<String, ESObject> byName = new LinkedHashMap<>();
                    ESObject.collectByName(tree(ctx), byName);
                    var head = byName.get("head").transform().localToWorld().getTranslation(new Vector3f());
                    var hips = byName.get("hips").transform().localToWorld().getTranslation(new Vector3f());
                    ctx.log("head " + head + ", hips " + hips);
                    return Math.abs(head.y - hips.y) < 0.3f;
                })
                .check("and faces the foot of the bed (west), not where the player looked (south)", ctx -> {
                    float yaw = IESEntity.hostBodyYaw(ctx.mc().player);
                    ctx.log("sleeping body yaw " + yaw + ", yBodyRot " + ctx.mc().player.yBodyRot);
                    return Math.abs(Mth.wrapDegrees(yaw - 90f)) < 1f
                            && Math.abs(Mth.wrapDegrees(ctx.mc().player.yBodyRot - 90f)) > 45f;
                })
                .settleMs(600)
                .screenshot("10_sleep");
        wake(s);

        // the elytra's bank while the view turns at a steady rate: read off the move a tick at a time, it fell back by
        // a tick's turn wherever a tick began
        s.server("put on an elytra and go up high", sc -> {
                    var player = sc.player();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    player.createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "item replace entity @s armor.chest with minecraft:elytra");
                    glideFrom = player.position();
                    player.connection.teleport(player.getX(), player.getY() + GLIDE_HEIGHT, player.getZ(), 0f, 0f);
                })
                .timeoutMs(5_000)
                .waitUntil("up there on this side too, the elytra on", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    return player.getY() > glideFrom.y + GLIDE_HEIGHT / 2
                            && player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
                })
                .step("let it fall from there", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    player.setOnGround(false);
                    player.setDeltaMovement(Vec3.ZERO);
                    face(ctx, 0f, 0f);
                })
                // or the server refuses to open the elytra
                .timeoutMs(5_000)
                .waitUntilServer(
                        "the server has it off the ground", sc -> !sc.player().onGround())
                .step("open the elytra, the camera behind", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    // south, the way it faces
                    player.setDeltaMovement(0, -0.1, 0.8);
                    player.startFallFlying();
                    player.connection.send(new ServerboundPlayerCommandPacket(
                            player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
                    ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
                })
                .timeoutMs(5_000)
                .waitUntil("the body glides", ctx -> base(ctx, BaseState.GLIDE))
                .timeoutMs(5_000)
                .waitUntilServer("and the server lets it", sc -> sc.player().isFallFlying())
                .step("turn the view to the right at a steady rate", ctx -> startTurning(ctx.mc().player))
                .timeoutMs(20_000)
                .waitUntil("three seconds of the turn", ctx -> turnTicks >= BANK_TURN_TICKS)
                .step("stop turning", ctx -> turning = false)
                .check("the body banks into the turn", ctx -> {
                    BankRun run = bankRun();
                    ctx.log(BANK_SAMPLES.size() + " frames sampled, " + run);
                    // vanilla's bank is positive turning right, and BodyTilt's z holds it negated
                    return run.last() < -10f;
                })
                .check("and the bank never steps back by more than a degree from one frame to the next", ctx -> {
                    BankRun run = bankRun();
                    // enough frames inside one tick that a fall where the next began would have been seen
                    return run.compared() >= 40 && run.inOneTick() >= 10 && run.worstBack() < 1f;
                })
                .server("land, the elytra off", sc -> {
                    var player = sc.player();
                    player.stopFallFlying();
                    player.connection.teleport(glideFrom.x, glideFrom.y, glideFrom.z, 0f, 0f);
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    player.createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "item replace entity @s armor.chest with minecraft:iron_chestplate");
                })
                .timeoutMs(5_000)
                .waitUntil(
                        "back on its feet",
                        ctx -> !ctx.mc().player.isFallFlying()
                                && ctx.mc().player.onGround());

        s.teardown("give the keys and the camera back", ctx -> {
            turning = false;
            BANK_SAMPLES.clear();
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.release(player);
                player.getAbilities().flying = false;
                // stopFallFlying sets the flag before it clears it, and one not gliding would hear the elytra open
                if (player.isFallFlying()) {
                    player.stopFallFlying();
                }
            }
            VanillaDrawing.recordDraws(false);
            ctx.mc().setScreen(null);
            ctx.mc().options.toggleModelPart(PlayerModelPart.HAT, true);
            ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
        });
        s.teardownServer("take the player and its things back", sc -> {
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            Vec3 landing = glideFrom;
            if (landing != null) {
                glideFrom = null;
                if (sc.player().isFallFlying()) {
                    sc.player().stopFallFlying();
                }
                sc.player().connection.teleport(landing.x, landing.y, landing.z, 0f, 0f);
            }
            sc.player().getSleepingPos().ifPresent(head -> {
                sc.player().stopSleeping();
                sc.player().serverLevel().setBlock(head, Blocks.AIR.defaultBlockState(), 3);
                sc.player().serverLevel().setBlock(head.west(), Blocks.AIR.defaultBlockState(), 3);
            });
            sc.server().getCommands().performPrefixedCommand(source, "effect clear @s minecraft:night_vision");
            sc.server().getCommands().performPrefixedCommand(source, "time set noon");
            sc.player().stopRiding();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s body");
            sc.server().getCommands().performPrefixedCommand(source, "clear @s");
            sc.server().getCommands().performPrefixedCommand(source, "kill @e[type=minecraft:boat]");
            sc.server().getCommands().performPrefixedCommand(source, "gamemode creative");
            sc.player().getAbilities().flying = false;
            sc.player().onUpdateAbilities();
        });
    }

    private static void equip(ScenarioBuilder s) {
        s.server("put on iron armour, a sword and a shield", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    for (String command : new String[] {
                        "item replace entity @s armor.head with minecraft:iron_helmet",
                        "item replace entity @s armor.chest with minecraft:iron_chestplate",
                        "item replace entity @s armor.legs with minecraft:iron_leggings",
                        "item replace entity @s armor.feet with minecraft:iron_boots",
                        "item replace entity @s weapon.mainhand with minecraft:diamond_sword",
                        "item replace entity @s weapon.offhand with minecraft:shield"
                    }) {
                        sc.server().getCommands().performPrefixedCommand(source, command);
                    }
                })
                .settleMs(800);
    }

    /**
     * A bed two blocks east, its head to the east, and the player in it. Evening, or the server wakes a sleeper on its
     * next tick ({@code Player.tick}); night vision, or the picture is too dark to see.
     */
    private static void sleep(ScenarioBuilder s) {
        s.server("lay a bed and get into it, in the evening", sc -> {
            var player = sc.player();
            var source = player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "time set 13000");
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(source, "effect give @s minecraft:night_vision infinite 0 true");
            BlockPos foot = player.blockPosition().east(2);
            BlockPos head = foot.east();
            BlockState bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
            player.serverLevel().setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT), 3);
            player.serverLevel().setBlock(head, bed.setValue(BedBlock.PART, BedPart.HEAD), 3);
            player.startSleeping(head);
        });
    }

    private static void wake(ScenarioBuilder s) {
        s.server("get up, take the bed away and stand where the player was", sc -> {
                    var player = sc.player();
                    BlockPos head = player.getSleepingPos().orElseThrow();
                    player.stopSleeping();
                    player.serverLevel().setBlock(head, Blocks.AIR.defaultBlockState(), 3);
                    player.serverLevel().setBlock(head.west(), Blocks.AIR.defaultBlockState(), 3);
                    player.connection.teleport(head.getX() - 2.5, head.getY(), head.getZ() + 0.5, 0f, 0f);
                    var source =
                            player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source, "time set noon");
                    sc.server().getCommands().performPrefixedCommand(source, "effect clear @s minecraft:night_vision");
                })
                .settleMs(400)
                .step("face front again", ctx -> face(ctx, 0f, 0f));
    }

    private static void wear(ScenarioBuilder s, String item) {
        s.server("wear " + item, sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "item replace entity @s armor.head with " + item))
                .settleMs(400);
    }

    private static void stepsRound(ScenarioBuilder s, BaseState stepping, BaseState stood) {
        s.step("look 70 degrees round", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    player.setYRot(70f);
                    player.yRotO = 70f;
                    player.setYHeadRot(70f);
                    player.yHeadRotO = 70f;
                })
                .timeoutMs(3_000)
                .waitUntil("the body steps after the view", ctx -> base(ctx, stepping))
                .timeoutMs(5_000)
                .waitUntil("and is back as it stood", ctx -> base(ctx, stood))
                .check("facing the view", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    // BodyTurn is a turn about +Y, to the left positive; vanilla's yaw grows to the right
                    float drawn = player.yBodyRot - param(ctx, "BodyTurn", 1);
                    float off = Mth.wrapDegrees(player.yHeadRot - drawn);
                    ctx.log("the body drawn at " + drawn + ", " + off + " from the view");
                    return Math.abs(off) < 15f;
                })
                .step("face front again", ctx -> face(ctx, 0f, 0f))
                .settleMs(300);
    }

    /** Inside the head's reach of the body, so vanilla leaves the body where it is put while standing. */
    private static final float TURN = 45f;

    private static void turnBody(TestContext ctx, float yaw) {
        LocalPlayer player = ctx.mc().player;
        player.setYBodyRot(yaw);
        player.yBodyRotO = yaw;
    }

    private static void face(TestContext ctx, float yaw, float pitch) {
        LocalPlayer player = ctx.mc().player;
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.setYHeadRot(yaw);
        player.setYBodyRot(yaw);
        player.yRotO = yaw;
        player.xRotO = pitch;
        player.yHeadRotO = yaw;
        player.yBodyRotO = yaw;
    }

    /** Degrees a tick the view turns while the bank is sampled; read a tick at a time, it fell back about this much. */
    private static final float BANK_TURN_RATE = 3f;

    private static final int BANK_TURN_TICKS = 60;
    private static final double GLIDE_HEIGHT = 40;

    /** A drawn frame while the view turned: the player's tick, whether the body glided, BodyTilt's bank (its z). */
    private record BankSample(int tick, boolean gliding, float bank) {}

    private static final List<BankSample> BANK_SAMPLES = new ArrayList<>();
    private static boolean listeningToTheTurn;
    /** Whether the view is being turned, on this client's own thread like everything the listeners touch. */
    private static boolean turning;

    private static float turnFrom;
    private static float turnStart;
    private static int turnTicks;

    /**
     * Turns the view as a mouse moved at a steady speed would, until {@link #turning} is put down, sampling the bank
     * every drawn frame. The view is put where that speed has it at every tick as well as every frame: a frame that
     * takes several ticks (headless ones have taken nine) would otherwise leave the flight catching up on a view
     * standing still, and the bank falling back by itself.
     */
    private static void startTurning(LocalPlayer player) {
        if (!listeningToTheTurn) {
            listeningToTheTurn = true;
            NeoForge.EVENT_BUS.addListener(ClientTickEvent.Pre.class, event -> {
                if (turning) {
                    turnTicks++;
                    turnTo(turnTicks);
                }
            });
            // ahead of ESFrameDriver's pass, which runs the blueprint's update on the view it finds
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, RenderFrameEvent.Pre.class, event -> {
                if (turning) {
                    turnTo(turnTicks + FrameTime.partialTicks());
                }
            });
            // after ESFrameDriver's end of the frame has joined the pose workers
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, RenderFrameEvent.Post.class, event -> {
                LocalPlayer drawn = Minecraft.getInstance().player;
                if (turning && drawn != null) {
                    BANK_SAMPLES.add(new BankSample(
                            drawn.tickCount,
                            Math.round(param(drawn, "Base", 0)) == BaseState.GLIDE.ordinal(),
                            param(drawn, VanillaPlayerAnimUpdate.BODY_TILT, 2)));
                }
            });
        }
        BANK_SAMPLES.clear();
        turnFrom = player.getYRot();
        turnStart = FrameTime.partialTicks();
        turnTicks = 0;
        turning = true;
    }

    private static void turnTo(float ticks) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            float yaw = turnFrom + BANK_TURN_RATE * (ticks - turnStart);
            // what a mouse calls, at 0.15 degrees a count
            player.turn((yaw - player.getYRot()) / 0.15, 0);
        }
    }

    /** The frames compared, how many of them in the same tick, the worst step back against the turn, the last bank. */
    private record BankRun(int compared, int inOneTick, float worstBack, float last) {}

    private static BankRun bankRun() {
        int compared = 0;
        int inOneTick = 0;
        float worstBack = 0f;
        boolean eased = false;
        BankSample before = null;
        for (BankSample sample : BANK_SAMPLES) {
            int ticks = before == null ? -1 : sample.tick() - before.tick();
            boolean wasEased = eased;
            // the update eases the flight from the move it saw a tick before: after a frame that took two ticks or more
            // it eases from further back and the next frame puts that right, so only frames a tick or less after an
            // eased one are compared
            eased = ticks == 1 || (ticks == 0 && eased);
            if (wasEased && eased && before.gliding() && sample.gliding()) {
                compared++;
                if (ticks == 0) {
                    inOneTick++;
                }
                // turning right the bank grows negative: back is up
                worstBack = Math.max(worstBack, sample.bank() - before.bank());
            }
            before = sample;
        }
        return new BankRun(compared, inOneTick, worstBack, before == null ? 0f : before.bank());
    }

    @Nullable
    private static ESObject tree(TestContext ctx) {
        return tree(ctx.mc().player);
    }

    @Nullable
    private static ESObject tree(@Nullable LocalPlayer player) {
        PrefabInstance instance = player == null ? null : IESEntity.of(player).esInstance(ESMount.BODY);
        return instance == null ? null : instance.root();
    }

    @Nullable
    private static AnimationBlueprintComponent animator(TestContext ctx) {
        ESObject root = tree(ctx);
        return root == null ? null : root.getComponent(AnimationBlueprintComponent.class);
    }

    /** A blueprint variable on this client's copy, or -1 when there is none yet. */
    private static float param(TestContext ctx, String name) {
        return param(ctx, name, 0);
    }

    /** One component of a blueprint variable (a vector's y is 1). */
    private static float param(TestContext ctx, String name, int component) {
        return param(ctx.mc().player, name, component);
    }

    private static float param(@Nullable LocalPlayer player, String name, int component) {
        ESObject root = tree(player);
        AnimationBlueprintComponent animator =
                root == null ? null : root.getComponent(AnimationBlueprintComponent.class);
        AnimGraphInstance instance = animator == null ? null : animator.instance();
        int slot = instance == null ? -1 : instance.paramIndex(name);
        return slot < 0 ? -1f : instance.getParam(slot + component);
    }

    private static boolean base(TestContext ctx, VanillaPlayerAnimUpdate.BaseState want) {
        int state = Math.round(param(ctx, "Base"));
        ctx.log("base state " + state);
        return state == want.ordinal();
    }

    private static boolean visible(TestContext ctx, String name) {
        ESObject object = object(ctx, name);
        return object != null && object.isVisible();
    }

    private static SkinnedMeshRendererComponent cloak(TestContext ctx) {
        return object(ctx, PlayerModelAssets.CLOAK).getComponent(SkinnedMeshRendererComponent.class);
    }

    /** How many frames the cape's cloth has been stepped, 0 before it is built. */
    private static int steps(TestContext ctx) {
        ClothInstance cloth = cloak(ctx).clothInstance();
        ClothSimulation simulation = cloth == null ? null : cloth.simulation();
        return simulation == null ? 0 : simulation.framesSimulated();
    }

    @Nullable
    private static ESObject object(TestContext ctx, String name) {
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject root = tree(ctx);
        if (root == null) {
            return null;
        }
        ESObject.collectByName(root, byName);
        return byName.get(name);
    }
}
