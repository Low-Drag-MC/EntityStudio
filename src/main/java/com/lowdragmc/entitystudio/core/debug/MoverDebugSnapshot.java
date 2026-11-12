package com.lowdragmc.entitystudio.core.debug;

import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3fc;

/**
 * <b>One mover, as a reading</b> — what the debugger's Mover panel draws.
 *
 * <p>Unreal's {@code FGameplayDebuggerCategory_Mover::FRepData}: taken on the server and sent,
 * because what a watcher is told about a body is its replicated half — a mode, a velocity vanilla
 * broadcasts, the moves and modifiers — and not what it was asked to do, the world it was simulated
 * against, or who steers it. Unreal's carries the mode, the velocity and intent, the last input, and
 * each move, modifier and mode as a name; this carries the same and more, each for a question
 * somebody debugging a mover actually asks: which mode, since when and what may take it out of it;
 * how fast against how fast it may go; what the world under it said; and every
 * {@code MoveStateBlock}, by field name.
 *
 * <p>⚠️ <b>Typed where the panel reasons about a value, named text where it only shows one.</b> The
 * state blocks ({@link #state}) and the input blocks ({@link Input#blocks}) are open registries — a
 * mod adds its own — so they are walked through their schemas into {@link Block}s and arrive as
 * names and values. Nothing here has to change for a block nobody has written yet to show up.
 *
 * @param header    which mover this is and who steers it
 * @param mode      the mode it is in, its table and its rules
 * @param motion    how it is moving
 * @param input     what the solver last ran on
 * @param layered   every layered move on it
 * @param modifiers every movement modifier on it, running or queued
 * @param tags      every gameplay tag the mover holds
 * @param state     every state block it keeps, by field name
 * @param world     what the world under it said — floor, base, gravity, the sampled environment
 */
