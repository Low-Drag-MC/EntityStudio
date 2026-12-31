package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBuilder;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LoopMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.gui.editor.player.PlayerBlueprintAsset;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.player.PlayerBlendSpaces;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlueprintJavaUpdates;
import com.lowdragmc.entitystudio.runtime.prefab.ClothBuilds;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The built-in player ({@code es:player}, doc 71 §11–12) on a server: it builds from what the jar ships, with no library
 * behind it, and its Java update ({@link VanillaPlayerAnimUpdate}) picks what to play from vanilla's own state.
 *
 * <p>Only a client asks for the blueprint asset (a server runs no pose graph), so the update runs here on a graph that
 * declares exactly its variables, handed to the real component as a Java source. The drawing is
 * {@code es_player_prefab}'s.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PlayerPrefabGameTest {

    private PlayerPrefabGameTest() {}

    private static final int STAND = VanillaPlayerAnimUpdate.BaseState.STAND.ordinal();
    private static final int LOCOMOTION = VanillaPlayerAnimUpdate.BaseState.LOCOMOTION.ordinal();
    private static final int SNEAK_STAND = VanillaPlayerAnimUpdate.BaseState.SNEAK_STAND.ordinal();
    private static final int CRAWL = VanillaPlayerAnimUpdate.BaseState.CRAWL.ordinal();
    private static final int FLY = VanillaPlayerAnimUpdate.BaseState.FLY.ordinal();
    private static final int GLIDE = VanillaPlayerAnimUpdate.BaseState.GLIDE.ordinal();
    private static final int RIPTIDE = VanillaPlayerAnimUpdate.BaseState.RIPTIDE.ordinal();
    private static final int RIDE = VanillaPlayerAnimUpdate.BaseState.RIDE.ordinal();
    private static final int SLEEP = VanillaPlayerAnimUpdate.BaseState.SLEEP.ordinal();
    private static final int DEATH = VanillaPlayerAnimUpdate.BaseState.DEATH.ordinal();
    private static final int DEATH_FORWARD = VanillaPlayerAnimUpdate.BaseState.DEATH_FORWARD.ordinal();
    private static final int SNEAK = VanillaPlayerAnimUpdate.BaseState.SNEAK.ordinal();
    private static final int JUMP_START = VanillaPlayerAnimUpdate.BaseState.JUMP_START.ordinal();
    private static final int JUMP_AIR = VanillaPlayerAnimUpdate.BaseState.JUMP_AIR.ordinal();
    private static final int JUMP_LAND = VanillaPlayerAnimUpdate.BaseState.JUMP_LAND.ordinal();
    private static final int SWIM_IDLE = VanillaPlayerAnimUpdate.BaseState.SWIM_IDLE.ordinal();
    private static final int SWIM = VanillaPlayerAnimUpdate.BaseState.SWIM.ordinal();
    private static final int CLIMB_UP = VanillaPlayerAnimUpdate.BaseState.CLIMB_UP.ordinal();
    private static final int CLIMB_DOWN = VanillaPlayerAnimUpdate.BaseState.CLIMB_DOWN.ordinal();
    private static final int CLIMB_IDLE = VanillaPlayerAnimUpdate.BaseState.CLIMB_IDLE.ordinal();
    private static final int ROW = VanillaPlayerAnimUpdate.BaseState.ROW.ordinal();

    private static final int BOW_AIM_RIGHT = VanillaPlayerAnimUpdate.UpperAction.BOW_AIM_RIGHT.ordinal();
    private static final int BOW_SHOOT_RIGHT = VanillaPlayerAnimUpdate.UpperAction.BOW_SHOOT_RIGHT.ordinal();
    private static final int CROSSBOW_CHARGE_RIGHT =
            VanillaPlayerAnimUpdate.UpperAction.CROSSBOW_CHARGE_RIGHT.ordinal();
    private static final int CROSSBOW_HOLD_RIGHT = VanillaPlayerAnimUpdate.UpperAction.CROSSBOW_HOLD_RIGHT.ordinal();
    private static final int THROW_RIGHT = VanillaPlayerAnimUpdate.UpperAction.THROW_RIGHT.ordinal();

    private static final int EAT = VanillaPlayerAnimUpdate.ArmAction.EAT.ordinal();
    private static final int DRINK = VanillaPlayerAnimUpdate.ArmAction.DRINK.ordinal();
    private static final int SPEAR = VanillaPlayerAnimUpdate.ArmAction.SPEAR.ordinal();
    private static final int SPYGLASS = VanillaPlayerAnimUpdate.ArmAction.SPYGLASS.ordinal();

    static final AnimBlueprintSource UPDATE_ONLY = new AnimBlueprintSource() {
        @Override
        public CompiledAnimGraph compile(@Nullable RootMotionMode rootMotionOverride) {
            AnimGraphBuilder builder = new AnimGraphBuilder();
            for (BlueprintJavaUpdates.Variable variable : VanillaPlayerAnimUpdate.VARIABLES) {
                builder.declareVariable(variable.name(), variable.type());
            }
            builder.mainRoot(new OutputPoseNode(
                    new SequencePlayerNode(
                            builder.clipSlot(PlayerModelAssets.clipRef("idle")),
                            ValuePin.constant(1f),
                            LoopMode.LOOP,
                            0f,
                            builder.nextStateSlot()),
                    builder.nextStateSlot()));
            return builder.build();
        }

        @Override
        public EventGraphRunner newEventRunner(CompiledAnimGraph graph) {
            return BlueprintJavaUpdates.get(VanillaPlayerAnimUpdate.ID_STRING)
                    .factory()
                    .get();
        }
    };

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBuiltInPlayerBuildsFromTheJar(GameTestHelper helper) {
        ESObject root = PlayerPrefab.build();
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(root, byName);
        for (String joint :
                new String[] {"root", "hips", "head", "grip_r", "grip_l", "foot_l", "cape", "wing_l", "wing_r"}) {
            assertTrue(helper, "the tree has the joint " + joint, byName.containsKey(joint));
        }
        int meshes = 0;
        for (ESObject object : byName.values()) {
            SkinnedMeshRendererComponent renderer = object.getComponent(SkinnedMeshRendererComponent.class);
            if (renderer != null) {
                meshes++;
                assertEq(helper, object.name() + " is skinned to the whole skeleton", 25, renderer.bones().length);
            }
        }
        assertEq(helper, "one renderer per mesh of the model", 17, meshes);
        assertEq(
                helper,
                "the cape is drawn as the wearer's",
                List.of(RuntimeMaterials.PLAYER_CAPE),
                List.of(byName.get("cloak")
                        .getComponent(SkinnedMeshRendererComponent.class)
                        .materials()));
        assertEq(
                helper,
                "the elytra as one worn",
                List.of(RuntimeMaterials.ELYTRA),
                List.of(byName.get("elytra")
                        .getComponent(SkinnedMeshRendererComponent.class)
                        .materials()));
        assertTrue(helper, "the skin settings are on it", root.getComponent(PlayerSkinComponent.class) != null);
        assertEq(helper, "worn as a skin by default", ESMountFlags.SKIN, root.wornAs());
        assertEq(
                helper,
                "and saved and read back so",
                ESMountFlags.SKIN,
                PrefabFile.fromTag(PrefabFile.toTag(root)).wornAs());
        assertTrue(
                helper,
                "a server finds the skeleton and a clip with no library",
                PlayerModelAssets.INSTANCE.find(ESAssetKinds.SKELETON, PlayerModelAssets.SKELETON) != null
                        && PlayerModelAssets.INSTANCE.find(ESAssetKinds.CLIP, PlayerModelAssets.clipRef("idle"))
                                != null);
        // as a picker stores a registered asset: the registered folder's spelling of the resource path
        assertTrue(
                helper,
                "a picker's spelling resolves too",
                PlayerModelAssets.INSTANCE.find(
                                ESAssetKinds.CLIP, RegistryRefs.pickerRef(PlayerModelAssets.clipRef("idle")))
                        != null);
        assertEq(
                helper,
                "the blueprint is the built-in asset",
                PlayerModelAssets.BLUEPRINT,
                root.getComponent(AnimationBlueprintComponent.class).blueprintRef());
        BlueprintJavaUpdates.Update update = BlueprintJavaUpdates.get(VanillaPlayerAnimUpdate.ID_STRING);
        // one runner per body: a runner holds that body's timers
        assertTrue(
                helper,
                "its Java update is registered on the server and makes a fresh runner each time",
                update != null
                        && update.factory().get() instanceof VanillaPlayerAnimUpdate first
                        && update.factory().get() != first);
        BlendSpace moving = PlayerModelAssets.INSTANCE.find(
                ESAssetKinds.BLEND_SPACE, PlayerBlendSpaces.ref(PlayerBlendSpaces.LOCOMOTION));
        // one walk at every walking speed, slowed by the rate under the speed its feet keep to (doc 71 §26)
        assertEq(
                helper,
                "a player walking ahead walks",
                PlayerModelAssets.clipRef("walk_forward"),
                sampleAt(moving, PlayerBlendSpaces.WALK, 0f));
        assertEq(
                helper,
                "walking sideways too",
                PlayerModelAssets.clipRef("walk_right"),
                sampleAt(moving, PlayerBlendSpaces.WALK, 90f));
        assertEq(
                helper,
                "a slowed player walks the same walk: the space holds anything slower at the walk's row",
                PlayerBlendSpaces.WALK,
                moving == null ? null : moving.axisX().min());
        // standing is a state of its own (doc 71 §16), not a row: nothing in the space at speed 0
        assertEq(helper, "standing is not in the walk", null, sampleAt(moving, 0f, 0f));
        assertEq(
                helper,
                "and sprinting sprints",
                PlayerModelAssets.clipRef("sprint_forward"),
                sampleAt(moving, PlayerBlendSpaces.SPRINT, 0f));
        for (String ref : PlayerModelAssets.INSTANCE.refs(ESAssetKinds.CLIP)) {
            // no colon in a built-in's name: a copy into a project is a file of that name
            assertTrue(helper, "a file name can hold " + ref, !ref.contains(":") && !ref.contains("/"));
        }
        helper.succeed();
    }

    /**
     * Auto Detect on the built-in player finds what the prefab was given by hand, list for list, from the bones and the
     * materials, not the names.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void autoDetectFindsTheBuiltInPlayersSkinParts(GameTestHelper helper) {
        ESObject root = PlayerPrefab.build();
        PlayerSkinComponent skin = root.getComponent(PlayerSkinComponent.class);
        Map<String, java.util.Set<String>> byHand = skinLists(root, skin);
        int found = skin.autoDetect();
        Map<String, java.util.Set<String>> detected = skinLists(root, skin);
        assertTrue(helper, "it found the skin's meshes (" + found + ")", found > 0);
        for (String list : byHand.keySet()) {
            assertEq(helper, "the " + list + " list", byHand.get(list), detected.get(list));
        }
        ESObject bare = new ESObject("Bare");
        PlayerSkinComponent bareSkin = new PlayerSkinComponent();
        bare.addComponent(bareSkin);
        bareSkin.skin().add(new ESObjectRef(bare));
        assertEq(helper, "nothing found on a prefab with no skin", 0, bareSkin.autoDetect());
        assertEq(helper, "and its list left as it was", 1, bareSkin.skin().size());
        helper.succeed();
    }

    private static Map<String, java.util.Set<String>> skinLists(ESObject root, PlayerSkinComponent skin) {
        Map<String, java.util.Set<String>> out = new LinkedHashMap<>();
        out.put("skin", names(root, skin.skin()));
        out.put("wide arms", names(root, skin.wideArms()));
        out.put("slim arms", names(root, skin.slimArms()));
        for (net.minecraft.world.entity.player.PlayerModelPart part :
                net.minecraft.world.entity.player.PlayerModelPart.values()) {
            out.put(part.name(), names(root, skin.part(part)));
        }
        return out;
    }

    private static java.util.Set<String> names(ESObject root, java.util.List<ESObjectRef> refs) {
        java.util.Set<String> out = new java.util.TreeSet<>();
        for (ESObjectRef ref : refs) {
            ESObject object = ref.resolve(root);
            out.add(object == null ? "?" : object.name());
        }
        return out;
    }

    /**
     * The update writes only the variables a blueprint has, at their declared width: a copy that dropped one, or made
     * a vector a float, must not have the next variable written over.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void theUpdateSkipsWhatABlueprintDoesNotDeclare(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 2, 1.5)));
        PrefabInstance tree = PrefabInstance.forEntity(player, () -> false).instantiate(PlayerPrefab.ID);
        try {
            AnimationBlueprintComponent animator = tree.root().getComponent(AnimationBlueprintComponent.class);
            // HeadPitch a float right before Base: written as the vector it should be, it would run into Base
            animator.setBlueprintSource(new AnimBlueprintSource() {
                @Override
                public CompiledAnimGraph compile(@Nullable RootMotionMode rootMotionOverride) {
                    AnimGraphBuilder builder = new AnimGraphBuilder();
                    builder.declareVariable(VanillaPlayerAnimUpdate.HEAD_PITCH, VarType.FLOAT);
                    builder.declareVariable(VanillaPlayerAnimUpdate.BASE, VarType.INT);
                    builder.declareVariable(VanillaPlayerAnimUpdate.SPEED, VarType.FLOAT);
                    builder.mainRoot(new OutputPoseNode(
                            new SequencePlayerNode(
                                    builder.clipSlot(PlayerModelAssets.clipRef("idle")),
                                    ValuePin.constant(1f),
                                    LoopMode.LOOP,
                                    0f,
                                    builder.nextStateSlot()),
                            builder.nextStateSlot()));
                    return builder.build();
                }

                @Override
                public EventGraphRunner newEventRunner(CompiledAnimGraph graph) {
                    return new VanillaPlayerAnimUpdate();
                }
            });
            animator.resolveNow();
            AnimGraphInstance instance = animator.instance();
            assertTrue(helper, "the graph resolved", instance != null);
            instance.setHost(tree.root());
            instance.setParamRaw(instance.paramIndex(VanillaPlayerAnimUpdate.HEAD_PITCH), 7f);
            player.setXRot(40f);
            player.xRotO = 40f;
            player.setPose(Pose.CROUCHING);
            player.setShiftKeyDown(true);
            assertEq(helper, "what it has is written", SNEAK_STAND, base(instance));
            assertEq(helper, "a float where it writes a vector is left alone", 7f, param(instance, "HeadPitch"));
            player.setShiftKeyDown(false);
            player.setPose(Pose.STANDING);
        } finally {
            tree.destroy();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * The tree is built on the player here, not mounted: a mock player's connection negotiated no channels, and a
     * mount is sent to its own player ({@code neoforge:sync_attachments}), which throws. What the mount adds — that
     * {@code skin} leaves vanilla moving the player — is {@code es_player_prefab}'s, on a real player.
     */
    @GameTest(template = "empty", timeoutTicks = 200, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void theBodyFollowsWhatVanillaSaysThePlayerIsDoing(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 2, 1.5)));
        PrefabInstance tree = PrefabInstance.forEntity(player, () -> false).instantiate(PlayerPrefab.ID);
        try {
            assertTrue(helper, "the tree builds on the server with the player under it", tree != null);
            AnimationBlueprintComponent animator = tree.root().getComponent(AnimationBlueprintComponent.class);
            animator.setBlueprintSource(UPDATE_ONLY);
            animator.resolveNow();
            AnimGraphInstance instance = animator.instance();
            assertTrue(helper, "the update's graph resolved", instance != null && instance.paramIndex("Base") >= 0);
            // what a drawn frame does before its Event Graph runs (AnimationBlueprintComponent.bindGraphToTree)
            instance.setHost(tree.root());

            assertEq(helper, "standing", STAND, base(instance));
            // standing is also what an Event Graph that never found the player leaves behind
            assertTrue(
                    helper, "the Event Graph reads the player (the head turns in)", param(instance, "HeadWeight") > 0f);

            player.setPose(Pose.CROUCHING);
            player.setShiftKeyDown(true);
            assertEq(
                    helper,
                    "crouching, still, crouches (pose " + player.getPose() + ", crouching " + player.isCrouching()
                            + ", on ground " + player.onGround() + ")",
                    SNEAK_STAND,
                    base(instance));
            player.setShiftKeyDown(false);
            player.setPose(Pose.STANDING);

            player.setPose(Pose.SWIMMING);
            assertEq(helper, "the swimming pose on land is a crawl", CRAWL, base(instance));
            player.setPose(Pose.STANDING);

            player.getAbilities().flying = true;
            assertEq(helper, "creative flight", FLY, base(instance));
            player.getAbilities().flying = false;

            player.startFallFlying();
            assertEq(helper, "the elytra", GLIDE, base(instance));
            player.stopFallFlying();

            Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 3));
            assertTrue(helper, "aboard", player.startRiding(boat, true));
            assertEq(helper, "riding", RIDE, base(instance));
            player.stopRiding();
            boat.discard();

            player.startSleeping(helper.absolutePos(new BlockPos(1, 2, 1)));
            assertEq(helper, "sleeping", SLEEP, base(instance));
            player.stopSleeping();

            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            player.getInventory().add(new ItemStack(Items.ARROW));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            base(instance);
            assertEq(helper, "drawing a bow takes the upper body (the right-handed aim)", 0, (int)
                    param(instance, "UpperAction"));
            assertTrue(helper, "and fades it in", param(instance, "UpperWeight") > 0f);
            player.stopUsingItem();

            // an arm using an item vanilla poses the arm for is set to that pose against the body: a horn's, to the
            // mouth and round with the head (the body's space faces -Z, +X to its right)
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOAT_HORN));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            player.setYHeadRot(player.yBodyRot + 20f);
            player.yHeadRotO = player.yHeadRot;
            for (int i = 0; i < 6; i++) {
                base(instance);
            }
            assertTrue(
                    helper,
                    "the arm at the horn is vanilla's",
                    param(instance, VanillaPlayerAnimUpdate.RIGHT_ARM_AIM_WEIGHT) == 1f);
            assertTrue(
                    helper,
                    "the other arm is its clip's",
                    param(instance, VanillaPlayerAnimUpdate.LEFT_ARM_AIM_WEIGHT) == 0f);
            Vector3f arm = armAimed(instance, VanillaPlayerAnimUpdate.RIGHT_ARM_AIM);
            // vanilla: raised 85 degrees, 5 short of level; turned 30 in and 20 out with the head, 10 to the left
            assertTrue(
                    helper, "up ahead to the mouth (" + arm + ")", arm.z < -0.9f && Math.abs(arm.y + 0.087f) < 0.02f);
            assertTrue(helper, "and round with the head (" + arm + ")", Math.abs(arm.x + 0.172f) < 0.02f);
            player.setPose(Pose.CROUCHING);
            base(instance);
            Vector3f crouched = armAimed(instance, VanillaPlayerAnimUpdate.RIGHT_ARM_AIM);
            // 22.9 lower for the crouch
            assertTrue(
                    helper, "lower crouched, as vanilla's (" + crouched + ")", Math.abs(crouched.y + 0.468f) < 0.02f);
            player.setPose(Pose.STANDING);
            player.stopUsingItem();
            for (int i = 0; i < 6; i++) {
                base(instance);
            }
            assertTrue(
                    helper,
                    "the horn lowered, the arm is its clip's again",
                    param(instance, VanillaPlayerAnimUpdate.RIGHT_ARM_AIM_WEIGHT) == 0f);

            // a spyglass is held to the eye by its clip: vanilla's arm pose for it holds it out at arm's length, as
            // vanilla draws a spyglass in use at the head and not the hand
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SPYGLASS));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            for (int i = 0; i < 6; i++) {
                base(instance);
            }
            assertTrue(
                    helper,
                    "the arm at the spyglass is its clip's",
                    param(instance, VanillaPlayerAnimUpdate.RIGHT_ARM_AIM_WEIGHT) == 0f);
            assertEq(helper, "and that clip is the spyglass's", SPYGLASS, rightAction(instance));
            assertEq(helper, "with all its weight", 1f, param(instance, VanillaPlayerAnimUpdate.RIGHT_WEIGHT), 1e-6f);
            player.stopUsingItem();
            player.setYHeadRot(player.yBodyRot);
            player.yHeadRotO = player.yHeadRot;
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

            // nothing public ends a spin before its ticks run out, so it goes last but for dying, which outranks it
            player.startAutoSpinAttack(20, 8f, ItemStack.EMPTY);
            assertEq(helper, "the riptide", RIPTIDE, base(instance));
            assertTrue(helper, "level while looking ahead", Math.abs(param(instance, "BodyTilt")) < 0.5f);
            player.setXRot(30f);
            player.xRotO = 30f;
            base(instance);
            base(instance);
            float tilt = param(instance, "BodyTilt");
            assertTrue(helper, "tipped with the view, looking down (" + tilt + ")", Math.abs(tilt + 30f) < 0.5f);

            player.setHealth(0f);
            int dead = base(instance);
            assertTrue(helper, "dying (" + dead + ")", dead == DEATH || dead == DEATH_FORWARD);
            player.setHealth(20f);
        } finally {
            if (tree != null) {
                tree.destroy();
            }
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * A step straight sideways while the view turns: the step's angle from the view goes back and forth across
     * vanilla's 95 degrees as the body's speed catches up, and vanilla turns the body half round each time. The body as
     * drawn stays turned toward the step; it turns its back only to a step well behind, and turns round again only for
     * one well ahead.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSidewaysStepKeepsTheBodyTurnedOneWayAsTheViewTurns(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 2, 1.5)));
        PrefabInstance tree = PrefabInstance.forEntity(player, () -> false).instantiate(PlayerPrefab.ID);
        try {
            AnimationBlueprintComponent animator = tree.root().getComponent(AnimationBlueprintComponent.class);
            animator.setBlueprintSource(UPDATE_ONLY);
            animator.resolveNow();
            AnimGraphInstance instance = animator.instance();
            instance.setHost(tree.root());
            float view = 30f;
            player.setYRot(view);
            player.yRotO = view;
            player.yBodyRot = player.yBodyRotO = view;
            float[] vanilla = {view};
            base(instance);
            assertTrue(helper, "the Event Graph reads the player", param(instance, "HeadWeight") > 0f);

            boolean vanillaFlipped = false;
            for (int tick = 0; tick < 24; tick++) {
                float off = (tick / 3) % 2 == 0 ? 88f : 102f;
                float drawn = step(player, instance, view, off, vanilla);
                vanillaFlipped |= Mth.wrapDegrees(vanilla[0] - view) < 0f;
                // from the fourth, once it has turned to the step from facing the view
                assertTrue(
                        helper,
                        "tick " + tick + ": the body stays turned to the step's side (" + Mth.wrapDegrees(drawn - view)
                                + " degrees from the view)",
                        tick < 3 || Mth.wrapDegrees(drawn - view) > 30f);
            }
            assertTrue(helper, "where vanilla's turns round (the case this is for)", vanillaFlipped);

            float drawn = 0f;
            for (int tick = 0; tick < 12; tick++) {
                drawn = step(player, instance, view, 135f, vanilla);
            }
            assertTrue(
                    helper,
                    "stepping back and right turns its back to the step (" + Mth.wrapDegrees(drawn - view) + ")",
                    Mth.wrapDegrees(drawn - view) < -30f);
            for (int tick = 0; tick < 12; tick++) {
                drawn = step(player, instance, view, 92f, vanilla);
            }
            assertTrue(
                    helper,
                    "and keeps it there stepping sideways (" + Mth.wrapDegrees(drawn - view) + ")",
                    Mth.wrapDegrees(drawn - view) < -30f);
            for (int tick = 0; tick < 12; tick++) {
                drawn = step(player, instance, view, 40f, vanilla);
            }
            assertTrue(
                    helper,
                    "a step ahead and right turns it round again (" + Mth.wrapDegrees(drawn - view) + ")",
                    Math.abs(Mth.wrapDegrees(drawn - view - 40f)) < 5f);

            player.setHealth(0f);
            for (int i = 0; i < 4; i++) {
                base(instance);
            }
            assertTrue(
                    helper,
                    "a state vanilla faces otherwise is drawn as vanilla's (" + bodyTurn(instance) + ")",
                    Math.abs(bodyTurn(instance)) < 0.01f);
            player.setHealth(20f);
        } finally {
            tree.destroy();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * Standing and moving are two states the body fades between (doc 71 §16): a set-off moves at once, a tick of next to
     * no speed (turning from one side to the other passes one) stays on the move, a moment still stands. The legs'
     * direction is measured from where the body is turning to: setting off straight to the right, the body turns 50
     * degrees that way, and the legs step 40 degrees right of that from the first tick, not 90.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void standingAndMovingAreStatesTheBodyFadesBetween(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 2, 1.5)));
        PrefabInstance tree = PrefabInstance.forEntity(player, () -> false).instantiate(PlayerPrefab.ID);
        try {
            AnimationBlueprintComponent animator = tree.root().getComponent(AnimationBlueprintComponent.class);
            animator.setBlueprintSource(UPDATE_ONLY);
            animator.resolveNow();
            AnimGraphInstance instance = animator.instance();
            instance.setHost(tree.root());
            player.setYRot(0f);
            player.yRotO = 0f;
            player.yBodyRot = player.yBodyRotO = 0f;
            // nothing ticks the mock player: it is where it was put, in the air, and a quarter second of that is a fall
            player.setOnGround(true);
            float[] vanilla = {0f};
            assertEq(helper, "still, it stands", STAND, base(instance));

            step(player, instance, 0f, 90f, vanilla);
            int moving = VanillaPlayerAnimUpdate.BaseState.LOCOMOTION.ordinal();
            assertEq(helper, "setting off, it moves at once", moving, Math.round(param(instance, "Base")));
            float direction = param(instance, VanillaPlayerAnimUpdate.DIRECTION);
            assertTrue(
                    helper,
                    "and its legs step from where the body turns to, 40 degrees right of it (" + direction + ")",
                    Math.abs(direction - 40f) < 1f);

            creep(player, instance);
            assertEq(helper, "a tick of next to no speed keeps it moving", moving, Math.round(param(instance, "Base")));
            for (int i = 0; i < 3; i++) {
                creep(player, instance);
            }
            assertEq(helper, "still a moment, it stands", STAND, Math.round(param(instance, "Base")));

            // using an item, a player moves at a fifth of a walk, under the speed vanilla turns the body at: the body
            // stays where it faces, and the legs step from it, sideways, not as if it were turning
            for (int i = 0; i < 6; i++) {
                move(player, instance, -0.043, 0.0);
            }
            float drawn = player.yBodyRot + bodyTurn(instance);
            float slow = param(instance, VanillaPlayerAnimUpdate.DIRECTION);
            assertTrue(
                    helper,
                    "stepping right slowly, the legs step right of where the body faces (" + slow + " from a body at "
                            + drawn + ")",
                    Math.abs(Mth.wrapDegrees(slow - (90f - drawn))) < 2f);
        } finally {
            tree.destroy();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * Standing, the feet stay where they are while the view turns; past 55 degrees the body steps round. The step's clip
     * plays round and round wherever the pose graph has it, and says where it is in its curves (which a pose graph would
     * play and this test writes): the step sets off as the clip passes its start, the body is turned by what the clip
     * has turned, and is never left more than 75 degrees behind the view. Without the curves there are no steps: for
     * good in a blueprint none of whose clips carries them, for a moment while something plays over the body.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aStandingBodyStepsRoundAfterTheView(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 2, 1.5)));
        player.yBodyRot = player.yBodyRotO = 0f;
        player.setOnGround(true);
        int turn = VanillaPlayerAnimUpdate.BaseState.TURN.ordinal();
        int sneakTurn = VanillaPlayerAnimUpdate.BaseState.SNEAK_TURN.ordinal();

        PrefabInstance plain = PrefabInstance.forEntity(player, () -> false).instantiate(PlayerPrefab.ID);
        try {
            AnimGraphInstance instance = updateOnly(plain);
            look(player, 70f);
            for (int i = 0; i < 3; i++) {
                assertEq(helper, "a blueprint with no turn in it has no step", STAND, base(instance));
            }
        } finally {
            plain.destroy();
        }

        look(player, 0f);
        PrefabInstance tree = PrefabInstance.forEntity(player, () -> false).instantiate(PlayerPrefab.ID);
        try {
            AnimGraphInstance instance = updateOnly(tree);
            // as a blueprint whose clips carry the turn's curves knows them, before its update first runs
            turnCurves(instance, 0f, 0f, 0f);

            look(player, 40f);
            assertEq(helper, "the view 40 degrees round, it stands", STAND, base(instance));
            turnedTo(helper, "its feet where they were", 0f, instance);

            look(player, 70f);
            // the clip somewhere in its middle: a pose list that had not let go of it would leave it there
            turnCurves(instance, 1f, 0f, 0.6f);
            assertEq(helper, "70 round, the step's pose", turn, base(instance));
            asking(helper, "standing, until its clip is at its start", 0f, instance);
            turnCurves(instance, 1f, 0f, 0.02f);
            base(instance);
            asking(helper, "the clip at its start, the step sets off by as much as the view is round", 70f, instance);
            turnedTo(helper, "the body not turned before its clip has", 0f, instance);
            turnCurves(instance, 1f, 30f, 0.4f);
            base(instance);
            turnedTo(helper, "turned by what the clip has turned", 30f, instance);
            // half faded in, its curves are halved together
            turnCurves(instance, 0.5f, 60f, 0.8f);
            base(instance);
            turnedTo(helper, "whatever weight the clip plays at", 60f, instance);
            turnCurves(instance, 1f, 70f, 1f);
            assertEq(helper, "its turn done and the view reached, it stands", STAND, base(instance));
            turnedTo(helper, "facing the view", 70f, instance);
            asking(helper, "and what is left of the clip is the body standing", 0f, instance);

            // a view that outruns the step carries the body with it
            look(player, -10f);
            assertEq(helper, "the view back past where it was, a step the other way", turn, base(instance));
            turnedTo(helper, "never further behind the view than the head turns", 65f, instance);
            turnCurves(instance, 1f, 0f, 0.05f);
            base(instance);
            asking(helper, "by no more than it may be behind", -75f, instance);
            look(player, -130f);
            turnCurves(instance, 1f, -64f, 1f);
            assertEq(helper, "the view still far as the step ends, it goes on stepping", turn, base(instance));
            turnedTo(helper, "turned by the step, then carried", -55f, instance);
            asking(helper, "standing until the clip comes round", 0f, instance);
            turnCurves(instance, 1f, 0f, 0.03f);
            base(instance);
            asking(helper, "then the next step", -75f, instance);

            turnCurves(instance, 1f, -20f, 0.5f);
            player.setPose(net.minecraft.world.entity.Pose.CROUCHING);
            assertEq(helper, "crouched, the crouched step", sneakTurn, base(instance));
            asking(helper, "from its clip's start", 0f, instance);
            turnedTo(helper, "the standing step's turn left where it was", -55f, instance);

            // something playing over the body (a montage) leaves the step's pose out, and its curves with it
            turnCurves(instance, 0f, 0f, 0f);
            for (int i = 0; i < 10 && base(instance) != SNEAK_STAND; i++) {
                // waited for a moment
            }
            assertEq(helper, "a step whose pose does not play is given up", SNEAK_STAND, base(instance));
            turnedTo(helper, "and the body carried as vanilla carries it, 50 degrees behind", -80f, instance);
            turnCurves(instance, 1f, 0f, 0.02f);
            look(player, -140f);
            assertEq(helper, "no step is tried again at once", SNEAK_STAND, base(instance));
            for (int i = 0; i < 22; i++) {
                base(instance);
            }
            look(player, -150f);
            assertEq(helper, "a second on, one is", sneakTurn, base(instance));
        } finally {
            tree.destroy();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * {@code frames} frames of {@code animator} as a client runs them, then the cape's bone against the chest's: model
     * space, unscaled.
     */
    private static Matrix4f capeOnChest(AnimationBlueprintComponent animator, int frames) {
        for (int f = 0; f < frames; f++) {
            animator.updateFrame(1 / 60f);
            ClothBuilds.awaitIdle();
            animator.evaluateFrame();
            animator.afterFrame(1 / 60f);
        }
        Skeleton skeleton = animator.poseSkeleton();
        ModelPose pose = animator.modelPose();
        return new Matrix4f(pose.matrix(skeleton.indexOf("chest"))).invert().mul(pose.matrix(skeleton.indexOf("cape")));
    }

    /**
     * How far behind the chest bone, along its front, the cape's held row is at its nearest, blocks; negative behind.
     * Read off the cloth's particles, in the tree as the pose put the chest there.
     */
    private static float heldRowBehindChest(AnimationBlueprintComponent animator, SkinnedMeshRendererComponent cloak) {
        ClothInstance cloth = cloak.clothInstance();
        Skeleton skeleton = animator.poseSkeleton();
        Matrix4f toChest = new Matrix4f(animator.poseRoot().transform().localToWorld())
                .mul(animator.modelPose().matrix(skeleton.indexOf("chest")))
                .invert();
        float[] at = cloth.positions();
        float nearest = Float.NEGATIVE_INFINITY;
        Vector3f point = new Vector3f();
        for (int p = 0; p < at.length / 3; p++) {
            if (cloth.build().kinematic(p)) {
                toChest.transformPosition(at[3 * p], at[3 * p + 1], at[3 * p + 2], point);
                nearest = Math.max(nearest, point.z);
            }
        }
        return nearest;
    }

    private static ESObject byName(ESObject root, String name) {
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(root, byName);
        return byName.get(name);
    }

    /** The blueprint that only runs the update, on {@code tree}'s body. */
    static AnimGraphInstance updateOnly(PrefabInstance tree) {
        AnimationBlueprintComponent animator = tree.root().getComponent(AnimationBlueprintComponent.class);
        animator.setBlueprintSource(UPDATE_ONLY);
        animator.resolveNow();
        AnimGraphInstance instance = animator.instance();
        instance.setHost(tree.root());
        return instance;
    }

    /**
     * The cape is cloth and nothing turns it here (doc 72 §9): over a chestplate the built-in blueprint moves the
     * cape's bone vanilla's 0.85 pixels up and 1.1 back against the chest, turning it not at all, so its held row
     * clears the chestplate's back and the cloth keeps that much further off the body. The elytra's wings are read
     * against the chest, so a crouch's lean comes off.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void theCapeHangsClearOfAChestplateAndTheWingsAsVanillasDo(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 2, 1.5)));
        player.yBodyRot = player.yBodyRotO = 0f;
        player.setOnGround(true);
        player.xo = player.getX();
        player.yo = player.getY();
        player.zo = player.getZ();
        try {
            capeClearOfAChestplate(helper, player);
            wingsAsVanillas(helper, player);
        } finally {
            // whatever failed: a mock player left in the list is ticked by the server for the rest of the run
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    private static void capeClearOfAChestplate(GameTestHelper helper, ServerPlayer player) {
        float pixel = PlayerPrefab.HEIGHT / 32f;
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.BLUEPRINT, PlayerModelAssets.BLUEPRINT, PlayerBlueprintAsset.tag())
                .build();
        PrefabInstance real = PrefabInstance.in(library).host(player).adopt(PlayerPrefab.build());
        try {
            AnimationBlueprintComponent animator = real.root().getComponent(AnimationBlueprintComponent.class);
            animator.resolveNow();
            AnimGraphInstance instance = animator.instance();
            assertTrue(
                    helper,
                    "the built-in blueprint builds, and nothing turns the cape: the update writes no turn for it",
                    instance != null
                            && instance.paramIndex(VanillaPlayerAnimUpdate.CAPE_OFFSET) >= 0
                            && instance.paramIndex("CapeTurn") < 0);
            SkinnedMeshRendererComponent cloak =
                    byName(real.root(), PlayerModelAssets.CLOAK).getComponent(SkinnedMeshRendererComponent.class);
            Matrix4f bare = capeOnChest(animator, 30);
            float bareRow = heldRowBehindChest(animator, cloak) / pixel;
            float bareThickness = cloak.clothInstance().simulation().collisionThickness();

            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            Matrix4f worn = capeOnChest(animator, 30);
            Vector3f moved = worn.getTranslation(new Vector3f())
                    .sub(bare.getTranslation(new Vector3f()))
                    .div(pixel);
            assertEq(helper, "off a chestplate, not across", 0f, moved.x, 1e-3f);
            assertEq(helper, "0.85 pixels up", 0.85f, moved.y, 1e-3f);
            assertEq(helper, "1.1 back", -1.1f, moved.z, 1e-3f);
            Quaternionf turnedBy = Rotations.of(worn, new Quaternionf())
                    .mul(Rotations.of(bare, new Quaternionf()).conjugate());
            assertTrue(helper, "and not turned (" + turnedBy + ")", Math.abs(turnedBy.w) > 1f - 1e-6f);
            float wornRow = heldRowBehindChest(animator, cloak) / pixel;
            // the box drawn round the sheet is half a pixel deep either side of it
            assertTrue(
                    helper,
                    "bare, the box round the held row lies on the back (its face at " + (bareRow + 0.5f) + " px)",
                    Math.abs(bareRow + 0.5f + 2f) < 0.05f);
            assertTrue(
                    helper,
                    "with a chestplate it clears the chestplate's back, a pixel behind the body's (its face at "
                            + (wornRow + 0.5f) + " px)",
                    wornRow + 0.5f < -3f);
            assertEq(
                    helper,
                    "and the cloth keeps as far further off the body",
                    bareThickness + 1.1f * pixel,
                    cloak.clothInstance().simulation().collisionThickness(),
                    1e-5f);
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, ItemStack.EMPTY);
            capeOnChest(animator, 3);
            assertEq(
                    helper,
                    "taken off, back on the body",
                    bareThickness,
                    cloak.clothInstance().simulation().collisionThickness(),
                    1e-6f);
        } finally {
            real.destroy();
        }
    }

    private static void wingsAsVanillas(GameTestHelper helper, ServerPlayer player) {
        PrefabInstance tree = PrefabInstance.forEntity(player, () -> false).instantiate(PlayerPrefab.ID);
        try {
            AnimGraphInstance instance = updateOnly(tree);

            // the wings, eased toward vanilla's: resting 15 back and 15 out
            for (int i = 0; i < 40; i++) {
                base(instance);
            }
            wingsAs(helper, "resting", instance, 0f, 15f, 0f, -15f);
            player.startFallFlying();
            for (int i = 0; i < 40; i++) {
                base(instance);
            }
            wingsAs(helper, "spread in a glide that is not falling", instance, 0f, 20f, 0f, -90f);
            player.stopFallFlying();
            player.setPose(Pose.CROUCHING);
            for (int i = 0; i < 40; i++) {
                base(instance);
            }
            // vanilla's 40 back, 5 round and 45 out, inside the 28.6 its crouching body leans, which our chest does
            wingsAs(helper, "drooping, crouched", instance, 28.6479f, 40f, 5f, -45f);
            player.setPose(Pose.STANDING);
        } finally {
            tree.destroy();
        }
    }

    /**
     * A raised shield and a trident drawn back set the arm to vanilla's pose for them ({@code HumanoidModel}'s
     * {@code poseBlockingArm} and {@code THROW_SPEAR}), with the view and a crouch as vanilla adds them; a shield in
     * the off hand is the left arm's, turned in from the other side.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aShieldAndATridentHoldTheArmAsVanillaPosesIt(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            headAt(player, 20f);
            pitch(player, 10f);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHIELD));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            frames(instance, 6);
            assertEq(
                    helper,
                    "the arm at the shield is vanilla's",
                    1f,
                    param(instance, VanillaPlayerAnimUpdate.RIGHT_ARM_AIM_WEIGHT),
                    1e-6f);
            assertEq(
                    helper,
                    "the other arm is its clip's",
                    0f,
                    param(instance, VanillaPlayerAnimUpdate.LEFT_ARM_AIM_WEIGHT),
                    1e-6f);
            armAs(helper, "raised, round with the head", instance, true, blockingX(10f), blockingY(true, 20f));
            headAt(player, -45f);
            pitch(player, 40f);
            frames(instance, 1);
            armAs(
                    helper,
                    "following the head and the view no further than vanilla's",
                    instance,
                    true,
                    blockingX(40f),
                    blockingY(true, -45f));
            player.setPose(Pose.CROUCHING);
            frames(instance, 1);
            // HumanoidModel.setupAnim adds 0.4 to an arm's xRot crouching
            armAs(helper, "crouched", instance, true, blockingX(40f) + 0.4f, blockingY(true, -45f));
            player.setPose(Pose.STANDING);
            player.stopUsingItem();
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
            player.startUsingItem(InteractionHand.OFF_HAND);
            frames(instance, 6);
            assertEq(
                    helper,
                    "a shield in the off hand is the left arm's",
                    1f,
                    param(instance, VanillaPlayerAnimUpdate.LEFT_ARM_AIM_WEIGHT),
                    1e-6f);
            assertEq(
                    helper,
                    "and not the right's",
                    0f,
                    param(instance, VanillaPlayerAnimUpdate.RIGHT_ARM_AIM_WEIGHT),
                    1e-6f);
            armAs(helper, "the left arm raised", instance, false, blockingX(40f), blockingY(false, -45f));
            player.stopUsingItem();
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);

            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TRIDENT));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            frames(instance, 6);
            assertEq(
                    helper,
                    "the arm drawing a trident back is vanilla's",
                    1f,
                    param(instance, VanillaPlayerAnimUpdate.RIGHT_ARM_AIM_WEIGHT),
                    1e-6f);
            // THROW_SPEAR: the walk's swing halved, less a half turn; standing still, straight up, whatever the view
            armAs(helper, "straight up", instance, true, -Mth.PI, 0f);
            player.setPose(Pose.CROUCHING);
            frames(instance, 1);
            armAs(helper, "crouched", instance, true, -Mth.PI + 0.4f, 0f);
            player.setPose(Pose.STANDING);
            player.stopUsingItem();
        });
        helper.succeed();
    }

    /** {@code HumanoidModel.poseBlockingArm}'s xRot for a view {@code pitch} degrees down, with no walk swing. */
    private static float blockingX(float pitch) {
        return -0.9424779f + Mth.clamp(pitch * Mth.DEG_TO_RAD, (float) (-Math.PI * 4.0 / 9.0), 0.43633232f);
    }

    /** Its yRot, for the head turned {@code headYaw} degrees right of the body. */
    private static float blockingY(boolean right, float headYaw) {
        return (right ? -30f : 30f) * Mth.DEG_TO_RAD
                + Mth.clamp(headYaw * Mth.DEG_TO_RAD, (float) (-Math.PI / 6), (float) (Math.PI / 6));
    }

    /**
     * On the elytra the body banks as vanilla's does ({@code PlayerRenderer.setupRotations}): by the angle from the
     * flight to the view, both flat, to the side the view is on; read at the end of the tick, this tick's flight.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void theElytraBanksTowardTheViewAsVanillasDoes(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            player.setOnGround(false);
            player.startFallFlying();
            bankAs(helper, "flying south, looking 30 degrees right of it", player, instance, 30f, 0.0, 0.5);
            // the tick before flew south, from which the bank would be 80
            float left = 40f * Mth.DEG_TO_RAD;
            bankAs(
                    helper,
                    "flying 40 degrees left of south, looking 80 left",
                    player,
                    instance,
                    -80f,
                    0.5 * Mth.sin(left),
                    0.5 * Mth.cos(left));
            player.stopFallFlying();
        });
        helper.succeed();
    }

    /**
     * In water: off the bottom the body treads water, in the swimming pose it swims, tipped with the view as vanilla's
     * renderer tips a swimmer ({@code XP(-90 - pitch)}, of which the clip lies the body down), and level again once it
     * stops swimming.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void inWaterTheBodySwimsOrTreadsWater(GameTestHelper helper) {
        BlockPos pool = new BlockPos(1, 2, 1);
        helper.setBlock(pool, Blocks.WATER);
        try {
            onAPlayer(helper, (player, instance) -> {
                player.setOnGround(false);
                // vanilla looks for the water in the body's tick, which nothing runs for a mock player
                player.baseTick();
                assertTrue(helper, "the player is in the water", player.isInWater());
                assertEq(helper, "off the bottom, it treads water", SWIM_IDLE, base(instance));
                player.setPose(Pose.SWIMMING);
                pitch(player, 30f);
                assertEq(helper, "in the swimming pose, it swims", SWIM, base(instance));
                frames(instance, 2);
                assertEq(
                        helper,
                        "tipped down with the view",
                        -30f,
                        param(instance, VanillaPlayerAnimUpdate.BODY_TILT),
                        0.01f);
                pitch(player, -20f);
                frames(instance, 3);
                assertEq(helper, "and up with it", 20f, param(instance, VanillaPlayerAnimUpdate.BODY_TILT), 0.01f);
                player.setPose(Pose.STANDING);
                assertEq(helper, "out of the swimming pose, it treads water", SWIM_IDLE, base(instance));
                frames(instance, 3);
                assertEq(helper, "level", 0f, param(instance, VanillaPlayerAnimUpdate.BODY_TILT), 0.01f);
            });
        } finally {
            // gone in the tick it came: none of it runs off into the tests beside this one
            helper.setBlock(pool, Blocks.AIR);
        }
        helper.succeed();
    }

    /**
     * On a ladder, off the ground: up at vanilla's 0.1176 a tick it climbs up, down at 0.15 down, still it holds on.
     * Down it stands, however long it was on it: it did not fall.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void onALadderTheBodyClimbsUpOrDownOrHolds(GameTestHelper helper) {
        for (int y = 2; y <= 4; y++) {
            helper.setBlock(new BlockPos(2, y, 1), Blocks.STONE);
            helper.setBlock(
                    new BlockPos(1, y, 1),
                    Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST));
        }
        onAPlayer(helper, (player, instance) -> {
            player.setOnGround(false);
            player.setPos(player.getX(), player.getY() + 0.5, player.getZ());
            move(player, instance, 0.0, 0.1176, 0.0);
            assertEq(helper, "going up, it climbs up", CLIMB_UP, lastBase(instance));
            ticks(player, instance, 20);
            assertEq(helper, "still, it holds on", CLIMB_IDLE, lastBase(instance));
            move(player, instance, 0.0, -0.15, 0.0);
            assertEq(helper, "going down, it climbs down", CLIMB_DOWN, lastBase(instance));
            player.setOnGround(true);
            ticks(player, instance, 1);
            assertEq(helper, "down, it stands", STAND, lastBase(instance));
        });
        helper.succeed();
    }

    /**
     * Its mover climbing something that is no block of the level, as a mod's climbing mode would: as on a ladder, and
     * sideways too. On a mob: a mock player cannot wear the mover's mount.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void whereItsMoverClimbsTheBodyClimbs(GameTestHelper helper) {
        Zombie body = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 3, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(body);
        mover.addGameplayTag(MoverTags.IS_CLIMBING); // as a climbing mode's own would be
        PrefabInstance tree = PrefabInstance.forEntity(body, () -> false).instantiate(PlayerPrefab.ID);
        try {
            assertTrue(helper, "the mover drives the body", DrivenEntities.drivingMover(body) == mover);
            AnimGraphInstance instance = updateOnly(tree);
            body.setOnGround(false);
            move(body, instance, 0.0, 0.1, 0.0);
            assertEq(helper, "going up, it climbs up", CLIMB_UP, lastBase(instance));
            move(body, instance, 0.1, 0.0, 0.0);
            assertEq(helper, "going along, it climbs too", CLIMB_UP, lastBase(instance));
            for (int i = 0; i < 20; i++) {
                move(body, instance, 0.0, 0.0, 0.0);
            }
            assertEq(helper, "still, it holds on", CLIMB_IDLE, lastBase(instance));
            move(body, instance, 0.0, -0.1, 0.0);
            assertEq(helper, "going down, it climbs down", CLIMB_DOWN, lastBase(instance));
            body.setOnGround(true);
            move(body, instance, 0.0, 0.0, 0.0);
            assertEq(helper, "down, it stands", STAND, lastBase(instance));
        } finally {
            tree.destroy();
            body.discard();
        }
        helper.succeed();
    }

    /**
     * A walk up, along or down a wall is the walk it is over a floor: as fast, the legs stepping the same way, and up
     * the wall no fall or jump. Measured in the world, the wall's own up and down were left out of it.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aWalkOnAWallIsTheWalkItIsOnAFloor(GameTestHelper helper) {
        Vector3f floor = new Vector3f(0f, 1f, 0f);
        Vector3f wall = new Vector3f(1f, 0f, 0f);
        // too slow for the body to turn into the move (0.043) and fast enough, ahead, aside, back and slanting
        for (Vector3f step : List.of(
                new Vector3f(0f, 0f, 0.1f),
                new Vector3f(-0.043f, 0f, 0f),
                new Vector3f(0.1f, 0f, 0f),
                new Vector3f(0f, 0f, -0.1f),
                new Vector3f(-0.1f, 0f, -0.1f))) {
            float[] onFloor = walk(helper, floor, step);
            float[] onWall = walk(helper, wall, step);
            assertEq(helper, "on the floor it walks, " + step, LOCOMOTION, Math.round(onFloor[0]));
            assertEq(helper, "on the wall too, " + step, LOCOMOTION, Math.round(onWall[0]));
            assertEq(helper, "as fast, " + step, onFloor[1], onWall[1], 1e-3f);
            assertEq(helper, "its legs the same way, " + step, onFloor[2], onWall[2], 0.1f);
        }
        helper.succeed();
    }

    /** Base, Speed and Direction after a few ticks of {@code step}, in the body's own frame, on ground facing {@code up}. */
    private static float[] walk(GameTestHelper helper, Vector3f up, Vector3f step) {
        Zombie body = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 3, 1));
        PrefabInstance tree = null;
        try {
            MoverPrefabs.give(body).setUpDirectionOverride(true, up);
            ESGameTestHelpers.tick(body);
            tree = PrefabInstance.forEntity(body, () -> false).instantiate(PlayerPrefab.ID);
            AnimGraphInstance instance = updateOnly(tree);
            body.setYRot(0f);
            body.yRotO = 0f;
            body.yBodyRot = body.yBodyRotO = 0f;
            body.setOnGround(true);
            Vector3f moved = MovementUtils.localToWorld(up, new Vector3f(step));
            for (int i = 0; i < 6; i++) {
                move(body, instance, moved.x, moved.y, moved.z);
            }
            return new float[] {
                param(instance, VanillaPlayerAnimUpdate.BASE),
                param(instance, VanillaPlayerAnimUpdate.SPEED),
                param(instance, VanillaPlayerAnimUpdate.DIRECTION)
            };
        } finally {
            if (tree != null) {
                tree.destroy();
            }
            body.discard();
        }
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aJumpStartsThenHangsThenLands(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            assertEq(helper, "on the ground, it stands", STAND, base(instance));
            player.setOnGround(false);
            // vanilla's jump: 0.42 up in its first tick
            move(player, instance, 0.0, 0.42, 0.0);
            assertEq(helper, "leaving the ground upward, the jump starts", JUMP_START, lastBase(instance));
            ticks(player, instance, 10);
            assertEq(helper, "half a second on, it is in the air", JUMP_AIR, lastBase(instance));
            player.setOnGround(true);
            ticks(player, instance, 1);
            assertEq(helper, "down, it lands", JUMP_LAND, lastBase(instance));
            ticks(player, instance, 10);
            assertEq(helper, "and then stands", STAND, lastBase(instance));
        });
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aMovingCrouchSneaksAndAPaddledBoatRows(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            player.setPose(Pose.CROUCHING);
            move(player, instance, 0.05, 0.0);
            assertEq(helper, "crouched and moving, it sneaks", SNEAK, lastBase(instance));
            ticks(player, instance, 4);
            assertEq(helper, "crouched and still a moment, it crouches", SNEAK_STAND, lastBase(instance));
            player.setPose(Pose.STANDING);

            Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 3));
            assertTrue(helper, "aboard", player.startRiding(boat, true));
            assertEq(helper, "the oars still, it rides", RIDE, base(instance));
            boat.setPaddleState(true, false);
            assertEq(helper, "paddling, it rows", ROW, base(instance));
            player.stopRiding();
            boat.discard();
        });
        helper.succeed();
    }

    /** On what its riders stand on ({@code Rideable.ridersSit}), a platform, it stands as the vanilla player does. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRiderWhoStandsStands(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            SaddleComponent.register();
            StudioEntity platform = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3));
            SaddleComponent saddle = MoverPrefabs.giveBody(platform, () -> {
                        ESObject root = new ESObject("Platform");
                        root.addComponent(new SaddleComponent());
                        return root;
                    })
                    .root()
                    .getComponent(SaddleComponent.class);
            assertTrue(helper, "aboard", player.startRiding(platform, true));
            assertEq(helper, "it sits", RIDE, base(instance));
            saddle.standing = true;
            assertEq(helper, "or stands", STAND, base(instance));
            player.stopRiding();
            platform.discard();
        });
        helper.succeed();
    }

    /** Off a ride onto the ground, the body stands: a rider is not on the ground, but the ride is no fall to land from. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void offARideTheBodyStandsRatherThanLands(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 3));
            assertTrue(helper, "aboard", player.startRiding(boat, true));
            player.setOnGround(false);
            ticks(player, instance, 20);
            assertEq(helper, "a second aboard, it rides", RIDE, lastBase(instance));
            player.stopRiding();
            boat.discard();
            // put down beside it, and on the ground only once it has moved
            player.setOnGround(false);
            ticks(player, instance, 1);
            assertEq(helper, "just off, it stands rather than falls", STAND, lastBase(instance));
            player.setOnGround(true);
            ticks(player, instance, 1);
            assertEq(helper, "on the ground, it stands rather than lands", STAND, lastBase(instance));
        });
        helper.succeed();
    }

    /**
     * A body with no gravity, off the ground (carried up and down by a montage's root motion), is not in the air: it
     * walks rather than falls, and with its gravity back on the ground it stands rather than lands.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void withNoGravityTheBodyNeitherFallsNorLands(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            player.setNoGravity(true);
            player.setOnGround(false);
            move(player, instance, 0.1, 0.0);
            ticks(player, instance, 20);
            assertTrue(
                    helper,
                    "a second off the ground, it is not in the air",
                    lastBase(instance) != JUMP_AIR && lastBase(instance) != JUMP_START);
            player.setNoGravity(false);
            player.setOnGround(true);
            ticks(player, instance, 1);
            assertEq(helper, "gravity back, on the ground, it stands rather than lands", STAND, lastBase(instance));

            // a gravity of 0 is no gravity too: what a modifier gives for a while (a way into a seat, say)
            AttributeModifier off = new AttributeModifier(
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test_no_gravity"),
                    -1.0,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
            player.getAttribute(Attributes.GRAVITY).addTransientModifier(off);
            player.setOnGround(false);
            move(player, instance, 0.1, 0.0);
            ticks(player, instance, 20);
            assertTrue(
                    helper,
                    "with a gravity of 0, a second off the ground, it is not in the air",
                    lastBase(instance) != JUMP_AIR && lastBase(instance) != JUMP_START);
            player.getAttribute(Attributes.GRAVITY).removeModifier(off.id());
            player.setOnGround(true);
            ticks(player, instance, 1);
            assertEq(helper, "and back, it stands", STAND, lastBase(instance));
        });
        helper.succeed();
    }

    /**
     * Off a ride that faced the body away from the view, it faces where it sat and steps round from there: not swung to
     * where vanilla turns it in its first tick off (within 50 degrees of the view) and back, nor carried to where the
     * head reaches. The view going on further carries it, as ever.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void offARideFacingAwayTheBodyStepsRoundFromWhereItSat(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            // as a blueprint whose clips carry the turn's curves knows them; no step plays yet
            turnCurves(instance, 0f, 0f, 0f);
            Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 3));
            assertTrue(helper, "aboard", player.startRiding(boat, true));
            // the seat turns the body a right angle from the view
            player.yBodyRot = 90f;
            ticks(player, instance, 10);
            assertEq(helper, "aboard, it rides", RIDE, lastBase(instance));
            player.stopRiding();
            boat.discard();

            // vanilla's first tick off it: the body within 50 degrees of the view
            vanillaTurn(player, instance, 90f, 50f);
            assertEq(
                    helper,
                    "off it, it stands, to step round",
                    VanillaPlayerAnimUpdate.BaseState.TURN.ordinal(),
                    lastBase(instance));
            drawnAt(helper, "off it, it faces where it sat", 90f, player, instance);
            for (int i = 0; i < 10; i++) {
                ticks(player, instance, 1);
                drawnAt(helper, "its step not playing yet (a montage over it), it still does", 90f, player, instance);
            }
            assertEq(
                    helper,
                    "waiting for the step however long, not given up",
                    VanillaPlayerAnimUpdate.BaseState.TURN.ordinal(),
                    lastBase(instance));
            turnCurves(instance, 1f, 0f, 0.02f);
            ticks(player, instance, 1);
            asking(helper, "the step's pose through, it sets off at once", -75f, instance);

            look(player, -20f);
            vanillaTurn(player, instance, 50f, 30f);
            drawnAt(helper, "the view further round, it is carried by as much", 70f, player, instance);
        });
        helper.succeed();
    }

    /** A tick of the player where it is, in which vanilla turned its body from {@code from} to {@code to}. */
    private static void vanillaTurn(ServerPlayer player, AnimGraphInstance instance, float from, float to) {
        player.xo = player.getX();
        player.yo = player.getY();
        player.zo = player.getZ();
        player.tickCount++;
        player.yBodyRotO = from;
        player.yBodyRot = to;
        instance.runEventGraphs(0.05f);
    }

    /** Where the body is drawn facing: vanilla's angle and the update's turn of it, the frame drawn at the tick. */
    private static void drawnAt(
            GameTestHelper helper, String what, float want, ServerPlayer player, AnimGraphInstance instance) {
        float drawn = player.yBodyRot + bodyTurn(instance);
        assertTrue(helper, what + " (" + drawn + ", for " + want + ")", Math.abs(Mth.wrapDegrees(drawn - want)) < 0.5f);
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCrossbowChargesInItsChargeTimeAndIsHeldUpLoaded(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            ItemStack crossbow = new ItemStack(Items.CROSSBOW);
            chargesInItsTime(helper, player, instance, crossbow);
            player.stopUsingItem();
            crossbow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
            frames(instance, 1);
            assertEq(helper, "loaded, it is held up", CROSSBOW_HOLD_RIGHT, upper(instance));
            assertEq(
                    helper,
                    "its clip at its own pace",
                    1f,
                    param(instance, VanillaPlayerAnimUpdate.ACTION_RATE),
                    1e-6f);
        });
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aQuickChargeCrossbowChargesInItsShorterTime(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            ItemStack crossbow = new ItemStack(Items.CROSSBOW);
            crossbow.enchant(
                    helper.getLevel()
                            .registryAccess()
                            .lookupOrThrow(Registries.ENCHANTMENT)
                            .getOrThrow(Enchantments.QUICK_CHARGE),
                    3);
            assertTrue(
                    helper,
                    "Quick Charge charges it sooner",
                    CrossbowItem.getChargeDuration(crossbow, player)
                            < CrossbowItem.getChargeDuration(new ItemStack(Items.CROSSBOW), player));
            chargesInItsTime(helper, player, instance, crossbow);
            player.stopUsingItem();
        });
        helper.succeed();
    }

    private static void chargesInItsTime(
            GameTestHelper helper, ServerPlayer player, AnimGraphInstance instance, ItemStack crossbow) {
        player.setItemInHand(InteractionHand.MAIN_HAND, crossbow);
        player.startUsingItem(InteractionHand.MAIN_HAND);
        frames(instance, 6);
        assertEq(helper, "charging a crossbow takes the upper body", CROSSBOW_CHARGE_RIGHT, upper(instance));
        assertEq(helper, "all of it", 1f, param(instance, VanillaPlayerAnimUpdate.UPPER_WEIGHT), 1e-6f);
        // vanilla's arms pull the string over the charge time (AnimationUtils.animateCrossbowCharge)
        float seconds = CrossbowItem.getChargeDuration(crossbow, player) / 20f;
        float clip = PlayerModelAssets.INSTANCE
                .find(ESAssetKinds.CLIP, PlayerModelAssets.clipRef("crossbow_charge_right"))
                .duration();
        float rate = param(instance, VanillaPlayerAnimUpdate.ACTION_RATE);
        assertEq(
                helper,
                "its clip (" + clip + " s) played through at " + rate + " in the " + seconds + " s it charges in",
                clip,
                rate * seconds,
                0.05f);
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDrawnBowAndAShoulderedCrossbowPointWhereTheHeadLooks(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            // short of where a body using an item steps round after the view
            headAt(player, player.yBodyRot + 15f);
            frames(instance, 6);
            String head = VanillaPlayerAnimUpdate.HEAD_YAW;
            String trunk = VanillaPlayerAnimUpdate.AIM_YAW;
            assertEq(helper, "not aiming, the head turns alone", -15f, vector(instance, head).y, 1e-4f);
            assertEq(helper, "and the trunk not at all", 0f, vector(instance, trunk).y, 1e-4f);

            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            frames(instance, 6);
            // vanilla's arms follow the head while drawing (HumanoidModel.poseRightArm): here the trunk takes the turn,
            // half at the waist and half at the chest, and the head turns no further than the chest
            assertEq(helper, "drawing, the waist and the chest share it", -7.5f, vector(instance, trunk).y, 1e-4f);
            assertEq(helper, "and the head has none left", 0f, vector(instance, head).y, 1e-4f);
            player.stopUsingItem();
            frames(instance, 30);
            assertEq(helper, "the shot over, the trunk is square again", 0f, vector(instance, trunk).y, 1e-4f);

            ItemStack crossbow = new ItemStack(Items.CROSSBOW);
            crossbow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
            player.setItemInHand(InteractionHand.MAIN_HAND, crossbow);
            frames(instance, 6);
            assertEq(helper, "a loaded crossbow too", -7.5f, vector(instance, trunk).y, 1e-4f);
        });
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBowShootsAndATridentIsThrownWhenLetGo(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            frames(instance, 4);
            assertEq(helper, "drawing a bow aims it", BOW_AIM_RIGHT, upper(instance));
            player.stopUsingItem();
            frames(instance, 1);
            assertEq(helper, "let go, it shoots", BOW_SHOOT_RIGHT, upper(instance));
            assertEq(helper, "with the whole upper body", 1f, upperWeight(instance), 1e-6f);
            frames(instance, 30);
            assertEq(helper, "a moment later the upper body is free", 0f, upperWeight(instance), 1e-6f);

            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TRIDENT));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            frames(instance, 4);
            assertEq(helper, "a trident drawn back is the arm's", SPEAR, rightAction(instance));
            player.stopUsingItem();
            frames(instance, 1);
            assertEq(helper, "let go, it is thrown", THROW_RIGHT, upper(instance));
            assertTrue(helper, "the throw fading in", upperWeight(instance) > 0f);
            frames(instance, 30);
            assertEq(helper, "a moment later the upper body is free", 0f, upperWeight(instance), 1e-6f);
        });
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void eatingDrinkingAndAHitPlayTheirActions(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            frames(instance, 6);
            assertEq(helper, "eating", EAT, rightAction(instance));
            assertEq(helper, "with the whole arm", 1f, param(instance, VanillaPlayerAnimUpdate.RIGHT_WEIGHT), 1e-6f);
            player.stopUsingItem();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.POTION));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            frames(instance, 6);
            assertEq(helper, "drinking", DRINK, rightAction(instance));
            assertEq(helper, "with the whole arm", 1f, param(instance, VanillaPlayerAnimUpdate.RIGHT_WEIGHT), 1e-6f);

            // a hit is the Hit Reaction component's to show, not the blueprint's: it takes no bone from what it does
            player.hurtTime = 10;
            frames(instance, 1);
            assertEq(helper, "hit, it goes on drinking", DRINK, rightAction(instance));
            assertEq(helper, "with the upper body free", 0f, upperWeight(instance), 1e-6f);
            player.stopUsingItem();
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        });
        helper.succeed();
    }

    /**
     * An update that has not run for a while (the body out of sight) does not play what it last saw ending: a bow let
     * go meanwhile is not shot, a body come down meanwhile does not land. A tick apart, both are.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void anUpdateBackAfterAGapForgetsWhatItLastSaw(GameTestHelper helper) {
        onAPlayer(helper, (player, instance) -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            ticks(player, instance, 1);
            player.stopUsingItem();
            ticks(player, instance, 1);
            assertEq(helper, "let go a tick after it was seen drawn, it shoots", BOW_SHOOT_RIGHT, upper(instance));
            ticks(player, instance, 30);
            player.startUsingItem(InteractionHand.MAIN_HAND);
            ticks(player, instance, 1);
            player.stopUsingItem();
            player.tickCount += 20;
            ticks(player, instance, 1);
            assertTrue(
                    helper,
                    "let go while out of sight, no shot plays back in sight (" + upper(instance) + ")",
                    upper(instance) != BOW_SHOOT_RIGHT);

            player.setOnGround(false);
            ticks(player, instance, 12);
            assertEq(helper, "in the air", JUMP_AIR, lastBase(instance));
            player.setOnGround(true);
            ticks(player, instance, 1);
            assertEq(helper, "down a tick after it was seen in the air, it lands", JUMP_LAND, lastBase(instance));
            ticks(player, instance, 10);
            player.setOnGround(false);
            ticks(player, instance, 12);
            assertEq(helper, "in the air again", JUMP_AIR, lastBase(instance));
            player.setOnGround(true);
            player.tickCount += 20;
            ticks(player, instance, 1);
            assertEq(helper, "come down while out of sight, it stands", STAND, lastBase(instance));
        });
        helper.succeed();
    }

    @FunctionalInterface
    private interface OnAPlayer {
        void run(ServerPlayer player, AnimGraphInstance instance);
    }

    /**
     * A fresh mock player on the ground facing south and looking level, the update on its body. Nothing ticks a mock
     * player: it stays where and as it is put.
     */
    private static void onAPlayer(GameTestHelper helper, OnAPlayer test) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absoluteVec(new Vec3(1.5, 2, 1.5)));
        player.yBodyRot = player.yBodyRotO = 0f;
        look(player, 0f);
        pitch(player, 0f);
        player.setOnGround(true);
        PrefabInstance tree = PrefabInstance.forEntity(player, () -> false).instantiate(PlayerPrefab.ID);
        try {
            test.run(player, updateOnly(tree));
        } finally {
            tree.destroy();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    /**
     * An upper arm where vanilla's {@code HumanoidModel} turns it against the body: by {@code xRot}, then {@code yRot},
     * radians, as a model part turns, from hanging straight down. Checked at a point of vanilla's arm box at the hand,
     * on its front, so a roll about the arm shows as well as where it points. The bone's own space is the skeleton's:
     * its arms hang straight down at rest, as vanilla's do.
     */
    private static void armAs(
            GameTestHelper helper, String what, AnimGraphInstance instance, boolean right, float xRot, float yRot) {
        Skeleton skeleton = PlayerModelAssets.INSTANCE.skeleton();
        Quaternionf rest = skeleton.bindComponentTransform(
                        skeleton.indexOf(right ? "upper_arm_r" : "upper_arm_l"), new Matrix4f(), new Matrix4f())
                .getUnnormalizedRotation(new Quaternionf())
                .normalize();
        // the arm boxes hang 12 from the shoulder, 4 wide, each one's middle a pixel out from its pivot
        Vector3f hand = new Vector3f(right ? -1f : 1f, 10f, -2f);
        Vector3f want = inBody(new Quaternionf().rotationZYX(0f, yRot, xRot).transform(new Vector3f(hand)));
        Vector3f own = rest.invert(new Quaternionf()).transform(inBody(hand));
        Vector3f got = turned(
                instance, right ? VanillaPlayerAnimUpdate.RIGHT_ARM_AIM : VanillaPlayerAnimUpdate.LEFT_ARM_AIM, own);
        assertTrue(helper, what + " (" + got + ", for " + want + ")", got.distance(want) < 0.05f);
    }

    /**
     * A point of vanilla's model (+Y down, +X to the model's left, -Z ahead) in the body's space (+Y up, +X to its
     * right, -Z ahead): turned half round about Z, as vanilla's renderer scales the model by (-1, -1, 1).
     */
    private static Vector3f inBody(Vector3f vanilla) {
        return new Vector3f(-vanilla.x, -vanilla.y, vanilla.z);
    }

    /**
     * One tick of an elytra flight, {@code dx} and {@code dz} a tick, the view level at {@code yaw}; then the bank
     * against vanilla's. Vanilla lies the body down ({@code XP(-90 - pitch)}, the glide's clip here) and banks it
     * about the body's height inside that ({@code YP(bank)}); the update turns the lying body by {@code BodyTilt} in
     * the body's space. So a point off the body's middle is compared.
     */
    private static void bankAs(
            GameTestHelper helper,
            String what,
            ServerPlayer player,
            AnimGraphInstance instance,
            float yaw,
            double dx,
            double dz) {
        look(player, yaw);
        move(player, instance, dx, dz);
        // vanilla's renderer reads the velocity, which only the player's own client has; the tick's move stands for it
        Vec3 view = player.getViewVector(1f);
        double cos = (dx * view.x + dz * view.z) / Math.sqrt((dx * dx + dz * dz) * view.horizontalDistanceSqr());
        double side = dx * view.z - dz * view.x;
        float bank = (float) (Math.signum(side) * Math.acos(cos));
        Vector3f shoulder = new Vector3f(1f, 1f, 0f);
        Vector3f want = new Quaternionf().rotationX(-Mth.HALF_PI).rotateY(bank).transform(new Vector3f(shoulder));
        Vector3f tilt = vector(instance, VanillaPlayerAnimUpdate.BODY_TILT);
        Vector3f got = new Quaternionf()
                .rotationXYZ(tilt.x * Mth.DEG_TO_RAD, tilt.y * Mth.DEG_TO_RAD, tilt.z * Mth.DEG_TO_RAD)
                .rotateX(-Mth.HALF_PI)
                .transform(new Vector3f(shoulder));
        assertTrue(
                helper,
                what + " (vanilla banks " + Math.toDegrees(bank) + " degrees: " + got + ", for " + want + ")",
                got.distance(want) < 0.01f);
    }

    static Vector3f vector(AnimGraphInstance instance, String variable) {
        int slot = instance.paramIndex(variable);
        return new Vector3f(instance.getParam(slot), instance.getParam(slot + 1), instance.getParam(slot + 2));
    }

    /**
     * A point of vanilla's model (+Y down, -Z ahead) in ours (+Y up, +Z ahead): the model turned half round about X.
     * The expectations below are worked in vanilla's model, as vanilla's renderer works them, and only then brought here,
     * so a slip in how the update maps vanilla's turns onto ours shows.
     */
    private static Vector3f ours(Vector3f vanilla) {
        return new Vector3f(vanilla.x, -vanilla.y, -vanilla.z);
    }

    /** Where a bone set to the angles in {@code variable} (about X, then Y, then Z) carries {@code point} of its own. */
    private static Vector3f turned(AnimGraphInstance instance, String variable, Vector3f point) {
        Vector3f angles = vector(instance, variable);
        return new Quaternionf()
                .rotationXYZ(angles.x * Mth.DEG_TO_RAD, angles.y * Mth.DEG_TO_RAD, angles.z * Mth.DEG_TO_RAD)
                .transform(new Vector3f(point));
    }

    /**
     * Both wings where vanilla's {@code ElytraModel} puts them: the left turned by ({@code x}, {@code y}, {@code z})
     * degrees as a model part turns (Z, then Y, then X), the right by ({@code x}, {@code -y}, {@code -z}); less
     * {@code lean}, outside it, for a body that leans. A point at each wing's far end.
     */
    private static void wingsAs(
            GameTestHelper helper, String what, AnimGraphInstance instance, float lean, float x, float y, float z) {
        for (int side = -1; side <= 1; side += 2) {
            // the left wing's box runs from its hinge across to -X, the right one's to +X
            Vector3f tip = new Vector3f(side * 10f, 20f, 1f);
            Vector3f want = ours(new Quaternionf()
                    .rotationX(-lean * Mth.DEG_TO_RAD)
                    .rotateZ(-side * z * Mth.DEG_TO_RAD)
                    .rotateY(-side * y * Mth.DEG_TO_RAD)
                    .rotateX(x * Mth.DEG_TO_RAD)
                    .transform(new Vector3f(tip)));
            String variable =
                    side < 0 ? VanillaPlayerAnimUpdate.LEFT_WING_TURN : VanillaPlayerAnimUpdate.RIGHT_WING_TURN;
            Vector3f got = turned(instance, variable, ours(tip));
            assertTrue(helper, what + ": " + variable + " (" + got + ", for " + want + ")", got.distance(want) < 0.05f);
        }
    }

    static void turnedTo(GameTestHelper helper, String what, float want, AnimGraphInstance instance) {
        float turned = bodyTurn(instance);
        assertTrue(helper, what + " (" + turned + ", for " + want + ")", Math.abs(turned - want) < 0.01f);
    }

    /** The angle the turns' blend is read at. */
    private static void asking(GameTestHelper helper, String what, float want, AnimGraphInstance instance) {
        float asked = param(instance, VanillaPlayerAnimUpdate.TURN_ANGLE);
        assertTrue(helper, what + " (" + asked + ", for " + want + ")", Math.abs(asked - want) < 0.01f);
    }

    /**
     * Where an upper arm points in the body's space, set as a Modify Bone sets it from the angles in {@code variable}
     * (about X, then Y, then Z): the arm's length is down its bone, and a bone at rest is turned half round about the
     * height.
     */
    private static Vector3f armAimed(AnimGraphInstance instance, String variable) {
        int slot = instance.paramIndex(variable);
        return new Quaternionf()
                .rotationXYZ(
                        instance.getParam(slot) * Mth.DEG_TO_RAD,
                        instance.getParam(slot + 1) * Mth.DEG_TO_RAD,
                        instance.getParam(slot + 2) * Mth.DEG_TO_RAD)
                .transform(new Vector3f(0f, -1f, 0f));
    }

    private static void look(ServerPlayer player, float yaw) {
        player.setYRot(yaw);
        player.yRotO = yaw;
        player.setYHeadRot(yaw);
        player.yHeadRotO = yaw;
    }

    /**
     * What the pose graph's last update left in the turn's curves: its clip at {@code weight}, having turned
     * {@code yaw} degrees, {@code phase} of the way through its turn.
     */
    static void turnCurves(AnimGraphInstance instance, float weight, float yaw, float phase) {
        setCurve(instance, VanillaPlayerAnimUpdate.TURN_WEIGHT_CURVE, weight);
        setCurve(instance, VanillaPlayerAnimUpdate.TURN_YAW_CURVE, yaw * weight);
        setCurve(instance, VanillaPlayerAnimUpdate.TURN_PHASE_CURVE, phase * weight);
    }

    private static void setCurve(AnimGraphInstance instance, String name, float value) {
        int curve = instance.internCurve(name);
        instance.accumulateCurve(curve, value - instance.curveValue(curve));
    }

    private static void creep(ServerPlayer player, AnimGraphInstance instance) {
        move(player, instance, 0.01, 0.0);
    }

    /**
     * One tick of a move too slow for vanilla to turn the body (it keeps its angle), then one drawn frame. A view at yaw
     * 0 looks along +Z, with its right at -X.
     */
    private static void move(ServerPlayer player, AnimGraphInstance instance, double dx, double dz) {
        move(player, instance, dx, 0.0, dz);
    }

    private static void move(LivingEntity player, AnimGraphInstance instance, double dx, double dy, double dz) {
        player.xo = player.getX();
        player.yo = player.getY();
        player.zo = player.getZ();
        player.setPosRaw(player.getX() + dx, player.getY() + dy, player.getZ() + dz);
        player.tickCount++;
        player.yBodyRotO = player.yBodyRot;
        instance.runEventGraphs(0.05f);
    }

    /** {@code n} ticks of the player where it is, a drawn frame each. */
    private static void ticks(ServerPlayer player, AnimGraphInstance instance, int n) {
        for (int i = 0; i < n; i++) {
            move(player, instance, 0.0, 0.0, 0.0);
        }
    }

    /** {@code n} drawn frames within one tick. */
    static void frames(AnimGraphInstance instance, int n) {
        for (int i = 0; i < n; i++) {
            instance.runEventGraphs(0.05f);
        }
    }

    /** The head turned {@code yaw} degrees, which is right of a body facing south by as much. */
    static void headAt(ServerPlayer player, float yaw) {
        player.setYHeadRot(yaw);
        player.yHeadRotO = yaw;
    }

    /** The view {@code degrees} down. */
    private static void pitch(ServerPlayer player, float degrees) {
        player.setXRot(degrees);
        player.xRotO = degrees;
    }

    /**
     * One tick of a step {@code off} degrees right of the view, a fifth of a block: the player moved, vanilla's body
     * turned as vanilla turns it ({@code LivingEntity.tick}, kept in {@code vanilla}), then one drawn frame. Returns the
     * body's facing as drawn.
     */
    static float step(ServerPlayer player, AnimGraphInstance instance, float view, float off, float[] vanilla) {
        float travel = view + off;
        player.xo = player.getX();
        player.yo = player.getY();
        player.zo = player.getZ();
        player.setPosRaw(
                player.getX() - Mth.sin(travel * Mth.DEG_TO_RAD) * 0.2,
                player.getY(),
                player.getZ() + Mth.cos(travel * Mth.DEG_TO_RAD) * 0.2);
        player.tickCount++;
        float target = Math.abs(Mth.wrapDegrees(travel - view)) > 95f ? travel - 180f : travel;
        float body = vanilla[0] + Mth.wrapDegrees(target - vanilla[0]) * 0.3f;
        float fromView = Mth.wrapDegrees(view - body);
        if (Math.abs(fromView) > 50f) {
            body += fromView - Math.signum(fromView) * 50f;
        }
        vanilla[0] = body;
        player.yBodyRotO = player.yBodyRot;
        player.yBodyRot = body;
        instance.runEventGraphs(0.05f);
        return player.yBodyRot + bodyTurn(instance);
    }

    /** The drawn body's turn from vanilla's, degrees, positive to the right ({@code BodyTurn} is a turn about +Y). */
    static float bodyTurn(AnimGraphInstance instance) {
        return -instance.getParam(instance.paramIndex(VanillaPlayerAnimUpdate.BODY_TURN) + 1);
    }

    @Nullable
    private static String sampleAt(@Nullable BlendSpace space, float speed, float direction) {
        if (space == null) {
            return null;
        }
        for (int i = 0; i < space.sampleCount(); i++) {
            BlendSpace.Sample sample = space.sample(i);
            if (sample.x() == speed && sample.y() == direction) {
                return sample.clipName();
            }
        }
        return null;
    }

    /** One Event Graph step, then the state it chose. */
    static int base(AnimGraphInstance instance) {
        instance.runEventGraphs(0.05f);
        return Math.round(param(instance, "Base"));
    }

    /** The state the last step chose. */
    private static int lastBase(AnimGraphInstance instance) {
        return Math.round(param(instance, VanillaPlayerAnimUpdate.BASE));
    }

    private static int upper(AnimGraphInstance instance) {
        return Math.round(param(instance, VanillaPlayerAnimUpdate.UPPER));
    }

    private static float upperWeight(AnimGraphInstance instance) {
        return param(instance, VanillaPlayerAnimUpdate.UPPER_WEIGHT);
    }

    private static int rightAction(AnimGraphInstance instance) {
        return Math.round(param(instance, VanillaPlayerAnimUpdate.RIGHT));
    }

    private static float param(AnimGraphInstance instance, String name) {
        return instance.getParam(instance.paramIndex(name));
    }
}
