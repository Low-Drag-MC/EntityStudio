package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * What a thing with legs and a camera asks for — <b>a block like any other</b>.
 *
 * <p>Unreal's {@code FCharacterDefaultInputs} ({@code MoverDataModelTypes.h:34}), which is likewise
 * a plain {@code FMoverDataStructBase} in the input collection with no privilege over the ability
 * block sitting next to it. These fields were {@link MoveIntent}'s own until the request became a
 * collection; a flying sword, a lift and a cutscene rig all send requests and none of them has a
 * strafe axis or a crouch bit.
 *
 * <p><b>Forward/strafe rather than a world-space vector</b>, because turning a stick deflection into
 * a direction needs a yaw and there must be exactly one of those — the same yaw that becomes the
 * control rotation. Letting the client send both would let the two disagree, and the symptom would
 * be a character walking somewhere other than it is looking.
 */
public final class CharacterIntentBlock implements MoveIntentBlock {

    /**
     * <b>All of it travels.</b> Unlike {@link CharacterMoveBlock}'s, this schema draws no
     * {@code NET}/{@code SAVE} distinction: a request has one channel and the server has to
     * reproduce a simulation the client already ran, so a field it was not told about is a field the
     * two ends quietly disagree about.
     *
     * <p>Flags are a {@code varInt}: two bytes once {@link MoveFlags#TAPPED} (bit 7) is set, which a person's push
     * always has — one more byte on a player's request and on each of its redundant copies.
     */
    public static final ESStateSchema<CharacterIntentBlock> SCHEMA = ESStateSchema.<CharacterIntentBlock>builder()
            .f32("forward", ESStateField.NET, b -> b.forward, (b, v) -> b.forward = v)
            .f32("strafe", ESStateField.NET, b -> b.strafe, (b, v) -> b.strafe = v)
            .f32("yaw", ESStateField.NET, b -> b.yaw, (b, v) -> b.yaw = v)
            .f32("pitch", ESStateField.NET, b -> b.pitch, (b, v) -> b.pitch = v)
            .f32("orientationX", ESStateField.NET, b -> b.orientationIntent.x, (b, v) -> b.orientationIntent.x = v)
            .f32("orientationY", ESStateField.NET, b -> b.orientationIntent.y, (b, v) -> b.orientationIntent.y = v)
            .f32("orientationZ", ESStateField.NET, b -> b.orientationIntent.z, (b, v) -> b.orientationIntent.z = v)
            .varInt("flags", ESStateField.NET, b -> b.flags, (b, v) -> b.flags = v)
            .varInt(
                    "moveInputType",
                    ESStateField.NET,
                    b -> b.moveInputType.ordinal(),
                    (b, v) -> b.moveInputType = MoveInputType.byOrdinal(v))
            .vec3f("velocity", ESStateField.NET, b -> b.velocity)
            .utf(
                    "suggestedMovementMode",
                    ESStateField.NET,
                    b -> b.suggestedMovementMode,
                    (b, v) -> b.suggestedMovementMode = v)
            .bool("usingMovementBase", ESStateField.NET, b -> b.usingMovementBase, (b, v) -> b.usingMovementBase = v)
            .custom(
                    "movementBase",
                    ESStateField.NET,
                    (b, out) -> BaseRef.write(out, b.movementBaseKind, b.movementBaseKey, b.movementBasePart),
                    (b, in) -> {
                        b.movementBaseKind = BaseRef.readKind(in);
                        boolean none = b.movementBaseKind == BaseRef.NO_KIND;
                        b.movementBaseKey = none ? 0L : in.varLong();
                        b.movementBasePart = none ? BaseRef.NO_PART : BaseRef.readPart(in);
                    })
            .build();

    public static final MoveIntentBlockType<CharacterIntentBlock> TYPE =
            MoveIntentBlocks.register("es:character", CharacterIntentBlock::new, SCHEMA);

