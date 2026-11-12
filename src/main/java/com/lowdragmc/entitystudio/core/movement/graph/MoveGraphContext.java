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
 * <b>The movement frame, as a block of floats</b> — everything an authored movement graph may read,
 * and the only thing it may read.
 *
 * <p>An {@code ExprProgram} reads its world through {@code OP_LOAD_CTX}, which is an index into one
 * float array. This class is that array's layout: what is at each index, filled from the same four
 * arguments the solver hands a {@code MovementMode} and a {@code LayeredMove}.
 *
 * <h2>⚠️⚠️⚠️ This is the purity boundary, spelled as data</h2>
 *
 * <p>{@code MoveSolver.step} is a pure function — no clock, no world, no RNG — because client
 * prediction is "restore a snapshot and replay the inputs since", and each of those is a way a
 * replay could reach a different answer. An authored graph running inside it inherits that
 * obligation, and the way it is <b>enforced</b> rather than merely documented is that a graph has no
 * way to ask a question except by reading one of these slots. There is no block lookup, no entity,
 * no level, no {@code System.currentTimeMillis}: the world arrives already sampled in
 * {@link MoveEnv}, which is exactly the rule the hand-written modes already follow.
 *
 * <h2>⭐⭐⭐ The layout is derived, not written down</h2>
 *
 * <p>It was written down once, as a table of 36 indices, and that was wrong in a way worth naming:
 * {@link MoveStateBlocks} and {@link MoveIntentBlocks} are <b>open registries</b> — a mod adds a
 * block by registering one — while the table was a fixed list that happened to mention four of
 * {@code CharacterMoveBlock}'s ten fields. So the registry was extensible and every authored graph's
 * view of it was not, and growing a block meant remembering to grow a second list somewhere else or
 * the new field was simply invisible.
 *
 * <p>Now the layout is <b>built by walking the schemas</b>, which already carry a name, a type and
 * an accessor for every field — see {@link ESStateField#numericWidth}. A field added to a block, or
 * a whole block registered by somebody else, is a reading in the palette with nothing else written.
 *
 * <ul>
 *   <li><b>The head</b> is hand-written, because those values have no schema: the move's own clock,
 *       the slice, the two derived conveniences, and the plain fields of {@link MoveInput},
 *       {@link MoveEnv} and {@link SharedSettings}.</li>
 *   <li><b>{@link MoveState}</b> and every state block follows, off
 *       {@link MoveState#schema} — which prefixes a block's fields with its id, so
 *       {@code es:character.grounded}, and which reads them through the non-creating accessor.</li>
 *   <li><b>Every intent block</b> follows that, the same way.</li>
 * </ul>
 *
 * <h2>⚠️⚠️ Indices are baked into compiled programs, names into files</h2>
 *
 * <p>A graph's IR stores the <b>name</b>; only a compiled {@code ExprProgram} holds an index. So the
 * layout may be rebuilt whenever the registries grow, and the rule is simply that a program and the
 * frame it reads must come from the same {@link #generation()} — a side's compiled graphs are
 * recompiled when that moves ({@code ESAssetKinds.COMPILED_MOVE_GRAPH}). In practice it settles
 * during start-up and never moves again, exactly as {@link ESStateSchema#generation()} describes.
 */
public final class MoveGraphContext {

    // ---- the head: the values that have no schema to be read off ----

    /** Seconds this source has been running. A mode's is its time in the mode. */
    public static final int ELAPSED = 0;
    /** Seconds it lasts; 0 means one tick and negative means until cancelled. Zero for a mode. */
    public static final int DURATION = 1;
    /** How much of this tick is left before it expires — {@code LayeredMove.remaining}. */
    public static final int REMAINING = 2;

    /** Seconds this slice covers. ⚠️ A slice, not a tick: a mode change splits one. */
    public static final int DT = 3;

    /** Derived, because nearly every move compares against it and the graph would recompute it. */
    public static final int HORIZONTAL_SPEED = 4;
    /**
     * Which way the body points, horizontally — {@link Orientation#forward} with the pitch zeroed.
     *
     * <p>Derived here rather than left to the graph: it is two trigonometry calls and it is what
     * every "go forwards" move needs, so deriving it in the graph would pay for them per move and
     * invite each author to get {@code Orientation}'s sign convention wrong separately.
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
     * <b>Where the body has been asked to face</b>, for a graph acting as a
     * {@link com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator} — Unreal hands its own
     * {@code GetTurn} a {@code TargetOrientation} and this is that argument.
     *
     * <p>⚠️ Not the same as {@link #ORIENTATION_X}, which is the raw intent the producer wrote.
     * This is what the solver <b>resolved</b> it to: the body's own facing when there is no intent,
     * and levelled when the body stays upright ({@code MovementUtils.intendedOrientation}). A
     * generator reading the raw one would turn a body with no intent toward due south.
     *
     * <p>⚠️ Zero for every other kind of graph, which is why it is patched in beside the move's own
     * three ({@link #patchTurn}) rather than filled by {@code fillFrame}: a layered move has no
     * target orientation and reading these there would be reading last caller's.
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

    // ⚠️⚠️⚠️ There is no `yaw` / `pitch` / `roll` here, and there was for one commit. A graph can
    // already read all three — they are ORDINARY MoveState FIELDS, so the schema walk below puts
    // them in the frame under their own names, which is why `head.put("yaw", …)` was silently
    // overwritten by `readings.put(field.name(), …)` and the whole addition did nothing. It was
    // found by a mutation that survived: swapping the hand-written fill for the controller's yaw
    // changed no reading, because nothing read the hand-written slot.
    //
    // ⭐ The rule the head follows: it is for values that have NO SCHEMA TO BE READ OFF — a derived
    // one (horizontal_speed), an argument from the caller (target_yaw), something off MoveInput or
    // MoveEnv. A MoveState field is never one of those, and adding it here shadows nothing and
    // costs a slot.

    /** Where the derived half starts. Everything below is hand-written; everything above is walked. */
    private static final int HEAD_SIZE = 32;

    /** What tells an intent block's reading from a state block's — see where it is applied. */
    private static final String INTENT_PREFIX = "intent.";

    /** The head's readings, in the order the palette should show them. */
    private static final Map<String, int[]> HEAD = headReadings();

    private static Map<String, int[]> headReadings() {
        Map<String, int[]> head = new LinkedHashMap<>();
        head.put("elapsed", new int[] {ELAPSED, 1});
        head.put("duration", new int[] {DURATION, 1});
        head.put("remaining", new int[] {REMAINING, 1});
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
        // ⚠️ Listed, or a graph acting as a turn generator has no way to read the one argument it
        // exists to be given — the palette is built from this map, so a slot that is not in it is a
        // slot the author cannot name. That is the shape this project keeps repeating: the
        // mechanism wired up and the way to reach it left out.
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
     * Bumped when the frame's shape changes, which is when a block registers.
     *
     * <p>⚠️ A compiled {@code ExprProgram} holds indices into this layout, so one compiled against
     * an older generation reads the wrong quantities rather than failing. A side's library compares
     * this and recompiles ({@code ESAssetKinds.COMPILED_MOVE_GRAPH}).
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
                // ⚠️⚠️ "intent." in front, and the state blocks have no such marker. The two
                // registries are separate and an id may legitimately be in both — es:character is
                // in both today — so without this, CharacterIntentBlock's yaw and pitch would land
                // on the same names as a state block's and one family would silently win. The
                // state names are bare because they are MoveState.schema's own names, which is what
                // that field is called everywhere else in the system; inventing a second name for
                // it would cost more than the asymmetry does.
                readings.put(INTENT_PREFIX + type.id() + "." + field.name(), new int[] {next, width});
                fields.add(field);
                slots.add(next);
                next += width;
            }
            if (!fields.isEmpty()) {
                intentBindings.add(new IntentBinding(type, fields.toArray(new ESStateField<?>[0]), toArray(slots)));
            }
        }

        // ⚠️ Unmodifiable rather than Map.copyOf: the palette and the "valid names are..." error
        // both read this, and copyOf does not keep insertion order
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
     * <b>How many floats a frame is.</b>
     *
     * <p>⚠️ Not a constant: it grows with the registries. Ask for it when you allocate, never cache
     * it past a {@link #generation()} change.
     */
    public static int size() {
        return layout().size();
    }

    /**
     * The slot a named reading starts at, or −1 when nothing is called that.
     *
     * <p>⚠️⚠️ A graph's IR stores the <b>name</b>, never the index — the index is a layout this run
     * chose and a saved graph holding one would read a different quantity the day a block registers
     * ahead of it.
     */
    public static int slotOf(String reading) {
        int[] found = layout().readings().get(reading);
        return found == null ? -1 : found[0];
    }

    /**
     * 1 for a number, 3 for a vector; 0 when nothing is called that.
     *
     * <p>A width of three works only because those slots are laid out consecutively:
     * {@code ExprCompiler} hands out a three-wide value and every vector operation it has lowers to
     * scalars over consecutive registers.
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
     * Fills everything that describes the tick rather than one source.
     *
     * <p>Called once per generate round and shared by every source in it — see the class note.
     */
    public static void fillFrame(
            float[] ctx, MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, Vector3f scratch) {
        ctx[DT] = input.dt;

        ctx[HORIZONTAL_SPEED] = state.horizontalSpeed();
        // pitch zeroed: an arc along the facing runs along the ground, not along the nose. In the
        // body's frame, as everything a graph reads is: a graph is asked inside the solver, where
        // the body's up is +y whichever way it stands (doc 43)
        Orientation.forward(state.yaw, 0f, scratch);
        ctx[FORWARD_X] = scratch.x;
        ctx[FORWARD_X + 1] = scratch.y;
        ctx[FORWARD_X + 2] = scratch.z;

        ctx[INTENT_X] = input.intent.x;
        ctx[INTENT_X + 1] = input.intent.y;
        ctx[INTENT_X + 2] = input.intent.z;
        ctx[MOVE_INPUT_TYPE] = input.moveInputType.ordinal();
        // ⚠️ nobody's look, the body's facing as it is now — as an AI controller with no focus looks where its pawn
        // faces,
        // each tick (Unreal's UpdateControlRotation, AIController.cpp:58-63, 445-466). The request's own copy is the
        // facing
        // when it was written: a request held since, as a body nothing steers holds its last, keeps the facing from
        // back
        // then, and a body a montage had turned since was turned back to it (the boss's step the wrong way before a
        // turn)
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

        // ⚠️ Zero when the mover carries no character bundle, which is what an authored graph should
        // see: asking "how fast may I walk" of a body whose author declared no walk is not a
        // question with a number, and a made-up default would be a graph steering by a speed
        // nothing in the simulation uses.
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

    /** The three slots that belong to one source, written just before it runs. */
    public static void patchMove(float[] ctx, float elapsed, float duration, float remaining) {
        ctx[ELAPSED] = elapsed;
        ctx[DURATION] = duration;
        ctx[REMAINING] = remaining;
    }

    /** The three that belong to a turn generator — see {@link #TARGET_YAW}. */
    public static void patchTurn(float[] ctx, float targetYaw, float targetPitch, float targetRoll) {
        ctx[TARGET_YAW] = targetYaw;
        ctx[TARGET_PITCH] = targetPitch;
        ctx[TARGET_ROLL] = targetRoll;
    }
}
