package com.lowdragmc.entitystudio.core.movement;

import java.util.Arrays;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The mutable thing several producers write into before it becomes one {@link MoveIntent}.
 *
 * <p>Unreal's {@code FMoverInputCmdContext&} out-parameter, and it is an out-parameter there for the
 * same reason it is a class here: {@code UMoverComponent} gathers from
 * {@code InputProducers[]} when {@code bGatherInputFromAllInputProducerComponents} is set, so more
 * than one thing gets a say and none of them may simply overwrite the others.
 *
 * <h2>How several producers combine</h2>
 *
 * <table>
 *   <tr><th>field</th><th>rule</th><th>why</th></tr>
 *   <tr><td>{@code forward} / {@code strafe}</td><td><b>added</b>, then clamped to the unit disc
 *       once at {@link #build}</td><td>the same accumulator rule as
 *       {@code MovementComponent.addInputVector}: two systems each pushing half means half, two
 *       each pushing fully means full and not double</td></tr>
 *   <tr><td>flags</td><td><b>or</b></td><td>"anything wants to jump" is a jump</td></tr>
 *   <tr><td>{@code yaw} / {@code pitch} / {@code orientationIntent}</td><td><b>last writer wins</b>
 *       </td><td>an angle has no addition that means anything. Two producers with an opinion about
 *       where to look is an authoring mistake, not a case to blend</td></tr>
 *   <tr><td>anything in a {@linkplain #block custom block}</td><td><b>its field's own rule</b></td>
 *       <td>a block declares its fields ({@link MoveInputField}) and each says how it combines;
 *       written through {@link #set}. Written directly through {@link #block}, last writer wins —
 *       Unreal's producers likewise call {@code FindOrAddMutableDataByType} and write in turn — but
 *       only into this gather: see {@link #block}</td></tr>
 * </table>
 *
 * <p>The rows above are the character block's fields' rules ({@link CharacterIntentBlock#MOVE} adds,
 * its buttons or), stated where the Java calls are too, so the two cannot disagree.
 *
 * <p>Reused across ticks and {@link #reset} before each gather, because this runs once per driven
 * mover per tick and a per-tick allocation at a thousand movers is the kind of garbage that only
 * shows up in a profile.
 *
 * <p>No Minecraft in here: turning a key into a number is arithmetic that can be wrong, and
 * arithmetic that can be wrong should be provable without a server.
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
     * <b>Which fields this gather wrote</b>, a {@code long} per block type (by {@link MoveIntentBlockType#index()}),
     * a bit per field (by {@link MoveInputField#index()}).
     *
     * <p>What lets a cache that several frames wrote be handed on field by field under each field's own rule
     * ({@code PlayerInputComponent}), instead of guessing from the values — a push of zero and a push nobody
     * made, a facing of zero and a facing nobody asked for, are different statements.
     */
    private long[] written = new long[0];

    /** {@link #relativeToBase}'s working vector — this runs per steered mover per tick on a base. */
    private final Vector3f stickScratch = new Vector3f();

    /**
     * Empties this and remembers the body's facing, <b>without</b> counting as a contribution.
     *
     * <p>The seed matters because {@code forward}/{@code strafe} are relative to {@link #yaw()}: a
     * producer that only says "walk forward" — an AI, a conveyor — means forward along the body, not
     * along world +Z. Leaving the seed at zero made the same component walk north on a body facing
     * south, which looks like a movement bug and is an input one. A producer with an opinion about
     * where to look overwrites it with {@link #look}.
     *
     * <p><b>The character block is not created here.</b> It is minted by the first thing that writes
     * something character-shaped, so a mover whose producers only speak in blocks of their own never
     * puts a strafe axis and a crouch bit on the wire.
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
     * <b>Writes one field</b> — the way every graph node writes a request, and the one way in that records
     * which fields were written. The field's own rule decides how it combines with what is already here
     * ({@link MoveInputField.Merge}).
     *
     * @param values one per {@link MoveInputField#pins()}; a missing or mistyped one is the pin's default
     */
    public MoveIntentBuilder set(MoveInputField field, Object... values) {
        field.write(this, values);
        markWritten(field);
        return this;
    }

    /**
     * <b>Takes a field back out</b> of what has been gathered — whatever the producers wrote into it, under whatever
     * rule — and forgets that it was written. What a lock on the field does ({@link MoveInputLocks}). Not a
     * contribution, and nothing is minted: a block nobody wrote has nothing to take out.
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
     * Whether any producer contributed.
     *
     * <p>The distinction that matters is "nobody is steering this" versus "somebody is steering it
     * and asked for nothing" — a released key. The first must leave a mover's other drivers alone;
     * the second must actively mean stop. A zeroed intent cannot tell them apart, so the flag does.
     */
    public boolean touched() {
        return contributions > 0;
    }

    /**
     * How many writes this gather has had so far, from every producer.
     *
     * <p>For a producer that needs to know whether <i>it</i> said anything — compare before and
     * after its own turn. {@link #touched()} cannot answer that once an earlier producer has
     * written. {@code PlayerInputComponent} is the reader: a tick it had nothing to say is steering
     * that was interrupted.
     */
    public int contributions() {
        return contributions;
    }

    /**
     * A feature's own slice of this request, to write into. <b>The extension point.</b>
     *
     * <p>Writing to it counts as a contribution, because a producer that only sets its own block is
     * still steering: without that, a prefab whose whole input is one button of its own block would be treated
     * as unsteered and its request never applied. Every other write here goes through this, which
     * is what makes {@link #contributions()} a count of all of them.
     *
     * <p>⚠️ <b>A direct write reaches the request only when this is the gather itself</b> — the builder handed to a
     * producer's {@code produceInput}. A builder that frames of input write into and a tick takes later
     * ({@link IntentFrames}: an input host's {@code intent()} and {@code externalIntent()}) hands on the fields that
     * were written through {@link #set} or the field methods below, field by field under each one's rule, and
     * nothing else.
     */
    public <T extends MoveIntentBlock> T block(MoveIntentBlockType<T> type) {
        contributions++;
        return staging.block(type);
    }

    /**
     * The character slice, minted and seeded with the body's facing on first use.
     *
     * <p>Public for a producer with something to say that the field methods do not cover, which should reach
     * the same block they write to rather than inventing a second one — into its own gather only, as
     * {@link #block} says.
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
     * Where the controller is looking. Also the frame {@code forward}/{@code strafe} are relative to.
     *
     * <p><b>Calling this is what makes the look direction real</b> — it raises {@link MoveFlags#LOOK},
     * and everything downstream that treats the two as different quantities (the aim offset,
     * {@code LeashedTurnGenerator}) is gated on that bit. A producer that only says "walk forward" leaves the
     * seed from {@link #reset} standing, which is the body's own facing, and the request that comes
     * out says so.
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
        // here and not only on receipt, so what the client simulates is bit-for-bit what the server
        // will: see sanitiseDirection for why running it twice is safe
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
     * <b>Asks for a velocity rather than a direction</b>, world space, blocks per second — Unreal's
     * {@code SetVelocityInput} ({@code MoverDataModelTypes.h:282}). For a producer that already knows
     * where it wants the body to be going and how fast: a path follower, a script steering to a
     * point.
     *
     * <p>Last writer wins, and it wins over {@link #move}: a request carries one kind of move input,
     * as Unreal's does, and a producer asking for a velocity has said more than one asking for a
     * direction. A zero velocity is not "nothing": it is "stop", which the mode honours at once
     * unless the settings say to brake to it.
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
     * <b>Re-expresses what has been gathered relative to a movement base</b>, so that it means the
     * same thing whenever it is simulated — Unreal's example producer's {@code bUseBaseRelativeMovement}
     * block ({@code MoverExamplesCharacter.cpp:271-290}). {@code baseYaw} is how far the base is turned about the
     * body's up now ({@code MoveTarget.movementBaseYaw}).
     *
     * <p>Turns the stick, the velocity and the facing by {@code -baseYaw}; leaves the look alone,
     * which is world space in Unreal's input as it is here. Undone by {@code MoveIntent.applyTo}
     * against where the base faces when the tick is simulated.
     *
     * <p>⚠️ <b>Call it last.</b> Anything written after it is read in the base's frame too, and a
     * later producer pushing in world space would be pushing in the wrong direction by however far
     * the base has turned.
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
     * Whether a producer said anything about the facing, either way.
     *
     * <p>Three states, not two: "turn to face this", "deliberately do not turn", and "no opinion,
     * let the producer's policy decide" — {@code PlayerInputComponent}'s orientation settings, which
     * it applies after its script has run. Collapsing the last two would make a script that wants
     * the body to hold still indistinguishable from one that never thought about it, and the policy
     * would silently turn the body away. The request itself only has two: a direction or zero.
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
    // ⚠️ These must NOT go through character(): minting the block is a contribution, so a reader
    // that did would turn "has anybody steered this" true merely by being asked. The answer when no
    // producer has written anything character-shaped is the seed, which is what the block would have
    // been created holding.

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
     * The character slice as it stands, or null if nothing character-shaped was written.
     *
     * <p>For a producer that <b>accumulates into one of these across frames</b> and hands the result
     * to the request builder at simulation time — see {@code PlayerInputComponent}. The readers above
     * cover one field each and that caller needs all of them together, including the two
     * ({@code orientationIntent}, and the flags) that have no reader because nothing else has ever
     * needed to read them back.
     *
     * <p>⚠️ {@link #peek}, not {@link #character()}: minting the block is a contribution, so asking
     * must not be able to turn {@link #touched()} true.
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
     * Freezes what was gathered into the request that will be sent, applied and — if this is a
     * predicting client — replayed.
     *
     * <p>An independent copy, always: what comes out is kept for the length of a rollback window,
     * and handing back the staging object would let the next tick's gather rewrite a request that
     * has already been sent.
     *
     * <p>The push is clamped <b>here</b> and once. Clamping in {@link #move} would make the result
     * depend on the order producers ran in, since two contributions of 0.8 would become 1.0 + 0.8
     * rather than 1.6 normalised.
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
