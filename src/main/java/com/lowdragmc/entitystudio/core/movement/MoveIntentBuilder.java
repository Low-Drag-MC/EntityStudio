package com.lowdragmc.entitystudio.core.movement;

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
 *   <tr><td>anything in a {@linkplain #block custom block}</td><td><b>last writer wins</b></td>
 *       <td>the block's own fields, written directly. Unreal is the same — producers call
 *       {@code FindOrAddMutableDataByType} on one collection and write into it in turn</td></tr>
 * </table>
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
     * Whether a producer said anything about the facing, either way.
     *
     * <p>Three states, not two: "turn to face this", "deliberately do not turn", and "no opinion,
     * let the producer's policy decide" — {@code PlayerInputComponent}'s orientation settings, which
     * it applies after its script has run. Collapsing the last two would make a script that wants
     * the body to hold still indistinguishable from one that never thought about it, and the policy
     * would silently turn the body away. The request itself only has two: a direction or zero.
     */
    private boolean orientationDecided;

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
        orientationDecided = false;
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
     * still steering: without that, a prefab whose whole input is one custom flag would be treated
     * as unsteered and its request never applied. Every other write here goes through this, which
     * is what makes {@link #contributions()} a count of all of them.
     */
    public <T extends MoveIntentBlock> T block(MoveIntentBlockType<T> type) {
        contributions++;
        return staging.block(type);
    }

    /**
     * The character slice, minted and seeded with the body's facing on first use.
     *
     * <p>Public because a producer with something to say that these convenience methods do not cover
     * — a suggested movement mode, say — should reach the same block they write to rather than
     * inventing a second one.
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
        orientationDecided = true;
        return this;
    }

    /** {@link #orientTo(float, float, float)} for a direction given as a heading — level, no pitch. */
    public MoveIntentBuilder orientToYaw(float yaw) {
        CharacterIntentBlock block = character();
        Orientation.forward(yaw, 0f, block.orientationIntent);
        CharacterIntentBlock.sanitiseDirection(block.orientationIntent);
        orientationDecided = true;
        return this;
    }

    /** Deliberately do not turn the body this tick, whatever the producer's policy would say. */
    public MoveIntentBuilder orientToNothing() {
        character().orientationIntent.zero();
        orientationDecided = true;
        return this;
    }

    /** Whether a producer already settled the facing — see {@link #orientationDecided}. */
    public boolean orientationDecided() {
        return orientationDecided;
    }

    public MoveIntentBuilder flag(int flag, boolean on) {
        CharacterIntentBlock block = character();
        if (on) {
            block.flags |= flag;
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
    @org.jetbrains.annotations.Nullable
    public CharacterIntentBlock peekCharacter() {
        return staging.peek(CharacterIntentBlock.TYPE);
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