    // ---- what an author can say through it ----
    //
    // Unreal's FCharacterDefaultInputs, field for field where it has one (MoverDataModelTypes.h:44-83),
    // and the vanilla player's buttons beside them. Each writes through the builder method that already
    // carries its rule — the push adds, the look raises LOOK, the facing is decided either way — so a
    // field and the Java call it stands for cannot disagree.

    /**
     * A push, forward/strafe −1..1 in the frame the look defines — Unreal's {@code SetDirectionalInput}.
     * Added up and clamped to the unit disc once, when the request is built.
     */
    public static final MoveInputField MOVE = TYPE.declare(
            "move",
            MoveInputField.Merge.ADD,
            List.of(new MoveInputField.Pin("move", MoveInputField.ValueType.VECTOR2, new Vector2f())),
            (out, values) -> {
                Vector2f push = (Vector2f) values[0];
                out.move(push.x, push.y);
            },
            block -> {
                CharacterIntentBlock character = TYPE.cast(block);
                return new Object[] {new Vector2f(character.forward, character.strafe)};
            },
            block -> {
                CharacterIntentBlock character = TYPE.cast(block);
                character.forward = 0f;
                character.strafe = 0f;
            });

    /**
     * A velocity in blocks per second, world space — Unreal's {@code SetVelocityInput}. Wins over {@link #MOVE}. What
     * a path follower asks with, so a lock that should stop an AI walking takes this as well as the push.
     */
    public static final MoveInputField VELOCITY = TYPE.declare(
            "velocity",
            MoveInputField.Merge.SET,
            List.of(new MoveInputField.Pin("velocity", MoveInputField.ValueType.VECTOR3, new Vector3f())),
            (out, values) -> {
                Vector3f velocity = (Vector3f) values[0];
                out.moveVelocity(velocity.x, velocity.y, velocity.z);
            },
            block -> new Object[] {new Vector3f(TYPE.cast(block).velocity)},
            block -> {
                CharacterIntentBlock character = TYPE.cast(block);
                character.moveInputType = MoveInputType.DIRECTIONAL_INTENT;
                character.velocity.zero();
            });

    /** Which way the body should try to face; zero is "deliberately do not turn" — Unreal's {@code OrientationIntent}. */
    public static final MoveInputField ORIENTATION_INTENT = TYPE.declare(
            "orientation_intent",
            MoveInputField.Merge.SET,
            List.of(new MoveInputField.Pin("orientation_intent", MoveInputField.ValueType.VECTOR3, new Vector3f())),
            (out, values) -> {
                Vector3f facing = (Vector3f) values[0];
                out.orientTo(facing.x, facing.y, facing.z);
            },
            block -> new Object[] {new Vector3f(TYPE.cast(block).orientationIntent)});

    /**
     * Where the controller looks, and so the frame {@link #MOVE} is measured in — Unreal's {@code ControlRotation}.
     * Stated every tick by the input component from the camera; a script sets it only when forward should not
     * mean "where I am looking".
     */
    public static final MoveInputField CONTROL_ROTATION = TYPE.declare(
            "control_rotation",
            MoveInputField.Merge.SET,
            List.of(
                    new MoveInputField.Pin("yaw", MoveInputField.ValueType.FLOAT, 0f),
                    new MoveInputField.Pin("pitch", MoveInputField.ValueType.FLOAT, 0f)),
            (out, values) -> out.look((Float) values[0], (Float) values[1]),
            block -> {
                CharacterIntentBlock character = TYPE.cast(block);
                return new Object[] {character.yaw, character.pitch};
            });

