package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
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

        studio.addESMount(ESMount.of("wings", "file(Wings.esprefab)"));

        assertTrue(helper, "the pig now carries something", studio.hasESContent());
        assertEq(helper, "one mount", 1, studio.esMounts().size());
        ESMount mount = studio.esMount("wings");
        assertTrue(helper, "addressable by id", mount != null);
        assertEq(helper, "prefab reference", "file(Wings.esprefab)", mount.prefab());
        assertEq(helper, "default policy is the harmless one", ESMountPolicy.ADDITIVE, mount.policy());
        helper.succeed();
    }

    /** Re-adding the same id updates rather than duplicating, so the set stays convergent. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void remountingTheSameIdReplacesIt(GameTestHelper helper) {
        Pig pig = spawnPig(helper);
        IESEntity studio = IESEntity.of(pig);
        studio.addESMount(ESMount.of("wings", "file(Small.esprefab)"));
        studio.addESMount(ESMount.of("wings", "file(Large.esprefab)"));

        assertEq(helper, "still one mount", 1, studio.esMounts().size());
        assertEq(helper, "and it is the new one", "file(Large.esprefab)",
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
        studio.addESMount(ESMount.of("wings", "file(Wings.esprefab)"));
        studio.addESMount(new ESMount("crown", "file(Crown.esprefab)", ESMountPolicy.MODIFY, ""));
        studio.addESMount(ESMount.of("aura", "file(Aura.esprefab)"));

        assertEq(helper, "three mounts", 3, studio.esMounts().size());
        assertEq(helper, "each keeps its own policy", ESMountPolicy.MODIFY,
                studio.esMount("crown").policy());
        assertEq(helper, "and its own reference", "file(Aura.esprefab)",
                studio.esMount("aura").prefab());
        helper.succeed();
    }

    /**
     * Mounting must not make the server touch an asset.
     *
     * <p>Doc 16 §4.1 is the constraint, and it is asserted rather than assumed: a counting resolver
     * records every lookup, and mounting plus twenty ticks must produce none. The existing
     * {@code serverNeedsNoAssetsAtAll} only checked that the entity still moved, which a server
     * happily loading assets would also pass.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void mountingResolvesNothingOnTheServer(GameTestHelper helper) {
        CountingResolver counting = new CountingResolver();
        PrefabAssets.install(counting);
        try {
            Pig pig = spawnPig(helper);
            IESEntity.of(pig).addESMount(ESMount.of("wings", "file(Wings.esprefab)"));
            for (int i = 0; i < 20; i++) {
                pig.tick();
            }
            assertEq(helper, "the server resolved no assets", 0, counting.calls);
            assertTrue(helper, "and the mount is still declared",
                    IESEntity.of(pig).hasESContent());
        } finally {
            PrefabAssets.install(null);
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

        IESEntity.of(pig).addESMount(ESMount.of("wings", "file(Wings.esprefab)"));
        for (int i = 0; i < 20; i++) {
            pig.tick();
        }

        assertEq(helper, "still alive", wasAlive, pig.isAlive());
        assertEq(helper, "still a pig", EntityType.PIG, pig.getType());
        assertEq(helper, "its speed attribute is untouched", (float) before,
                (float) (speed == null ? 0 : speed.getValue()), 1e-9f);
        assertTrue(helper, "and it did not fall through the floor", pig.getY() >= y - 1);
        helper.succeed();
    }

    /** The set is a value, and its codecs are what carry it to disk and across the wire. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theMountSetRoundTripsThroughItsCodec(GameTestHelper helper) {
        ESMounts mounts = new ESMounts(List.of(
                ESMount.of("wings", "file(Wings.esprefab)"),
                new ESMount("crown", "file(Crown.esprefab)", ESMountPolicy.REPLACE_RENDER, "head")));

        var encoded = ESMounts.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, mounts)
                .getOrThrow();
        ESMounts decoded = ESMounts.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, encoded)
                .getOrThrow();

        assertEq(helper, "both survived", 2, decoded.mounts().size());
        assertEq(helper, "policy survived by name", ESMountPolicy.REPLACE_RENDER,
                decoded.find("crown").policy());
        assertEq(helper, "attach point survived", "head", decoded.find("crown").attachTo());
        assertEq(helper, "and the default one did too", ESMountPolicy.ADDITIVE,
                decoded.find("wings").policy());
        helper.succeed();
    }

    /** Counts every asset lookup, so "the server touched nothing" is observable. */
    private static final class CountingResolver implements PrefabAssets.Resolver {
        int calls;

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
        public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(String ref) {
            calls++;
            return null;
        }
    }
}
