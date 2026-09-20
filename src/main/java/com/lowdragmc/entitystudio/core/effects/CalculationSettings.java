package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;

import java.util.List;

/**
 * <b>A calculation's class defaults</b> — Unreal's {@code UGameplayEffectCalculation} and
 * {@code UGameplayEffectExecutionCalculation} properties, as data (doc 33 §24).
 *
 * <h2>⚠️⚠️⚠️ Why these exist, and why the first cut did not have them</h2>
 *
 * <p>{@code es_calculation} shipped as a bare {@code GraphResource} — double-click, get a graph,
 * nothing else. That is <b>the same mistake M4's first ability was</b>, made again in the same
 * milestone and caught by the same person: Unreal's calculation classes have {@code EditDefaultsOnly}
 * properties shown in a Details panel beside the Blueprint, and a graph-only editor has nowhere to
 * put them. They are not decoration — one of them decides what the graph is allowed to read.
 *
 * <p>Verified against {@code UE_5.8} rather than remembered:
 *
 * <table border="1">
 *   <caption>Unreal's fields and where each one landed</caption>
 *   <tr><th>Unreal</th><th>On</th><th>Here</th></tr>
 *   <tr><td>{@code RelevantAttributesToCapture}</td><td>{@code UGameplayEffectCalculation}</td>
 *       <td>{@link #capture}</td></tr>
 *   <tr><td>{@code bRequiresPassedInTags}</td><td>{@code UGameplayEffectExecutionCalculation}</td>
 *       <td>{@link #requiresPassedInTags}</td></tr>
 *   <tr><td>{@code InvalidScopedModifierAttributes}</td><td>" (editor only)</td>
 *       <td>{@link #invalidScopedModifiers}</td></tr>
 *   <tr><td>{@code ValidTransientAggregatorIdentifiers}</td><td>" (editor only)</td>
 *       <td>{@link #transientNames}</td></tr>
 *   <tr><td>{@code bAllowNonNetAuthorityDependencyRegistration}</td>
 *       <td>{@code UGameplayModMagnitudeCalculation}</td><td><b>not here, on purpose</b> — see below</td></tr>
 * </table>
 *
 * <p>⚠️ <b>The one that is deliberately missing.</b> Unreal's flag gates <i>external modifier
 * dependency registration</i> — a magnitude calculation subscribing to an attribute-changed
 * multicast so it can re-evaluate itself off the authority. We have no such mechanism at all, so the
 * flag would gate nothing: a checkbox in a Details panel that does not change one line of behaviour
 * is worse than its absence, because it reads as a feature. It arrives with the dependency
 * machinery or not at all.
 *
 * @param capture               what the formula may read. ⚠️ See {@link #capture}.
 * @param requiresPassedInTags  whether the effect's passed-in tags reach the formula at all
 * @param invalidScopedModifiers attributes an effect may <b>not</b> scope-modify on this formula
 * @param transientNames        extra names offered as scoped "temporary variables"
 */
public record CalculationSettings(List<AttributeCapture> capture,
                                  boolean requiresPassedInTags,
                                  List<AttributeCapture> invalidScopedModifiers,
                                  GameplayTagContainer transientNames) {

    public static final CalculationSettings NONE =
            new CalculationSettings(List.of(), false, List.of(), GameplayTagContainer.EMPTY);

    public CalculationSettings {
        capture = capture == null ? List.of() : List.copyOf(capture);
        invalidScopedModifiers = invalidScopedModifiers == null
                ? List.of() : List.copyOf(invalidScopedModifiers);
        transientNames = transientNames == null ? GameplayTagContainer.EMPTY : transientNames;
    }

    public boolean isEmpty() {
        return capture.isEmpty() && !requiresPassedInTags
                && invalidScopedModifiers.isEmpty() && transientNames.isEmpty();
    }

    /**
     * Whether the formula is allowed to read this attribute.
     *
     * <p>⚠️⚠️ <b>An empty declaration allows everything, and that is a stated deviation.</b> In
     * Unreal an undeclared capture simply fails ({@code AttemptCalculateCapturedAttributeMagnitude}
     * returns false) and an empty list therefore means "this calculation reads nothing". Taking that
     * literally here would turn every formula written before this field existed into one that deals
     * zero damage — silently, because "the formula decided nothing" and "the formula was not allowed
     * to look" are the same reading from outside.
     *
     * <p>⇒ Empty means undeclared, and undeclared means unrestricted. Declare one attribute and the
     * list is enforced exactly as Unreal's is. The cost is that a formula gets the safety by opting
     * in; the alternative was a migration that breaks assets without saying so.
     */
    public boolean allows(AttributeCapture wanted) {
        if (capture.isEmpty() || wanted == null || wanted.isEmpty()) {
            return true;
        }
        for (AttributeCapture declared : capture) {
            if (declared.attribute().id().equals(wanted.attribute().id())
                    && declared.side() == wanted.side()) {
                return true;
            }
        }
        return false;
    }
}
