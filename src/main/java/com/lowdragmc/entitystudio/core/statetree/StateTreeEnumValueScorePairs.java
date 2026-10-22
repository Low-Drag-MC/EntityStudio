package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A score for each value of an enum</b> — Unreal's {@code FStateTreeEnumValueScorePairs}
 * ({@code StateTreeCommonConsiderations.h:111-163}): what an Enum Input consideration scores its input by, the first pair
 * holding the input's value giving the score. Kept to the enum its input is bound to ({@link #initialize}): bound to another,
 * or to none, the pairs go.
 *
 * <p>A pair is keyed by the enum's constant itself, as {@link StateTreeAnyEnum} is (Unreal keys it by the number, with the
 * name beside it in the editor).
 */
@StateTreeStruct
public final class StateTreeEnumValueScorePairs {

    /** Unreal's {@code FStateTreeEnumValueScorePair}: a value and its score, 0 to 1. */
    @StateTreeStruct
    public static final class Pair {
        /** Unreal's {@code EnumValue} (and its {@code EnumName}, which the constant carries). */
        public StateTreeAnyEnum enumValue = new StateTreeAnyEnum();
        public float score;

        public Pair() {
        }

        public Pair(StateTreeAnyEnum enumValue, float score) {
            this.enumValue = enumValue;
            this.score = score;
        }

        public static Pair of(@Nullable Enum<?> value, float score) {
            return new Pair(StateTreeAnyEnum.of(value), score);
        }

        /** Unreal's {@code ==}: the same value and score. */
        public boolean isSame(Pair other) {
            return enumValue.equals(other.enumValue) && score == other.score;
        }
    }

    /** Unreal's {@code Enum}: what the pairs are values of, or null. */
    @Nullable
    private Class<? extends Enum<?>> enumType;
    /** The enum a file named that this build has not got ({@link #enumType} is null), written back as it was. */
    @Nullable
    private String unresolvedEnum;
    /** Unreal's {@code Data}, shown as "EnumValueScorePairs". */
    public final List<Pair> data = new ArrayList<>();

    public StateTreeEnumValueScorePairs() {
    }

    /**
     * The pairs of the enum named {@code enumName} (a class name; none for empty) — as read from a file, so an enum this build
     * has not got is kept to be written back.
     */
    @SuppressWarnings("unchecked")
    public static StateTreeEnumValueScorePairs of(String enumName, List<Pair> pairs) {
        StateTreeEnumValueScorePairs read = new StateTreeEnumValueScorePairs();
        if (enumName != null && !enumName.isEmpty()) {
            try {
                Class<?> type = Class.forName(enumName, false, StateTreeEnumValueScorePairs.class.getClassLoader());
                if (type.isEnum()) {
                    read.enumType = (Class<? extends Enum<?>>) type;
                }
            } catch (ClassNotFoundException | LinkageError ignored) {
                // an enum this build does not have
            }
            if (read.enumType == null) {
                read.unresolvedEnum = enumName;
            }
        }
        read.data.addAll(pairs);
        return read;
    }

    /** The enum the pairs are values of, or null. */
    @Nullable
    public Class<? extends Enum<?>> enumType() {
        return enumType;
    }

    /** As saved: the enum's class name, or what a file said that could not be read, or empty for none. */
    public String enumName() {
        if (enumType != null) {
            return enumType.getName();
        }
        return unresolvedEnum == null ? "" : unresolvedEnum;
    }

    /**
     * Unreal's {@code Initialize} ({@code StateTreeCommonConsiderations.h:150-160}): kept to {@code newEnum} — the pairs
     * emptied when it is another enum, or none.
     */
    public void initialize(@Nullable Class<? extends Enum<?>> newEnum) {
        if (enumType != newEnum || newEnum == null) {
            data.clear();
        }
        enumType = newEnum;
        unresolvedEnum = null;
    }

    /**
     * A new pair as Unreal's array adds one ({@code EnumValue} 0, score 0): the enum's first constant — the value 0 of an
     * Unreal enum numbered from 0 — or none with no enum.
     */
    public Pair newPair() {
        Enum<?>[] constants = enumType == null ? null : enumType.getEnumConstants();
        return Pair.of(constants == null || constants.length == 0 ? null : constants[0], 0.0f);
    }
}
