package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import org.jetbrains.annotations.Nullable;

/**
 * How much — Unreal's {@code FGameplayEffectModifierMagnitude}, in its four forms: one record with a
 * {@link MagnitudeType}, so an inspector draws the type as a dropdown and the rows below it change.
 *
 * <p>The curve is a {@link ClipCurve} over level, not a data table: Unreal's {@code FScalableFloat} points at a row of
 * a {@code UCurveTable}; here a scalable float is a number and a curve, and "no curve" means "does not scale with
 * level".
 *
 * @param type        which of the four
 * @param value       the constant, for {@link MagnitudeType#SCALABLE_FLOAT}; the coefficient for
 *                    {@link MagnitudeType#ATTRIBUTE_BASED}; and, ours, for {@link MagnitudeType#SET_BY_CALLER}, what the
 *                    caller's number is multiplied by — 1 as it came, -1 to take it off: a cost reads
 *                    {@code data.cost}, a positive amount, and takes it away (es-builtin-res sheet). Unreal's
 *                    {@code FSetByCallerFloat} has none, so a project there passes negative numbers
 * @param curve       optional: {@code value × curve(level)} — the constant's level curve, or the coefficient's, which
 *                    is a scalable float in Unreal too ({@code FAttributeBasedFloat::Coefficient})
 * @param capture     {@link MagnitudeType#ATTRIBUTE_BASED} only: whose attribute, read how and when
 * @param preAdd      {@link MagnitudeType#ATTRIBUTE_BASED} only: added before the coefficient
 * @param preAddCurve optional, with it: {@code preAdd × preAddCurve(level)} — Unreal's
 *                    {@code PreMultiplyAdditiveValue}, a scalable float
 * @param postAdd     {@link MagnitudeType#ATTRIBUTE_BASED} only: added after it
 * @param postAddCurve optional, with it: {@code postAdd × postAddCurve(level)} — {@code PostMultiplyAdditiveValue}
 * @param dataTag     {@link MagnitudeType#SET_BY_CALLER}: the tag the caller passes the number under — Unreal's
 *                    {@code FSetByCallerFloat.DataTag}, and the one an author picks
 * @param dataName    {@link MagnitudeType#SET_BY_CALLER}, read only when there is no tag: a plain name — Unreal's
 *                    {@code DataName}, which its editor shows and does not let anyone set; here only Java sets it
 * @param calculation {@link MagnitudeType#CUSTOM}: which registered calculation
 * @param attributeCurve optional, {@link MagnitudeType#ATTRIBUTE_BASED} only: the captured value is looked up in this
 *                    curve and what it gives is used instead — Unreal's {@code FAttributeBasedFloat::AttributeCurve}:
 *                    armour that turns into a damage reduction with diminishing returns. Read before the pre-add and
 *                    the coefficient
 * @param whenUnset   ours, {@link MagnitudeType#SET_BY_CALLER} only: the number read when nobody passed one, before
 *                    the coefficient — NaN for none, which reads 0 and says so once, as Unreal does. What lets a
 *                    built-in stun be applied with no duration and still last a second (es-builtin-res sheet)
 */
