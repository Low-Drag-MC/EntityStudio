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
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothRenderMapping;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The built-in player's cape is cloth (doc 72 §9): its cloth and the body it meets come with the model, the cloak wears
 * it, it hangs the same on a body of any size, and a hop or a mount carries it rather than throwing it through the body.
 * How it moves is {@code PlayerCapeTest}'s; what a client draws of it, the screenshots'.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PlayerCapeGameTest {

    private static final float DT = 1 / 60f;
    /** One pixel of the model, blocks */
    private static final float PIXEL = PlayerPrefab.HEIGHT / 32f;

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
                "and one each time, as the editor's picker names it: a cloth is shared by identity",
                cape
                        == PlayerModelAssets.INSTANCE.find(
                                ESAssetKinds.CLOTH, RegistryRefs.pickerRef(PlayerModelAssets.CLOAK_CLOTH)));
        assertEq(helper, "drawn on the cloak's box", PlayerModelAssets.CLOAK_DRAWN, cape.renderSubmesh);
        assertEq(helper, "simulated on its sheet", PlayerModelAssets.CLOAK_SHEET, cape.simSubmeshIndex());
        assertTrue(helper, "the sheet is not drawn while it runs", cape.hideSimMesh);
        assertEq(helper, "a 6 x 9 sheet", 54, cape.particleCount());

        // the box drawn, rebuilt off the sheet as it rests, is the bundle's box: every vertex where the mesh has it
        ClothBuild build = ClothBuild.of(cape, mesh, PlayerModelAssets.INSTANCE.skeleton());
        ClothRenderMapping mapping = build.renderMapping();
        float[] box = mesh.submesh(PlayerModelAssets.CLOAK_DRAWN).positions();
        assertEq(helper, "every vertex of the box rebuilt", box.length / 3, mapping.vertexCount());
        float[] rebuilt = new float[6];
        float off = 0;
        for (int v = 0; v < mapping.vertexCount(); v++) {
            mapping.reconstruct(build.positions(), build.normals(), 1f, v, rebuilt);
            off = Math.max(off, offVertex(rebuilt, box, v));
        }
        assertTrue(helper, "the box rebuilt off its sheet is the bundle's (" + off + " blocks off)", off < 1e-4f);

        float[] reach = cape.enabledMask(ClothTarget.MAX_DISTANCE).values;
        float[] held = cape.enabledMask(ClothTarget.BACKSTOP_RADIUS).values;
        float[] at = cape.particlePositions;
        float top = Float.NEGATIVE_INFINITY, bottom = Float.POSITIVE_INFINITY;
        for (int i = 1; i < at.length; i += 3) {
            top = Math.max(top, at[i]);
            bottom = Math.min(bottom, at[i]);
        }
        int pinned = 0;
        for (int p = 0; p < reach.length; p++) {
            boolean onTop = at[3 * p + 1] > top - 1e-4f;
            boolean onFoot = at[3 * p + 1] < bottom + 1e-4f;
            assertTrue(helper, "held along the top, free below: particle " + p, onTop == (reach[p] == 0f));
            assertTrue(helper, "and free furthest along its foot: particle " + p, !onFoot || reach[p] == 1f);
            pinned += onTop ? 1 : 0;
            // kept off the body most where it is held, and not at all along its free edge
            assertTrue(helper, "held back fully along the top: particle " + p, !onTop || held[p] == 1f);
            assertTrue(helper, "not at all along its foot: particle " + p, !onFoot || held[p] == 0f);
            for (int q = 0; q < held.length; q++) {
                assertTrue(
                        helper,
                        "never held back more lower down: " + p + " under " + q,
                        at[3 * p + 1] >= at[3 * q + 1] - 1e-4f || held[p] <= held[q] + 1e-6f);
            }
        }
        assertEq(helper, "the top row is held", 6, pinned);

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
                // the held row where the cloak's bones, as the renderer draws them, put the sheet: attached at the
                // back, at both sizes
                pinnedOff = Math.max(pinnedOff, heldOff(cloth, cloak));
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

    /**
     * The furthest a held point of the cape is from where the cloak's bones put it: its vertex of the sheet at rest,
     * skinned here by the renderer's bone matrices — the tree's space, as the cloth leaves its points — not by the
     * solver's own animated positions, which the held points are copied from.
     */
    private static float heldOff(ClothInstance cloth, SkinnedMeshRendererComponent cloak) {
        ClothBuild build = cloth.build();
        Mesh mesh = build.mesh();
        SubMesh sheet = mesh.submesh(build.asset().simSubmeshIndex());
        Matrix4f[] bones = cloak.boneMatrices();
        int[] toParticle = build.vertexToParticle();
        float[] rest = sheet.positions(), weights = sheet.weights(), at = cloth.positions();
        byte[] joints = sheet.joints();
        Matrix4f skin = new Matrix4f();
        Vector3f one = new Vector3f(), sum = new Vector3f();
        float worst = 0;
        int held = 0;
        for (int v = 0; v < rest.length / 3; v++) {
            int p = toParticle[v];
            if (!build.kinematic(p)) {
                continue;
            }
            held++;
            sum.zero();
            for (int k = 0; k < 4; k++) {
                float w = weights[4 * v + k];
                if (w > 0) {
                    int j = joints[4 * v + k] & 0xFF;
                    bones[j].mul(mesh.inverseBind(j), skin)
                            .transformPosition(rest[3 * v], rest[3 * v + 1], rest[3 * v + 2], one);
                    sum.fma(w, one);
                }
            }
            worst = Math.max(worst, sum.distance(at[3 * p], at[3 * p + 1], at[3 * p + 2]));
        }
        // none held would measure nothing
        return held == 0 ? Float.POSITIVE_INFINITY : worst;
    }

    /** How far a rebuilt vertex ({@code rebuilt}'s position) is from vertex {@code v} of {@code positions}. */
    private static float offVertex(float[] rebuilt, float[] positions, int v) {
        float dx = rebuilt[0] - positions[3 * v],
                dy = rebuilt[1] - positions[3 * v + 1],
                dz = rebuilt[2] - positions[3 * v + 2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Put a few blocks off in one frame, onto a boat facing across and off it again, and the cape is carried with the
     * body, never thrown through it, as vanilla's can only swing back: the frame it is put there the cloth is carried
     * over rather than left behind, and every point of it stays behind the back's plane — two pixels behind the chest
     * bone along its front, as the pose has it, not the boxes the cape is kept off — every frame after, at 60 frames a
     * second, a tick every third as a client draws one.
     */
    @GameTest(template = "empty", timeoutTicks = 400, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aHopOrAMountDoesNotThrowTheCapeThroughTheBody(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absoluteVec(new Vec3(5.5, 2, 2.5)), 0f, 0f);
        player.setYBodyRot(0f);
        player.yBodyRotO = 0f;
        Boat boat = EntityType.BOAT.create(helper.getLevel());
        boat.moveTo(helper.absoluteVec(new Vec3(2.5, 2, 8.5)), 90f, 0f);
        helper.getLevel().addFreshEntity(boat);
        PrefabInstance tree = PrefabInstance.in(ESAssets.NONE).host(player).adopt(PlayerPrefab.build());
        try {
            AnimationBlueprintComponent animator = tree.root().getComponent(AnimationBlueprintComponent.class);
            animator.setBlueprintSource(STANDING);
            animator.resolveNow();
            Frames frames = new Frames(player, animator, cloak(tree.root()));
            frames.run(120);
            assertTrue(helper, "the cape runs", frames.cloth().hasResult());
            float standing = frames.worst;
            frames.worst = Float.NEGATIVE_INFINITY;
            for (int blocks = 1; blocks <= 3; blocks++) {
                player.moveTo(player.getX(), player.getY(), player.getZ() + blocks, 0f, 0f);
                // three is the teleport distance itself: the jump check, which runs first, may find it just past and
                // reset the cloth as well — at rest where the body is, as safe as carried
                frames.carriedOver(helper, blocks + " blocks forward in one frame", blocks < 3);
                frames.run(59);
                assertTrue(
                        helper,
                        blocks + " blocks forward in one frame: behind the back (" + frames.worst + " px)",
                        frames.worst < -2f);
            }
            assertTrue(helper, "on the boat", player.startRiding(boat, true));
            frames.carriedOver(helper, "onto a boat facing across");
            frames.run(89);
            assertEq(helper, "facing as the boat does", 90f, player.yBodyRot, 1e-3f);
            assertTrue(
                    helper, "onto a boat facing across: behind the back (" + frames.worst + " px)", frames.worst < -2f);
            player.stopRiding();
            assertTrue(helper, "and off", player.getVehicle() == null);
            frames.carriedOver(helper, "off it");
            frames.run(89);
            assertTrue(helper, "standing, behind the back (" + standing + " px)", standing < -2f);
            assertTrue(helper, "and off the boat: behind the back (" + frames.worst + " px)", frames.worst < -2f);
        } finally {
            tree.destroy();
            boat.discard();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** Frames of a mock player's tree as a client steps them, and where its cape's points are against its back. */
    private static final class Frames {
        final ServerPlayer player;
        final AnimationBlueprintComponent animator;
        final SkinnedMeshRendererComponent cloak;
        int count;
        /** Pixels: the frontmost point of the cape along the chest's front, from the chest bone, at its worst */
        float worst = Float.NEGATIVE_INFINITY;

        private final Matrix4f chest = new Matrix4f();
        private final Vector3f front = new Vector3f(), chestAt = new Vector3f();

        Frames(ServerPlayer player, AnimationBlueprintComponent animator, SkinnedMeshRendererComponent cloak) {
            this.player = player;
            this.animator = animator;
            this.cloak = cloak;
        }

        ClothInstance cloth() {
            return cloak.clothInstance();
        }

        /** A frame each, and every third a tick first: the old place set as a level's tick sets it, a rider seated. */
        void run(int frames) {
            for (int f = 0; f < frames; f++) {
                if (count++ % 3 == 0) {
                    player.setOldPosAndRot();
                    player.yBodyRotO = player.yBodyRot;
                    player.tickCount++;
                    if (player.getVehicle() != null) {
                        player.getVehicle().positionRider(player);
                    }
                }
                animator.updateFrame(DT);
                ClothBuilds.awaitIdle();
                animator.evaluateFrame();
                animator.afterFrame(DT);
                measure();
            }
        }

        /** The next frame, the one that first shows the body where it was put: the cloth carried over with it. */
        void carriedOver(GameTestHelper helper, String what) {
            carriedOver(helper, what, true);
        }

        /** @param exactly carried over and no more; otherwise put back to rest there will do as well */
        void carriedOver(GameTestHelper helper, String what, boolean exactly) {
            run(1);
            ClothSimulation.TeleportMode mode = cloth().simulation().lastTeleportMode();
            if (exactly) {
                assertEq(helper, what + ": carried over, not left behind", ClothSimulation.TeleportMode.TELEPORT, mode);
            } else {
                assertTrue(
                        helper,
                        what + ": carried over or reset there, not left behind (" + mode + ")",
                        mode != ClothSimulation.TeleportMode.NONE);
            }
        }

        /** The cloth's points against the chest as the pose has it, both in the tree's space. */
        private void measure() {
            ClothInstance cloth = cloth();
            if (cloth == null || !cloth.hasResult()) {
                return;
            }
            Skeleton skeleton = animator.poseSkeleton();
            chest.set(animator.poseRoot().transform().localToWorld())
                    .mul(animator.modelPose().matrix(skeleton.indexOf("chest")));
            chest.transformDirection(front.set(0, 0, 1)).normalize();
            chest.getTranslation(chestAt);
            float[] at = cloth.positions();
            for (int i = 0; i < at.length; i += 3) {
                float along = (at[i] - chestAt.x) * front.x
                        + (at[i + 1] - chestAt.y) * front.y
                        + (at[i + 2] - chestAt.z) * front.z;
                worst = Math.max(worst, along / PIXEL);
            }
        }
    }

    private static SkinnedMeshRendererComponent cloak(ESObject root) {
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(root, byName);
        return byName.get(PlayerModelAssets.CLOAK).getComponent(SkinnedMeshRendererComponent.class);
    }
}
