package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * <b>What a node says about itself in the editor</b> — Unreal's rich {@code FText} of {@code GetDescription}
 * ({@code ue-builtin-nodes.md} §0.3): parts said plainly, in bold (what the node does, Unreal's {@code <b>}) or subdued (its
 * structure, Unreal's {@code <s>}), each a literal or a translation key with arguments that the editor looks up. A node knows
 * nothing of the game's text, so it says this and the editor turns it into what is drawn.
 */
public final class StateTreeText {

    /** How a part is drawn. */
    public enum Style {
        PLAIN,
        /** Unreal's {@code <b>}: what the node does. */
        BOLD,
        /** Unreal's {@code <s>}: the words around the values. */
        SUBDUED
    }

    public static final StateTreeText EMPTY = new StateTreeText(null, null, new Object[0], List.of(), Style.PLAIN);

    @Nullable
    private final String literal;
    @Nullable
    private final String key;
    private final Object[] args;
    private final List<StateTreeText> parts;
    private final Style style;

    private StateTreeText(@Nullable String literal, @Nullable String key, Object[] args, List<StateTreeText> parts,
                          Style style) {
        this.literal = literal;
        this.key = key;
        this.args = args;
        this.parts = parts;
        this.style = style;
    }

    /** Words as they are — a value, a name. */
    public static StateTreeText literal(String text) {
        return new StateTreeText(text, null, new Object[0], List.of(), Style.PLAIN);
    }

    /**
     * Words the editor looks up by {@code key}, its {@code %s} filled with {@code args} in order: a {@code StateTreeText} as
     * it is, anything else as its text.
     */
    public static StateTreeText translatable(String key, Object... args) {
        return new StateTreeText(null, key, args.clone(), List.of(), Style.PLAIN);
    }

    /** The parts one after another. */
    public static StateTreeText join(StateTreeText... parts) {
        return join(Arrays.asList(parts));
    }

    public static StateTreeText join(List<StateTreeText> parts) {
        return new StateTreeText(null, null, new Object[0], List.copyOf(parts), Style.PLAIN);
    }

    public StateTreeText bold() {
        return new StateTreeText(literal, key, args, parts, Style.BOLD);
    }

    public StateTreeText subdued() {
        return new StateTreeText(literal, key, args, parts, Style.SUBDUED);
    }

    @Nullable
    public String literal() {
        return literal;
    }

    @Nullable
    public String key() {
        return key;
    }

    public Object[] args() {
        return args.clone();
    }

    public List<StateTreeText> parts() {
        return parts;
    }

    public Style style() {
        return style;
    }

    public boolean isEmpty() {
        if (literal != null) {
            return literal.isEmpty();
        }
        if (key != null) {
            return false;
        }
        for (StateTreeText part : parts) {
            if (!part.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /**
     * The words, looked up with {@code translate} (a key to its template, {@code %s} for each argument) — Unreal's plain
     * {@code Text} formatting, with no styles.
     */
    public String toPlainString(UnaryOperator<String> translate) {
        if (literal != null) {
            return literal;
        }
        if (key != null) {
            List<String> filled = new ArrayList<>();
            for (Object arg : args) {
                filled.add(arg instanceof StateTreeText text ? text.toPlainString(translate) : String.valueOf(arg));
            }
            String template = translate.apply(key);
            try {
                return String.format(Locale.ROOT, template, filled.toArray());
            } catch (java.util.IllegalFormatException e) {
                return template;
            }
        }
        StringBuilder out = new StringBuilder();
        for (StateTreeText part : parts) {
            out.append(part.toPlainString(translate));
        }
        return out.toString();
    }

    /**
     * Unreal's {@code FText::AsNumber} with {@code MinimumFractionalDigits} / {@code MaximumFractionalDigits}: rounded half to
     * even, digits grouped by thousands — the separators {@link Locale#ROOT}'s, where Unreal's follow the system's culture.
     */
    public static String number(double value, int minFractionDigits, int maxFractionDigits) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return String.valueOf(value);
        }
        DecimalFormat format = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setMinimumFractionDigits(minFractionDigits);
        format.setMaximumFractionDigits(maxFractionDigits);
        format.setRoundingMode(RoundingMode.HALF_EVEN);
        // through the decimal the number is written as, so 0.15f rounds as 0.15 rather than its binary neighbour
        return format.format(new BigDecimal(Double.toString(value)));
    }

    /** {@link #number(double, int, int)} with Unreal's defaults: no fraction digits at least, three at most. */
    public static String number(double value) {
        return number(value, 0, 3);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StateTreeText other && Objects.equals(literal, other.literal) && Objects.equals(key, other.key)
                && Arrays.equals(args, other.args) && parts.equals(other.parts) && style == other.style;
    }

    @Override
    public int hashCode() {
        return Objects.hash(literal, key, Arrays.hashCode(args), parts, style);
    }

    /** The keys as they are, their arguments in brackets — for logs and test messages. */
    @Override
    public String toString() {
        if (literal != null) {
            return literal;
        }
        if (key != null) {
            StringBuilder out = new StringBuilder(key);
            if (args.length > 0) {
                out.append('(');
                for (int i = 0; i < args.length; i++) {
                    out.append(i == 0 ? "" : ", ").append(args[i]);
                }
                out.append(')');
            }
            return out.toString();
        }
        StringBuilder out = new StringBuilder();
        for (StateTreeText part : parts) {
            out.append(part);
        }
        return out.toString();
    }
}
