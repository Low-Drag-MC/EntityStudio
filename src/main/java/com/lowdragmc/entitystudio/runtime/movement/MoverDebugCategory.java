package com.lowdragmc.entitystudio.runtime.movement;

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
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlock;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlocks;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.state.ESStateValues;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.debug.DebugCategory;
import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.fixed;
import static com.lowdragmc.entitystudio.runtime.debug.DebugLine.number;

/**
 * <b>The mover, as a debug category</b> — Unreal's {@code FGameplayDebuggerCategory_Mover}
 * ({@code GameplayDebuggerCategory_Mover.cpp}): which mode and what may take the body out of it, how
 * it is moving against how fast it may, what it was last asked, and every layered move, modifier and
 * tag on it — plus, where Unreal stops at a list of type names, the world the solver sampled and
 * every state block by field name. See {@link MoverDebugSnapshot} for what the reading carries.
 *
 * <p>⚠️ <b>Here, beside {@link MovementComponent}, rather than in {@code runtime.debug}</b>: the
 * table and the sampled environment are not public and should not become public for a diagnosis, and
 * this package is where the movement layer already says things out loud ({@link MoveDebug}).
 *
 * <p>The reading is the server's. {@link #describe} adds one line only this machine can: how its own
 * copy of the body is run, and how often the server has had to correct it — a correction being the
 * one visible symptom of the two simulations disagreeing.
 */
public final class MoverDebugCategory implements DebugCategory<MoverDebugSnapshot> {

    public static final MoverDebugCategory INSTANCE = new MoverDebugCategory();

    /**
     * How many fields of a state block go on one line — two, because three with a vector among them
     * ran past the overlay's width and wrapped in the middle of a field.
     */
    private static final int FIELDS_PER_LINE = 2;

    private MoverDebugCategory() {
    }

    @Override
    public String id() {
        return "es:mover";
    }

    @Override
    public String titleKey() {
        return "es.debugger.category.mover";
    }

    @Override
    public Side side() {
        return Side.RIGHT;
    }

    @Override
    public StreamCodec<? super RegistryFriendlyByteBuf, MoverDebugSnapshot> codec() {
        return MoverDebugSnapshot.STREAM_CODEC;
    }

    // --------------------------------------------------------------------------- the server's half

    /**
     * The body's mover — the one driving it, or an observing one when nothing drives it, which is
     * {@link ESEntityRuntime#mover}'s answer to "what is this entity's movement like".
     */
    @Nullable
    @Override
    public MoverDebugSnapshot collect(Entity body) {
        MovementComponent mover = ESEntityRuntime.mover(body);
        return mover == null ? null : read(mover, body);
    }

    private static MoverDebugSnapshot read(MovementComponent mover, Entity body) {
        MoveState state = mover.state();
        return new MoverDebugSnapshot(header(mover, body), mode(mover, state), motion(mover, state),
                input(mover.consumedInput()), layered(state), modifiers(state),
                names(mover.getGameplayTags()), stateBlocks(state), world(mover, state, body));
    }

    private static MoverDebugSnapshot.Header header(MovementComponent mover, Entity body) {
        String component = mover.type();
        if (mover.owner() != null && !mover.owner().name().isEmpty()) {
            component += " on " + mover.owner().name();
        }
        int movers = ESEntityRuntime.findAll(body, MovementComponent.class, new ArrayList<>()).size();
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
        return new MoverDebugSnapshot.Header(component, mover.ownsTarget(), movers,
                lower(mover.role()), driver, prediction == null ? 0 : prediction.backlog());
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
        ModeChangeRecord change = mover.rollbackBlackboard().tryGet(
                CommonBlackboard.LAST_MODE_CHANGE_RECORD, ModeChangeRecord.class);
        String previous = "";
        int ticksIn = -1;
        if (change != null && change.mode().equals(current)) {
            previous = change.previousMode();
            int since = mover.consumedInput().tick - change.tick();
            ticksIn = since < 0 ? -1 : since;
        }
        return new MoverDebugSnapshot.Mode(current, state.modeRequested, previous, ticksIn, modes,
                transitions);
    }

