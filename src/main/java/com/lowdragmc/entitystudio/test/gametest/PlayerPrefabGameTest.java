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
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlueprintJavaUpdates;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player ({@code es:player}, doc 71 §11–12) on a server: it builds from what the jar ships, with no library
 * behind it, and its Java update ({@link VanillaPlayerAnimUpdate}) picks what to play from vanilla's own state.
 *
 * <p>The blueprint asset is built by the editor's code and only a client asks for it (a server runs no pose graph), so
 * the update is run here on a graph that declares exactly its variables, handed to the component as a Java source:
 * the half that reads the player, through the real component. The drawing is {@code es_player_prefab}'s.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PlayerPrefabGameTest {

    private PlayerPrefabGameTest() {}

    private static final int LOCOMOTION = VanillaPlayerAnimUpdate.BaseState.LOCOMOTION.ordinal();
    private static final int SNEAK = VanillaPlayerAnimUpdate.BaseState.SNEAK.ordinal();
    private static final int CRAWL = VanillaPlayerAnimUpdate.BaseState.CRAWL.ordinal();
    private static final int FLY = VanillaPlayerAnimUpdate.BaseState.FLY.ordinal();
    private static final int GLIDE = VanillaPlayerAnimUpdate.BaseState.GLIDE.ordinal();
    private static final int RIPTIDE = VanillaPlayerAnimUpdate.BaseState.RIPTIDE.ordinal();
    private static final int RIDE = VanillaPlayerAnimUpdate.BaseState.RIDE.ordinal();
    private static final int SLEEP = VanillaPlayerAnimUpdate.BaseState.SLEEP.ordinal();
    private static final int DEATH = VanillaPlayerAnimUpdate.BaseState.DEATH.ordinal();
    private static final int DEATH_FORWARD = VanillaPlayerAnimUpdate.BaseState.DEATH_FORWARD.ordinal();

    /** A graph with the update's variables and the idle clip, its Event Graph the update. */
    private static final AnimBlueprintSource UPDATE_ONLY = new AnimBlueprintSource() {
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
        for (String joint : new String[] {"root", "hips", "head", "grip_r", "grip_l", "foot_l"}) {
            assertTrue(helper, "the tree has the joint " + joint, byName.containsKey(joint));
        }
        int meshes = 0;
        for (ESObject object : byName.values()) {
            SkinnedMeshRendererComponent renderer = object.getComponent(SkinnedMeshRendererComponent.class);
            if (renderer != null) {
                meshes++;
                assertEq(helper, object.name() + " is skinned to the whole skeleton", 22, renderer.bones().length);
            }
        }
        assertEq(helper, "one renderer per mesh of the model", 15, meshes);
        assertTrue(helper, "the skin settings are on it", root.getComponent(PlayerSkinComponent.class) != null);
        // worn as Skin when nobody says: what a prefab started from it keeps once saved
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
        // as a picker stores a built-in: the resource path's own spelling, provider and name
        assertTrue(
                helper,
                "a built-in's path spelling resolves too",
                PlayerModelAssets.INSTANCE.find(
                                ESAssetKinds.CLIP, "built-in(built-in:" + PlayerModelAssets.clipRef("idle") + ")")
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
        for (String ref : PlayerModelAssets.INSTANCE.refs(ESAssetKinds.CLIP)) {
            // no colon in a built-in's name: a copy into a project is a file of that name
            assertTrue(helper, "a file name can hold " + ref, !ref.contains(":") && !ref.contains("/"));
        }
        helper.succeed();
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
            assertEq(helper, "what it has is written", SNEAK, base(instance));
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

            assertEq(helper, "standing", LOCOMOTION, base(instance));
            // standing is also what an Event Graph that never found the player leaves behind
            assertTrue(
                    helper, "the Event Graph reads the player (the head turns in)", param(instance, "HeadWeight") > 0f);

            player.setPose(Pose.CROUCHING);
            player.setShiftKeyDown(true);
            assertEq(
                    helper,
                    "crouching sneaks (pose " + player.getPose() + ", crouching " + player.isCrouching()
                            + ", on ground " + player.onGround() + ")",
                    SNEAK,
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

    /** One Event Graph step, then the state it chose. */
    private static int base(AnimGraphInstance instance) {
        instance.runEventGraphs(0.05f);
        return Math.round(param(instance, "Base"));
    }

    private static float param(AnimGraphInstance instance, String name) {
        return instance.getParam(instance.paramIndex(name));
    }
}
