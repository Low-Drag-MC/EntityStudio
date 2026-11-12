package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.GameplayEventWire;
import com.lowdragmc.entitystudio.runtime.ability.TargetData;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataTypes;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.combat.KeptHit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Target data and gameplay events on the wire</b> (doc 41 §17.10): what a client aimed at, as it
 * arrives on the server — bodies looked up again, numbers exactly as sent.
 */
@GameTestHolder(EntityStudio.MODID)
public final class TargetDataWireGameTest {

    private static final String BATCH = "c6_wire";

    private TargetDataWireGameTest() {}

    /** Written and read back, through NBT's own bytes, so nothing survives by staying the same object. */
    private static TargetDataHandle travel(TargetDataHandle handle, GameTestHelper helper) {
        CompoundTag sent = TargetDataTypes.write(handle);
        return TargetDataTypes.read(sent.copy(), helper.getLevel());
    }

    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aHitArrivesWithItsBodyAndEveryNumber(GameTestHelper helper) {
        Sheep sheep = helper.spawn(EntityType.SHEEP, new BlockPos(1, 2, 1));
        try {
            HitResult hit = new HitResult(
                    sheep,
                    null,
                    new BlockPos(3, 4, 5),
                    Direction.UP,
                    "es:body",
                    new Vec3(1.25, 2.5, 3.75),
                    new Vec3(1.5, 2.25, 3.0),
                    new Vector3f(0f, 1f, 0f),
                    new Vector3f(0f, 0.5f, 0.5f),
                    0.25f,
                    6.5,
                    new Vec3(0, 1, 0),
                    new Vec3(8, 1, 0),
                    true,
                    false,
                    null);
            TargetDataHandle back = travel(TargetDataHandle.of(new TargetData.SingleTargetHit(hit)), helper);
            assertEq(helper, "one entry", 1, back.size());
            HitResult arrived = back.get(0).hitResult();
            assertTrue(helper, "a hit", arrived != null);
            assertTrue(helper, "the body is found again", arrived.entity() == sheep);
            assertEq(helper, "the block", new BlockPos(3, 4, 5), arrived.blockPos());
            assertEq(helper, "its face", Direction.UP, arrived.face());
            assertEq(helper, "the kind of thing met", "es:body", arrived.objectType());
            assertEq(helper, "where the shape was", new Vec3(1.25, 2.5, 3.75), arrived.location());
            assertEq(helper, "where it touched", new Vec3(1.5, 2.25, 3.0), arrived.impactPoint());
            assertEq(helper, "the impact normal", new Vector3f(0f, 0.5f, 0.5f), arrived.impactNormal());
            assertEq(helper, "the time", 0.25f, arrived.time());
            assertEq(helper, "the trace", new Vec3(8, 1, 0), arrived.traceEnd());
            assertTrue(helper, "blocking", arrived.blocking());
        } finally {
            sheep.discard();
        }
        helper.succeed();
    }

