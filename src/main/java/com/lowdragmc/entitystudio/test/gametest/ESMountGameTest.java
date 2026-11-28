package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.SimulatedBackend;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequest;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A vanilla entity carrying EntityStudio content — the point of {@link IESEntity}.
 *
 * <p>The subject is a pig on purpose: not one of our entity types, no prefab of its own, no code
 * written for it, and it should be able to wear a pair of wings anyway.
 *
 * <p>What these deliberately do <b>not</b> check is the drawing: a dedicated server has no renderer
 * and asks for no drawing assets. That is covered by a UI scenario.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ESMountGameTest {

    private ESMountGameTest() {}

    /** The reload tests' batch, which nothing else shares — see {@link #reloadingRebuildsTheTreeAndKeepsTheMount}. */
    private static final String RELOAD_ALONE = "es_level_reload";

    /** A prefab id for a test — none of these are installed; only the reference is under test. */
    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    private static Pig spawnPig(GameTestHelper helper) {
        return ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
    }

    /** The declaration survives, round-trips, and is addressable by id. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPigCanCarryAPrefab(GameTestHelper helper) {
        Pig pig = spawnPig(helper);
        IESEntity studio = IESEntity.of(pig);
        assertTrue(helper, "a fresh pig carries nothing", !studio.hasESContent());

        studio.addESMount(ESMount.of("wings", id("wings")));

        assertTrue(helper, "the pig now carries something", studio.hasESContent());
        assertEq(helper, "one mount", 1, studio.esMounts().size());
        ESMount mount = studio.esMount("wings");
        assertTrue(helper, "addressable by id", mount != null);
        assertEq(helper, "prefab reference", id("wings"), mount.prefab());
        assertEq(helper, "default policy is the harmless one", ESMountFlags.ADDITIVE, mount.flags());
        helper.succeed();
    }

    /** Re-adding the same id updates rather than duplicating, so the set stays convergent. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void remountingTheSameIdReplacesIt(GameTestHelper helper) {
        Pig pig = spawnPig(helper);
        IESEntity studio = IESEntity.of(pig);
        studio.addESMount(ESMount.of("wings", id("small")));
        studio.addESMount(ESMount.of("wings", id("large")));

        assertEq(helper, "still one mount", 1, studio.esMounts().size());
        assertEq(
                helper,
                "and it is the new one",
                id("large"),
                studio.esMount("wings").prefab());

        assertTrue(helper, "removing it reports that it was there", studio.removeESMount("wings"));
        assertTrue(helper, "and it is gone", !studio.hasESContent());
        assertTrue(helper, "removing it again reports nothing to do", !studio.removeESMount("wings"));
        helper.succeed();
    }

    /** Several at once — one entity, several prefabs, which is the shape the interface promises. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneEntityCarriesSeveralPrefabs(GameTestHelper helper) {
        Pig pig = spawnPig(helper);
        IESEntity studio = IESEntity.of(pig);
        studio.addESMount(ESMount.of("wings", id("wings")));
        studio.addESMount(new ESMount("crown", id("crown"), ESMountFlags.CONTROL_ONLY));
        studio.addESMount(ESMount.of("aura", id("aura")));

        assertEq(helper, "three mounts", 3, studio.esMounts().size());
        assertEq(
                helper,
                "each keeps its own flags",
                ESMountFlags.CONTROL_ONLY,
                studio.esMount("crown").flags());
        assertEq(
                helper,
                "and its own reference",
                id("aura"),
                studio.esMount("aura").prefab());
        helper.succeed();
    }

    /**
     * A mount grows and shrinks with its host's scale ({@code generic.scale}), as vanilla draws the whole entity at it:
     * the drawing, everything placed off the tree and every distance read out of the rig. One fitted to its host has
     * the scale in the host's height already, and does not take it twice.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMountGrowsWithItsHostsScale(GameTestHelper helper) {
        Pig pig = spawnPig(helper);
        float unit = 0.45f;
        PrefabInstance worn = MoverPrefabs.giveBody(pig, ESMountFlags.SKIN, () -> {
            ESObject root = new ESObject("Body");
            root.setUnitHeight(unit);
            return root;
        });
        assertTrue(helper, "the pig wears it", worn != null);
        assertEq(helper, "its own size on a pig of the usual size", 1f, worn.hostScale(), 1e-5f);

        pig.getAttribute(Attributes.SCALE).setBaseValue(2.0);
        assertEq(helper, "twice its size on a pig twice the size", 2f, worn.hostScale(), 1e-5f);
        assertEq(
                helper,
                "and so in the level",
                2f,
                worn.hostToWorld(new Matrix4f(), 1f).getScale(new Vector3f()).x(),
                1e-4f);
        assertEq(helper, "and so is a distance in the rig", 2f, worn.modelToBlocks(), 1e-5f);

        // the flags are read live: the same tree, fitted
        IESEntity.of(pig)
                .addESMount(
                        new ESMount(MoverPrefabs.MOUNT, MoverPrefabs.REF, ESMountFlags.SKIN | ESMountFlags.FIT_HOST));
        ESLevelRuntime.tick(pig);
        assertEq(
                helper,
                "fitted, as tall as the doubled pig, the scale taken once",
                2f * EntityType.PIG.getDimensions().height() / unit,
                ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT).hostScale(),
                1e-4f);
        helper.succeed();
    }

    /**
     * The server builds the <b>tree</b> and asks for nothing that only exists to be looked at (doc 17
     * §3': the tree is entity data, only the assets are client-only).
     *
     * <p>The library answers the tree and would take any other question, and the same components are
     * first shown to ask for drawing assets as soon as something resolves them — so the server's zero
     * is the server not asking, not a library with nothing to give. (That a server's library would
     * refuse them anyway is {@code ESAssetsTest}'s.)
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServerReadsTheTreeAndNoGeometry(GameTestHelper helper) {
        ESAssets previous = ESAssets.server();
        try {
            CountingSource resolved = new CountingSource();
            ESObject loose = wings();
            PrefabInstance.in(ESAssets.of(resolved)).adopt(loose);
            loose.getComponent(AnimationBlueprintComponent.class).resolveNow();
            assertTrue(helper, "these components ask for drawing assets once resolved", !resolved.drawn.isEmpty());

            CountingSource counting = new CountingSource();
            ESAssets.installServer(ESAssets.of(counting));
            Pig pig = spawnPig(helper);
            IESEntity.of(pig).addESMount(ESMount.of("wings", id("wings")));
            for (int i = 0; i < 20; i++) {
                // the tree pump directly: EntityTickEvent.Post fires from tickNonPassenger, which a
                // hand-driven entity.tick() never reaches
                ESLevelRuntime.tick(pig);
            }
            assertTrue(
                    helper,
                    "the server built the tree",
                    counting.templates > 0 && ESEntityRuntime.instance(pig, "wings") != null);
            assertTrue(helper, "and asked for nothing drawn: " + counting.drawn, counting.drawn.isEmpty());
        } finally {
            ESAssets.installServer(previous);
        }
        helper.succeed();
    }

    /** A skinned mesh and a blueprint: what a character carries that only exists to be drawn. */
    private static ESObject wings() {
        ESObject root = new ESObject("wings");
        var renderer = new SkinnedMeshRendererComponent();
        renderer.setMeshName("estest:wings_mesh");
        root.addComponent(renderer);
        var blueprint = new AnimationBlueprintComponent();
        blueprint.setBlueprintRef("estest:wings_blueprint");
        blueprint.setSkeletonRef("estest:wings_rig");
        root.addComponent(blueprint);
        return root;
    }

    /** The pig is still a pig: carrying content changes nothing about the host. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void carryingContentDoesNotDisturbTheHost(GameTestHelper helper) {
        Pig pig = spawnPig(helper);
        double y = pig.getY();
        boolean wasAlive = pig.isAlive();
        AttributeInstance speed = pig.getAttribute(Attributes.MOVEMENT_SPEED);
        double before = speed == null ? 0 : speed.getValue();

        IESEntity.of(pig).addESMount(ESMount.of("wings", id("wings")));
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(pig);
        }

        assertEq(helper, "still alive", wasAlive, pig.isAlive());
        assertEq(helper, "still a pig", EntityType.PIG, pig.getType());
        assertEq(
                helper,
                "its speed attribute is untouched",
                (float) before,
                (float) (speed == null ? 0 : speed.getValue()),
                1e-9f);
        assertTrue(helper, "and it did not fall through the floor", pig.getY() >= y - 1);
        helper.succeed();
    }

    /**
     * Reading an entity's mounts must not <b>create</b> anything on it.
     *
     * <p>{@code AttachmentHolder.getData} is a write: on a miss it allocates the holder's attachment
     * map, stores the default, and calls {@code syncData}. The tick hook asks every entity in the
     * world whether it carries anything, so using it would leave every cow holding an attachment, with
     * a payload broadcast for it and riding in every pairing bundle to every player who tracks it.
     *
     * <p>{@code hasData} is the observable: it is true only once something is actually stored.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void readingMountsDoesNotCreateAnAttachment(GameTestHelper helper) {
        Pig pig = spawnPig(helper);
        IESEntity studio = IESEntity.of(pig);

        // every read path, on an entity that carries nothing
        studio.hasESContent();
        studio.esMounts();
        studio.esMount("anything");
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(pig);
        }

        assertTrue(helper, "reading must not have stored anything on the pig", !pig.hasData(ESAttachments.MOUNTS));

        // and once something IS mounted, it is of course there
        studio.addESMount(ESMount.of("wings", id("wings")));
        assertTrue(helper, "mounting does store it", pig.hasData(ESAttachments.MOUNTS));
        helper.succeed();
    }

    /** Duplicate ids from a decoded set collapse, rather than making the tick sync thrash. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void duplicateIdsCollapseOnDecode(GameTestHelper helper) {
        ESMounts decoded = new ESMounts(List.of(ESMount.of("wings", id("a")), ESMount.of("wings", id("b"))));
        assertEq(helper, "one entry survives", 1, decoded.mounts().size());
        assertEq(
                helper,
                "the last one wins, as with()",
                id("b"),
                decoded.find("wings").prefab());
        helper.succeed();
    }

    /** The set is a value, and its codecs are what carry it to disk and across the wire. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theMountSetRoundTripsThroughItsCodec(GameTestHelper helper) {
        ESMounts mounts = new ESMounts(
                List.of(ESMount.of("wings", id("wings")), new ESMount("crown", id("crown"), ESMountFlags.REPLACE)));

        var encoded = ESMounts.CODEC.encodeStart(NbtOps.INSTANCE, mounts).getOrThrow();
        ESMounts decoded = ESMounts.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow();

        assertEq(helper, "both survived", 2, decoded.mounts().size());
        assertEq(
                helper,
                "flags survived by name",
                ESMountFlags.REPLACE,
                decoded.find("crown").flags());
        assertEq(
                helper,
                "and the default one did too",
                ESMountFlags.ADDITIVE,
                decoded.find("wings").flags());
        helper.succeed();
    }

    /**
     * <b>Changing a mount's flags takes effect, and it does so without rebuilding the tree.</b>
     *
     * <p>Ownership was once read a single time and frozen into the tree at the mover's first tick, while
     * {@code ESEntityRuntime.drivingMover} read the mount's flags every time. Since {@code sync}
     * rebuilds a tree only when the <b>prefab</b> changes, clearing {@code CONTROL} left the two
     * disagreeing for good: {@code DrivenEntities} stopped suppressing vanilla movement while the
     * mover went on owning the body, so <b>two things moved one entity</b> — nothing thrown or logged,
     * a body travelling at twice the speed it animates at. Setting {@code CONTROL} froze the body.
     *
     * <p>Both directions are checked: dropping ownership is a bit flip, while taking it back also has
     * to undo the demotion to a proxy that {@code adoptProxyRoleIfNotOurs} performs and never
     * reverses.
     *
     * <p>The tree identity is asserted too: rebuilding on a flag change would pass the rest and throw
     * away every playhead, state machine and bit of replicated state the mount was holding.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void changingTheFlagsTakesEffectWithoutRebuildingTheTree(GameTestHelper helper) {
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var mover = MoverPrefabs.give(pig);
        assertTrue(helper, "with CONTROL the mover owns the pig", mover.ownsTarget());
        assertTrue(helper, "and is the one driving it", ESEntityRuntime.drivingMover(pig) != null);
        var tree = ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT);

        // same id, same prefab, CONTROL cleared
        IESEntity.of(pig).addESMount(new ESMount(MoverPrefabs.MOUNT, MoverPrefabs.REF, ESMountFlags.ADDITIVE));
        ESLevelRuntime.tick(pig);

        assertTrue(helper, "clearing CONTROL makes the mover let go of the body", !mover.ownsTarget());
        assertTrue(helper, "and nothing is driving the pig any more", ESEntityRuntime.drivingMover(pig) == null);
        assertTrue(
                helper,
                "the tree was NOT rebuilt — a flag is not a new prefab",
                ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT) == tree);

        // and back again, which is the half a naive fix gets wrong
        IESEntity.of(pig).addESMount(new ESMount(MoverPrefabs.MOUNT, MoverPrefabs.REF, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(pig);

        assertTrue(helper, "setting CONTROL again takes the body back", mover.ownsTarget());
        assertTrue(helper, "and it is the driver once more", ESEntityRuntime.drivingMover(pig) != null);
        assertTrue(
                helper,
                "with a backend that can actually move something",
                mover.backend() != SimulatedBackend.INSTANCE);
        assertTrue(helper, "and still the same tree", ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT) == tree);
        helper.succeed();
    }

    /**
     * <b>A mount named wrongly and then rightly is built at once</b>, not after the wait a missing prefab earns: the
     * wait is for the prefab that was missing. Taken from {@code es_spider}, which "cleared" its mount by mounting a
     * prefab called {@code clear} — and the next scenario's mount under the same id reached the server and not its
     * client, which had tried the missing one last.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMountRepointedFromAMissingPrefabIsBuiltAtOnce(GameTestHelper helper) {
        ESAssets previous = ESAssets.server();
        try {
            ESAssets.installServer(ESAssets.of(MoverPrefabs.source(mover -> {})));
            Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
            IESEntity.of(pig).addESMount(new ESMount(MoverPrefabs.MOUNT, id("no_such_prefab"), ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(pig);
            assertTrue(
                    helper,
                    "a prefab that is not there builds nothing",
                    ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT) == null);

            IESEntity.of(pig).addESMount(new ESMount(MoverPrefabs.MOUNT, MoverPrefabs.REF, ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(pig);
            assertTrue(
                    helper,
                    "named rightly, it is built on the next tick",
                    ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT) != null);
        } finally {
            ESAssets.installServer(previous);
        }
        helper.succeed();
    }

    /**
     * <b>A reload drops the tree and the next tick builds it again</b> — {@code /es reload}, the
     * authoring loop's "I changed the prefab, show me".
     *
     * <p><b>The half worth asserting is that it comes BACK.</b> Dropping trees cannot fail; the feature
     * rests on {@code ESEntityRuntime.sync} noticing a mount with no tree and rebuilding from the
     * library, and without it a character silently vanishes off its wearer. So this asserts a tree
     * exists afterwards, that it is a <b>different object</b> (or nothing was reloaded at all), and
     * that the mount itself survived — mounts are entity data, or an author would have to dress up
     * again after every reload.
     *
     * <p><b>Alone in its own batch</b>: the reload is level-wide, and GameTest runs a batch's tests side
     * by side in one level, so every test beside it had its trees dropped and rebuilt mid-run, losing
     * whatever it had set on them — which once read as placement flakes in two unrelated tests.
     */
    @GameTest(template = "empty", batch = RELOAD_ALONE)
    @PrefixGameTestTemplate(false)
    public static void reloadingRebuildsTheTreeAndKeepsTheMount(GameTestHelper helper) {
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        MoverPrefabs.give(pig);
        var before = ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT);
        assertTrue(helper, "there is a tree to begin with", before != null);

        int reloaded = ESLevelRuntime.reloadPrefabs(pig.level());
        assertTrue(helper, "the pig was one of the entities reloaded", reloaded >= 1);
        assertTrue(
                helper, "and its tree is gone right away", ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT) == null);

        ESLevelRuntime.tick(pig);

        var after = ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT);
        assertTrue(helper, "one tick later it is back", after != null);
        assertTrue(helper, "and it is a new tree, not the one that was there", after != before);
        assertTrue(
                helper, "the mount itself was never touched", IESEntity.of(pig).esMount(MoverPrefabs.MOUNT) != null);
        assertTrue(helper, "and the rebuilt tree drives the pig again", ESEntityRuntime.drivingMover(pig) != null);
        helper.succeed();
    }

    /**
     * A reloaded tree (a prefab saved while simulated, or {@code /es reload}) starts from its prefab (doc 63 §5.5), not
     * from what the old tree held: here, the prefab's blueprint, not one gameplay chose. Same batch as the reload
     * above, for the same reason.
     */
    @GameTest(template = "empty", batch = RELOAD_ALONE)
    @PrefixGameTestTemplate(false)
    public static void aReloadedTreeStartsFromItsPrefab(GameTestHelper helper) {
        MountOverridesGameTest.installPlayingLamps();
        String mount = MountOverridesGameTest.MOUNT;
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        IESEntity.of(body).addESMount(new ESMount(mount, MountOverridesGameTest.PLAYING_LAMP, ESMountFlags.REPLACE));
        ESGameTestHelpers.tick(body);
        AnimationBlueprintComponent before = MountOverridesGameTest.blueprintOf(body);
        assertTrue(helper, "a tree built", before != null);
        assertEq(helper, "its prefab's blueprint", MountOverridesGameTest.LAMP_BLUEPRINT, before.blueprintRef());
        String chosen = "estest:reload_chosen";
        before.setBlueprintRef(chosen);
        assertTrue(
                helper,
                "what the tree holds is what the body saves",
                ESGameTestHelpers.savedState(body.saveWithoutId(new CompoundTag()))
                        .getCompound(mount)
                        .toString()
                        .contains(chosen));

        assertTrue(helper, "reloaded", ESLevelRuntime.reloadPrefabs(body.level()) >= 1);
        assertTrue(helper, "its tree gone", ESEntityRuntime.instance(body, mount) == null);
        assertTrue(
                helper,
                "and nothing it held kept for the next",
                !ESGameTestHelpers.savedState(body.saveWithoutId(new CompoundTag()))
                        .contains(mount));
        // built, then a tick on: when what is held for a new tree is put on it
        ESGameTestHelpers.tick(body);
        ESGameTestHelpers.tick(body);
        AnimationBlueprintComponent after = MountOverridesGameTest.blueprintOf(body);
        assertTrue(helper, "a new tree", after != null && after != before);
        assertEq(
                helper,
                "playing its prefab's blueprint, not the one chosen on the old tree",
                MountOverridesGameTest.LAMP_BLUEPRINT,
                after.blueprintRef());
        helper.succeed();
    }

    /**
     * <b>{@code skin}: replace the look, leave the behaviour entirely alone.</b>
     *
     * <p>The most ordinary thing anyone wants a custom model for — draw a vanilla mob with our rig
     * and let its own AI keep walking it — and one the old {@code ADDITIVE < MODIFY < REPLACE_RENDER}
     * ladder could not express: replacing the render also took the movement, so a character prefab on
     * a zombie left it standing perfectly still.
     *
     * <p>The mover is still <i>there</i> and still reporting — that is what lets an Animation
     * Blueprint on the skin blend on the host's real speed. It simply may not push.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void skinReplacesTheLookAndLeavesTheBehaviourAlone(GameTestHelper helper) {
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var mover = MoverPrefabs.give(pig, ESMountFlags.SKIN, tuned -> {});

        assertTrue(helper, "the tree built", mover != null);
        assertTrue(
                helper,
                "the host's own model is suppressed",
                IESEntity.of(pig).esMount(MoverPrefabs.MOUNT).hidesHostRender());
        assertTrue(helper, "but the mover does not own the pig", !mover.ownsTarget());
        assertTrue(helper, "so vanilla is still moving it", !DrivenEntities.isDriven(pig));
        assertTrue(helper, "and the mover is still there to be read from", ESEntityRuntime.mover(pig) == mover);
        helper.succeed();
    }

    /**
     * <b>{@code logic}: drive the body from a prefab nobody draws.</b>
     *
     * <p>The other cell the ladder could not reach. Authoring a prefab with no renderer achieves the
     * same thing permanently; this is the switch, and the difference is that flipping it keeps the
     * animation state that unmounting would throw away.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void logicDrivesABodyWithoutBeingDrawn(GameTestHelper helper) {
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var mover = MoverPrefabs.give(pig, ESMountFlags.LOGIC, tuned -> {});

        ESMount mount = IESEntity.of(pig).esMount(MoverPrefabs.MOUNT);
        assertTrue(helper, "the prefab is not drawn", mount.hidesSelfRender());
        assertTrue(helper, "the host keeps its own model", !mount.hidesHostRender());
        assertTrue(helper, "and it still drives the body", mover.ownsTarget());
        helper.succeed();
    }

    /**
     * <b>{@code suppress_host_ai}: suppresses vanilla {@code Mob.serverAiStep()} without touching {@code NoAI} NBT,
     * and restores it on unmount.</b>
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void suppressHostAiStopsVanillaMobGoalsAndRestoresOnUnmount(GameTestHelper helper) {
        Pig pig = spawnPig(helper);
        AtomicInteger vanillaTicks = new AtomicInteger();
        pig.goalSelector.addGoal(0, new Goal() {
            @Override
            public boolean canUse() {
                return true;
            }

            @Override
            public void tick() {
                vanillaTicks.incrementAndGet();
            }
        });

        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(pig);
        }
        int beforeSkin = vanillaTicks.get();
        assertTrue(helper, "vanilla goal ticks before mount: " + beforeSkin, beforeSkin > 0);

        IESEntity.of(pig).addESMount(new ESMount("skin", id("skin"), ESMountFlags.SKIN));
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(pig);
        }
        int afterSkin = vanillaTicks.get();
        assertTrue(helper, "skin leaves vanilla AI running: " + afterSkin + " > " + beforeSkin, afterSkin > beforeSkin);

        pig.setZza(1.0F);
        pig.setXxa(0.5F);
        pig.setYya(0.25F);
        pig.setJumping(true);
        IESEntity.of(pig).addESMount(new ESMount("freeze_a", id("freeze"), ESMountFlags.SUPPRESS_HOST_AI));
        IESEntity.of(pig).addESMount(new ESMount("freeze_b", id("freeze"), ESMountFlags.SUPPRESS_HOST_AI));
        for (int i = 0; i < 6; i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertEq(helper, "vanilla goal did not tick while suppressed", afterSkin, vanillaTicks.get());
        assertEq(helper, "zza cleared on suppression", 0.0F, pig.zza);
        assertEq(helper, "xxa cleared on suppression", 0.0F, pig.xxa);
        assertEq(helper, "yya cleared on suppression", 0.0F, pig.yya);
        assertTrue(helper, "vanilla navigation stopped", pig.getNavigation().isDone());
        assertTrue(helper, "vanilla NoAI NBT flag stays false", !pig.isNoAi());

        IESEntity.of(pig).removeESMount("freeze_a");
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertEq(helper, "second suppressing mount still holds vanilla AI", afterSkin, vanillaTicks.get());

        IESEntity.of(pig).removeESMount("freeze_b");
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertTrue(
                helper,
                "vanilla goal resumed after last suppressing mount removed: " + vanillaTicks.get() + " > " + afterSkin,
                vanillaTicks.get() > afterSkin);
        helper.succeed();
    }

    /**
     * <b>{@code replace} on a vanilla mob: EntityStudio AI drives the mob while vanilla AI stays silent.</b>
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void replaceMountDrivesVanillaMobWithEsAiWhileSuppressingVanillaAi(GameTestHelper helper) {
        Pig pig = spawnPig(helper);
        AtomicInteger vanillaTicks = new AtomicInteger();
        pig.goalSelector.addGoal(0, new Goal() {
            @Override
            public boolean canUse() {
                return true;
            }

            @Override
            public void tick() {
                vanillaTicks.incrementAndGet();
            }
        });

        PrefabInstance tree = MoverPrefabs.giveBody(pig, ESMountFlags.REPLACE, () -> {
            ESObject root = new ESObject("Body");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new NavMoverComponent());
            root.addComponent(new PathFollowingComponent());
            root.addComponent(new AIControllerComponent());
            return root;
        });
        assertTrue(helper, "AI prefab built on pig", tree != null);
        assertTrue(helper, "pig is driven by ES mover", DrivenEntities.isDriven(pig));
        assertTrue(helper, "vanilla NoAI stays false", !pig.isNoAi());

        AIControllerComponent ai = tree.root().getComponent(AIControllerComponent.class);
        assertTrue(helper, "AI controller present", ai != null);

        Vec3 start = pig.position();
        Vec3 target = start.add(3.0, 0.0, 0.0);
        ai.moveTo(MoveRequest.toLocation(target)
                .setUsePathfinding(false)
                .setProjectGoalOnNavigation(false)
                .setAcceptanceRadius(0.25f));

        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(pig);
        }

        assertEq(helper, "vanilla goal never ticked under replace mount", 0, vanillaTicks.get());
        assertTrue(
                helper,
                "ES AI moved the vanilla pig toward the target: x=" + pig.getX() + " from " + start.x,
                pig.getX() > start.x + 0.5);
        helper.succeed();
    }

    /** Serves {@link #wings()} and records every client-only kind that reaches it. */
    private static final class CountingSource implements AssetSource {
        int templates;
        final Set<String> drawn = new TreeSet<>();

        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB) {
                templates++;
                return id("wings").toString().equals(ref) ? kind.cast(wings()) : null;
            }
            if (kind.isClientOnly()) {
                drawn.add(kind.id());
            }
            return null;
        }
    }
}
