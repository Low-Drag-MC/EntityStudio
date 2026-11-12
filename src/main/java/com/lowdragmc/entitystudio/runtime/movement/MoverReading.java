package com.lowdragmc.entitystudio.runtime.movement;

import static com.lowdragmc.entitystudio.runtime.debug.DebugText.degrees;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.fixed;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.lower;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.number;

import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Block;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Field;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Vec;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.CommonBlackboard;
import com.lowdragmc.entitystudio.core.movement.FloorCheckResult;
import com.lowdragmc.entitystudio.core.movement.ModeChangeRecord;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlock;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlocks;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.state.ESStateValues;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKind;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKinds;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>What the server reads off a mover for the debugger</b> — the collecting half of Unreal's
 * {@code FGameplayDebuggerCategory_Mover} ({@code GameplayDebuggerCategory_Mover.cpp}): which mode
 * and what may take the body out of it, how it is moving against how fast it may, what it was last
 * asked, and every layered move, modifier and tag on it — plus, where Unreal stops at a list of type
 * names, the world the solver sampled and every state block by field name. See
 * {@link MoverDebugSnapshot} for what the reading carries; the client's {@code MoverDebugger} says
 * it.
 *
 * <p>⚠️ <b>Here, beside {@link MovementComponent}, rather than in {@code runtime.debug}</b>: the
 * table and the sampled environment are not public and should not become public for a diagnosis, and
 * this package is where the movement layer already says things out loud ({@link MoveDebug}).
 *
 * <p>It reads the one mover it is pointed at — every {@link MovementComponent} on a body has a panel
 * of its own, so nothing here picks a "main" one.
 */
public final class MoverReading implements ComponentReading<MovementComponent, MoverDebugSnapshot> {

    public static final MoverReading INSTANCE = new MoverReading();

    private MoverReading() {}

    @Override
    public String id() {
        return "es:mover";
    }

    @Override
    public Class<MovementComponent> target() {
        return MovementComponent.class;
    }

    @Override
    public StreamCodec<? super RegistryFriendlyByteBuf, MoverDebugSnapshot> codec() {
        return MoverDebugSnapshot.STREAM_CODEC;
    }

    /** @return null when the mover is on no body — it has nothing to describe moving */
    @Nullable
    @Override
    public MoverDebugSnapshot read(MovementComponent mover) {
        Entity body = mover.hostEntity();
        if (body == null) {
            return null;
        }
        MoveState state = mover.state();
        return new MoverDebugSnapshot(
                header(mover),
                mode(mover, state),
                motion(mover, state),
                input(mover.consumedInput()),
                layered(state),
                modifiers(state),
                names(mover.getGameplayTags()),
                stateBlocks(state),
                world(mover, state, body));
    }

    private static MoverDebugSnapshot.Header header(MovementComponent mover) {
        ServerPrediction prediction = mover.peekPrediction();
        String driver;
        if (!mover.ownsTarget()) {
            driver = "observing — something else moves the body";
        } else if (prediction == null) {
            driver = "simulated here";
        } else if (prediction.isStopped()) {
            driver = "steered by client requests, gone quiet";
        } else {
            driver = "steered by client requests";
        }
        return new MoverDebugSnapshot.Header(
                mover.ownsTarget(), lower(mover.role()), driver, prediction == null ? 0 : prediction.backlog());
    }

    private static MoverDebugSnapshot.Mode mode(MovementComponent mover, MoveState state) {
        ModeTable table = mover.modes();
        String current = state.modeId;
        List<String> modes = new ArrayList<>();
        table.ids().forEach(modes::add);
        // Unreal's "Active Transitions": the current mode's own, then the table's, marked global
        List<String> transitions = new ArrayList<>();
        for (MoveTransition rule : table.transitionsOf(current)) {
            transitions.add(rule.id());
        }
        for (MoveTransition rule : table.transitions()) {
            transitions.add(rule.id() + " (global)");
        }
        // ⚠️ Only when the record is of THIS mode: a mode set around the state machine — a mode
        // removed from under the body, a correction — leaves the record describing a change that is
        // no longer the one the body is in, and "from X" would be a claim about the wrong entry.
        ModeChangeRecord change =
                mover.rollbackBlackboard().tryGet(CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class);
        String previous = "";
        int ticksIn = -1;
        if (change != null && change.mode().equals(current)) {
            previous = change.previousMode();
            int since = mover.consumedInput().tick - change.tick();
            ticksIn = since < 0 ? -1 : since;
        }
        return new MoverDebugSnapshot.Mode(current, state.modeRequested, previous, ticksIn, modes, transitions);
    }

