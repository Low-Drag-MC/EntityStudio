package com.lowdragmc.entitystudio.core.movement.graph;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlocks;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.joml.Vector3f;

/**
 * The movement frame as a block of floats: everything an authored movement graph may read, and the only thing it may
 * read. An {@code ExprProgram} reads its world through {@code OP_LOAD_CTX}, an index into one float array; this class
 * is that array's layout, filled from the four arguments the solver hands a {@code MovementMode} and a
 * {@code LayeredMove}.
 *
 * <p>This is the purity boundary, spelled as data. {@code MoveSolver.step} is a pure function (no clock, no world, no
 * RNG) because prediction is "restore a snapshot and replay the inputs since". A graph running inside it inherits that
 * obligation, and it is enforced rather than documented: a graph can ask nothing except by reading one of these slots.
 * No block lookup, entity, level or clock; the world arrives already sampled in {@link MoveEnv}, the rule the
 * hand-written modes follow.
 *
 * <p>The layout is derived, not written down. {@link MoveStateBlocks} and {@link MoveIntentBlocks} are open
 * registries; as a fixed table (it once was one, naming four of {@code CharacterMoveBlock}'s ten fields) every field
 * added and every block a mod registers stayed invisible to graphs. So it is built by walking the schemas, which carry
 * a name, a type and an accessor per field ({@link ESStateField#numericWidth}):
 *
 * <ul>
 *   <li>the head, hand-written because those values have no schema: the source's clock, the slice, two derived
 *       conveniences, a turn generator's target, and the plain fields of {@link MoveInput}, {@link MoveEnv} and
 *       {@link SharedSettings};
 *   <li>{@link MoveState} and every state block, off {@link MoveState#schema}, which prefixes a block's fields with
 *       its id ({@code es:character.grounded}) and reads them through the non-creating accessor;
 *   <li>every intent block, the same way.
 * </ul>
 *
 * <p>A graph's IR stores the name; only a compiled {@code ExprProgram} holds an index. So the layout may be rebuilt
 * whenever the registries grow, as long as a program and the frame it reads come from the same {@link #generation()}:
 * a side's compiled graphs are recompiled when it moves ({@code ESAssetKinds.COMPILED_MOVE_GRAPH}). In practice it
 * settles during start-up, as {@link ESStateSchema#generation()} describes.
 */
public final class MoveGraphContext {

    // ---- the head: the values that have no schema to be read off ----

    /** Seconds this source has been running. A mode's is its time in the mode. */
    public static final int ELAPSED = 0;
    /** Seconds it lasts; 0 means one tick and negative means until cancelled. Zero for a mode. */
    public static final int DURATION = 1;
    /**
     * How much of this slice the source still runs for — {@code LayeredMove.remaining}: {@link #DT}, cut short on the
     * slice it ends in. Not the time it has left; that is {@link #TIME_LEFT}.
     */
    public static final int SLICE_REMAINING = 2;

    /** Seconds this slice covers. A slice, not a tick: a mode change splits one. */
    public static final int DT = 3;

    /** Derived, because nearly every move compares against it and the graph would recompute it. */
    public static final int HORIZONTAL_SPEED = 4;
    /**
     * Which way the body points, horizontally — {@link Orientation#forward} with the pitch zeroed. Derived here
     * because every "go forwards" move needs it; in the graph each would pay for the trigonometry and each author
     * could get {@code Orientation}'s sign convention wrong separately.
     */
    public static final int FORWARD_X = 5;

    // ---- what was asked for: MoveInput's own fields ----

    public static final int INTENT_X = 8;
    /** Where the controller is looking, which is not where the body faces. */
    public static final int CONTROL_YAW = 11;

    public static final int CONTROL_PITCH = 12;
    /**
     * Where the body is being asked to face — {@code MoveInput.orientationIntent}, three slots, a
     * world direction or zero for "no intent to change facing".
     */
    public static final int ORIENTATION_X = 13;
    /**
     * {@code MoveInput.flags} as a float — the character block's buttons as a bit set ({@code MoveFlags}),
     * exact because the highest bit is {@code 1 << 6}, far inside a float's 2^24. A feature with buttons of
     * its own declares its own input block rather than a bit here.
     */
    public static final int FLAGS = 16;

    // ---- the world, already sampled: the only way it gets in ----

    public static final int GRAVITY = 17;
    public static final int GROUND_FRICTION = 18;
    /** 1 when the body is in water or lava, else 0. */
    public static final int IN_FLUID = 19;

    public static final int FLUID_HEIGHT = 20;
    public static final int STEP_HEIGHT = 21;
    public static final int SPEED_FACTOR = 22;

    // ---- the profile the mover was authored with ----

