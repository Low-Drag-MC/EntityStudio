package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountPolicy;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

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

    private ESMountGameTest() {
    }

    /** A prefab id for a test — none of these are installed; only the reference is under test. */
    private static net.minecraft.resources.ResourceLocation id(String path) {
        return net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    private static Pig spawnPig(GameTestHelper helper) {
        return helper.spawn(EntityType.PIG, new BlockPos(1, 2, 1));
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
        assertEq(helper, "default policy is the harmless one", ESMountPolicy.ADDITIVE, mount.policy());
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
        assertEq(helper, "and it is the new one", id("large"),
                studio.esMount("wings").prefab());

        assertTrue(helper, "removing it reports that it was there", studio.removeESMount("wings"));
        assertTrue(helper, "and it is gone", !studio.hasESContent());
        assertTrue(helper, "removing it again reports nothing to do",
                !studio.removeESMount("wings"));
        helper.succeed();
    }

    /** Several at once — one entity, several prefabs, which is the shape the interface promises. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneEntityCarriesSeveralPrefabs(GameTestHelper helper) {
        Pig pig = spawnPig(helper);
        IESEntity studio = IESEntity.of(pig);
        studio.addESMount(ESMount.of("wings", id("wings")));
        studio.addESMount(new ESMount("crown", id("crown"), ESMountPolicy.MODIFY));
        studio.addESMount(ESMount.of("aura", id("aura")));

        assertEq(helper, "three mounts", 3, studio.esMounts().size());
        assertEq(helper, "each keeps its own policy", ESMountPolicy.MODIFY,
                studio.esMount("crown").policy());
        assertEq(helper, "and its own reference", id("aura"),
                studio.esMount("aura").prefab());
        helper.succeed();
    }

    /**
     * The server asks for the <b>tree</b> and for nothing that only exists to be looked at.
     *
     * <p>This used to assert that the server touched no asset at all, which was the rule until doc
     * 17 §3' narrowed it: the tree is entity data and belongs on both sides, only the assets are
     * client-only. So the claim has to be sharper than "zero lookups", or it would fail for the
     * right reason and pass for the wrong one — a server that resolved a mesh and a server that
     * resolved nothing both had a count of zero before, because neither had a tree.
     *
     * <p>What is asserted now is the shape of the split: the template is read, and mesh, material,
     * clip, skeleton, blend space and blueprint are not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServerReadsTheTreeAndNoGeometry(GameTestHelper helper) {
        PrefabAssets.Resolver previous = PrefabAssets.server();
        CountingResolver counting = new CountingResolver();
        PrefabAssets.installServer(counting);
        try {
            Pig pig = spawnPig(helper);
            IESEntity.of(pig).addESMount(ESMount.of("wings", id("wings")));
            for (int i = 0; i < 20; i++) {
                // the tree pump directly: EntityTickEvent.Post fires from tickNonPassenger, which a
                // hand-driven entity.tick() never reaches — the previous version of this test called
                // pig.tick() and asserted a count of zero, which it would have got either way
                com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances.tick(pig);
            }
            assertTrue(helper, "the server asked for the tree, got " + counting.templates,
                    counting.templates > 0);
            assertEq(helper, "and for nothing that only exists to be drawn", 0, counting.calls);
            assertTrue(helper, "and the mount is still declared",
                    IESEntity.of(pig).hasESContent());
        } finally {
            PrefabAssets.installServer(previous);
        }
        helper.succeed();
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
        assertEq(helper, "its speed attribute is untouched", (float) before,
                (float) (speed == null ? 0 : speed.getValue()), 1e-9f);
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

        assertTrue(helper, "reading must not have stored anything on the pig",
                !pig.hasData(ESAttachments.MOUNTS));

        // and once something IS mounted, it is of course there
        studio.addESMount(ESMount.of("wings", id("wings")));
        assertTrue(helper, "mounting does store it", pig.hasData(ESAttachments.MOUNTS));
        helper.succeed();
    }

    /** Duplicate ids from a decoded set collapse, rather than making the tick sync thrash. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void duplicateIdsCollapseOnDecode(GameTestHelper helper) {
        ESMounts decoded = new ESMounts(List.of(
                ESMount.of("wings", id("a")),
                ESMount.of("wings", id("b"))));
        assertEq(helper, "one entry survives", 1, decoded.mounts().size());
        assertEq(helper, "the last one wins, as with()", id("b"),
                decoded.find("wings").prefab());
        helper.succeed();
    }

    /** The set is a value, and its codecs are what carry it to disk and across the wire. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theMountSetRoundTripsThroughItsCodec(GameTestHelper helper) {
        ESMounts mounts = new ESMounts(List.of(
                ESMount.of("wings", id("wings")),
                new ESMount("crown", id("crown"), ESMountPolicy.REPLACE_RENDER)));

        var encoded = ESMounts.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, mounts)
                .getOrThrow();
        ESMounts decoded = ESMounts.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, encoded)
                .getOrThrow();

        assertEq(helper, "both survived", 2, decoded.mounts().size());
        assertEq(helper, "policy survived by name", ESMountPolicy.REPLACE_RENDER,
                decoded.find("crown").policy());
        assertEq(helper, "and the default one did too", ESMountPolicy.ADDITIVE,
                decoded.find("wings").policy());
        helper.succeed();
    }

    /**
     * Counts lookups, keeping the tree apart from everything else.
     *
     * <p>{@code calls} is "things that only exist to be drawn"; {@code templates} is structure. One
     * counter for both could not tell a server that reads a tree from a server that reads a mesh.
     */
    private static final class CountingResolver implements PrefabAssets.Resolver {
        int calls;
        int templates;

        @Override
        public com.lowdragmc.entitystudio.core.mesh.Mesh mesh(String ref) {
            calls++;
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.material.MaterialData material(String ref) {
            calls++;
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.clip.Clip clip(String ref) {
            calls++;
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.skeleton.Skeleton skeleton(String ref) {
            calls++;
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.clip.BlendSpace blendSpace(String ref) {
            calls++;
            return null;
        }

        @Override
        public net.minecraft.nbt.CompoundTag blueprintIr(String ref) {
            calls++;
            return null;
        }

        @Override
        public net.minecraft.nbt.CompoundTag blueprintEventGraph(String ref) {
            calls++;
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(net.minecraft.resources.ResourceLocation ref) {
            templates++;
            return null;
        }
    }
}
