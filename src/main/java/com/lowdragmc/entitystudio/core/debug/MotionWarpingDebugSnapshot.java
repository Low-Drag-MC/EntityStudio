package com.lowdragmc.entitystudio.core.debug;

import com.lowdragmc.entitystudio.core.warp.RootMotionModifier.Phase;
import com.lowdragmc.entitystudio.core.warp.SwitchOffConditions;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

/**
 * What the server reads off a motion warping component — Unreal's three {@code a.MotionWarping.Debug} switches
 * ({@code Debug}, {@code Debug.Target}, {@code Debug.SwitchOffCondition}, drawn in
 * {@code UMotionWarpingComponent::ProcessRootMotionPreConvertToWorld}) as one reading: the targets it carries, the
 * switch-off conditions on them with what each last said, and the windows of every montage the body is running with
 * where each stands. The authority's, because the server's targets are the ones every client is told and its
 * conditions are the ones that act on them.
 *
 * <p>Every piece of text in it was written by {@code core.warp.WarpListing}, as {@code /es warp} writes it.
 *
 * <p>Every list is capped at {@link #LISTED}, here and in the codec: a script that adds a switch-off condition every
 * tick would otherwise send a reading that grows for as long as it runs.
 *
 * @param use        whether the body's movement reads this component at all
 * @param other      for {@link Use#ANOTHER_WINS}, the object the one that is read sits on; else empty
 * @param targets    the targets, in the order they were added
 * @param conditions every switch-off condition, by target
 * @param plays      every montage move the body's mover is running, in its order
 */
public record MotionWarpingDebugSnapshot(
        Use use, String other, List<Target> targets, List<Condition> conditions, List<Play> plays) {

    /** The most of any one list a reading carries. */
    public static final int LISTED = 32;

    public MotionWarpingDebugSnapshot {
        targets = capped(targets);
        conditions = capped(conditions);
        plays = capped(plays);
    }

    static <T> List<T> capped(List<T> list) {
        return List.copyOf(list.size() > LISTED ? list.subList(0, LISTED) : list);
    }

    /** Whether anything reads the component — a body's movement samples one warping component and no other. */
    public enum Use {
        /** The body's driving mover samples it every tick. */
        READ,
        /** Switched off: nothing reads it. */
        SWITCHED_OFF,
        /**
         * The body carries more than one, and the movement reads another — an authoring mistake the mover
         * warns about once ({@code MovementComponent.warnIfSeveralWarpComponents}); this is where it shows.
         */
        ANOTHER_WINS,
        /** No mover drives the body, so nothing samples the targets and no montage carries it. */
        NO_MOVER;

        private static final Use[] VALUES = values();

        /**
         * Throws on a number it does not know rather than guessing one: the reading that carried it is then dropped
         * whole ({@code ComponentReport} decodes each reading on its own) — guessing {@code READ} would say a
         * component is read that may not be.
         */
        public static Use byOrdinal(int ordinal) {
            if (ordinal < 0 || ordinal >= VALUES.length) {
                throw new IllegalArgumentException("no motion warping use " + ordinal);
            }
            return VALUES[ordinal];
        }
    }

    /**
     * One warp target.
     *
     * @param text      {@code WarpListing.target}
     * @param agreement {@code WarpListing.agreement}: what a client's copy is compared on
     */
    public record Target(String name, String text, String agreement) {}

    /**
     * One switch-off condition.
     *
     * @param target  the warp target it sits on
     * @param text    {@code WarpListing.condition}
     * @param verdict what the server's last pass made of it
     */
    public record Condition(String target, String text, SwitchOffConditions.Verdict verdict) {}

    /**
     * One montage move.
     *
     * @param montage  its reference, as the library resolves it
     * @param position track seconds where its last tick with windows ended; NaN before one
     * @param windows  every warp window on the montage, in scan order
     */
    public record Play(String montage, float position, List<Window> windows) {

        public Play {
            windows = capped(windows);
        }
    }

    /**
     * One warp window.
     *
     * @param text   {@code WarpListing.window}: {@code #index kind [start, end)}
     * @param target the warp target it lands on, or empty
     * @param phase  its phase while the playhead is inside it; null while it is outside
     * @param state  that activation's state, as {@code /es warp} writes it; empty while outside
     */
    public record Window(String text, String target, @Nullable Phase phase, String state) {}

    // ---------------------------------------------------------------------------------- the wire

    private static final Phase[] PHASES = Phase.values();

    /** A phase, or none while the playhead is outside the window: {@code 0} for none, else the ordinal + 1. */
    private static final StreamCodec<ByteBuf, Phase> PHASE = ByteBufCodecs.VAR_INT.map(
            i -> i > 0 && i <= PHASES.length ? PHASES[i - 1] : null, phase -> phase == null ? 0 : phase.ordinal() + 1);

    private static final StreamCodec<ByteBuf, SwitchOffConditions.Verdict> VERDICT =
            ByteBufCodecs.VAR_INT.map(SwitchOffConditions.Verdict::byOrdinal, Enum::ordinal);

    private static final StreamCodec<ByteBuf, Use> USE = ByteBufCodecs.VAR_INT.map(Use::byOrdinal, Enum::ordinal);

    private static final StreamCodec<ByteBuf, Target> TARGET = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            Target::name,
            ByteBufCodecs.STRING_UTF8,
            Target::text,
            ByteBufCodecs.STRING_UTF8,
            Target::agreement,
            Target::new);

    private static final StreamCodec<ByteBuf, Condition> CONDITION = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            Condition::target,
            ByteBufCodecs.STRING_UTF8,
            Condition::text,
            VERDICT,
            Condition::verdict,
            Condition::new);

    private static final StreamCodec<ByteBuf, Window> WINDOW = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            Window::text,
            ByteBufCodecs.STRING_UTF8,
            Window::target,
            PHASE,
            Window::phase,
            ByteBufCodecs.STRING_UTF8,
            Window::state,
            Window::new);

    private static final StreamCodec<ByteBuf, Play> PLAY = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            Play::montage,
            ByteBufCodecs.FLOAT,
            Play::position,
            WINDOW.apply(ByteBufCodecs.list(LISTED)),
            Play::windows,
            Play::new);

    public static final StreamCodec<ByteBuf, MotionWarpingDebugSnapshot> STREAM_CODEC = StreamCodec.composite(
            USE,
            MotionWarpingDebugSnapshot::use,
            ByteBufCodecs.STRING_UTF8,
            MotionWarpingDebugSnapshot::other,
            TARGET.apply(ByteBufCodecs.list(LISTED)),
            MotionWarpingDebugSnapshot::targets,
            CONDITION.apply(ByteBufCodecs.list(LISTED)),
            MotionWarpingDebugSnapshot::conditions,
            PLAY.apply(ByteBufCodecs.list(LISTED)),
            MotionWarpingDebugSnapshot::plays,
            MotionWarpingDebugSnapshot::new);
}