    private static MoverDebugSnapshot.Motion motion(MovementComponent mover, MoveState state) {
        return new MoverDebugSnapshot.Motion(
                Vec.of(state.velocity),
                mover.horizontalSpeed(),
                mover.verticalSpeed(),
                mover.maxSpeed(),
                Vec.of(state.moveDirectionIntent),
                new Vec(state.yaw, state.pitch, state.roll),
                Vec.of(state.angularVelocityDegrees));
    }

    private static MoverDebugSnapshot.Input input(MoveInput input) {
        // ⚠️ Every block but the character one, which the solver's own fields above already are
        // (MoveIntent.applyTo unpacks it into them) — listing it again would be the same push twice.
        List<Block> blocks = new ArrayList<>();
        for (MoveIntentBlockType<?> type : MoveIntentBlocks.sorted()) {
            if (type != CharacterIntentBlock.TYPE) {
                Block block = intentBlock(type, input);
                if (block != null) {
                    blocks.add(block);
                }
            }
        }
        return new MoverDebugSnapshot.Input(
                input.tick,
                lower(input.moveInputType),
                Vec.of(input.intent),
                input.flags,
                input.suggestedMovementMode,
                input.hasOrientationIntent() ? Vec.of(input.orientationIntent) : Vec.ZERO,
                blocks);
    }

    @Nullable
    private static <T extends MoveIntentBlock> Block intentBlock(MoveIntentBlockType<T> type, MoveInput input) {
        T block = input.peekIntentBlock(type);
        return block == null ? null : new Block(type.id(), fields(type.schema(), block));
    }

    private static List<MoverDebugSnapshot.Move> layered(MoveState state) {
        List<MoverDebugSnapshot.Move> moves = new ArrayList<>();
        for (LayeredMove move : state.layered.moves()) {
            moves.add(new MoverDebugSnapshot.Move(
                    move.type().id(),
                    lower(move.mixMode),
                    move.elapsed,
                    move.duration,
                    move.priority,
                    finish(move),
                    names(move.gameplayTags)));
        }
        return moves;
    }

    private static String finish(LayeredMove move) {
        return switch (move.finish.mode) {
            case MAINTAIN -> "maintain";
            case SET -> move.finish.velocity.lengthSquared() == 0f ? "stop" : "set " + vec(move.finish.velocity);
            case CLAMP -> "clamp to " + number(move.finish.clamp);
        };
    }

    private static List<MoverDebugSnapshot.Modifier> modifiers(MoveState state) {
        List<MoverDebugSnapshot.Modifier> found = new ArrayList<>();
        for (int i = 0; i < state.modifiers.activeCount(); i++) {
            found.add(modifier(state.modifiers.activeAt(i), false));
        }
        for (int i = 0; i < state.modifiers.queuedCount(); i++) {
            found.add(modifier(state.modifiers.queuedAt(i), true));
        }
        return found;
    }

    private static MoverDebugSnapshot.Modifier modifier(MovementModifier modifier, boolean queued) {
        return new MoverDebugSnapshot.Modifier(
                modifier.type().id(),
                modifier.handle(),
                modifier.elapsed,
                modifier.duration,
                queued,
                names(modifier.gameplayTags));
    }

