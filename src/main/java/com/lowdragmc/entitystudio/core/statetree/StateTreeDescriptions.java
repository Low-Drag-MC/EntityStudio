package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * The pieces nodes describe themselves with — Unreal's {@code StateTreeNodeDescriptionHelpers}
 * ({@code ue-builtin-nodes.md} §0.3): "Not", the comparison operators, true / false, "exactly", tags, tag containers and
 * queries cut short, a value or where it is bound from.
 */
public final class StateTreeDescriptions {

    private StateTreeDescriptions() {}

    /** Where {@code path} is bound from, or the value as {@code unbound} says it. */
    public static StateTreeText boundOr(
            StateTreeNodeBase.DescriptionContext context, String path, Supplier<StateTreeText> unbound) {
        StateTreeText bound = context.boundTo(path);
        return bound != null ? bound : unbound.get();
    }

    /** Unreal's {@code GetInvertText}: nothing, or "Not" subdued and a space (Unreal puts two). */
    public static StateTreeText invert(boolean invert) {
        return invert
                ? StateTreeText.join(
                        StateTreeText.translatable("es.state_tree.desc.not").subdued(), StateTreeText.literal(" "))
                : StateTreeText.EMPTY;
    }

    /** Unreal's {@code GetOperatorText}, subdued. */
    public static StateTreeText operator(ComparisonOperator operator) {
        String symbol =
                switch (operator) {
                    case LESS -> "<";
                    case LESS_OR_EQUAL -> "<=";
                    case EQUAL -> "==";
                    case NOT_EQUAL -> "!=";
                    case GREATER_OR_EQUAL -> ">=";
                    case GREATER -> ">";
                };
        return StateTreeText.literal(symbol).subdued();
    }

    /** Unreal's {@code GetBoolText}. */
    public static StateTreeText bool(boolean value) {
        return StateTreeText.translatable(value ? "es.state_tree.desc.true" : "es.state_tree.desc.false");
    }

    /** Unreal's {@code GetMathOperationText}: {@code (Left Operation Right)}, the operation subdued. */
    public static StateTreeText mathOperation(StateTreeText operation, StateTreeText left, StateTreeText right) {
        return StateTreeText.join(
                StateTreeText.literal("("),
                left,
                StateTreeText.literal(" "),
                operation.subdued(),
                StateTreeText.literal(" "),
                right,
                StateTreeText.literal(")"));
    }

    /** Unreal's {@code GetSingleParamFunctionText}: {@code Function(Input)}, the function subdued. */
    public static StateTreeText singleParamFunction(StateTreeText function, StateTreeText input) {
        return StateTreeText.join(function.subdued(), StateTreeText.literal("("), input, StateTreeText.literal(")"));
    }

    /** Unreal's {@code GetIntervalText}: {@code [Min, Max]}, the comma subdued. */
    public static StateTreeText interval(StateTreeText min, StateTreeText max) {
        return StateTreeText.join(
                StateTreeText.literal("["),
                min,
                StateTreeText.literal(",").subdued(),
                StateTreeText.literal(" "),
                max,
                StateTreeText.literal("]"));
    }

    /** Unreal's {@code GetExactMatchText}: nothing, or "exactly" subdued and a space. */
    public static StateTreeText exactly(boolean exact) {
        return exact
                ? StateTreeText.join(
                        StateTreeText.translatable("es.state_tree.desc.exactly").subdued(), StateTreeText.literal(" "))
                : StateTreeText.EMPTY;
    }

    /** A tag's name — Unreal's {@code ToString}, "None" for no tag. */
    public static StateTreeText tag(@Nullable GameplayTag tag) {
        return tag == null || !tag.isValid()
                ? StateTreeText.translatable("es.state_tree.desc.none")
                : StateTreeText.literal(tag.name());
    }

    /**
     * Unreal's {@code GetGameplayTagContainerAsText}: "Empty", or the tags joined by ", " until the text passes
     * {@code approxMaxLength}, then "..." — the ", " written before the test, so an overflow reads "A.B, ...".
     */
    public static StateTreeText tagContainer(@Nullable GameplayTagContainer container, int approxMaxLength) {
        if (container == null || container.isEmpty()) {
            return StateTreeText.translatable("es.state_tree.desc.empty");
        }
        StringBuilder out = new StringBuilder();
        for (GameplayTag tag : container.explicit()) {
            if (!out.isEmpty()) {
                out.append(", ");
            }
            if (out.length() + tag.name().length() > approxMaxLength) {
                if (out.isEmpty()) {
                    out.append(tag.name(), 0, Math.min(tag.name().length(), approxMaxLength));
                }
                out.append("...");
                break;
            }
            out.append(tag.name());
        }
        return StateTreeText.literal(out.toString());
    }

    /**
     * Unreal's {@code GetGameplayTagQueryAsText}: "Empty", or the query as written, cut at 120 characters with
     * "..." (Unreal ignores the length it is given and always cuts at 120).
     */
    public static StateTreeText tagQuery(@Nullable GameplayTagQuery query) {
        String text = query == null || query.isEmpty() ? "" : query.write();
        if (text.isEmpty()) {
            return StateTreeText.translatable("es.state_tree.desc.empty");
        }
        return StateTreeText.literal(text.length() > 120 ? text.substring(0, 120) + "..." : text);
    }
}
