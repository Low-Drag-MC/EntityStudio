package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBuilder;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LoopMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ClothBuilds;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player's cape is cloth (doc 72 §9): its cloth and the body it meets come with the model, the cloak wears
 * it, and it hangs the same on a body of any size. How it moves is {@code PlayerCapeTest}'s; what a client draws of it,
 * the screenshots'.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PlayerCapeGameTest {

    private static final float DT = 1 / 60f;

    private PlayerCapeGameTest() {}

    /** The body standing: the idle clip, nothing else, so the cape has a pose to hang from. */
    private static final AnimBlueprintSource STANDING = new AnimBlueprintSource() {
        @Override
        public CompiledAnimGraph compile(@Nullable RootMotionMode rootMotionOverride) {
            AnimGraphBuilder builder = new AnimGraphBuilder();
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
            return (instance, deltaSeconds) -> {};
        }
    };

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theCloakWearsTheCapesClothWhichComesWithTheModel(GameTestHelper helper) {
        ESObject root = PlayerPrefab.build();
        SkinnedMeshRendererComponent cloak = cloak(root);
        assertEq(helper, "the cloak wears the cape", PlayerModelAssets.CLOAK_CLOTH, cloak.clothRef());
        ClothAsset cape = PlayerModelAssets.INSTANCE.find(ESAssetKinds.CLOTH, PlayerModelAssets.CLOAK_CLOTH);
        Mesh mesh =
                PlayerModelAssets.INSTANCE.find(ESAssetKinds.MESH, PlayerModelAssets.meshRef(PlayerModelAssets.CLOAK));
        assertTrue(helper, "found with no library, as every built-in", cape != null && mesh != null);
        assertTrue(
                helper,
                "and one each time: a cloth is shared by identity",
                cape
                        == PlayerModelAssets.INSTANCE.find(
                                ESAssetKinds.CLOTH, "built-in(built-in:" + PlayerModelAssets.CLOAK_CLOTH + ")"));
        assertEq(helper, "drawn on the cloak's box", PlayerModelAssets.CLOAK_DRAWN, cape.renderSubmesh);
        assertEq(helper, "simulated on its sheet", PlayerModelAssets.CLOAK_SHEET, cape.simSubmeshIndex());
        assertTrue(helper, "the sheet is not drawn while it runs", cape.hideSimMesh);
        assertTrue(helper, "made for the cloak as the bundle has it", !cape.isStale(mesh));
        assertEq(helper, "a 6 x 9 sheet", 54, cape.particleCount());

        float[] reach = cape.enabledMask(ClothTarget.MAX_DISTANCE).values;
        float[] at = cape.particlePositions;
        float top = Float.NEGATIVE_INFINITY;
        for (int i = 1; i < at.length; i += 3) {
            top = Math.max(top, at[i]);
        }
        int pinned = 0;
        for (int p = 0; p < reach.length; p++) {
            boolean onTop = at[3 * p + 1] > top - 1e-4f;
            assertTrue(helper, "held along the top, free below: particle " + p, onTop == (reach[p] == 0f));
            pinned += onTop ? 1 : 0;
        }
        assertEq(helper, "the top row is held", 6, pinned);
        assertTrue(helper, "kept off the body near the top", cape.enabledMask(ClothTarget.BACKSTOP_RADIUS) != null);

        PhysicsAsset body = PlayerModelAssets.INSTANCE.find(ESAssetKinds.PHYSICS_ASSET, cape.physicsAsset);
        assertTrue(helper, "it meets the body it comes with", body != null && body.bodies.size() == 5);
        for (String ref : PlayerModelAssets.INSTANCE.refs(ESAssetKinds.CLOTH)) {
            assertTrue(helper, "a file name can hold " + ref, !ref.contains(":") && !ref.contains("/"));
        }
        for (String ref : PlayerModelAssets.INSTANCE.refs(ESAssetKinds.PHYSICS_ASSET)) {
            assertTrue(helper, "a file name can hold " + ref, !ref.contains(":") && !ref.contains("/"));
        }
        helper.succeed();
    }

    /**
     * A player twice the size ({@code generic.scale}) wears a cape twice the size, which hangs as the other does: the
     * solver's lengths, distances and thickness are the host's size, and in the tree — the host's scale drawn outside it
     * — the two hang alike, attached at the same place.
     */
    @GameTest(template = "empty", timeoutTicks = 200, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCapeHangsAlikeOnAPlayerOfAnySize(GameTestHelper helper) {
        float[][] hanging = new float[2][];
        float pinnedOff = 0;
        for (int i = 0; i < 2; i++) {
            float scale = i + 1;
            ServerPlayer player = helper.makeMockServerPlayerInLevel();
            player.moveTo(helper.absoluteVec(new Vec3(1.5 + 2 * i, 2, 1.5)));
            player.getAttribute(Attributes.SCALE).setBaseValue(scale);
            PrefabInstance tree = PrefabInstance.in(ESAssets.NONE).host(player).adopt(PlayerPrefab.build());
            try {
                assertEq(helper, "the tree is the player's size", scale, tree.hostScale(), 1e-5f);
                AnimationBlueprintComponent animator = tree.root().getComponent(AnimationBlueprintComponent.class);
                animator.setBlueprintSource(STANDING);
                animator.resolveNow();
                SkinnedMeshRendererComponent cloak = cloak(tree.root());
                for (int f = 0; f < 150; f++) {
                    animator.updateFrame(DT);
                    ClothBuilds.awaitIdle();
                    animator.evaluateFrame();
                    animator.afterFrame(DT);
                }
                ClothInstance cloth = cloak.clothInstance();
                assertTrue(helper, "the cape runs at " + scale, cloth != null && cloth.hasResult());
                assertEq(helper, "the drawn surface is rebuilt in the tree's units", 1f, cloth.scale(), 1e-5f);
                assertEq(
                        helper,
                        "the solver's lengths are the body's size",
                        scale,
                        cloth.simulation().meshScale(),
                        1e-4f);
                hanging[i] = cloth.positions().clone();
                // the held row where the animation has it: attached at the back, at both sizes
                float[] at = cloth.simulation().positions(),
                        animated = cloth.simulation().animatedPositions();
                float off = 0;
                for (int p = 0; p < at.length / 3; p++) {
                    if (cloth.build().kinematic(p)) {
                        off = Math.max(off, distance(at, animated, p));
                    }
                }
                pinnedOff = Math.max(pinnedOff, off);
            } finally {
                tree.destroy();
                helper.getLevel().getServer().getPlayerList().remove(player);
            }
        }
        float worst = 0;
        float pixel = PlayerPrefab.HEIGHT / 32f;
        for (int p = 0; p < hanging[0].length / 3; p++) {
            worst = Math.max(worst, distance(hanging[0], hanging[1], p));
        }
        assertTrue(helper, "the held row is where the cloak hangs from (" + pinnedOff + ")", pinnedOff < 1e-4f);
        assertTrue(
                helper,
                "and the cape hangs the same at both sizes, in the tree (" + worst / pixel + " px apart)",
                worst < 0.25f * pixel);
        helper.succeed();
    }

    private static float distance(float[] a, float[] b, int p) {
        float dx = a[3 * p] - b[3 * p], dy = a[3 * p + 1] - b[3 * p + 1], dz = a[3 * p + 2] - b[3 * p + 2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static SkinnedMeshRendererComponent cloak(ESObject root) {
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(root, byName);
        return byName.get(PlayerModelAssets.CLOAK).getComponent(SkinnedMeshRendererComponent.class);
    }
}