    public static final int MAX_WALK_SPEED = 23;
    public static final int ACCELERATION = 24;
    public static final int BRAKING = 25;
    public static final int JUMP_VELOCITY = 26;
    public static final int TURN_RATE = 27;

    /**
     * Where the body has been asked to face, for a graph acting as a
     * {@link com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator}: the {@code TargetOrientation} argument of
     * Unreal's {@code GetTurn}.
     *
     * <p>Not {@link #ORIENTATION_X}, the raw intent the producer wrote, but what the solver resolved it to: the body's
     * own facing when there is no intent, levelled when the body stays upright
     * ({@code MovementUtils.intendedOrientation}). A generator reading the raw one would turn a body with no intent
     * toward due south.
     *
     * <p>Zero for every other kind of graph: written by {@link #patchTurn}, not {@code fillFrame}, because a layered
     * move has no target orientation to give.
     */
    public static final int TARGET_YAW = 28;

    public static final int TARGET_PITCH = 29;
    public static final int TARGET_ROLL = 30;

    /**
     * How {@code intent} is to be read: 0 a direction and strength, 1 a velocity in blocks per
     * second — {@code MoveInput.moveInputType}'s ordinal. Unreal's modes branch on
     * {@code GetMoveInputType()}; a drawn one needs the same answer to.
     */
    public static final int MOVE_INPUT_TYPE = 31;

    /** Seconds until the source ends: its duration less what has run, never below 0; -1 for one that runs until cancelled. */
    public static final int TIME_LEFT = 32;

    // No `yaw` / `pitch` / `roll` here: they are MoveState fields, so the schema walk below already puts them in the
    // frame under their own names, and a head entry of the same name is silently overwritten by it (one was, and did
    // nothing). The head is only for values with no schema to be read off: a derived one (horizontal_speed), an
    // argument from the caller (target_yaw), something off MoveInput or MoveEnv.

    /** Where the derived half starts. Everything below is hand-written; everything above is walked. */
    private static final int HEAD_SIZE = 33;

    /** What tells an intent block's reading from a state block's — see where it is applied. */
    private static final String INTENT_PREFIX = "intent.";

    /** The head's readings, in the order the palette should show them. */
    private static final Map<String, int[]> HEAD = headReadings();

    private static Map<String, int[]> headReadings() {
        Map<String, int[]> head = new LinkedHashMap<>();
        head.put("elapsed", new int[] {ELAPSED, 1});
        head.put("duration", new int[] {DURATION, 1});
        head.put("slice_remaining", new int[] {SLICE_REMAINING, 1});
        head.put("time_left", new int[] {TIME_LEFT, 1});
        head.put("delta_seconds", new int[] {DT, 1});
        head.put("horizontal_speed", new int[] {HORIZONTAL_SPEED, 1});
        head.put("forward", new int[] {FORWARD_X, 3});
        head.put("intent", new int[] {INTENT_X, 3});
        head.put("move_input_type", new int[] {MOVE_INPUT_TYPE, 1});
        head.put("control_yaw", new int[] {CONTROL_YAW, 1});
        head.put("control_pitch", new int[] {CONTROL_PITCH, 1});
        head.put("orientation_intent", new int[] {ORIENTATION_X, 3});
        head.put("flags", new int[] {FLAGS, 1});
        head.put("gravity", new int[] {GRAVITY, 1});
        head.put("ground_friction", new int[] {GROUND_FRICTION, 1});
        head.put("in_fluid", new int[] {IN_FLUID, 1});
        head.put("fluid_height", new int[] {FLUID_HEIGHT, 1});
        head.put("step_height", new int[] {STEP_HEIGHT, 1});
        head.put("speed_factor", new int[] {SPEED_FACTOR, 1});
        head.put("max_walk_speed", new int[] {MAX_WALK_SPEED, 1});
        head.put("acceleration", new int[] {ACCELERATION, 1});
        head.put("braking", new int[] {BRAKING, 1});
        head.put("jump_velocity", new int[] {JUMP_VELOCITY, 1});
        head.put("turn_rate", new int[] {TURN_RATE, 1});
        // Listed, or a graph acting as a turn generator could not read the one argument it exists to be given: the
        // palette is built from this map, so a slot not in it is one the author cannot name.
        head.put("target_yaw", new int[] {TARGET_YAW, 1});
        head.put("target_pitch", new int[] {TARGET_PITCH, 1});
        head.put("target_roll", new int[] {TARGET_ROLL, 1});
        return Map.copyOf(head);
    }

    private MoveGraphContext() {}

    // ---- the derived half ----

    /** One intent block's fields, bound to where they land in the frame. */
    private record IntentBinding(MoveIntentBlockType<?> type, ESStateField<?>[] fields, int[] slots) {