    /**
     * Every state block the mover keeps, walked through its own schema — so a block a mod registers
     * shows up here, by its field names, without this knowing it exists.
     */
    private static List<Block> stateBlocks(MoveState state) {
        List<Block> blocks = new ArrayList<>();
        for (MoveStateBlockType<?> type : MoveStateBlocks.sorted()) {
            Block block = stateBlock(type, state);
            if (block != null) {
                blocks.add(block);
            }
        }
        return blocks;
    }

    @Nullable
    private static <T extends MoveStateBlock> Block stateBlock(MoveStateBlockType<T> type, MoveState state) {
        // ⚠️ peek, never block(): asking the creating way would give a legless mover the legs this
        // reading is about to report
        T block = state.peek(type);
        return block == null ? null : new Block(type.id(), fields(type.schema(), block));
    }

    private static <T> List<Field> fields(ESStateSchema<T> schema, T target) {
        Written written = new Written();
        schema.save(target, schema.allMask(), written);
        return written.fields;
    }

    /**
     * What the solver was told about the world, and where the body stands in it — named values,
     * already written out, because nothing reasons about them but a reader.
     */
    private static Block world(MovementComponent mover, MoveState state, Entity body) {
        List<Field> fields = new ArrayList<>();
        fields.add(new Field(
                "at", fixed(state.locationX()) + ", " + fixed(state.locationY()) + ", " + fixed(state.locationZ())));
        fields.add(new Field("stance", lower(mover.stance())));
        var settled = mover.settled();
        if (mover.bodyShape() != null && settled != null) {
            fields.add(new Field(
                    "box",
                    settled.row() == null ? "standing" : settled.row().tag.name()));
        }
        if (state.hasMovementBase()) {
            base(mover, state, body, fields);
        }
        FloorCheckResult floor =
                mover.simBlackboard().tryGet(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class);
        if (floor != null) {
            fields.add(new Field(
                    "floor",
                    (floor.walkableFloor ? "walkable" : floor.blockingHit ? "not walkable" : "none") + ", "
                            + number(floor.floorDist) + " below, normal "
                            + vec(floor.normal)));
        }
        MoveEnv env = mover.env;
        fields.add(new Field(
                "gravity",
                vec(env.gravityAcceleration)
                        + (state.gravity.hasGravity() ? " (override)" : "")
                        + (env.descentGravity < env.gravity ? ", falling " + number(env.descentGravity) : "")));
        if (state.gravity.hasUp() || env.up.y() != 1f) {
            fields.add(new Field("up", vec(env.up) + (state.gravity.hasUp() ? " (override)" : "")));
        }
        fields.add(new Field(
                "speed",
                "×" + number(env.speedFactor) + "  block ×" + number(env.blockSpeedFactor) + "  swim ×"
                        + number(env.swimSpeedFactor)));
        fields.add(new Field("ground", "friction " + number(env.groundFriction) + "  step " + number(env.stepHeight)));
        if (env.fluidHeight > 0f) {
            fields.add(new Field(
                    "fluid",
                    number(env.fluidHeight) + (env.inLava ? " of lava" : "") + (env.underWater ? ", eyes under" : "")));
        }
        List<String> conditions = new ArrayList<>();
        if (env.climbable) {
            conditions.add(env.scaffolding ? "on scaffolding" : "climbable");
        }
        if (env.mayFly) {
            conditions.add("may fly");
        }
        if (env.gliding) {
            conditions.add("gliding");
        }
        if (env.levitating) {
            conditions.add("levitating " + number(env.levitationSpeed));
        }
        if (env.usingItem) {
            conditions.add("using an item");
        }
        if (env.blind) {
            conditions.add("blind");
        }
        if (!env.fedEnoughToSprint) {
            conditions.add("too hungry to sprint");
        }
        if (!conditions.isEmpty()) {
            fields.add(new Field("conditions", String.join(", ", conditions)));
        }
        return new Block("world", fields);
    }

