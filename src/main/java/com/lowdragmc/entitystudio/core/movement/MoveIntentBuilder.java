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
 *   <tr><td>{@code yaw} / {@code pitch} / {@code orientationYaw}</td><td><b>last writer wins</b>
 *       </td><td>an angle has no addition that means anything. Two producers with an opinion about
 *       where to look is an authoring mistake, not a case to blend</td></tr>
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

    private float forward;
    private float strafe;
    private float yaw;
    private float pitch;
    private float orientationYaw;
    private int flags;

    /** Whether anything at all wrote to this — see {@link #touched()}. */
    private boolean touched;

    /**
     * Whether a producer said anything about the facing, either way.
     *
     * <p>Three states, not two: "turn to face this", "deliberately do not turn", and "no opinion,
     * apply the prefab's policy". Collapsing the last two would make an AI that wants to keep facing
     * its target indistinguishable from one that never thought about it, and the policy would
     * silently turn the body away.
     */
    private boolean orientationDecided;

    /**
     * Empties this and seeds the look direction, <b>without</b> counting as a contribution.
     *
     * <p>The seed is the body's own facing, and it matters because {@code forward}/{@code strafe} are
     * relative to {@link #yaw()}: a producer that only says "walk forward" — an AI, a conveyor —
     * means forward along the body, not along world +Z. Leaving the seed at zero made the same
     * component walk north on a body facing south, which looks like a movement bug and is an input
     * one. A producer with an opinion about where to look overwrites it with {@link #look}.
     */
    public void reset(float bodyYaw, float bodyPitch) {
        forward = 0f;
        strafe = 0f;
        yaw = bodyYaw;
        pitch = bodyPitch;
        orientationYaw = 0f;
        flags = MoveFlags.NONE;
        touched = false;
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
        return touched;
    }

    /** Adds to the analogue push. Forward is +Z at yaw 0, strafe is +X — vanilla's {@code zza}/{@code xxa}. */
    public MoveIntentBuilder move(float forward, float strafe) {
        this.forward += forward;
        this.strafe += strafe;
        touched = true;
        return this;
    }

    /**
     * Where the controller is looking. Also the frame {@code forward}/{@code strafe} are relative to.
     *
     * <p><b>Calling this is what makes the look direction real</b> — it raises {@link MoveFlags#LOOK},
     * and everything downstream that treats the two as different quantities (the aim offset, the
     * body-to-look leash) is gated on that bit. A producer that only says "walk forward" leaves the
     * seed from {@link #reset} standing, which is the body's own facing, and the request that comes
     * out says so.
     */
    public MoveIntentBuilder look(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
        this.flags |= MoveFlags.LOOK;
        touched = true;
        return this;
    }

    /** Which way the body should try to face. See {@code MoveInput.orientationYaw}. */
    public MoveIntentBuilder orientTo(float yaw) {
        this.orientationYaw = yaw;
        this.flags |= MoveFlags.ORIENT;
        touched = true;
        orientationDecided = true;
        return this;
    }

    /** Deliberately do not turn the body this tick, whatever the settings say. */
    public MoveIntentBuilder orientToNothing() {
        this.flags &= ~MoveFlags.ORIENT;
        touched = true;
        orientationDecided = true;
        return this;
    }

    /** Whether a producer already settled the facing — see {@link #orientationDecided}. */
    public boolean orientationDecided() {
        return orientationDecided;
    }

    public MoveIntentBuilder flag(int flag, boolean on) {
        if (on) {
            flags |= flag;
        }
        // deliberately never clears: OR is the combination rule, so a producer that does not want a
        // flag says nothing rather than vetoing a producer that does
        touched = true;
        return this;
    }

    public float forward() {
        return forward;
    }

    public float strafe() {
        return strafe;
    }

    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    public int flags() {
        return flags;
    }

    /**
     * Freezes what was gathered into the request that will be sent, applied and — if this is a
     * predicting client — replayed.
     *
     * <p>Clamped <b>here</b> and once. Clamping in {@link #move} would make the result depend on the
     * order producers ran in, since two contributions of 0.8 would become 1.0 + 0.8 rather than 1.6
     * normalised.
     */
    public MoveIntent build(int seq) {
        float lengthSq = forward * forward + strafe * strafe;
        float f = forward;
        float s = strafe;
        if (lengthSq > 1f) {
            float inverse = 1f / (float) Math.sqrt(lengthSq);
            f *= inverse;
            s *= inverse;
        }
        return new MoveIntent(seq, f, s, yaw, pitch, orientationYaw, flags);
    }
}