    private static MoverDebugSnapshot.Motion motion(MovementComponent mover, MoveState state) {
        return new MoverDebugSnapshot.Motion(Vec.of(state.velocity), mover.horizontalSpeed(),
                mover.verticalSpeed(), mover.maxSpeed(), Vec.of(state.moveDirectionIntent),
                new Vec(state.yaw, state.pitch, state.roll), Vec.of(state.angularVelocityDegrees));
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
        return new MoverDebugSnapshot.Input(input.tick, lower(input.moveInputType), Vec.of(input.intent),
                input.flags, input.suggestedMovementMode,
                input.hasOrientationIntent() ? Vec.of(input.orientationIntent) : Vec.ZERO, blocks);
    }

    @Nullable
    private static <T extends MoveIntentBlock> Block intentBlock(MoveIntentBlockType<T> type, MoveInput input) {
        T block = input.peekIntentBlock(type);
        return block == null ? null : new Block(type.id(), fields(type.schema(), block));
    }

    private static List<MoverDebugSnapshot.Move> layered(MoveState state) {
        List<MoverDebugSnapshot.Move> moves = new ArrayList<>();
        for (LayeredMove move : state.layered.moves()) {
            moves.add(new MoverDebugSnapshot.Move(move.type().id(), lower(move.mixMode), move.elapsed,
                    move.duration, move.priority, finish(move), names(move.gameplayTags)));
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
        return new MoverDebugSnapshot.Modifier(modifier.type().id(), modifier.handle(), modifier.elapsed,
                modifier.duration, queued, names(modifier.gameplayTags));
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
        fields.add(new Field("at", fixed(state.locationX()) + ", " + fixed(state.locationY()) + ", "
                + fixed(state.locationZ())));
        fields.add(new Field("stance", lower(mover.stance())));
        if (state.movementBaseId() != MoveState.NO_BASE) {
            Entity base = body.level().getEntity(state.movementBaseId());
            fields.add(new Field("base", (base == null ? "entity" : base.getName().getString())
                    + " #" + state.movementBaseId()));
        }
        FloorCheckResult floor = mover.simBlackboard().tryGet(CommonBlackboard.LAST_FLOOR_RESULT,
                FloorCheckResult.class);
        if (floor != null) {
            fields.add(new Field("floor", (floor.walkableFloor ? "walkable" : floor.blockingHit
                    ? "not walkable" : "none") + ", " + number(floor.floorDist) + " below, normal "
                    + vec(floor.normal)));
        }
        MoveEnv env = mover.env;
        fields.add(new Field("gravity", vec(env.gravityAcceleration)
                + (state.gravity.hasGravity() ? " (override)" : "")
                + (env.descentGravity < env.gravity ? ", falling " + number(env.descentGravity) : "")));
        if (state.gravity.hasUp() || env.up.y() != 1f) {
            fields.add(new Field("up", vec(env.up) + (state.gravity.hasUp() ? " (override)" : "")));
        }
        fields.add(new Field("speed", "×" + number(env.speedFactor) + "  block ×"
                + number(env.blockSpeedFactor) + "  swim ×" + number(env.swimSpeedFactor)));
        fields.add(new Field("ground", "friction " + number(env.groundFriction) + "  step "
                + number(env.stepHeight)));
        if (env.fluidHeight > 0f) {
            fields.add(new Field("fluid", number(env.fluidHeight) + (env.inLava ? " of lava" : "")
                    + (env.underWater ? ", eyes under" : "")));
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

    // ------------------------------------------------------------------------------ the client's half

    @Override
    public void describe(@Nullable MoverDebugSnapshot reading, @Nullable Entity local,
                         List<DebugLine> into) {
        MovementComponent own = local == null ? null : ESEntityRuntime.mover(local);
        if (reading == null) {
            into.add(new DebugLine("  no mover on this body", DIM));
            if (own != null) {
                into.add(new DebugLine("  but this client's copy has one — " + own.type(), BAD));
            }
            return;
        }
        header(reading.header(), own, into);
        mode(reading.mode(), into);
        motion(reading.motion(), into);
        block("World", reading.world(), WHITE, into);
        input(reading.input(), into);
        layered(reading.layered(), into);
        modifiers(reading.modifiers(), into);
        if (!reading.tags().isEmpty()) {
            into.add(new DebugLine("Tags", HEADING));
            into.add(new DebugLine("  " + String.join(", ", reading.tags()), WHITE));
        }
        if (!reading.state().isEmpty()) {
            into.add(new DebugLine("State", HEADING));
            for (Block block : reading.state()) {
                into.add(new DebugLine("  " + block.id(), WHITE));
                fieldLines("    ", block.fields(), into);
            }
        }
    }

    private static void header(MoverDebugSnapshot.Header header, @Nullable MovementComponent own,
                               List<DebugLine> into) {
        into.add(new DebugLine("  " + header.component() + (header.driving() ? "" : "  [observing]"),
                header.driving() ? WHITE : BAD));
        String server = "  server: " + header.role() + ", " + header.driver();
        if (header.backlog() > 0) {
            server += ", " + header.backlog() + " queued";
        }
        into.add(new DebugLine(server, DIM));
        if (own != null) {
            // ⚠️ This machine's own copy, not the server's: how it is run here, and how often the
            // server has had to put it back — the one symptom two simulations disagreeing has.
            String client = "  this client: " + lower(own.role());
            if (own.role() == MovementRole.AUTONOMOUS) {
                // and where the reason is: MoveDebug logs each correction with what the two sides
                // disagreed about first
                client += own.correctionsApplied() == 0 ? ", never corrected"
                        : ", corrected " + own.correctionsApplied() + "× ("
                        + fixed(own.correctionDistance()) + " blocks) — /es movelog true says why";
            }
            into.add(new DebugLine(client, own.correctionsApplied() == 0 ? DIM : MODIFIED));
        }
        if (header.movers() > 1) {
            into.add(new DebugLine("  one of " + header.movers() + " movers on this body", DIM));
        }
    }

    private static void mode(MoverDebugSnapshot.Mode mode, List<DebugLine> into) {
        into.add(new DebugLine("Mode  " + mode.current(), HEADING));
        StringBuilder since = new StringBuilder();
        if (!mode.previous().isEmpty()) {
            since.append("from ").append(mode.previous());
            if (mode.ticksIn() >= 0) {
                since.append(", ").append(mode.ticksIn()).append(mode.ticksIn() == 1 ? " tick" : " ticks")
                        .append(" ago");
            }
        }
        if (mode.requested()) {
            since.append(since.isEmpty() ? "" : "  ").append("[requested]");
        }
        if (!since.isEmpty()) {
            into.add(new DebugLine("  " + since, mode.requested() ? MODIFIED : WHITE));
        }
        if (mode.table().size() > 1) {
            into.add(new DebugLine("  modes: " + String.join(", ", mode.table()), DIM));
        }
        if (!mode.transitions().isEmpty()) {
            into.add(new DebugLine("  leaves by: " + String.join(", ", mode.transitions()), DIM));
        }
    }

    private static void motion(MoverDebugSnapshot.Motion motion, List<DebugLine> into) {
        into.add(new DebugLine("Motion", HEADING));
        // ⚠️ Faster than the mode says it goes is worth a colour: a layered move, a modifier or an
        // outside push is carrying the body, and which one is further down this panel.
        boolean over = motion.speed() > motion.maxSpeed() + 0.01f;
        into.add(new DebugLine("  speed " + fixed(motion.speed()) + "  max " + fixed(motion.maxSpeed())
                + "  vertical " + fixed(motion.verticalSpeed()), over ? MODIFIED : WHITE));
        into.add(new DebugLine("  velocity " + vec(motion.velocity()), WHITE));
        into.add(new DebugLine("  intent " + vec(motion.intent()), motion.intent().isZero() ? DIM : WHITE));
        into.add(new DebugLine("  facing " + degrees(motion.orientation().x()) + "  pitch "
                + degrees(motion.orientation().y()) + "  roll " + degrees(motion.orientation().z()), WHITE));
        if (!motion.turnRate().isZero()) {
            into.add(new DebugLine("  turning " + degrees(motion.turnRate().x()) + ", "
                    + degrees(motion.turnRate().y()) + ", " + degrees(motion.turnRate().z()) + " °/s", WHITE));
        }
    }

    private static void input(MoverDebugSnapshot.Input input, List<DebugLine> into) {
        into.add(new DebugLine("Input  #" + input.tick(), HEADING));
        if (input.isEmpty()) {
            into.add(new DebugLine("  nothing asked", DIM));
            return;
        }
        into.add(new DebugLine("  move " + vec(input.intent()) + "  " + input.type(),
                input.intent().isZero() ? DIM : WHITE));
        if (input.flags() != 0) {
            into.add(new DebugLine("  held: " + flags(input.flags()), WHITE));
        }
        if (!input.suggestedMode().isEmpty()) {
            into.add(new DebugLine("  suggested mode: " + input.suggestedMode(), MODIFIED));
        }
        if (!input.orientation().isZero()) {
            into.add(new DebugLine("  face " + vec(input.orientation()), WHITE));
        }
        for (Block block : input.blocks()) {
            into.add(new DebugLine("  " + block.id(), WHITE));
            fieldLines("    ", block.fields(), into);
        }
    }

    private static void layered(List<MoverDebugSnapshot.Move> moves, List<DebugLine> into) {
        if (moves.isEmpty()) {
            return;
        }
        into.add(new DebugLine("Layered moves", HEADING));
        for (MoverDebugSnapshot.Move move : moves) {
            StringBuilder text = new StringBuilder("  " + move.type() + "  " + move.mix() + "  "
                    + clock(move.elapsed(), move.duration()));
            if (move.priority() != 0) {
                text.append("  p").append(move.priority());
            }
            if (!move.finish().equals("maintain")) {
                text.append("  then ").append(move.finish());
            }
            if (!move.tags().isEmpty()) {
                text.append("  [").append(String.join(", ", move.tags())).append(']');
            }
            into.add(new DebugLine(text.toString(), MODIFIED));
        }
    }

    private static void modifiers(List<MoverDebugSnapshot.Modifier> modifiers, List<DebugLine> into) {
        if (modifiers.isEmpty()) {
            return;
        }
        into.add(new DebugLine("Modifiers", HEADING));
        for (MoverDebugSnapshot.Modifier modifier : modifiers) {
            StringBuilder text = new StringBuilder("  " + modifier.type() + " #" + modifier.handle()
                    + "  " + clock(modifier.elapsed(), modifier.duration()));
            if (modifier.queued()) {
                text.append("  [queued]");
            }
            if (!modifier.tags().isEmpty()) {
                text.append("  [").append(String.join(", ", modifier.tags())).append(']');
            }
            into.add(new DebugLine(text.toString(), modifier.queued() ? DIM : MODIFIED));
        }
    }

    /** A block of already-written values under a heading, one name and value to a line. */
    private static void block(String heading, Block block, int colour, List<DebugLine> into) {
        into.add(new DebugLine(heading, HEADING));
        for (Field field : block.fields()) {
            into.add(new DebugLine("  " + field.name() + "  " + field.value(), colour));
        }
    }

    /** A block's fields as {@code name=value}, a few to a line. */
    private static void fieldLines(String indent, List<Field> fields, List<DebugLine> into) {
        StringBuilder line = new StringBuilder();
        int onLine = 0;
        for (Field field : fields) {
            if (onLine == FIELDS_PER_LINE) {
                into.add(new DebugLine(indent + line, DIM));
                line.setLength(0);
                onLine = 0;
            }
            line.append(onLine == 0 ? "" : "  ").append(field.name()).append('=').append(field.value());
            onLine++;
        }
        if (onLine > 0) {
            into.add(new DebugLine(indent + line, DIM));
        }
    }

    // ---------------------------------------------------------------------------------- formatting

    /** The buttons, by the names the input fields give them. */
    private static String flags(int flags) {
        List<String> held = new ArrayList<>();
        for (int bit = 0; bit < Integer.SIZE; bit++) {
            int flag = 1 << bit;
            if ((flags & flag) != 0) {
                held.add(flagName(flag));
            }
        }
        return String.join(", ", held);
    }

    private static String flagName(int flag) {
        return switch (flag) {
            case MoveFlags.JUMP -> "jump";
            case MoveFlags.SNEAK -> "crouch";
            case MoveFlags.SPRINT -> "sprint";
            case MoveFlags.DESCEND -> "descend";
            case MoveFlags.PRONE -> "prone";
            case MoveFlags.LOOK -> "look";
            case MoveFlags.TOGGLE_FLY -> "toggle flight";
            default -> "bit " + Integer.numberOfTrailingZeros(flag);
        };
    }

    /** {@code elapsed / duration s}, and "until cancelled" for a duration that never runs out. */
    private static String clock(float elapsed, float duration) {
        return number(elapsed) + (duration < 0f ? "s, until cancelled" : " / " + number(duration) + "s");
    }

    private static String vec(Vec vector) {
        return fixed(vector.x()) + ", " + fixed(vector.y()) + ", " + fixed(vector.z());
    }

    private static String vec(Vector3fc vector) {
        return fixed(vector.x()) + ", " + fixed(vector.y()) + ", " + fixed(vector.z());
    }

    private static String degrees(float value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', ' ');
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