        @SuppressWarnings("unchecked")
        <T extends MoveIntentBlock> void fill(float[] ctx, MoveInput input) {
            // the non-creating accessor: a block the input never carried answers with its defaults,
            // which is what "this mover has no such intent" has to mean
            T block = ((MoveIntentBlockType<T>) type).defaults();
            T carried = input.peekIntentBlock((MoveIntentBlockType<T>) type);
            if (carried != null) {
                block = carried;
            }
            for (int i = 0; i < fields.length; i++) {
                ((ESStateField<T>) fields[i]).readNumeric(block, ctx, slots[i]);
            }
        }
    }

    /**
     * The built layout. Rebuilt when either registry grows — see the class note.
     *
     * @param stateFields the numeric fields of {@link MoveState#schema}, and where each lands
     */
    private record Layout(
            int generation,
            int size,
            Map<String, int[]> readings,
            List<ESStateField<MoveState>> stateFields,
            int[] stateSlots,
            List<IntentBinding> intentBindings) {}

    private static volatile Layout layout;

    /**
     * Bumped when the frame's shape changes, which is when a block registers. A compiled {@code ExprProgram} holds
     * indices into this layout, so one compiled against an older generation reads the wrong quantities rather than
     * failing; a side's library compares this and recompiles ({@code ESAssetKinds.COMPILED_MOVE_GRAPH}).
     */
    public static int generation() {
        return MoveStateBlocks.generation() * 31 + MoveIntentBlocks.generation();
    }

    private static Layout layout() {
        Layout current = layout;
        int generation = generation();
        if (current != null && current.generation() == generation) {
            return current;
        }
        Layout built = build(generation);
        layout = built;
        return built;
    }

    private static Layout build(int generation) {
        Map<String, int[]> readings = new LinkedHashMap<>(HEAD);
        int next = HEAD_SIZE;

        // MoveState, and through its embeds every registered state block — already prefixed with the
        // block's id, and already reading through the accessor that does not create one
        List<ESStateField<MoveState>> stateFields = new ArrayList<>();
        List<Integer> stateSlots = new ArrayList<>();
        ESStateSchema<MoveState> schema = MoveState.schema(MoveStateBlocks.sorted());
        for (int i = 0; i < schema.size(); i++) {
            ESStateField<MoveState> field = schema.field(i);
            int width = field.numericWidth();
            if (width == 0) {
                continue; // the mode's name, the layered group: not numbers, so not readable
            }
            readings.put(field.name(), new int[] {next, width});
            stateFields.add(field);
            stateSlots.add(next);
            next += width;
        }

        List<IntentBinding> intentBindings = new ArrayList<>();
        for (MoveIntentBlockType<?> type : MoveIntentBlocks.sorted()) {
            List<ESStateField<?>> fields = new ArrayList<>();
            List<Integer> slots = new ArrayList<>();
            ESStateSchema<?> blockSchema = type.schema();
            for (int i = 0; i < blockSchema.size(); i++) {
                ESStateField<?> field = blockSchema.field(i);
                int width = field.numericWidth();
                if (width == 0) {
                    continue;
                }
                // "intent." in front, and the state blocks have no marker. An id may be in both registries
                // (es:character is), so without it CharacterIntentBlock's yaw and pitch would land on a state
                // block's names and one family would silently win. State names stay bare because they are
                // MoveState.schema's own, what the field is called everywhere else; a second name would cost more
                // than the asymmetry does.
                readings.put(INTENT_PREFIX + type.id() + "." + field.name(), new int[] {next, width});
                fields.add(field);
                slots.add(next);
                next += width;
            }
            if (!fields.isEmpty()) {
                intentBindings.add(new IntentBinding(type, fields.toArray(new ESStateField<?>[0]), toArray(slots)));
            }
        }

        // unmodifiable rather than Map.copyOf, which does not keep insertion order: the palette and the
        // "valid names are..." error both read this
        return new Layout(
                generation,
                next,
                Collections.unmodifiableMap(readings),
                List.copyOf(stateFields),
                toArray(stateSlots),
                List.copyOf(intentBindings));
    }

    private static int[] toArray(List<Integer> values) {
        int[] array = new int[values.size()];
        for (int i = 0; i < array.length; i++) {
            array[i] = values.get(i);
        }
        return array;
    }

    // ---- what a compiled graph names these by ----

    /**
     * How many floats a frame is. Not a constant: it grows with the registries, so ask when you allocate and never
     * cache it past a {@link #generation()} change.
     */
    public static int size() {
        return layout().size();
    }

    /**
     * The slot a named reading starts at, or −1 when nothing is called that. A graph's IR stores the name, never the
     * index: the index is this run's layout, and a saved one would read a different quantity once a block registers
     * ahead of it.
     */
    public static int slotOf(String reading) {
        int[] found = layout().readings().get(reading);
        return found == null ? -1 : found[0];
    }

