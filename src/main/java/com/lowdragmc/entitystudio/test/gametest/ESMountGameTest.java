package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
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
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A vanilla entity carrying EntityStudio content — the point of {@link IESEntity}.
 *
 * <p>The subject is a pig on purpose. It is not one of our entity types, it has no prefab of its
 * own, nobody wrote a line of code for it, and it should be able to wear a pair of wings anyway.
 * If that works, "attach our content to an arbitrary entity" is real rather than aspirational.
 *
 * <p>What these deliberately do <b>not</b> check is the drawing: a dedicated server has no
 * renderer, and the trees are never built here because the server resolves no assets. That is
 * covered by a UI scenario, and it is a different question from the one this file answers.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ESMountGameTest {

    private ESMountGameTest() {}

    /** {@link #reloadingRebuildsTheTreeAndKeepsTheMount}'s batch, which nothing else shares — see there. */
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
     * The server builds the <b>tree</b> and asks for nothing that only exists to be looked at (doc 17
     * §3': the tree is entity data, only the assets are client-only).
     *
     * <p>⚠️ The version before this served no tree, so nothing could ask for anything and its zero
     * proved nothing. Now the library answers the tree and would take any other question, and the
     * same components are shown to ask for drawing assets as soon as something resolves them — so
     * the server's zero is the server not asking. (That a server's library would refuse them anyway
     * is {@code ESAssetsTest}'s.)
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
        net.minecraft.world.entity.ai.attributes.AttributeInstance speed =
                pig.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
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
     * map, stores the default, and calls {@code syncData}. Since the tick hook asks every entity in
     * the world whether it carries anything, using it turned "carry nothing, cost nothing" into
     * every cow in the world permanently holding an attachment and having a payload broadcast for
     * it — and then riding in every future pairing bundle sent to every player who tracks it.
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

        var encoded = ESMounts.CODEC
                .encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, mounts)
                .getOrThrow();
        ESMounts decoded =
                ESMounts.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, encoded).getOrThrow();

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
     * <p>⚠️ The regression this pins is the worst failure this codebase can produce, and it was
     * live: ownership was read once and frozen into the tree at the mover's first tick,
     * while {@code ESEntityRuntime.drivingMover} read the mount's flags every time. Since
     * {@code sync} rebuilds a tree only when the <b>prefab</b> changes, clearing {@code CONTROL}
     * left the two permanently disagreeing — {@code DrivenEntities} stopped suppressing vanilla
     * movement while the mover went on owning the body, so <b>two things moved one entity</b>. That
     * throws nothing and logs nothing; it presents as a body travelling at twice the speed it
     * animates at. Setting {@code CONTROL} did the mirror image and froze the body instead.
     *
     * <p>Both directions are checked, because the fix has an easy half and a hard half: dropping
     * ownership is a bit flip, while taking it back also has to undo the demotion to a proxy that
     * {@code adoptProxyRoleIfNotOurs} performs and never reverses.
     *
     * <p>The tree identity is asserted too. Rebuilding on a flag change would make this pass and
     * would throw away every playhead, every state machine and every bit of replicated state the
     * mount was holding — a fix whose cost is invisible to the test it was written for.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void changingTheFlagsTakesEffectWithoutRebuildingTheTree(GameTestHelper helper) {
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var mover = MoverPrefabs.give(pig);
        assertTrue(helper, "with CONTROL the mover owns the pig", mover.ownsTarget());
        assertTrue(
                helper,
                "and is the one driving it",
                com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(pig) != null);
        var tree = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT);

        // same id, same prefab, CONTROL cleared
        IESEntity.of(pig).addESMount(new ESMount(MoverPrefabs.MOUNT, MoverPrefabs.REF, ESMountFlags.ADDITIVE));
        com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(pig);

        assertTrue(helper, "clearing CONTROL makes the mover let go of the body", !mover.ownsTarget());
        assertTrue(
                helper,
                "and nothing is driving the pig any more",
                com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(pig) == null);
        assertTrue(
                helper,
                "the tree was NOT rebuilt — a flag is not a new prefab",
                com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT) == tree);

        // and back again, which is the half a naive fix gets wrong
        IESEntity.of(pig).addESMount(new ESMount(MoverPrefabs.MOUNT, MoverPrefabs.REF, ESMountFlags.CONTROL_ONLY));
        com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(pig);

        assertTrue(helper, "setting CONTROL again takes the body back", mover.ownsTarget());
        assertTrue(
                helper,
                "and it is the driver once more",
                com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(pig) != null);
        assertTrue(
                helper,
                "with a backend that can actually move something",
                mover.backend() != com.lowdragmc.entitystudio.runtime.movement.SimulatedBackend.INSTANCE);
        assertTrue(
                helper,
                "and still the same tree",
                com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT) == tree);
        helper.succeed();
    }

    /**
     * <b>A mount named wrongly and then rightly is built at once</b>, not after the wait a missing prefab earns: the
     * wait is for the prefab that was missing. Taken from {@code es_spider}, which "cleared" its mount by mounting a
     * prefab called {@code clear} — and the next scenario's mount under the same id reached the server and not its
     * client, which had tried the missing one last (2026-10-03).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMountRepointedFromAMissingPrefabIsBuiltAtOnce(GameTestHelper helper) {
        ESAssets previous = ESAssets.server();
        try {
            ESAssets.installServer(ESAssets.of(MoverPrefabs.source(mover -> {})));
            Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
            IESEntity.of(pig).addESMount(new ESMount(MoverPrefabs.MOUNT, id("no_such_prefab"), ESMountFlags.ADDITIVE));
            com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(pig);
            assertTrue(
                    helper,
                    "a prefab that is not there builds nothing",
                    com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT)
                            == null);

            IESEntity.of(pig).addESMount(new ESMount(MoverPrefabs.MOUNT, MoverPrefabs.REF, ESMountFlags.ADDITIVE));
            com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(pig);
            assertTrue(
                    helper,
                    "named rightly, it is built on the next tick",
                    com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT)
                            != null);
        } finally {
            ESAssets.installServer(previous);
        }
        helper.succeed();
    }

    /**
     * <b>A reload drops the tree and the next tick builds it again</b> — {@code /es reload}, the
     * authoring loop's "I changed the prefab, show me".
     *
     * <p>⚠️⚠️ <b>The half worth asserting is that it comes BACK.</b> Dropping trees is one line and
     * cannot fail; what the whole feature rests on is {@code ESEntityRuntime.sync} noticing it has a
     * mount with no tree and rebuilding from the library — and the failure if it did not is a
     * character that simply vanishes off its wearer, with nothing logged. So this asserts a tree
     * exists afterwards, that it is a <b>different object</b> (or nothing was reloaded at all, which
     * would pass every other check here), and that the mount itself survived — the mounts are entity
     * data and a reload must not disturb them, or an author would have to dress up again every time.
     *
     * <p>⚠️⚠️ <b>Alone in its own batch</b>, for {@code EntityLifecycleGameTest.ALONE}'s reason: the
     * reload is level-wide, and GameTest runs a batch's tests side by side in one level. Every test
     * beside it had its trees dropped and rebuilt mid-run, losing whatever it had set on them — the
     * state audit's probe (never published, "expected 0, got 1") and the ceiling pig's gravity (off
     * the ceiling, eyes out of the water). Both had been put down as placement flakes.
     */
    @GameTest(template = "empty", batch = RELOAD_ALONE)
    @PrefixGameTestTemplate(false)
    public static void reloadingRebuildsTheTreeAndKeepsTheMount(GameTestHelper helper) {
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        MoverPrefabs.give(pig);
        var before = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT);
        assertTrue(helper, "there is a tree to begin with", before != null);

        int reloaded = com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.reloadPrefabs(pig.level());
        assertTrue(helper, "the pig was one of the entities reloaded", reloaded >= 1);
        assertTrue(
                helper,
                "and its tree is gone right away",
                com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT) == null);

        com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(pig);

        var after = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT);
        assertTrue(helper, "one tick later it is back", after != null);
        assertTrue(helper, "and it is a new tree, not the one that was there", after != before);
        assertTrue(
                helper, "the mount itself was never touched", IESEntity.of(pig).esMount(MoverPrefabs.MOUNT) != null);
        assertTrue(
                helper,
                "and the rebuilt tree drives the pig again",
                com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(pig) != null);
        helper.succeed();
    }

    /**
     * <b>{@code skin}: replace the look, leave the behaviour entirely alone.</b>
     *
     * <p>The cell the old {@code ADDITIVE < MODIFY < REPLACE_RENDER} ladder could not express at all,
     * and the most ordinary thing anyone wants a custom model for — draw a vanilla mob with our rig
     * and let its own AI keep walking it. Under the ladder, asking to replace the render also took
     * the movement, so a character prefab on a zombie cancelled vanilla's {@code travel} and then
     * drove the body with a mover nothing was feeding: a zombie standing perfectly still.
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
        assertTrue(
                helper,
                "so vanilla is still moving it",
                !com.lowdragmc.entitystudio.runtime.movement.DrivenEntities.isDriven(pig));
        assertTrue(
                helper,
                "and the mover is still there to be read from",
                com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.mover(pig) == mover);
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