    /** A mode to be put into — Unreal's {@code SuggestedMovementMode}. The mode's own rules still decide. */
    public static final MoveInputField SUGGESTED_MOVEMENT_MODE = TYPE.declare(
            "suggested_movement_mode",
            MoveInputField.Merge.SET,
            List.of(new MoveInputField.Pin("suggested_movement_mode", MoveInputField.ValueType.MOVEMENT_MODE, "")),
            (out, values) -> out.suggestMode((String) values[0]),
            block -> new Object[] {TYPE.cast(block).suggestedMovementMode},
            block -> TYPE.cast(block).suggestedMovementMode = "");

    /** Held, not pressed — Unreal's {@code bIsJumpPressed}; the edge is taken in the simulation. */
    public static final MoveInputField JUMP = button("jump", MoveFlags.JUMP, true);
    /** Vanilla's sneak: a crouch on the ground. Unreal's {@code bWantsToCrouch}, which it keeps on the component. */
    public static final MoveInputField CROUCH = button("crouch", MoveFlags.SNEAK, false);
    /** The sprint key, by vanilla's rules — held starts a sprint, letting go does not end it. */
    public static final MoveInputField SPRINT = button("sprint", MoveFlags.SPRINT, false);
    /** Downward while swimming or flying — Jump's counterpart there. */
    public static final MoveInputField DESCEND = button("descend", MoveFlags.DESCEND, false);
    /** Flips creative flight on or off: a request for a change, so holding it flips once. */
    public static final MoveInputField TOGGLE_FLIGHT = button("toggle_flight", MoveFlags.TOGGLE_FLY, true);
    /** Lying down — slower than a crouch, and it wins over one. */
    public static final MoveInputField PRONE = button("prone", MoveFlags.PRONE, false);

    /** The buttons and the bit each is stored as, for the builder's {@code flag} — see {@link #buttonsIn}. */
    private static final List<MoveInputField> BUTTONS = List.of(JUMP, CROUCH, SPRINT, DESCEND, TOGGLE_FLIGHT, PRONE);

    private static final int[] BUTTON_BITS = {
        MoveFlags.JUMP, MoveFlags.SNEAK, MoveFlags.SPRINT, MoveFlags.DESCEND, MoveFlags.TOGGLE_FLY, MoveFlags.PRONE
    };

    /** @param press whether the simulation acts on it going down — see {@link MoveInputField#waitsForRelease()} */
    private static MoveInputField button(String id, int bit, boolean press) {
        return TYPE.declare(
                id,
                MoveInputField.Merge.BUTTON,
                List.of(new MoveInputField.Pin(id, MoveInputField.ValueType.BOOL, true)),
                (out, values) -> {
                    if (Boolean.TRUE.equals(values[0])) {
                        out.flag(bit, true);
                    }
                },
                block -> new Object[] {TYPE.cast(block).has(bit)},
                block -> TYPE.cast(block).flags &= ~bit,
                press);
    }

    /** Every button field whose bit is in {@code flags} — what a raw flag write means in fields. */
    static void buttonsIn(int flags, Consumer<MoveInputField> each) {
        for (int i = 0; i < BUTTON_BITS.length; i++) {
            if ((flags & BUTTON_BITS[i]) != 0) {
                each.accept(BUTTONS.get(i));
            }
        }
    }

    /**
     * This request's slice, or the shared defaults when it carries none.
     *
     * <p>Unreal's {@code UMoverExampleAbilityInputsLibrary::GetMoverExampleAbilityInputs}, which
     * likewise answers a default-constructed struct rather than a null: reading a block is on the
     * simulation path and a null check there is a branch that only ever protects against an
     * authoring mistake. <b>The returned block may be the shared {@link
     * MoveIntentBlockType#defaults()} — do not write to it.</b> Producers write through
     * {@link MoveIntentBuilder}.
     */
    public static CharacterIntentBlock of(MoveIntent intent) {
        CharacterIntentBlock block = intent.peek(TYPE);
        return block == null ? TYPE.defaults() : block;
    }

    /** Stick deflection along the body's forward axis at {@link #yaw}. Vanilla's {@code zza}. */
    public float forward;

