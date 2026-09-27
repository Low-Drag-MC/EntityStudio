package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.debug.DebugCategories;
import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import com.lowdragmc.entitystudio.runtime.debug.DebugReading;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MoverDebugCategory;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>The debugger's mover reading</b> — {@link MoverDebugCategory} and {@link MoverDebugSnapshot}.
 *
 * <p>A GameTest for the reason {@code AbilityDebugGameTest} is one: the reading is the server's, and
 * half of what it carries — the input the solver ran on, the environment it sampled, the table's
 * rules — exists nowhere a unit test can reach.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MoverDebugGameTest {

    private static final GameplayTag PUSH_TAG = GameplayTag.of("estest.debug_push");
    private static final GameplayTag SLOW_TAG = GameplayTag.of("estest.debug_slow");

    private MoverDebugGameTest() {
    }

    private static StudioEntity body(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        return entity;
    }

    private static void tick(Entity entity, int times) {
        for (int i = 0; i < times; i++) {
            ESGameTestHelpers.tick(entity);
        }
    }

    /**
     * ⭐ The questions asked first: which mode, is it one this mover has, and what could take it out
     * of it — the table's rules for the mode as well as the mode's own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingNamesTheModeItsTableAndWhatMayEndIt(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        tick(entity, 10);

        MoverDebugSnapshot reading = MoverDebugCategory.INSTANCE.collect(entity);
        assertTrue(helper, "a body with a mover has a reading", reading != null);
        assertEq(helper, "the mode is the mover's", entity.movement().modeId(), reading.mode().current());
        assertEq(helper, "which, stood on the floor, is walking", MovementModes.WALKING,
                reading.mode().current());
        assertTrue(helper, "the table is the character's: " + reading.mode().table(),
                reading.mode().table().containsAll(MovementModes.ids()));
        assertTrue(helper, "a rule the table put on walking is among the ways out: "
                + reading.mode().transitions(), reading.mode().transitions().contains(EnterFluidTransition.ID));
        assertEq(helper, "it came down into it", MovementModes.FALLING, reading.mode().previous());
        assertTrue(helper, "some ticks ago", reading.mode().ticksIn() >= 0);

        assertTrue(helper, "the header names the component: " + reading.header().component(),
                reading.header().component().startsWith("character_movement"));
        assertTrue(helper, "which drives the body", reading.header().driving());
        assertEq(helper, "the server's own copy", "authority", reading.header().role());
        assertEq(helper, "nothing steers it from outside", "simulated here", reading.header().driver());
        assertEq(helper, "one mover", 1, reading.header().movers());
        helper.succeed();
    }

    /**
     * ⭐ What is carrying the body and what is slowing it — the two answers to "why is it going at
     * that speed" that its mode cannot give — each with its clock and its tags.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingListsWhatIsCarryingAndSlowingTheBody(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        tick(entity, 5);
        CharacterMovementComponent mover = entity.movement();
        mover.queueLayeredMove(LinearVelocityMove.push(new Vector3f(0f, 0f, 1f), 5f,
                MoveMixMode.ADDITIVE_VELOCITY).tagged(PUSH_TAG));
        int handle = mover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f).tagged(SLOW_TAG));
        tick(entity, 2);

        MoverDebugSnapshot reading = MoverDebugCategory.INSTANCE.collect(entity);
        MoverDebugSnapshot.Move push = null;
        for (MoverDebugSnapshot.Move move : reading.layered()) {
            if (move.type().equals("es:linear_velocity")) {
                push = move;
            }
        }
        assertTrue(helper, "the push is listed: " + reading.layered(), push != null);
        assertEq(helper, "adding to the mode's velocity", "additive velocity", push.mix());
        assertEq(helper, "for five seconds", 5f, push.duration(), 1e-4f);
        assertTrue(helper, "and it has been running", push.elapsed() > 0f);
        assertTrue(helper, "with its tag", push.tags().contains(PUSH_TAG.name()));

        MoverDebugSnapshot.Modifier slow = null;
        for (MoverDebugSnapshot.Modifier modifier : reading.modifiers()) {
            if (modifier.type().equals("es:scaled_speed")) {
                slow = modifier;
            }
        }
        assertTrue(helper, "the slow is listed: " + reading.modifiers(), slow != null);
        assertEq(helper, "under the handle that cancels it", handle, slow.handle());
        assertTrue(helper, "until cancelled", slow.duration() < 0f);
        assertTrue(helper, "running, not queued", !slow.queued());
        assertTrue(helper, "and the body holds both tags: " + reading.tags(),
                reading.tags().contains(PUSH_TAG.name()) && reading.tags().contains(SLOW_TAG.name()));

        // and the panel says so — the lines both surfaces draw
        List<DebugLine> lines = new ArrayList<>();
        MoverDebugCategory.INSTANCE.describe(reading, null, lines);
        StringBuilder text = new StringBuilder();
        lines.forEach(line -> text.append(line.text()).append('\n'));
        assertTrue(helper, "the panel names the mode:\n" + text,
                text.toString().contains("Mode  " + reading.mode().current()));
        assertTrue(helper, "and the push:\n" + text, text.toString().contains("es:linear_velocity"));
        assertTrue(helper, "and the slow:\n" + text, text.toString().contains("es:scaled_speed #" + handle));
        helper.succeed();
    }

    /**
     * ⚠️ Every state block, <b>by the names its schema gives its fields</b> — the walk that shows a
     * block a mod registers without this reading knowing it exists. Checked against the live block,
     * so the value is the one the mover holds rather than a plausible one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyStateBlockIsReadByItsFieldNames(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        tick(entity, 10);

        MoverDebugSnapshot reading = MoverDebugCategory.INSTANCE.collect(entity);
        MoverDebugSnapshot.Block legs = null;
        for (MoverDebugSnapshot.Block block : reading.state()) {
            if (block.id().equals(CharacterMoveBlock.TYPE.id())) {
                legs = block;
            }
        }
        assertTrue(helper, "the character block is there: " + reading.state(), legs != null);
        CharacterMoveBlock live = entity.movement().state().peek(CharacterMoveBlock.TYPE);
        assertEq(helper, "grounded, as the mover holds it", String.valueOf(live.grounded),
                legs.value("grounded"));
        assertEq(helper, "and the air ticks", String.valueOf(live.airTicks), legs.value("airTicks"));

        assertEq(helper, "the world says where it stands", "standing", reading.world().value("stance"));
        assertTrue(helper, "and where", reading.world().value("at") != null);
        assertTrue(helper, "and what pulls it down", reading.world().value("gravity") != null);
        helper.succeed();
    }

    /**
     * A mover that only <b>watches</b> a body something else moves says so — the answer to "why does
     * nothing I set on it do anything".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObservingMoverSaysItIsOnlyWatching(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        MoverPrefabs.observe(pig);
        tick(pig, 2);

        MoverDebugSnapshot reading = MoverDebugCategory.INSTANCE.collect(pig);
        assertTrue(helper, "it has a reading", reading != null);
        assertTrue(helper, "which says it does not drive the body", !reading.header().driving());
        assertTrue(helper, "and says what it does instead: " + reading.header().driver(),
                reading.header().driver().startsWith("observing"));
        helper.succeed();
    }

    /** A body with no mover has no reading, rather than an empty one that looks like a still mover. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyWithNoMoverHasNoReading(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));

        assertTrue(helper, "no reading", MoverDebugCategory.INSTANCE.collect(pig) == null);
        assertTrue(helper, "and none in the envelope",
                DebugCategories.collect(pig).get(MoverDebugCategory.INSTANCE) == null);
        helper.succeed();
    }

    // ---- the wire ----------------------------------------------------------------------------

    /**
     * ⚠️⚠️ <b>Four of the records are written by hand</b>, because {@code StreamCodec.composite} stops
     * at six fields — and two floats in the wrong order decode into a reading that is plausible rather
     * than one that throws. The whole envelope, both ways.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingSurvivesTheWire(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        tick(entity, 5);
        entity.movement().queueLayeredMove(LinearVelocityMove.push(new Vector3f(1f, 0.5f, -2f), 3f,
                MoveMixMode.OVERRIDE_VELOCITY).tagged(PUSH_TAG));
        entity.movement().queueModifier(ScaledSpeedModifier.of(0.5f, 4f).tagged(SLOW_TAG));
        entity.movement().addInputVector(0f, 0f, 1f);
        tick(entity, 2);

        DebugReading sent = DebugCategories.collect(entity);
        assertTrue(helper, "the mover's reading is in it", sent.get(MoverDebugCategory.INSTANCE) != null);
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(),
                helper.getLevel().registryAccess());
        DebugReading.STREAM_CODEC.encode(buffer, sent);
        DebugReading back = DebugReading.STREAM_CODEC.decode(buffer);

        assertEq(helper, "the whole reading came back", sent, back);
        assertEq(helper, "and nothing was left in the buffer", 0, buffer.readableBytes());
        helper.succeed();
    }

    /**
     * ⚠️ A reading of a category this side never registered is <b>skipped</b>, and the ones after it
     * still decode. Without the length in front of each there would be no way past it, and a payload
     * that fails to decode drops the connection — for a debugging aid.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCategoryThisSideLacksIsSkippedNotFatal(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        tick(entity, 3);
        MoverDebugSnapshot mover = MoverDebugCategory.INSTANCE.collect(entity);

        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(),
                helper.getLevel().registryAccess());
        buffer.writeVarInt(entity.getId());
        buffer.writeVarInt(2);
        buffer.writeUtf("estest:nobody_registered_this");
        buffer.writeVarInt(3);
        buffer.writeBytes(new byte[]{1, 2, 3});
        RegistryFriendlyByteBuf body = new RegistryFriendlyByteBuf(Unpooled.buffer(),
                helper.getLevel().registryAccess());
        MoverDebugSnapshot.STREAM_CODEC.encode(body, mover);
        buffer.writeUtf(MoverDebugCategory.INSTANCE.id());
        buffer.writeVarInt(body.readableBytes());
        buffer.writeBytes(body);

        DebugReading back = DebugReading.STREAM_CODEC.decode(buffer);
        assertEq(helper, "the body is still named", entity.getId(), back.entityId());
        assertEq(helper, "the reading after the unknown one decoded", mover,
                back.get(MoverDebugCategory.INSTANCE));
        assertEq(helper, "and the unknown one was stepped over, not read into", 0, buffer.readableBytes());
        helper.succeed();
    }
}
