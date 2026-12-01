package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.ArrayList;
import java.util.List;

/**
 * A calculation's class defaults — Unreal's {@code UGameplayEffectCalculation} and
 * {@code UGameplayEffectExecutionCalculation} {@code EditDefaultsOnly} properties, shown in a Details panel beside the
 * graph, as data (doc 33 §24). One of them decides what the graph is allowed to read.
 *
 * <p>Verified against {@code UE_5.8}:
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
 *       <td>{@code UGameplayModMagnitudeCalculation}</td><td>not here, on purpose — see below</td></tr>
 * </table>
 *
 * <p>Deliberately missing: Unreal's flag gates external modifier dependency registration — a magnitude calculation
 * subscribing to an attribute-changed multicast so it can re-evaluate itself off the authority. We have no such
 * mechanism, so the flag would gate nothing; it arrives with that machinery or not at all.
 *
 * <p>The two attribute lists hold an attribute and a side and nothing else: a capture's value kind and snapshot are
 * dropped on the way in. Both lists only name attributes; how a formula reads one (current, base or bonus, snapshot
 * or live) is set where it reads it, on its Capture Attribute node. In Unreal the declaration's snapshot also picks
 * which capture the execution reads; here the node carries both, so a second copy on the declaration did nothing.
 * {@link #invalidScopedModifiers} drops the side too, kept at its default: it refuses an attribute on either side.
 *
 * @param capture               what the formula may read — see {@link #allows}
 * @param requiresPassedInTags  whether the effect's passed-in tags reach the formula at all
 * @param invalidScopedModifiers attributes an effect may not scope-modify on this formula
 * @param transientNames        extra names offered as scoped "temporary variables"
 */
public record CalculationSettings(
        List<AttributeCapture> capture,
        boolean requiresPassedInTags,
        List<AttributeCapture> invalidScopedModifiers,
        GameplayTagContainer transientNames) {

    public static final CalculationSettings NONE =
            new CalculationSettings(List.of(), false, List.of(), GameplayTagContainer.EMPTY);

    public CalculationSettings {
        capture = attributesOnly(capture, true);
        invalidScopedModifiers = attributesOnly(invalidScopedModifiers, false);
        transientNames = transientNames == null ? GameplayTagContainer.EMPTY : transientNames;
    }

    /** An attribute and a side, with the value kind and snapshot every declaration ignores at their defaults. */
    public static AttributeCapture declaration(AttributeRef attribute, AttributeCapture.Side side) {
        return new AttributeCapture(attribute, side, AttributeCapture.Calculation.MAGNITUDE, false);
    }

    private static List<AttributeCapture> attributesOnly(List<AttributeCapture> captures, boolean keepSide) {
        if (captures == null) {
            return List.of();
        }
        List<AttributeCapture> out = new ArrayList<>(captures.size());
        for (AttributeCapture capture : captures) {
            out.add(declaration(capture.attribute(), keepSide ? capture.side() : AttributeCapture.Side.TARGET));
        }
        return List.copyOf(out);
    }

    public boolean isEmpty() {
        return capture.isEmpty()
                && !requiresPassedInTags
                && invalidScopedModifiers.isEmpty()
                && transientNames.isEmpty();
    }

    /**
     * Whether the formula is allowed to read this attribute.
     *
     * <p>A deviation: an empty declaration allows everything. In Unreal an undeclared capture fails
     * ({@code AttemptCalculateCapturedAttributeMagnitude} returns false), so an empty list means "reads nothing";
     * here that would silently zero every formula that declares nothing. Declare one attribute and the list is
     * enforced exactly as Unreal's is.
     */
    public boolean allows(AttributeCapture wanted) {
        if (capture.isEmpty() || wanted == null || wanted.isEmpty()) {
            return true;
        }
        for (AttributeCapture declared : capture) {
            if (declared.attribute().id().equals(wanted.attribute().id()) && declared.side() == wanted.side()) {
                return true;
            }
        }
        return false;
    }
}
