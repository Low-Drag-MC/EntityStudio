package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * The server half of the in-world runtime (design doc 16 §4).
 *
 * <p>These run on a real server, which is the only place the central claim can be checked: the
 * server carries animation <b>references</b> and nothing else — no skeleton, no clip, no graph,
 * no evaluation. Everything here would still pass on a dedicated server that has never seen an
 * EntityStudio asset in its life, which is exactly the property that makes the design work.
 */
@GameTestHolder(EntityStudio.MODID)
public final class StudioEntityGameTest {

    private StudioEntityGameTest() {
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void entityTypeIsRegistered(GameTestHelper helper) {
        var id = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "studio_entity");
        assertTrue(helper, "studio_entity is in the entity registry",
                BuiltInRegistries.ENTITY_TYPE.containsKey(id));
        assertEq(helper, "and it is our type",
                ESEntities.STUDIO_ENTITY.get(), BuiltInRegistries.ENTITY_TYPE.get(id));
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void assetReferencesReplicateAsStrings(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        entity.setPrefabRef("prefab-ref");
        entity.setBlueprintOverride("abp-ref");

        assertEq(helper, "prefab reference survived", "prefab-ref", entity.prefabRef());
        assertEq(helper, "blueprint override survived", "abp-ref", entity.blueprintOverride());
        helper.succeed();
    }

    /**
     * Doc 17 §3'.3 tier 2: the server decides an entity now carries a sword and says so in two
     * names and a joint name — <b>without resolving either prefab</b>.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void structuralAttachmentsReplicateAsNames(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        entity.setPrefabRef("no/such/character.esprefab");
        entity.attach(com.lowdragmc.entitystudio.runtime.prefab.PrefabAttachment.of(
                "weapon", "no/such/sword.esprefab", "hand.R"));

        assertTrue(helper, "the attachment is in the replicated set",
                entity.structure().contains("weapon"));
        assertEq(helper, "and it names the prefab to mount", "no/such/sword.esprefab",
                entity.structure().getCompound("weapon").getString("prefab"));
        assertEq(helper, "and the object it hangs under", "hand.R",
                entity.structure().getCompound("weapon").getString("parent"));

        for (int i = 0; i < 20; i++) {
            entity.tick();
        }
        assertTrue(helper, "the server ticked it happily without resolving either prefab",
                entity.isAlive());

        assertTrue(helper, "detaching removes it", entity.detach("weapon"));
        assertTrue(helper, "and the set is empty again", entity.structure().isEmpty());
        helper.succeed();
    }

    /**
     * The headline property of doc 16 §4.1: the server never resolves what those strings name.
     *
     * <p>Given references that resolve to nothing at all, the entity still spawns, ticks, moves and
     * saves. If the server were quietly loading skeletons or compiling graphs, this is the test
     * that would start failing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void serverNeedsNoAssetsAtAll(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        entity.setPrefabRef("no/such/model.esprefab");
        entity.setBlueprintOverride("no/such/blueprint.es_abp");
        entity.setAuthoredFloat(StudioEntity.WALK_SPEED, 4f);

        for (int i = 0; i < 20; i++) {
            entity.tick();
        }

        assertTrue(helper, "the entity survived a second of ticking with unresolvable assets",
                entity.isAlive());
        assertTrue(helper, "and it moved, because movement is the server's job and animation is not",
                entity.getDeltaMovement().horizontalDistanceSqr() > 1e-6);
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void authoredSlotsSurviveSaveAndLoad(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        entity.setPrefabRef("model");
        entity.setBlueprintOverride("blueprint");
        entity.setAuthoredFloat("Speed", 3.5f);
        entity.setAuthoredBool("IsRolling", true);

        CompoundTag saved = new CompoundTag();
        entity.saveWithoutId(saved);

        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 1));
        loaded.load(saved);

        assertEq(helper, "the prefab reference survived", "model", loaded.prefabRef());
        assertEq(helper, "and so did the component-state override", "blueprint",
                loaded.blueprintOverride());
        assertEq(helper, "authored float survived", 3.5f, loaded.authoredFloat("Speed", -1f), 1e-6f);
        assertTrue(helper, "authored bool survived", loaded.authored().getBoolean("IsRolling"));
        helper.succeed();
    }

    /** Authored slots are what a graph reads; the tag types have to reach the context intact. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void authoredSlotsReachTheContext(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        entity.setAuthoredFloat("Charge", 0.75f);
        entity.setAuthoredBool("IsRolling", true);

        AnimContext context = new AnimContext();
        entity.mergeAuthoredInto(context);

        assertEq(helper, "float slot", 0.75f, context.getFloat("Charge", -1f), 1e-6f);
        assertTrue(helper, "bool slot", context.getBool("IsRolling", false));
        helper.succeed();
    }

    /**
     * The client must ease toward a server position, not jump to it.
     *
     * <p>{@link net.minecraft.world.entity.Entity}'s own {@code lerpTo} teleports; {@code
     * LivingEntity} and the vehicles all override it, and a rendered entity that does not shows
     * visible stutter whenever it moves quickly — a fall reads as a slideshow. It also destroys
     * the input the animation derives from, since per-frame position deltas become a run of zeros
     * punctuated by a jump (doc 16 §7.1).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void clientInterpolatesTowardsTheServerPosition(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        entity.setNoGravity(true);
        double startZ = entity.getZ();
        entity.lerpTo(entity.getX(), entity.getY(), startZ + 4.0, entity.getYRot(), 0f, 4);

        // driven directly: tick()'s interpolation branch is client-only, and this is a server
        entity.clientLerpStep();
        double afterOne = entity.getZ();
        assertTrue(helper, "one step covers part of the distance, not all of it",
                afterOne > startZ && afterOne < startZ + 4.0);

        for (int i = 0; i < 3; i++) {
            entity.clientLerpStep();
        }
        assertEq(helper, "and the remaining steps land on the target",
                (float) (startZ + 4.0), (float) entity.getZ(), 1e-3f);
        helper.succeed();
    }

    /** Stopping means stopping: an authored zero must not leave residual motion. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void clearingWalkSpeedStopsTheEntity(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        entity.setAuthoredFloat(StudioEntity.WALK_SPEED, 4f);
        for (int i = 0; i < 10; i++) {
            entity.tick();
        }
        entity.setAuthoredFloat(StudioEntity.WALK_SPEED, 0f);
        for (int i = 0; i < 5; i++) {
            entity.tick();
        }

        assertTrue(helper, "horizontal motion stopped",
                entity.getDeltaMovement().horizontalDistanceSqr() < 1e-6);
        helper.succeed();
    }
}
