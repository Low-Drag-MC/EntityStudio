package com.lowdragmc.entitystudio.core.movement;

import java.util.Arrays;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The mutable thing several producers write into before it becomes one {@link MoveIntent} — Unreal's
 * {@code FMoverInputCmdContext&} out-parameter, which is one for the same reason: {@code UMoverComponent} gathers from
 * {@code InputProducers[]} when {@code bGatherInputFromAllInputProducerComponents} is set, so more than one thing gets
 * a say and none may simply overwrite the others.
 *
 * <p>How several producers combine:
 *
 * <ul>
 *   <li>{@code forward} / {@code strafe}: added, then clamped to the unit disc once at {@link #build} — the
 *       accumulator rule of {@code MovementComponent.addInputVector}: two systems each pushing half means half, each
 *       pushing fully means full, not double;
 *   <li>flags: or — "anything wants to jump" is a jump;
 *   <li>{@code yaw} / {@code pitch} / {@code orientationIntent}: last writer wins. An angle has no meaningful
 *       addition, and two producers with an opinion about where to look is an authoring mistake, not a case to blend;
 *   <li>anything in a {@linkplain #block custom block}: its field's own rule ({@link MoveInputField}), written through
 *       {@link #set}. Written directly through {@link #block}, last writer wins (Unreal's producers likewise call
 *       {@code FindOrAddMutableDataByType} and write in turn), but only into this gather: see {@link #block}.
 * </ul>
 *
 * <p>The first three are the character block's fields' rules ({@link CharacterIntentBlock#MOVE} adds, its buttons or),
 * stated where the Java calls are too, so the two cannot disagree.
 *
 * <p>Reused across ticks and {@link #reset} before each gather: it runs once per driven mover per tick.
 *
 * <p>No Minecraft here: turning a key into a number is arithmetic that can be wrong, and should be provable without a
 * server.
 */
public final class MoveIntentBuilder {

    /**
     * What is being written, reused. {@link #build} hands out an independent copy, so what a
     * predicting client keeps for replay is never this object.
     */
    private final MoveIntent staging = new MoveIntent(0);

    /** The body's own facing, seeded at {@link #reset} — see {@link #character()}. */
    private float seedYaw;

    private float seedPitch;

    /** How many writes this gather has had — see {@link #touched()} and {@link #contributions()}. */
    private int contributions;

    /**
     * Which fields this gather wrote, a {@code long} per block type (by {@link MoveIntentBlockType#index()}), a bit per
     * field (by {@link MoveInputField#index()}). Lets a cache several frames wrote be handed on field by field under
     * each field's own rule ({@code PlayerInputComponent}) instead of guessing from the values: a push of zero and a
     * push nobody made, a facing of zero and a facing nobody asked for, are different statements.
     */
    private long[] written = new long[0];

    /** {@link #relativeToBase}'s working vector — this runs per steered mover per tick on a base. */
    private final Vector3f stickScratch = new Vector3f();

    /**
     * Empties this and remembers the body's facing, without counting as a contribution.
     *
     * <p>The seed matters because {@code forward}/{@code strafe} are relative to {@link #yaw()}: a producer that only
     * says "walk forward" (an AI, a conveyor) means along the body, not world +Z. Left at zero, the same component
     * walked north on a body facing south. A producer with an opinion about where to look overwrites it with
     * {@link #look}.
     *
     * <p>The character block is not created here but by the first character-shaped write, so a mover whose producers
     * only speak in blocks of their own never puts a strafe axis and a crouch bit on the wire.
     */
    public void reset(float bodyYaw, float bodyPitch) {
        staging.clear(0);
        seedYaw = bodyYaw;
        seedPitch = bodyPitch;
        contributions = 0;
        Arrays.fill(written, 0L);
    }

    // ---- fields: what an author writes ----

    /**
     * Writes one field — how every graph node writes a request, and the one way in that records which fields were
     * written. The field's own rule decides how it combines with what is already here ({@link MoveInputField.Merge}).
     *
     * @param values one per {@link MoveInputField#pins()}; a missing or mistyped one is the pin's default
     */
    public MoveIntentBuilder set(MoveInputField field, Object... values) {
        field.write(this, values);
        markWritten(field);
        return this;
    }

    /**
     * Takes a field back out of what has been gathered, whatever the producers wrote into it, and forgets that it was
     * written: what a lock on the field does ({@link MoveInputLocks}). Not a contribution, and nothing is minted: a
     * block nobody wrote has nothing to take out.
     */
    public MoveIntentBuilder clear(MoveInputField field) {
        MoveIntentBlock block = staging.peek(field.block());
        if (block != null && field.lockable()) {
            field.clear(block);
            int index = field.block().index();
            if (index < written.length) {
                written[index] &= ~(1L << field.index());
            }
        }
        return this;
    }

    /** Whether this gather wrote {@code field}. */
    public boolean wrote(MoveInputField field) {
        int index = field.block().index();
        return index < written.length && (written[index] & (1L << field.index())) != 0;
    }

    /**
     * Every field this gather wrote, with the block it is in, block by block in registration order and
     * field by field in declaration order.
     */
    public void forEachWritten(BiConsumer<MoveInputField, MoveIntentBlock> action) {
        for (int i = 0; i < written.length; i++) {
            long bits = written[i];
            if (bits == 0L) {
                continue;
            }
            MoveIntentBlockType<?> type = MoveIntentBlocks.byIndex(i);
            MoveIntentBlock block = staging.peek(type);
            if (block == null) {
                continue;
            }
            for (int field = 0; field < type.fields().size(); field++) {
                if ((bits & (1L << field)) != 0) {
                    action.accept(type.fields().get(field), block);
                }
            }
        }
    }

    private void markWritten(MoveInputField field) {
        int index = field.block().index();
        if (index >= written.length) {
            written = Arrays.copyOf(written, Math.max(index + 1, MoveIntentBlocks.count()));
        }
        written[index] |= 1L << field.index();
    }

    /**
     * Whether any producer contributed: "nobody is steering this", which must leave a mover's other drivers alone,
     * versus "somebody is and asked for nothing" (a released key), which must mean stop. A zeroed intent cannot tell
     * them apart.
     */
    public boolean touched() {
        return contributions > 0;
    }

    /**
     * How many writes this gather has had so far, from every producer — for one that needs to know whether it said
     * anything (compare before and after its turn), which {@link #touched()} cannot answer once an earlier producer
     * wrote. {@code PlayerInputComponent} reads it: a tick it had nothing to say is interrupted steering.
     */
    public int contributions() {
        return contributions;
    }

    /**
     * A feature's own slice of this request, to write into: the extension point.
     *
     * <p>Writing to it is a contribution, since a producer that only sets its own block is still steering; otherwise a
     * prefab whose whole input is one button of its own block would be treated as unsteered. Every other write here
     * goes through this, so {@link #contributions()} counts them all.
     *
     * <p>A direct write reaches the request only when this is the gather itself, the builder handed to a producer's
     * {@code produceInput}. A builder that frames of input write into and a tick takes later ({@link IntentFrames}: an
     * input host's {@code intent()} and {@code externalIntent()}) hands on only the fields written through
     * {@link #set} or the field methods below, field by field under each one's rule.
     */
    public <T extends MoveIntentBlock> T block(MoveIntentBlockType<T> type) {
        contributions++;
        return staging.block(type);
    }

    /**
     * The character slice, minted and seeded with the body's facing on first use. Public for a producer with something
     * the field methods do not cover, to reach the block they write to — into its own gather only, as {@link #block}
     * says.
     */
    public CharacterIntentBlock character() {
        boolean fresh = staging.peek(CharacterIntentBlock.TYPE) == null;
        CharacterIntentBlock block = block(CharacterIntentBlock.TYPE);
        if (fresh) {
            block.yaw = seedYaw;
            block.pitch = seedPitch;
        }
        return block;
    }

    /** Adds to the analogue push. Forward is +Z at yaw 0, strafe is +X — vanilla's {@code zza}/{@code xxa}. */
    public MoveIntentBuilder move(float forward, float strafe) {
        CharacterIntentBlock block = character();
        block.forward += forward;
        block.strafe += strafe;
        markWritten(CharacterIntentBlock.MOVE);
        return this;
    }

    /**
     * Where the controller is looking, and the frame {@code forward}/{@code strafe} are relative to.
     *
     * <p>Calling this is what makes the look real: it raises {@link MoveFlags#LOOK}, which everything that treats look
     * and facing as different (the aim offset, {@code LeashedTurnGenerator}) is gated on. A producer that only says
     * "walk forward" leaves the seed from {@link #reset}, the body's own facing, and the request says so.
     */
    public MoveIntentBuilder look(float yaw, float pitch) {
        CharacterIntentBlock block = character();
        block.yaw = yaw;
        block.pitch = pitch;
        block.flags |= MoveFlags.LOOK;
        markWritten(CharacterIntentBlock.CONTROL_ROTATION);
        return this;
    }

    /**
     * Says the push comes from keys a person taps ({@link MoveFlags#TAPPED}): letting go and pressing again quickly
     * is then vanilla's double tap to sprint. A producer that steers never says it. Says nothing when nothing has
     * written a character request yet — it would make one, and a request of only its own blocks would then reset the
     * body's facing and flags every tick.
     */
    public MoveIntentBuilder tapped() {
        CharacterIntentBlock block = peekCharacter();
        if (block != null) {
            block.flags |= MoveFlags.TAPPED;
        }
        return this;
    }

    /**
     * Which way the body should try to face — a world-space direction, normalised here. See
     * {@code MoveInput.orientationIntent}. A zero direction is {@link #orientToNothing()}.
     */
    public MoveIntentBuilder orientTo(float x, float y, float z) {
        CharacterIntentBlock block = character();
        block.orientationIntent.set(x, y, z);
        // here as well as on receipt, so the client simulates bit for bit what the server will (sanitiseDirection is
        // idempotent)
        CharacterIntentBlock.sanitiseDirection(block.orientationIntent);
        markWritten(CharacterIntentBlock.ORIENTATION_INTENT);
        return this;
    }

    /** {@link #orientTo(float, float, float)} for a direction given as a heading — level, no pitch. */
    public MoveIntentBuilder orientToYaw(float yaw) {
        CharacterIntentBlock block = character();
        Orientation.forward(yaw, 0f, block.orientationIntent);
        CharacterIntentBlock.sanitiseDirection(block.orientationIntent);
        markWritten(CharacterIntentBlock.ORIENTATION_INTENT);
        return this;
    }

    /** Deliberately do not turn the body this tick, whatever the producer's policy would say. */
    public MoveIntentBuilder orientToNothing() {
        character().orientationIntent.zero();
        markWritten(CharacterIntentBlock.ORIENTATION_INTENT);
        return this;
    }

    /**
     * Asks for a velocity rather than a direction, world space, blocks per second — Unreal's {@code SetVelocityInput}.
     * For a producer that already knows where the body should be going and how fast: a path follower, a script
     * steering to a point.
     *
     * <p>Last writer wins, and it wins over {@link #move}: a request carries one kind of move input, as Unreal's does,
     * and a velocity says more than a direction. A zero velocity is not "nothing" but "stop", which the mode honours at
     * once unless the settings say to brake to it.
     */
    public MoveIntentBuilder moveVelocity(float x, float y, float z) {
        CharacterIntentBlock block = character();
        block.moveInputType = MoveInputType.VELOCITY;
        block.velocity.set(x, y, z);
        markWritten(CharacterIntentBlock.VELOCITY);
        return this;
    }

    /**
     * Asks the body to be put into {@code modeId} — Unreal's {@code SuggestedMovementMode}. Last
     * writer wins; empty clears it. See {@code MoveInput.suggestedMovementMode} for when it is
     * honoured.
     */
    public MoveIntentBuilder suggestMode(String modeId) {
        character().suggestedMovementMode = modeId == null ? "" : modeId;
        markWritten(CharacterIntentBlock.SUGGESTED_MOVEMENT_MODE);
        return this;
    }

    /**
     * Re-expresses what has been gathered relative to a movement base, so it means the same whenever it is simulated —
     * the {@code bUseBaseRelativeMovement} block of Unreal's example producer. {@code baseYaw} is how far the base is
     * turned about the body's up now ({@code MoveTarget.movementBaseYaw}).
     *
     * <p>Turns the stick, the velocity and the facing by {@code -baseYaw}; leaves the look alone, world space in
     * Unreal's input as here. Undone by {@code MoveIntent.applyTo} against where the base faces when the tick is
     * simulated.
     *
     * <p>Call it last: anything written after it is read in the base's frame too, so a later producer pushing in world
     * space would push wrong by however far the base has turned.
     */
    public MoveIntentBuilder relativeToBase(int baseKind, long baseKey, int basePart, float baseYaw) {
        CharacterIntentBlock block = character();
        Vector3f stick = stickScratch.set(block.strafe, 0f, block.forward);
        MovementUtils.rotateYaw(stick, -baseYaw);
        block.strafe = stick.x;
        block.forward = stick.z;
        MovementUtils.rotateYaw(block.velocity, -baseYaw);
        MovementUtils.rotateYaw(block.orientationIntent, -baseYaw);
        block.usingMovementBase = true;
        block.movementBaseKind = baseKind;
        block.movementBaseKey = baseKey;
        block.movementBasePart = basePart;
        return this;
    }

    /**
     * Whether a producer said anything about the facing, either way. Three states, not two: "turn to face this",
     * "deliberately do not turn", and "no opinion, let the producer's policy decide" ({@code PlayerInputComponent}'s
     * orientation settings, applied after its script). Collapsing the last two, a script that wants the body held
     * still would look like one that never thought about it, and the policy would turn the body away. The request
     * itself has only two: a direction or zero.
     */
    public boolean orientationDecided() {
        return wrote(CharacterIntentBlock.ORIENTATION_INTENT);
    }

    /**
     * Raises the character block's buttons in {@code flag} — the stored form of Jump, Crouch, Sprint and the
     * rest ({@link MoveFlags}). {@link #set} with one of those fields is the same write. {@link MoveFlags#LOOK}
     * is {@link #look}'s, and raised here it counts as a Control Rotation written with the look as it stands.
     */
    public MoveIntentBuilder flag(int flag, boolean on) {
        CharacterIntentBlock block = character();
        if (on) {
            block.flags |= flag;
            CharacterIntentBlock.buttonsIn(flag, this::markWritten);
            if ((flag & MoveFlags.LOOK) != 0) {
                markWritten(CharacterIntentBlock.CONTROL_ROTATION);
            }
        }
        // deliberately never clears: OR is the combination rule, so a producer that does not want a
        // flag says nothing rather than vetoing a producer that does
        return this;
    }

    // ---- readers ----
    //
    // Not through character(): minting the block is a contribution, so a reader would make "has anybody steered
    // this" true by asking. With no character-shaped write the answer is the seed, which the block would have held.

    public float forward() {
        CharacterIntentBlock block = staging.peek(CharacterIntentBlock.TYPE);
        return block == null ? 0f : block.forward;
    }

    public float strafe() {
        CharacterIntentBlock block = staging.peek(CharacterIntentBlock.TYPE);
        return block == null ? 0f : block.strafe;
    }

    public float yaw() {
        CharacterIntentBlock block = staging.peek(CharacterIntentBlock.TYPE);
        return block == null ? seedYaw : block.yaw;
    }

    public float pitch() {
        CharacterIntentBlock block = staging.peek(CharacterIntentBlock.TYPE);
        return block == null ? seedPitch : block.pitch;
    }

    public int flags() {
        CharacterIntentBlock block = staging.peek(CharacterIntentBlock.TYPE);
        return block == null ? MoveFlags.NONE : block.flags;
    }

    /**
     * The character slice as it stands, or null if nothing character-shaped was written — for a producer that
     * accumulates into one of these across frames and hands the result on at simulation time
     * ({@code PlayerInputComponent}), which needs every field at once, {@code orientationIntent} included. A peek, not
     * {@link #character()}: asking must not turn {@link #touched()} true.
     */
    @Nullable
    public CharacterIntentBlock peekCharacter() {
        return staging.peek(CharacterIntentBlock.TYPE);
    }

    /** A block as it stands, or null if nothing wrote it — {@link #peekCharacter()} for any block, as untouching. */
    @Nullable
    public <T extends MoveIntentBlock> T peek(MoveIntentBlockType<T> type) {
        return staging.peek(type);
    }

    /**
     * Freezes what was gathered into the request that will be sent, applied and, on a predicting client, replayed.
     * Always an independent copy: it is kept for a rollback window, and the staging object would let the next tick's
     * gather rewrite a request already sent.
     *
     * <p>The push is clamped here, once; clamping in {@link #move} would make the result depend on the order producers
     * ran in.
     */
    public MoveIntent build(int seq) {
        MoveIntent built = staging.withSeq(seq);
        CharacterIntentBlock block = built.peek(CharacterIntentBlock.TYPE);
        if (block != null) {
            float lengthSq = block.forward * block.forward + block.strafe * block.strafe;
            if (lengthSq > 1f) {
                float inverse = 1f / (float) Math.sqrt(lengthSq);
                block.forward *= inverse;
                block.strafe *= inverse;
            }
        }
        return built;
    }
}