    /** Stick deflection along the body's right axis at {@link #yaw}. Vanilla's {@code xxa}. */
    public float strafe;

    /**
     * Where the controller is looking, and <b>the frame {@link #forward}/{@link #strafe} are
     * measured in</b>. Only a control rotation when {@link MoveFlags#LOOK} is set — otherwise it is
     * the body's own facing, carried because the push cannot be reconstructed without it.
     */
    public float yaw;

    public float pitch;

    /**
     * Which way the body should try to face, as a world-space unit direction — <b>zero means "no
     * intent to change facing"</b>. Unreal's {@code FCharacterDefaultInputs::OrientationIntent}
     * ({@code MoverDataModelTypes.h:57}), same type, same zero. See {@code MoveInput.orientationIntent}.
     */
    public final Vector3f orientationIntent = new Vector3f();

    /** {@link MoveFlags}. */
    public int flags;

    /**
     * Which of the two move inputs this request carries — Unreal's {@code MoveInputType}. The
     * directional one is {@link #forward}/{@link #strafe} in the frame of {@link #yaw}; the velocity
     * one is {@link #velocity}. Never both: {@code MoveIntentBuilder} lets the velocity win.
     */
    public MoveInputType moveInputType = MoveInputType.DIRECTIONAL_INTENT;

    /**
     * The velocity asked for, blocks per second — read only when {@link #moveInputType} is
     * {@link MoveInputType#VELOCITY}. World space, or the base's frame when
     * {@link #usingMovementBase}.
     */
    public final Vector3f velocity = new Vector3f();

    /** A mode to be put into, or empty — see {@code MoveInput.suggestedMovementMode}. */
    public String suggestedMovementMode = "";

    /**
     * <b>Whether the move input and the facing are relative to a movement base</b> — Unreal's
     * {@code bUsingMovementBase} ({@code MoverDataModelTypes.h:68-74}) — and which one:
     * {@link #movementBaseKind} / {@link #movementBaseKey} / {@link #movementBasePart}, the reference
     * {@code MoveState} names its base by.
     *
     * <p>The point is a turning platform. A request saying "walk that way" in world space means a
     * different way on the deck by the time it is simulated if the deck turned in between — which
     * it always has on the server, a round trip later, and on every replay. Relative to the deck, it
     * means the same thing whenever it is run. {@code MoveIntent.applyTo} turns it back into world
     * space against where the base is when the tick is simulated, as Unreal's
     * {@code GetMoveInput_WorldSpace} does, and treats it as world space if the base cannot be found
     * — Unreal's {@code bUsingMovementBase && MovementBase} fallback.
     *
     * <p>⚠️ The push is still {@link #forward}/{@link #strafe} at {@link #yaw}; what changes is the
     * frame {@link #worldPush} answers in. {@code MoveIntentBuilder.relativeToBase} turns the stick
     * rather than the yaw, because the yaw is also the control rotation and that stays world space
     * in Unreal as it does here.
     */
    public boolean usingMovementBase;

    /** The base {@link #usingMovementBase} is relative to, as a {@link BaseRef}'s three parts. */
    public int movementBaseKind = BaseRef.NO_KIND;

    public long movementBaseKey;
    public int movementBasePart = BaseRef.NO_PART;

    public void setMovementBase(BaseRef ref) {
        movementBaseKind = ref.kind();
        movementBaseKey = ref.key();
        movementBasePart = ref.part();
    }

    /** Past this a velocity input is not a request anything can honour; it is a packet to refuse. */
    static final float MAX_VELOCITY_INPUT = 1024f;

    /** Mode ids are short; past this a suggested one is not an id. */
    static final int MAX_MODE_ID_LENGTH = 128;