    /**
     * 1 for a number, 3 for a vector; 0 when nothing is called that. Three works only because those slots are
     * consecutive: {@code ExprCompiler}'s vector operations lower to scalars over consecutive registers.
     */
    public static int widthOf(String reading) {
        int[] found = layout().readings().get(reading);
        return found == null ? 0 : found[1];
    }

    /** Every name a graph may read, for the editor's palette and for an error that lists them. */
    public static Set<String> readings() {
        return layout().readings().keySet();
    }

    public static float[] newBlock() {
        return new float[size()];
    }

    /**
     * Fills everything that describes the tick rather than one source. Each source fills its own block before it
     * runs, then patches its own slots ({@link #patchMove}, {@link #patchTurn}).
     */
    public static void fillFrame(
            float[] ctx, MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, Vector3f scratch) {
        ctx[DT] = input.dt;

        ctx[HORIZONTAL_SPEED] = state.horizontalSpeed();
        // pitch zeroed: an arc along the facing runs along the ground, not the nose. In the body's frame, like
        // everything a graph reads: inside the solver the body's up is +y whichever way it stands (doc 43)
        Orientation.forward(state.yaw, 0f, scratch);
        ctx[FORWARD_X] = scratch.x;
        ctx[FORWARD_X + 1] = scratch.y;
        ctx[FORWARD_X + 2] = scratch.z;

        ctx[INTENT_X] = input.intent.x;
        ctx[INTENT_X + 1] = input.intent.y;
        ctx[INTENT_X + 2] = input.intent.z;
        ctx[MOVE_INPUT_TYPE] = input.moveInputType.ordinal();
        // With no look, the body's facing as it is now, as an AI controller with no focus looks where its pawn faces
        // each tick (Unreal's UpdateControlRotation). The request's own copy is the facing when it was written: a
        // held request (a body nothing steers keeps its last) would turn a body a montage had turned since back to it
        boolean look = input.hasLook();
        ctx[CONTROL_YAW] = look ? input.controlYaw : state.yaw;
        ctx[CONTROL_PITCH] = look ? input.controlPitch : state.pitch;
        ctx[ORIENTATION_X] = input.orientationIntent.x;
        ctx[ORIENTATION_X + 1] = input.orientationIntent.y;
        ctx[ORIENTATION_X + 2] = input.orientationIntent.z;
        ctx[FLAGS] = input.flags;

        ctx[GRAVITY] = env.gravityFor(state.velocity.y);
        ctx[GROUND_FRICTION] = env.groundFriction;
        ctx[IN_FLUID] = env.inFluid() ? 1f : 0f;
        ctx[FLUID_HEIGHT] = env.fluidHeight;
        ctx[STEP_HEIGHT] = env.stepHeight;
        ctx[SPEED_FACTOR] = env.speedFactor;

        // Zero when the mover carries no character bundle: a body whose author declared no walk has no walk speed,
        // and a made-up default would have a graph steering by a speed nothing in the simulation uses.
        var character = settings.characterMovement();
        ctx[MAX_WALK_SPEED] = character == null ? 0f : character.maxSpeed;
        ctx[ACCELERATION] = character == null ? 0f : character.acceleration;
        ctx[BRAKING] = character == null ? 0f : character.deceleration;
        ctx[JUMP_VELOCITY] = character == null ? 0f : character.jumpUpwardsSpeed;
        ctx[TURN_RATE] = character == null ? 0f : character.turningRate;

        Layout built = layout();
        List<ESStateField<MoveState>> stateFields = built.stateFields();
        int[] stateSlots = built.stateSlots();
        for (int i = 0; i < stateSlots.length; i++) {
            stateFields.get(i).readNumeric(state, ctx, stateSlots[i]);
        }
        for (IntentBinding binding : built.intentBindings()) {
            binding.fill(ctx, input);
        }
    }

    /** The slots that belong to one source, written just before it runs. */
    public static void patchMove(float[] ctx, float elapsed, float duration, float sliceRemaining) {
        ctx[ELAPSED] = elapsed;
        ctx[DURATION] = duration;
        ctx[SLICE_REMAINING] = sliceRemaining;
        ctx[TIME_LEFT] = duration < 0f ? -1f : Math.max(0f, duration - elapsed);
    }

    /** The three that belong to a turn generator — see {@link #TARGET_YAW}. */
    public static void patchTurn(float[] ctx, float targetYaw, float targetPitch, float targetRoll) {
        ctx[TARGET_YAW] = targetYaw;
        ctx[TARGET_PITCH] = targetPitch;
        ctx[TARGET_ROLL] = targetRoll;
    }
}
