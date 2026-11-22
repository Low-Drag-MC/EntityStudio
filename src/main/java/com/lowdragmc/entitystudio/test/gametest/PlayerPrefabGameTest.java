package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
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

/**
 * The built-in player ({@code es:player}, doc 71 §11) on a server: it builds from what the jar ships, with no library
 * behind it, and its Event Graph picks what to play from vanilla's own state.
 *
 * <p>The pose graph itself only runs where poses are drawn; the Event Graph is stepped here by hand
 * ({@link AnimGraphInstance#runEventGraphs}), which is exactly the half that reads the player. The drawing is
 * {@code es_player_prefab}'s.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PlayerPrefabGameTest {

    private PlayerPrefabGameTest() {}

    /** The body's states, in {@code PlayerBlueprint.BaseState} order. */
    private static final int LOCOMOTION = 0;

    private static final int SNEAK = 1;
    private static final int SWIM_IDLE = 5;
    private static final int CRAWL = 7;
    private static final int FLY = 11;
    private static final int GLIDE = 12;
    private static final int RIPTIDE = 13;
    private static final int RIDE = 14;
    private static final int SLEEP = 16;
    private static final int DEATH = 17;
    private static final int DEATH_FORWARD = 18;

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
        assertTrue(
                helper,
                "a server finds the skeleton and a clip with no library",
                PlayerModelAssets.INSTANCE.find(ESAssetKinds.SKELETON, PlayerModelAssets.SKELETON) != null
                        && PlayerModelAssets.INSTANCE.find(ESAssetKinds.CLIP, PlayerModelAssets.clipRef("idle"))
                                != null);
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
            animator.resolveNow();
            AnimGraphInstance instance = animator.instance();
            assertTrue(helper, "the built-in blueprint resolved", instance != null && instance.paramIndex("Base") >= 0);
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