    /**
     * The push this request means, given its own yaw — in world space, or in the base's frame when
     * {@link #usingMovementBase} (see there).
     *
     * <p><b>This is {@code Entity.getInputVector}, term for term</b>, with {@link #strafe} in the
     * place of {@code xxa} and {@link #forward} in the place of {@code zza}:
     * {@code (strafe·cos − forward·sin, 0, forward·cos + strafe·sin)}. Copying it rather than
     * deriving it is the point — an earlier version negated both strafe terms, which walks forward
     * correctly and strafes the wrong way, so A went right and D went left while every other entity
     * in the game did the opposite. Nothing about that is visible in a straight line, and the unit
     * test written alongside it asserted the mirrored answer as correct.
     *
     * <p>Horizontal, deliberately: pitch does not appear. Taking the look vector instead would give
     * a mover a vertical component for looking up, and a character that walks into the sky when the
     * player glances upward reads as a physics failure rather than an input one.
     *
     * <p>Not normalised: half a stick means half speed, and the solver clamps the total to 1.
     *
     * <p><b>{@link StrictMath}, not {@link Math}.</b> Both ends of a connection compute this now —
     * the client to predict, the server to decide — and {@code Math.sin} is only required to be
     * within one ulp, which a JVM is free to satisfy differently on a different machine or a
     * different architecture. One ulp of disagreement per tick is a position error that grows until
     * it crosses the correction threshold, so a player on one platform would be corrected constantly
     * while the developer's machine looked perfect. {@code StrictMath} is bit-for-bit specified.
     */
    public Vector3f worldPush(Vector3f dest) {
        float radians = yaw * ((float) StrictMath.PI / 180f);
        float sin = (float) StrictMath.sin(radians);
        float cos = (float) StrictMath.cos(radians);
        return dest.set(strafe * cos - forward * sin, 0f, forward * cos + strafe * sin);
    }

    public boolean has(int flag) {
        return MoveFlags.has(flags, flag);
    }

    /**
     * Whether the directional stick is at rest. Says nothing about a {@link MoveInputType#VELOCITY}
     * request, whose zero is not "nothing asked" but "stop" — see {@code MoveIntent.applyTo}.
     */
    public boolean isIdle() {
        return forward == 0f && strafe == 0f;
    }

    @Override
    public void sanitise() {
        forward = clamp(finite(forward), 1f);
        strafe = clamp(finite(strafe), 1f);
        yaw = wrapDegrees(finite(yaw));
        pitch = clamp(finite(pitch), 90f);
        sanitiseDirection(orientationIntent);
        // the set is closed — no bit is claimed at run time any more — so a bit nothing names is dropped
        // rather than carried: MoveGraphContext hands the flags to a graph as a float, exact only while
        // they stay this small
        flags &= MoveFlags.ALL;
        velocity.set(finite(velocity.x), finite(velocity.y), finite(velocity.z));
        // ⚠️ In double: a finite float past about 1e19 squares to infinity, and the scale that
        // came out of that was zero — a huge velocity silently became none rather than the limit
        double speed = Math.sqrt(
                (double) velocity.x * velocity.x + (double) velocity.y * velocity.y + (double) velocity.z * velocity.z);
        if (speed > MAX_VELOCITY_INPUT) {
            velocity.mul((float) (MAX_VELOCITY_INPUT / speed));
        }
        if (suggestedMovementMode == null || suggestedMovementMode.length() > MAX_MODE_ID_LENGTH) {
            suggestedMovementMode = "";
        }
    }

    @Override
    public void copyFrom(MoveIntentBlock other) {
        CharacterIntentBlock source = (CharacterIntentBlock) other;
        forward = source.forward;
        strafe = source.strafe;
        yaw = source.yaw;
        pitch = source.pitch;
        orientationIntent.set(source.orientationIntent);
        flags = source.flags;
        moveInputType = source.moveInputType;
        velocity.set(source.velocity);
        suggestedMovementMode = source.suggestedMovementMode;
        usingMovementBase = source.usingMovementBase;
        movementBaseKind = source.movementBaseKind;
        movementBaseKey = source.movementBaseKey;
        movementBasePart = source.movementBasePart;
    }

