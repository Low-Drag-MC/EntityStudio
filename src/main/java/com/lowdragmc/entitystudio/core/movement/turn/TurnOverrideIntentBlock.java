package com.lowdragmc.entitystudio.core.movement.turn;

import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import org.jetbrains.annotations.Nullable;

/**
 * <b>How the body turns this tick, when a turn override is on</b> — the half of a {@link TurnOverride} the simulation
 * needs, on the request. A request that carries it is one a Turn Window was open for; one that does not turns the body
 * as the mover always does.
 *
 * <p>Where to face is not in here: the override writes that into the request's own orientation intent as it is
 * gathered ({@link TurnOverride#applyTo}). What is here is what the request had no field for —
 *
 * <ul>
 *   <li>{@link #rate}: how fast, instead of the mode's turning rate or turn generator;</li>
 *   <li>{@link #rootMotionTurn}: whether that turn goes on under a montage carrying the body
 *       ({@link RootMotionTurn}), so "the camera steers this attack" holds under an attack's root motion.</li>
 * </ul>
 *
 * <p>On the request, for the reason everything a turn depends on is: the server replays what the client sent, and a
 * replay has only the request to go on — a window the client's animation crossed is not one the server's crosses on the
 * same tick.
 */
public final class TurnOverrideIntentBlock implements MoveIntentBlock {

    /** Faster than this is not a rate a person asks for; it is a packet to refuse, clamped. */
    public static final float MAX_RATE = 36000f;

    public static final ESStateSchema<TurnOverrideIntentBlock> SCHEMA = ESStateSchema.<TurnOverrideIntentBlock>builder()
            .f32("rate", ESStateField.NET, b -> b.rate, (b, v) -> b.rate = v)
            .varInt(
                    "rootMotionTurn",
                    ESStateField.NET,
                    b -> b.rootMotionTurn.ordinal(),
                    (b, v) -> b.rootMotionTurn = v >= 0 && v < RootMotionTurn.values().length
                            ? RootMotionTurn.values()[v]
                            : RootMotionTurn.MOVER_SETTING)
            .build();

    public static final MoveIntentBlockType<TurnOverrideIntentBlock> TYPE =
            MoveIntentBlocks.register("es:turn_override", TurnOverrideIntentBlock::new, SCHEMA);

    /** This request's override, or null when it carries none — no window was open. */
    @Nullable
    public static TurnOverrideIntentBlock of(MoveIntent intent) {
        return intent.peek(TYPE);
    }

    /** Degrees a second; negative turns at once — the convention the mover's turning rate has (Unreal's). */
    public float rate = TurnOverride.INSTANT;

    /** Whether the turn composes with a montage's root motion carrying the body — see the class note. */
    public RootMotionTurn rootMotionTurn = RootMotionTurn.MOVER_SETTING;

    @Override
    public void copyFrom(MoveIntentBlock other) {
        TurnOverrideIntentBlock o = (TurnOverrideIntentBlock) other;
        rate = o.rate;
        rootMotionTurn = o.rootMotionTurn;
    }

    @Override
    public boolean matches(MoveIntentBlock other) {
        return other instanceof TurnOverrideIntentBlock o && rate == o.rate && rootMotionTurn == o.rootMotionTurn;
    }

    @Override
    public void reset() {
        rate = TurnOverride.INSTANT;
        rootMotionTurn = RootMotionTurn.MOVER_SETTING;
    }

    /** A rate that is not a number turns at once; past {@link #MAX_RATE} is clamped. */
    @Override
    public void sanitise() {
        if (Float.isNaN(rate)) {
            rate = TurnOverride.INSTANT;
        } else if (rate > MAX_RATE) {
            rate = MAX_RATE;
        }
        if (rootMotionTurn == null) {
            rootMotionTurn = RootMotionTurn.MOVER_SETTING;
        }
    }
}