    /**
     * What the body stands on (doc 58): which base, carried or only measured against it in the air, where on it, where
     * the base was captured, what the two carries did last, how fast the base moves under the feet.
     */
    private static void base(MovementComponent mover, MoveState state, Entity body, List<Field> fields) {
        MovementBaseKind kind = MovementBaseKinds.byIndex(state.movementBaseKind());
        String name = MovementBaseKinds.describe(
                body.level(), state.movementBaseKind(), state.movementBaseKey(), state.movementBasePart());
        fields.add(new Field(
                "base",
                (kind == null ? "" : kind.id() + "  ")
                        + name
                        + (state.isCarriedByBase() ? "" : "  (in the air off it, not carried)")
                        + (state.liveMovementBase() == null ? "  (not found here)" : "")));
        fields.add(new Field(
                "on it at",
                fixed(state.relativeX()) + ", " + fixed(state.relativeY()) + ", " + fixed(state.relativeZ())));
        Vector3f turned = Orientation.yawPitchRollOf(
                new Quaternionf(state.capturedBaseRotation(new Quaterniond())), new Vector3f());
        fields.add(new Field(
                "base captured",
                fixed(state.capturedBaseX()) + ", " + fixed(state.capturedBaseY()) + ", "
                        + fixed(state.capturedBaseZ()) + "  yaw " + angle(turned.x) + " pitch " + angle(turned.y)
                        + " roll " + angle(turned.z)));
        if (state.isCarriedByBase()) {
            fields.add(new Field(
                    "carried",
                    "tick " + vec(mover.carriedInTick) + " turn " + angle(mover.turnedInTick)
                            + "  ·  after the level " + vec(mover.carriedAfterTick) + " turn "
                            + angle(mover.turnedAfterTick)));
            fields.add(new Field("base speed", vec(mover.movementBaseVelocity(new Vector3f()))));
        }
        if (!mover.isSupportsBasedMovement()) {
            fields.add(new Field("after the level", "off (Supports Based Movement)"));
        }
    }

    // ---------------------------------------------------------------------------------- formatting

    /** A turn, to a tenth: what a rotation's arithmetic leaves a hair under zero is written 0, not -0.0. */
    private static String angle(float degrees) {
        return degrees(Math.round(degrees * 10f) / 10f);
    }

    private static String vec(Vector3fc vector) {
        return fixed(vector.x()) + ", " + fixed(vector.y()) + ", " + fixed(vector.z());
    }

    private static List<String> names(GameplayTagContainer tags) {
        List<String> names = new ArrayList<>(tags.size());
        for (GameplayTag tag : tags) {
            names.add(tag.name());
        }
        return names;
    }

    /**
     * A schema's fields, written out as text — the {@link ESStateValues} a save writes to, turned
     * into a reader's sink. Write-only: every getter answers its fallback.
     */
    private static final class Written implements ESStateValues {

        final List<Field> fields = new ArrayList<>();

        @Override
        public void putBool(String name, boolean value) {
            fields.add(new Field(name, String.valueOf(value)));
        }

        @Override
        public boolean getBool(String name, boolean fallback) {
            return fallback;
        }

        @Override
        public void putInt(String name, int value) {
            fields.add(new Field(name, String.valueOf(value)));
        }

        @Override
        public int getInt(String name, int fallback) {
            return fallback;
        }

        @Override
        public void putFloat(String name, float value) {
            fields.add(new Field(name, number(value)));
        }

        @Override
        public float getFloat(String name, float fallback) {
            return fallback;
        }

        @Override
        public void putString(String name, String value) {
            fields.add(new Field(name, value.isEmpty() ? "\"\"" : value));
        }

        @Override
        public String getString(String name, String fallback) {
            return fallback;
        }

        @Override
        public void putVec3(String name, float x, float y, float z) {
            fields.add(new Field(name, vec(new Vector3f(x, y, z))));
        }

        @Override
        public boolean getVec3(String name, Vector3f dest) {
            return false;
        }

        @Override
        public void putBytes(String name, byte[] value) {
            fields.add(new Field(name, "(" + value.length + " bytes)"));
        }

        @Override
        public byte[] getBytes(String name) {
            return null;
        }
    }
}