    @Override
    public boolean matches(MoveIntentBlock other) {
        CharacterIntentBlock source = (CharacterIntentBlock) other;
        return flags == source.flags
                && Float.compare(forward, source.forward) == 0
                && Float.compare(strafe, source.strafe) == 0
                && Float.compare(yaw, source.yaw) == 0
                && Float.compare(pitch, source.pitch) == 0
                && Float.compare(orientationIntent.x, source.orientationIntent.x) == 0
                && Float.compare(orientationIntent.y, source.orientationIntent.y) == 0
                && Float.compare(orientationIntent.z, source.orientationIntent.z) == 0
                && moveInputType == source.moveInputType
                && Float.compare(velocity.x, source.velocity.x) == 0
                && Float.compare(velocity.y, source.velocity.y) == 0
                && Float.compare(velocity.z, source.velocity.z) == 0
                && suggestedMovementMode.equals(source.suggestedMovementMode)
                && usingMovementBase == source.usingMovementBase
                && movementBaseKind == source.movementBaseKind
                && movementBaseKey == source.movementBaseKey
                && movementBasePart == source.movementBasePart;
    }

    @Override
    public void reset() {
        forward = 0f;
        strafe = 0f;
        yaw = 0f;
        pitch = 0f;
        orientationIntent.zero();
        flags = MoveFlags.NONE;
        moveInputType = MoveInputType.DIRECTIONAL_INTENT;
        velocity.zero();
        suggestedMovementMode = "";
        usingMovementBase = false;
        setMovementBase(BaseRef.NONE);
    }

    /**
     * Unit length, or exactly zero.
     *
     * <p>⚠️ Normalised rather than trusted, because it arrives from a client: the solver turns its
     * pitch into an angle with {@code asin}, and a component past 1 is a NaN facing. And
     * <b>nearly</b> zero is made <b>exactly</b> zero, so that "no intent" is one value and not a
     * cloud of them — {@link #matches} compares bits, and a request that meant nothing should
     * compare equal to every other request that meant nothing.
     *
     * <p>⚠️⚠️ <b>Idempotent, and it has to be.</b> The client runs this when it builds the request
     * and the server runs it again on receipt; renormalising a vector that is already unit length
     * can move its last bit, and a facing one ulp apart on the two ends is a body the server
     * corrects for nothing. So a length already within {@link #UNIT_SLACK} of one is left exactly as
     * it came.
     */
    public static void sanitiseDirection(Vector3f direction) {
        direction.set(finite(direction.x), finite(direction.y), finite(direction.z));
        float lengthSquared = direction.lengthSquared();
        if (!(lengthSquared >= MoveInput.NO_ORIENTATION_SQUARED)) {
            direction.zero();
        } else if (Math.abs(lengthSquared - 1f) > UNIT_SLACK) {
            direction.mul(1f / (float) Math.sqrt(lengthSquared));
        }
    }

    /** How far from one a squared length may be and still count as unit — see above. */
    private static final float UNIT_SLACK = 1e-5f;

    private static float clamp(float value, float limit) {
        return value < -limit ? -limit : Math.min(value, limit);
    }

    /**
     * Into <b>[-180, 180)</b> — {@code Mth.wrapDegrees}' range, arithmetic for arithmetic, written
     * here rather than taken from it to keep this class Minecraft-free.
     *
     * <p>Half-open at the top, so 180 folds to -180 and -180 stays put. Worth stating because the
     * obvious reading of the code is the other interval, and a caller that assumes it will be wrong
     * for exactly one input.
     */
    private static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped >= 180f) {
            wrapped -= 360f;
        }
        if (wrapped < -180f) {
            wrapped += 360f;
        }
        return wrapped;
    }

    private static float finite(float value) {
        return Float.isFinite(value) ? value : 0f;
    }
}
