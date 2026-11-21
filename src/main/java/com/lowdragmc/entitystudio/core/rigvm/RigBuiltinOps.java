package com.lowdragmc.entitystudio.core.rigvm;

import java.util.function.Supplier;

/**
 * The calls a compiled graph makes that are not a node's: what the compiler itself adds for copying objects,
 * counting turns, reading arrays and reaching variables. Each is a {@link RigOp} like a node's, so the executor's
 * loop has one way to call anything.
 */
final class RigBuiltinOps {

    private RigBuiltinOps() {}

    /** {@code o[a0]} becomes a copy of {@code o[a1]}: a value handed on. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static RigOp copyObject(RigType<?> type) {
        if (type.isImmutable()) {
            return (m, a, c) -> m.o[a[0]] = m.o[a[1]];
        }
        RigType raw = type;
        return (m, a, c) -> raw.copy(m.o[a[0]], m.o[a[1]]);
    }

    /** How far through a loop a turn is, from 0 at the first to 1 at the last: {@code f[a0]} of {@code i[a1]} in {@code i[a2]}. */
    static final RigOp RATIO = (m, a, c) -> {
        int count = m.i[a[2]];
        m.f[a[0]] = count <= 1 ? 0f : m.i[a[1]] / (float) (count - 1);
    };

    /**
     * As a loop inside another starts: the number its first turn has among all its turns since the outermost loop
     * started, into {@code i[a0]}. That is how many turns it has used so far ({@code i[a1]}), which is nothing again
     * whenever the outermost loop has started anew: told by {@code i[a3]}, a number that is another each time it
     * does, against the one this loop last saw ({@code i[a2]}).
     */
    static final RigOp TURNS_FROM = (m, a, c) -> {
        if (m.i[a[2]] != m.i[a[3]]) {
            m.i[a[2]] = m.i[a[3]];
            m.i[a[1]] = 0;
        }
        m.i[a[0]] = m.i[a[1]];
    };

    /**
     * As a loop inside another is left: adds the turns it began to those it has used ({@code i[a0]}). It began every
     * one when it ran out ({@code i[a1]}, the turn it stopped at, is then its count {@code i[a2]}), and one more than
     * the turn it was on when it was broken out of.
     */
    static final RigOp TURNS_USED = (m, a, c) -> m.i[a[0]] += Math.max(0, Math.min(m.i[a[1]] + 1, m.i[a[2]]));

    /**
     * For a node worked out once a run: whether it has been in this one, into {@code i[a0]}, and from now on it has.
     * {@code i[a1]} is the run it was last worked out in.
     */
    static final RigOp ONCE_A_RUN = (m, a, c) -> {
        m.i[a[0]] = m.i[a[1]] == m.run ? 1 : 0;
        m.i[a[1]] = m.run;
    };

    /**
     * The same inside a loop, where the node is worked out once each turn: {@code i[a1]} and {@code i[a2]} are the
     * turn it was last worked out in, as the number of times the outermost loop had started ({@code i[a3]}) and the
     * turn's number among all the turns since ({@code i[a4]}).
     */
    static final RigOp ONCE_A_TURN = (m, a, c) -> {
        m.i[a[0]] = m.i[a[1]] == m.i[a[3]] && m.i[a[2]] == m.i[a[4]] ? 1 : 0;
        m.i[a[1]] = m.i[a[3]];
        m.i[a[2]] = m.i[a[4]];
    };

    /** What a "run once" node remembers. */
    static final class RunOnceState {
        boolean hasRun;
    }

    /** For a "run once" node: whether it has run, into {@code i[a0]}, and from now on it has. Its state is {@code o[a1]}. */
    static final RigOp RUN_ONCE = (m, a, c) -> {
        RunOnceState state = (RunOnceState) m.o[a[1]];
        m.i[a[0]] = state.hasRun ? 1 : 0;
        state.hasRun = true;
    };

    /** Puts in {@code o[a0]} the state of slot {@code a1} for the turn {@code i[a2]}. */
    static RigOp selectSlice(Supplier<?> factory) {
        return (m, a, c) -> m.o[a[0]] = m.slice(a[1], m.i[a[2]], factory);
    }

    static final RigOp ARRAY_SIZE = (m, a, c) -> m.i[a[0]] = ((RigArray) m.o[a[1]]).size();

    static final RigOp ARRAY_CLEAR = (m, a, c) -> ((RigArray) m.o[a[0]]).clear();

    /** The element {@code i[a2]} of the array {@code o[a1]} into register {@code a0}; left as it was past the end. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static RigOp arrayLoad(RigType<?> element) {
        return switch (element.lane()) {
            case FLOAT ->
                (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[1]];
                    int at = m.i[a[2]];
                    if (at < array.size()) {
                        m.f[a[0]] = array.getFloat(at);
                    }
                };
            case INT ->
                (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[1]];
                    int at = m.i[a[2]];
                    if (at < array.size()) {
                        m.i[a[0]] = array.getInt(at);
                    }
                };
            case OBJECT -> {
                if (element.isImmutable()) {
                    yield (m, a, c) -> {
                        RigArray array = (RigArray) m.o[a[1]];
                        int at = m.i[a[2]];
                        if (at < array.size()) {
                            m.o[a[0]] = array.get(at);
                        }
                    };
                }
                RigType raw = element;
                yield (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[1]];
                    int at = m.i[a[2]];
                    if (at < array.size()) {
                        raw.copy(m.o[a[0]], array.get(at));
                    }
                };
            }
        };
    }

    /** Adds register {@code a1} to the end of the array {@code o[a0]}. */
    static RigOp arrayAdd(RigType<?> element) {
        return switch (element.lane()) {
            case FLOAT -> (m, a, c) -> ((RigArray) m.o[a[0]]).addFloat(m.f[a[1]]);
            case INT -> (m, a, c) -> ((RigArray) m.o[a[0]]).addInt(m.i[a[1]]);
            case OBJECT -> (m, a, c) -> ((RigArray) m.o[a[0]]).add(m.o[a[1]]);
        };
    }

    /** The variable {@code a0} into register {@code a1}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static RigOp variableGet(RigType<?> type) {
        return switch (type.lane()) {
            case FLOAT ->
                (m, a, c) -> m.f[a[1]] = ((RigVmHost) c).variableStore().getFloat(a[0]);
            case INT -> (m, a, c) -> m.i[a[1]] = ((RigVmHost) c).variableStore().getInt(a[0]);
            case OBJECT -> {
                if (type.isImmutable()) {
                    yield (m, a, c) ->
                            m.o[a[1]] = ((RigVmHost) c).variableStore().get(a[0]);
                }
                RigType raw = type;
                yield (m, a, c) ->
                        raw.copy(m.o[a[1]], ((RigVmHost) c).variableStore().get(a[0]));
            }
        };
    }

    /** Register {@code a1} into the variable {@code a0}. */
    static RigOp variableSet(RigType<?> type) {
        return switch (type.lane()) {
            case FLOAT -> (m, a, c) -> ((RigVmHost) c).variableStore().setFloat(a[0], m.f[a[1]]);
            case INT -> (m, a, c) -> ((RigVmHost) c).variableStore().setInt(a[0], m.i[a[1]]);
            case OBJECT -> (m, a, c) -> ((RigVmHost) c).variableStore().set(a[0], m.o[a[1]]);
        };
    }
}