    /** No cap on a list of bodies — Unreal's stops at 31 without a word. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aListOfBodiesArrivesWholeAndWithoutTheOnesThatLeft(GameTestHelper helper) {
        Sheep kept = helper.spawn(EntityType.SHEEP, new BlockPos(1, 2, 1));
        Sheep gone = helper.spawn(EntityType.SHEEP, new BlockPos(2, 2, 1));
        try {
            List<Entity> bodies = new ArrayList<>(Collections.nCopies(40, kept));
            bodies.add(gone);
            TargetingLocation from = TargetingLocation.literal(new Vec3(4, 5, 6), new Quaternionf().rotateY(1f));
            CompoundTag sent = TargetDataTypes.write(TargetDataHandle.of(new TargetData.ActorArray(from, bodies)));
            gone.discard();
            TargetDataHandle back = TargetDataTypes.read(sent.copy(), helper.getLevel());
            TargetData.ActorArray arrived = (TargetData.ActorArray) back.get(0);
            assertEq(
                    helper,
                    "forty, not thirty-one — and without the one that left",
                    40,
                    arrived.bodies().size());
            assertEq(
                    helper,
                    "from where it was picked",
                    new Vec3(4, 5, 6),
                    arrived.source().location());
            assertTrue(
                    helper,
                    "facing the same way",
                    arrived.source().rotation().equals(new Quaternionf().rotateY(1f), 1e-6f));
        } finally {
            kept.discard();
        }
        helper.succeed();
    }

    /** A place on a body travels as the body and is read again against the receiver's copy of it. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPlaceOnABodyIsTheBodyNotANumber(GameTestHelper helper) {
        Sheep sheep = helper.spawn(EntityType.SHEEP, new BlockPos(1, 2, 1));
        try {
            TargetDataHandle back = travel(
                    TargetDataHandle.of(new TargetData.LocationInfo(
                            TargetingLocation.of(sheep), TargetingLocation.literal(new Vec3(9, 2, 9)))),
                    helper);
            TargetData.LocationInfo arrived = (TargetData.LocationInfo) back.get(0);
            assertEq(
                    helper,
                    "the source is the body",
                    TargetingLocation.Kind.ACTOR,
                    arrived.source().kind());
            assertTrue(helper, "that body", arrived.source().actor() == sheep);
            assertEq(
                    helper,
                    "the target is where it was",
                    new Vec3(9, 2, 9),
                    arrived.target().location());
        } finally {
            sheep.discard();
        }
        helper.succeed();
    }

    /** A kind nobody registered cannot travel, and says so instead of taking the rest of the handle down. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aKindWithNoWireFormIsLeftOutAndTheRestTravels(GameTestHelper helper) {
        TargetData unknown = new TargetData() {
            @Override
            public List<Entity> actors() {
                return List.of();
            }

            @Override
            public TargetData withActors(List<Entity> actors) {
                return this;
            }

            @Override
            public boolean hasOrigin() {
                return false;
            }

            @Override
            public Vec3 origin() {
                return Vec3.ZERO;
            }

            @Override
            public Quaternionf originRotation() {
                return new Quaternionf();
            }

            @Override
            public boolean hasEndPoint() {
                return false;
            }

            @Override
            public Vec3 endPoint() {
                return Vec3.ZERO;
            }
        };
        TargetDataHandle back = travel(
                TargetDataHandle.of(
                        unknown, new TargetData.LocationInfo(null, TargetingLocation.literal(new Vec3(1, 2, 3)))),
                helper);
        assertEq(helper, "the registered one arrives alone", 1, back.size());
        helper.succeed();
    }

    /** A whole event: what an activation carries to the other side. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aGameplayEventArrivesWithEverythingThatCanTravel(GameTestHelper helper) {
        Sheep instigator = helper.spawn(EntityType.SHEEP, new BlockPos(1, 2, 1));
        Sheep target = helper.spawn(EntityType.SHEEP, new BlockPos(2, 2, 1));
        try {
            HitResult hit = HitResult.found(target, null, new Vec3(0, 1, 0), null, true);
            EffectContext context = EffectContext.from(instigator, instigator)
                    .withAbility("es:test_ability", 3)
                    .withKeptHit(KeptHit.of(hit), true)
                    .withSourceObject(Items.BOW);
            GameplayEventData event = new GameplayEventData(
                    GameplayTag.of("event.test.wire"),
                    instigator,
                    target,
                    2.5f,
                    GameplayTagContainer.of(GameplayTag.of("state.a")),
                    GameplayTagContainer.of(GameplayTag.of("state.b")),
                    context,
                    TargetDataHandle.of(new TargetData.SingleTargetHit(hit)),
                    target,
                    Items.STICK);
            GameplayEventData back = GameplayEventWire.read(
                    GameplayEventWire.write(event, helper.getLevel()).copy(), helper.getLevel());
            GameplayEventData stranger = GameplayEventWire.read(
                    GameplayEventWire.write(
                                    new GameplayEventData(
                                            GameplayTag.of("event.test.wire"),
                                            null,
                                            null,
                                            0f,
                                            null,
                                            null,
                                            null,
                                            null,
                                            "not a body",
                                            null),
                                    helper.getLevel())
                            .copy(),
                    helper.getLevel());
            assertEq(helper, "the tag", GameplayTag.of("event.test.wire"), back.tag());
            assertTrue(helper, "the bodies", back.instigator() == instigator && back.target() == target);
            assertEq(helper, "the magnitude", 2.5f, back.magnitude());
            assertTrue(
                    helper,
                    "both tag sets",
                    back.instigatorTags().hasTag(GameplayTag.of("state.a"))
                            && back.targetTags().hasTag(GameplayTag.of("state.b")));
            assertEq(
                    helper,
                    "the context's ability",
                    "es:test_ability",
                    back.context().abilityId());
            assertEq(helper, "and its level", 3, back.context().abilityLevel());
            assertTrue(helper, "and its hit", back.context().hit() != null);
            assertTrue(
                    helper,
                    "⭐ and its source object (doc 33 §36)",
                    back.context().sourceObject() == Items.BOW);
            assertEq(helper, "the target data", 1, back.targetData().size());
            assertTrue(helper, "a body as the optional object", back.optionalObject() == target);
            assertTrue(helper, "⭐ and anything else that can cross — an item", back.optionalObject2() == Items.STICK);
            assertTrue(helper, "and nothing for what cannot travel", stranger.optionalObject() == null);
        } finally {
            instigator.discard();
            target.discard();
        }
        helper.succeed();
    }
}
