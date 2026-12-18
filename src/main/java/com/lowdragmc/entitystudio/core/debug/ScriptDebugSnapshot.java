package com.lowdragmc.entitystudio.core.debug;

import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

/**
 * One copy of a script, as a reading — what the debugger's Script section draws: where the copy stands, every variable
 * its graph declares and what it holds, and what it is waiting on.
 *
 * <p>Not only the server's answer. A mover's or an ability system's reading is the authority's, and a client's copy is
 * a lesser one. A script runs on every copy of its body — the server's, the driver's and each watcher's — and each has
 * a variable store of its own (doc 24 §5). So a client builds the same record from its own copy and the debugger lays
 * the two side by side: a value one copy holds and the other does not is the bug this is for — a branch behind
 * {@code Switch Has Authority}, an rpc that never arrived, a {@code Delay} only one side started. Unreal's Blueprint
 * debugger watches one debug object at a time and leaves the comparison to whoever switches between them.
 *
 * <p>Values travel as text, written by the one formatter both sides use ({@code ScriptReading.text}) and cut at
 * {@link #TEXT_CAP}: two copies compare by what a reader sees, and a value — an object, a body, a component — has no
 * other form both machines could agree on.
 *
 * <p>Which component it is of is not here: it travels in the envelope every reading of one component shares
 * ({@code ComponentReport}).
 *
 * @param script        the script reference, as the component holds it
 * @param status        where this copy stands
 * @param active        whether the component is switched on
 * @param variables     the graph's declared variables, in blackboard order — at most {@link #VARIABLE_CAP} of
 *                      them in a server's reading
 * @param variableCount how many the graph declares: more than {@code variables.size()} when the list was cut
 * @param latent        the nodes a latent action waits under — a {@code Delay}, a timer — by node uid, sorted; at
 *                      most {@link #LATENT_CAP}. By uid and not by title: a title is in the reader's language, and
 *                      the two copies run the same asset, so a uid names the same node on both
 * @param tasks         the tasks its graph started that still run — a {@code Play Montage}'s
 * @param boundEvents   the events it bound with {@code Bind Event}
 */
public record ScriptDebugSnapshot(
        String script,
        Status status,
        boolean active,
        List<Variable> variables,
        int variableCount,
        List<String> latent,
        int tasks,
        int boundEvents) {

    /** The most variables a server's reading carries; a client's own copy is not cut. */
    public static final int VARIABLE_CAP = 32;
    /** The longest value a reading carries, in characters — the panel's width, not the value's. */
    public static final int TEXT_CAP = 64;
    /** The most pending latent actions a reading names. */
    public static final int LATENT_CAP = 16;

    /** Where one copy of a script stands. */
    public enum Status {
        /** The component names no script. */
        NO_SCRIPT,
        /** It names one this side's library does not have, or that would not load. */
        UNRESOLVED,
        /**
         * Resolved, and its {@code Begin Play} has not run — the component is switched off, its prefab not put into
         * play yet, or the script was replaced since the component last ticked.
         */
        NOT_BEGUN,
        BEGUN,
        /** A node threw: the runner gave up and runs nothing more on this copy — the log has the trace. */
        FAILED;

        public static final StreamCodec<ByteBuf, Status> STREAM_CODEC =
                ByteBufCodecs.STRING_UTF8.map(Status::valueOf, Status::name);

        /** Whether there is a graph behind it — what its variables and waits are answers about. */
        public boolean hasGraph() {
            return this == NOT_BEGUN || this == BEGUN || this == FAILED;
        }

        /** Whether it is something wrong rather than something not yet. */
        public boolean isBad() {
            return this == UNRESOLVED || this == FAILED;
        }
    }

    /**
     * One declared variable and what it holds now — the store's value when something set one, else the
     * declaration's default: what the next node to read it would get.
     *
     * @param exposed whether it is in the blackboard's Exposed scope — Unreal's Instance Editable
     * @param value   written out, at most {@link #TEXT_CAP} characters
     */
    public record Variable(String name, boolean exposed, String value) {

        public static final StreamCodec<ByteBuf, Variable> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                Variable::name,
                ByteBufCodecs.BOOL,
                Variable::exposed,
                ByteBufCodecs.STRING_UTF8,
                Variable::value,
                Variable::new);

        static final StreamCodec<ByteBuf, List<Variable>> LIST_CODEC =
                STREAM_CODEC.apply(ByteBufCodecs.list(VARIABLE_CAP));
    }

    /** In a holder of its own, for the reason {@code MoverDebugSnapshot.Codecs} gives. */
    private static final class Codecs {

        static final StreamCodec<ByteBuf, List<String>> LATENT =
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(LATENT_CAP));

        private Codecs() {}
    }

    /**
     * By hand, because {@code StreamCodec.composite} stops at six fields and this has eight — the order below is
     * the contract between the two halves, and the round trip in {@code ScriptDebugGameTest} is what checks it.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, ScriptDebugSnapshot> STREAM_CODEC = StreamCodec.of(
            (buffer, value) -> {
                ByteBufCodecs.STRING_UTF8.encode(buffer, value.script());
                Status.STREAM_CODEC.encode(buffer, value.status());
                buffer.writeBoolean(value.active());
                Variable.LIST_CODEC.encode(buffer, value.variables());
                ByteBufCodecs.VAR_INT.encode(buffer, value.variableCount());
                Codecs.LATENT.encode(buffer, value.latent());
                ByteBufCodecs.VAR_INT.encode(buffer, value.tasks());
                ByteBufCodecs.VAR_INT.encode(buffer, value.boundEvents());
            },
            buffer -> new ScriptDebugSnapshot(
                    ByteBufCodecs.STRING_UTF8.decode(buffer),
                    Status.STREAM_CODEC.decode(buffer),
                    buffer.readBoolean(),
                    Variable.LIST_CODEC.decode(buffer),
                    ByteBufCodecs.VAR_INT.decode(buffer),
                    Codecs.LATENT.decode(buffer),
                    ByteBufCodecs.VAR_INT.decode(buffer),
                    ByteBufCodecs.VAR_INT.decode(buffer)));

    public ScriptDebugSnapshot {
        variables = List.copyOf(variables);
        latent = List.copyOf(latent);
    }

    /** The variable of that name, or null when this copy's graph declares none — or the list was cut before it. */
    @Nullable
    public Variable variable(String name) {
        for (Variable variable : variables) {
            if (variable.name().equals(name)) {
                return variable;
            }
        }
        return null;
    }

    /** Whether every variable the graph declares is in {@link #variables} — false when the list was cut. */
    public boolean hasEveryVariable() {
        return variables.size() >= variableCount;
    }
}