public record EffectMagnitude(
        MagnitudeType type,
        float value,
        @Nullable ClipCurve curve,
        AttributeCapture capture,
        float preAdd,
        @Nullable ClipCurve preAddCurve,
        float postAdd,
        @Nullable ClipCurve postAddCurve,
        GameplayTag dataTag,
        String dataName,
        String calculation,
        @Nullable ClipCurve attributeCurve,
        float whenUnset) {

    /** A magnitude of nothing — what an unfilled row means. */
    public static final EffectMagnitude ZERO = constant(0f);

    /**
     * Whether this is nothing at all, by value rather than by identity: {@code == EffectMagnitude.ZERO} is a reference
     * comparison that misses any other {@code constant(0f)}, such as one a codec read back.
     *
     * <p>A form whose value is only known at runtime ({@code SET_BY_CALLER}, {@code ATTRIBUTE_BASED}, {@code CUSTOM})
     * is never "nothing": its author declared a period, and whether it comes out zero is for the moment it is
     * evaluated — see {@code ActiveEffects.tickPeriod}.
     */
    public boolean isNothing() {
        return type == MagnitudeType.SCALABLE_FLOAT && value == 0f && curve == null;
    }

    public EffectMagnitude {
        type = type == null ? MagnitudeType.SCALABLE_FLOAT : type;
        // a capture of no attribute is the default whatever its side and snapshot say: the file does not keep them,
        // and a magnitude that read back as another would make the same effect two (ActiveEffects.findStack)
        capture = capture == null || capture.isEmpty()
                ? new AttributeCapture(
                        AttributeRef.EMPTY, AttributeCapture.Side.TARGET, AttributeCapture.Calculation.MAGNITUDE, true)
                : capture;
        dataTag = dataTag == null ? GameplayTag.NONE : dataTag;
        dataName = dataName == null ? "" : dataName;
        calculation = calculation == null ? "" : calculation;
    }

    public static EffectMagnitude constant(float value) {
        return scalable(value, null);
    }

    /** {@code value × curve(level)} — the flat number that scales with how strong the caster is. */
    public static EffectMagnitude scalable(float value, @Nullable ClipCurve curve) {
        return new EffectMagnitude(
                MagnitudeType.SCALABLE_FLOAT, value, curve, null, 0f, null, 0f, null, null, null, null, null, NO_VALUE);
    }

    /** {@link #whenUnset}'s "none". */
    public static final float NO_VALUE = Float.NaN;

    /** {@code coefficient × (preAdd + captured) + postAdd}. */
    public static EffectMagnitude fromAttribute(
            float coefficient, AttributeCapture capture, float preAdd, float postAdd) {
        return new EffectMagnitude(
                MagnitudeType.ATTRIBUTE_BASED,
                coefficient,
                null,
                capture,
                preAdd,
                null,
                postAdd,
                null,
                null,
                null,
                null,
                null,
                NO_VALUE);
    }

    /** The number the caller passes under {@code dataTag} — Unreal's Set By Caller with a {@code DataTag}. */
    public static EffectMagnitude setByCaller(GameplayTag dataTag) {
        return setByCaller(dataTag, 1f);
    }

    /** The same, times {@code coefficient} — -1 to take the number off (ours, see {@code value}). */
    public static EffectMagnitude setByCaller(GameplayTag dataTag, float coefficient) {
        return new EffectMagnitude(
                MagnitudeType.SET_BY_CALLER,
                coefficient,
                null,
                null,
                0f,
                null,
                0f,
                null,
                dataTag,
                null,
                null,
                null,
                NO_VALUE);
    }

    /** The same under a plain name — Unreal's {@code DataName}, which "the tag version should normally be used" over. */
    public static EffectMagnitude setByCallerName(String dataName) {
        return new EffectMagnitude(
                MagnitudeType.SET_BY_CALLER, 1f, null, null, 0f, null, 0f, null, null, dataName, null, null, NO_VALUE);
    }

    public static EffectMagnitude custom(String calculationId) {
        return new EffectMagnitude(
                MagnitudeType.CUSTOM, 0f, null, null, 0f, null, 0f, null, null, null, calculationId, null, NO_VALUE);
    }

    /** Whether a set-by-caller magnitude has a number to read when nobody passed one — see {@link #whenUnset}. */
    public boolean hasWhenUnset() {
        return !Float.isNaN(whenUnset);
    }

    /** This magnitude reading {@code fallback} when nobody passed a number — NaN for none; see {@link #whenUnset}. */
    public EffectMagnitude withWhenUnset(float fallback) {
        return new EffectMagnitude(
                type,
                value,
                curve,
                capture,
                preAdd,
                preAddCurve,
                postAdd,
                postAddCurve,
                dataTag,
                dataName,
                calculation,
                attributeCurve,
                fallback);
    }

    /** This magnitude worth {@code newValue} instead, everything else as it is. */
    public EffectMagnitude withValue(float newValue) {
        return new EffectMagnitude(
                type,
                newValue,
                curve,
                capture,
                preAdd,
                preAddCurve,
                postAdd,
                postAddCurve,
                dataTag,
                dataName,
                calculation,
                attributeCurve,
                whenUnset);
    }

    /** This magnitude with its captured value looked up in {@code lookup} — see {@link #attributeCurve}. */
    public EffectMagnitude withAttributeCurve(@Nullable ClipCurve lookup) {
        return new EffectMagnitude(
                type,
                value,
                curve,
                capture,
                preAdd,
                preAddCurve,
                postAdd,
                postAddCurve,
                dataTag,
                dataName,
                calculation,
                lookup,
                whenUnset);
    }

    /**
     * This attribute-based magnitude with its three numbers scaling with level — the coefficient's curve, the pre-add's
     * and the post-add's, as Unreal's three scalable floats do; null for one that does not.
     */
    public EffectMagnitude withLevelCurves(
            @Nullable ClipCurve coefficientCurve, @Nullable ClipCurve preAddLevels, @Nullable ClipCurve postAddLevels) {
        return new EffectMagnitude(
                type,
                value,
                coefficientCurve,
                capture,
                preAdd,
                preAddLevels,
                postAdd,
                postAddLevels,
                dataTag,
                dataName,
                calculation,
                attributeCurve,
                whenUnset);
    }

    /** {@code number × curve(level)}, or the number with no curve — a scalable float. */
    private static float atLevel(float number, @Nullable ClipCurve curve, int level) {
        return curve == null ? number : number * curve.valueAt(level);
    }

    /**
     * Whether this magnitude has to be re-read every time the effect is evaluated, rather than once when the spec was
     * made — only a non-snapshotting attribute capture does.
     */
    public boolean readsLive() {
        return type == MagnitudeType.ATTRIBUTE_BASED && !capture.snapshot();
    }

    /**
     * The number.
     *
     * @param level   the spec's level, for every level curve it has — a scalable float's, or an attribute-based
     *                magnitude's coefficient, pre-add and post-add
     * @param source  the applier's attributes, or null
     * @param target  the receiver's attributes, or null
     * @param caller  what the caller set, or null
     * @return the computed magnitude; 0 for anything that cannot be worked out, said once by the caller
     */
    public float compute(
            int level,
            @Nullable AttributeContainer source,
            @Nullable AttributeContainer target,
            @Nullable SetByCallerMagnitudes caller) {
        return switch (type) {
            case SCALABLE_FLOAT -> atLevel(value, curve, level);
            case ATTRIBUTE_BASED -> {
                var from = capture.side() == AttributeCapture.Side.SOURCE ? source : target;
                float read = capture.read(from);
                // looked up in the curve when there is one, before anything else; then three scalable floats at the
                // spec's level — Unreal's FAttributeBasedFloat::CalculateMagnitude
                if (attributeCurve != null) {
                    read = attributeCurve.valueAt(read);
                }
                yield atLevel(value, curve, level) * (atLevel(preAdd, preAddCurve, level) + read)
                        + atLevel(postAdd, postAddCurve, level);
            }
            case SET_BY_CALLER -> {
                // the tag when there is one, the name otherwise — Unreal's order (AttemptCalculateMagnitude)
                String key = dataTag.isValid() ? dataTag.name() : dataName;
                Float set =
                        caller == null ? null : dataTag.isValid() ? caller.get(dataTag) : caller.getByName(dataName);
                if (set == null && hasWhenUnset()) {
                    yield whenUnset * value;
                }
                // missing reads as 0 and says so once, as Unreal logs an error and uses 0
                if (set == null) {
                    WarnOnce.warn(
                            "set-by-caller-" + key,
                            "nothing set the magnitude '{}' this effect asked for; using 0",
                            key);
                    yield 0f;
                }
                // ours: times the coefficient, so a positive amount can be taken off
                yield set * value;
            }
            case CUSTOM -> CustomMagnitudes.compute(calculation, level, source, target, caller);
        };
    }
}