public record MoverDebugSnapshot(
        Header header,
        Mode mode,
        Motion motion,
        Input input,
        List<Move> layered,
        List<Modifier> modifiers,
        List<String> tags,
        List<Block> state,
        Block world) {

    /** Three floats — a velocity, a direction, or yaw/pitch/roll. */
    public record Vec(float x, float y, float z) {

        public static final Vec ZERO = new Vec(0f, 0f, 0f);

        public static final StreamCodec<ByteBuf, Vec> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, Vec::x, ByteBufCodecs.FLOAT, Vec::y, ByteBufCodecs.FLOAT, Vec::z, Vec::new);

        public static Vec of(Vector3fc vector) {
            return new Vec(vector.x(), vector.y(), vector.z());
        }

        public boolean isZero() {
            return x == 0f && y == 0f && z == 0f;
        }
    }

    /**
     * Which mover and where it sits are the debugger's to say — it addresses one component — so the
     * header is only how this one is run.
     *
     * @param driving whether it moves the body — false for one that only <b>observes</b> a body
     *                something else is moving
     * @param role    its role on the server
     * @param driver  how it is run there, written out — simulated by the server, steered by a
     *                client's requests, or only observing
     * @param backlog requests waiting to be simulated, when a client steers it
     */
    public record Header(boolean driving, String role, String driver, int backlog) {

        public static final StreamCodec<ByteBuf, Header> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                Header::driving,
                ByteBufCodecs.STRING_UTF8,
                Header::role,
                ByteBufCodecs.STRING_UTF8,
                Header::driver,
                ByteBufCodecs.VAR_INT,
                Header::backlog,
                Header::new);
    }

    /**
     * @param current     the mode it is in
     * @param requested   entered at the simulation's own request — a queued mode change, an instant
     *                    effect, a layered move's preferred mode — rather than by a rule
     * @param previous    the mode it left to get here, or empty when that is not known
     * @param ticksIn     frames since it entered, or {@code -1} when that is not known
     * @param table       every mode the mover has, in the order its table lists them
     * @param transitions the rules that may take it out of {@link #current}: its own, then the
     *                    table's global ones marked {@code (global)} — Unreal's "Active Transitions"
     */
    public record Mode(
            String current,
            boolean requested,
            String previous,
            int ticksIn,
            List<String> table,
            List<String> transitions) {

        public static final StreamCodec<ByteBuf, Mode> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                Mode::current,
                ByteBufCodecs.BOOL,
                Mode::requested,
                ByteBufCodecs.STRING_UTF8,
                Mode::previous,
                ByteBufCodecs.VAR_INT,
                Mode::ticksIn,
                Codecs.STRINGS,
                Mode::table,
                Codecs.STRINGS,
                Mode::transitions,
                Mode::new);

        public Mode {
            table = List.copyOf(table);
            transitions = List.copyOf(transitions);
        }
    }

    /**
     * @param velocity      blocks per second, world space
     * @param speed         along the body's ground — across its up
     * @param verticalSpeed along the body's up
     * @param maxSpeed      the fastest its mode will take it, as authored
     * @param intent        which way it is trying to go, world space, length 1 at full speed
     * @param orientation   yaw, pitch and roll, degrees
     * @param turnRate      how fast it is turning, degrees per second, as (pitch, yaw, roll)
     */
    public record Motion(
            Vec velocity, float speed, float verticalSpeed, float maxSpeed, Vec intent, Vec orientation, Vec turnRate) {

        /**
         * ⚠️ Written out by hand because {@code StreamCodec.composite} stops at six fields and this
         * has seven — the order below is the contract between the two halves, and the round trip in
         * {@code MoverDebugGameTest} is what checks it.
         */
        public static final StreamCodec<ByteBuf, Motion> STREAM_CODEC = StreamCodec.of(
                (buffer, value) -> {
                    Vec.STREAM_CODEC.encode(buffer, value.velocity());
                    buffer.writeFloat(value.speed());
                    buffer.writeFloat(value.verticalSpeed());
                    buffer.writeFloat(value.maxSpeed());
                    Vec.STREAM_CODEC.encode(buffer, value.intent());
                    Vec.STREAM_CODEC.encode(buffer, value.orientation());
                    Vec.STREAM_CODEC.encode(buffer, value.turnRate());
                },
                buffer -> new Motion(
                        Vec.STREAM_CODEC.decode(buffer),
                        buffer.readFloat(),
                        buffer.readFloat(),
                        buffer.readFloat(),
                        Vec.STREAM_CODEC.decode(buffer),
                        Vec.STREAM_CODEC.decode(buffer),
                        Vec.STREAM_CODEC.decode(buffer)));
    }

    /**
     * What the solver last ran on — the half of "why did it do that" that the body's motion cannot
     * answer: a body standing still may have been asked for nothing, or asked and refused.
     *
     * @param tick          the frame it belongs to — a client's request number when a client steers
     *                      the body, the game tick otherwise
     * @param type          directional intent or a velocity
     * @param intent        the push, world space
     * @param flags         the buttons held, as {@code MoveFlags} bits
     * @param suggestedMode the mode it asked for, or empty
     * @param orientation   the direction it asked to face, world space; zero when it asked for none
     * @param blocks        every input block it carried beyond the character one, by field name
     */
    public record Input(
            int tick, String type, Vec intent, int flags, String suggestedMode, Vec orientation, List<Block> blocks) {

        /** ⚠️ By hand, for the reason {@link Motion#STREAM_CODEC} gives. */
        public static final StreamCodec<ByteBuf, Input> STREAM_CODEC = StreamCodec.of(
                (buffer, value) -> {
                    ByteBufCodecs.VAR_INT.encode(buffer, value.tick());
                    ByteBufCodecs.STRING_UTF8.encode(buffer, value.type());
                    Vec.STREAM_CODEC.encode(buffer, value.intent());
                    ByteBufCodecs.VAR_INT.encode(buffer, value.flags());
                    ByteBufCodecs.STRING_UTF8.encode(buffer, value.suggestedMode());
                    Vec.STREAM_CODEC.encode(buffer, value.orientation());
                    Codecs.BLOCKS.encode(buffer, value.blocks());
                },
                buffer -> new Input(
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.STRING_UTF8.decode(buffer),
                        Vec.STREAM_CODEC.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.STRING_UTF8.decode(buffer),
                        Vec.STREAM_CODEC.decode(buffer),
                        Codecs.BLOCKS.decode(buffer)));

        public Input {
            blocks = List.copyOf(blocks);
        }

        /** Whether it asked for anything at all — the common answer for a body nothing steers. */
        public boolean isEmpty() {
            return intent.isZero() && flags == 0 && suggestedMode.isEmpty() && orientation.isZero() && blocks.isEmpty();
        }
    }

    /**
     * One layered move.
     *
     * @param type     its registered kind
     * @param mix      how it combines with the mode's proposal
     * @param elapsed  seconds it has run
     * @param duration seconds it lasts; negative until something cancels it
     * @param priority which of two overrides wins
     * @param finish   the velocity it leaves behind when it ends
     * @param tags     the tags it gives the body while it runs
     */
    public record Move(
            String type, String mix, float elapsed, float duration, int priority, String finish, List<String> tags) {

        /** ⚠️ By hand, for the reason {@link Motion#STREAM_CODEC} gives. */
        public static final StreamCodec<ByteBuf, Move> STREAM_CODEC = StreamCodec.of(
                (buffer, value) -> {
                    ByteBufCodecs.STRING_UTF8.encode(buffer, value.type());
                    ByteBufCodecs.STRING_UTF8.encode(buffer, value.mix());
                    buffer.writeFloat(value.elapsed());
                    buffer.writeFloat(value.duration());
                    ByteBufCodecs.VAR_INT.encode(buffer, value.priority());
                    ByteBufCodecs.STRING_UTF8.encode(buffer, value.finish());
                    Codecs.STRINGS.encode(buffer, value.tags());
                },
                buffer -> new Move(
                        ByteBufCodecs.STRING_UTF8.decode(buffer),
                        ByteBufCodecs.STRING_UTF8.decode(buffer),
                        buffer.readFloat(),
                        buffer.readFloat(),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.STRING_UTF8.decode(buffer),
                        Codecs.STRINGS.decode(buffer)));

        static final StreamCodec<ByteBuf, List<Move>> LIST_CODEC = STREAM_CODEC.apply(ByteBufCodecs.list());

        public Move {
            tags = List.copyOf(tags);
        }
    }

    /**
     * One movement modifier.
     *
     * @param handle   what cancels it on the server; handles are minted per machine
     * @param duration seconds it lasts; negative until something cancels it
     * @param queued   waiting for the next tick to start, rather than running
     */
    public record Modifier(String type, int handle, float elapsed, float duration, boolean queued, List<String> tags) {

        public static final StreamCodec<ByteBuf, Modifier> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                Modifier::type,
                ByteBufCodecs.VAR_INT,
                Modifier::handle,
                ByteBufCodecs.FLOAT,
                Modifier::elapsed,
                ByteBufCodecs.FLOAT,
                Modifier::duration,
                ByteBufCodecs.BOOL,
                Modifier::queued,
                Codecs.STRINGS,
                Modifier::tags,
                Modifier::new);

        static final StreamCodec<ByteBuf, List<Modifier>> LIST_CODEC = STREAM_CODEC.apply(ByteBufCodecs.list());

        public Modifier {
            tags = List.copyOf(tags);
        }
    }

    /** One named value, already written out. */
    public record Field(String name, String value) {

        public static final StreamCodec<ByteBuf, Field> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Field::name, ByteBufCodecs.STRING_UTF8, Field::value, Field::new);
    }

    /** A block of named values — a state block, an input block, or the world under the body. */
    public record Block(String id, List<Field> fields) {

        public static final StreamCodec<ByteBuf, Block> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                Block::id,
                Field.STREAM_CODEC.apply(ByteBufCodecs.list()),
                Block::fields,
                Block::new);

        public Block {
            fields = List.copyOf(fields);
        }

        /** The value of one field, or null when there is none by that name. */
        @Nullable
        public String value(String name) {
            for (Field field : fields) {
                if (field.name().equals(name)) {
                    return field.value();
                }
            }
            return null;
        }
    }

    /**
     * The list codecs the records above share.
     *
     * <p>⚠️ In a holder that reaches for nothing that reaches back. A static field of a nested record
     * that read one of <i>this</i> class's own would initialise this class from inside the nested
     * one's initialisation whenever the nested one happened to be touched first — and a list codec
     * of {@link Modifier} kept here would then be built from a {@code Modifier.STREAM_CODEC} that is
     * still null. So the lists of a record live on the record, and this holds only the two that
     * depend on nothing above them.
     */
    private static final class Codecs {

        static final StreamCodec<ByteBuf, List<String>> STRINGS = ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list());
        static final StreamCodec<ByteBuf, List<Block>> BLOCKS = Block.STREAM_CODEC.apply(ByteBufCodecs.list());

        private Codecs() {}
    }

    /** ⚠️ By hand, for the reason {@link Motion#STREAM_CODEC} gives — nine fields. */
    public static final StreamCodec<RegistryFriendlyByteBuf, MoverDebugSnapshot> STREAM_CODEC = StreamCodec.of(
            (buffer, value) -> {
                Header.STREAM_CODEC.encode(buffer, value.header());
                Mode.STREAM_CODEC.encode(buffer, value.mode());
                Motion.STREAM_CODEC.encode(buffer, value.motion());
                Input.STREAM_CODEC.encode(buffer, value.input());
                Move.LIST_CODEC.encode(buffer, value.layered());
                Modifier.LIST_CODEC.encode(buffer, value.modifiers());
                Codecs.STRINGS.encode(buffer, value.tags());
                Codecs.BLOCKS.encode(buffer, value.state());
                Block.STREAM_CODEC.encode(buffer, value.world());
            },
            buffer -> new MoverDebugSnapshot(
                    Header.STREAM_CODEC.decode(buffer),
                    Mode.STREAM_CODEC.decode(buffer),
                    Motion.STREAM_CODEC.decode(buffer),
                    Input.STREAM_CODEC.decode(buffer),
                    Move.LIST_CODEC.decode(buffer),
                    Modifier.LIST_CODEC.decode(buffer),
                    Codecs.STRINGS.decode(buffer),
                    Codecs.BLOCKS.decode(buffer),
                    Block.STREAM_CODEC.decode(buffer)));

    public MoverDebugSnapshot {
        layered = List.copyOf(layered);
        modifiers = List.copyOf(modifiers);
        tags = List.copyOf(tags);
        state = List.copyOf(state);
    }
}
