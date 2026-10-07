package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>How much</b> — Unreal's {@code FGameplayEffectModifierMagnitude} ({@code GameplayEffect.h:124}),
 * in its four forms.
 *
 * <p>One record with a {@link MagnitudeType} rather than four classes, because that is what an
 * inspector can draw: the type is a dropdown and the rows below it change. Unreal's is the same
 * shape for the same reason.
 *
 * <p>⚠️⚠️ <b>The curve is a {@link ClipCurve} over level, not a data table.</b> Unreal's
 * {@code FScalableFloat} points at a row of a {@code UCurveTable} — a second asset type, a row name
 * that must match, and the silent failure when it does not. We already have a curve type that an
 * author can draw, so a scalable float is a number and a curve, and "no curve" means "does not scale
 * with level" rather than "look for a table".
 *
 * @param type        which of the four
 * @param value       the constant, for {@link MagnitudeType#SCALABLE_FLOAT}; the coefficient for
 *                    {@link MagnitudeType#ATTRIBUTE_BASED}
 * @param curve       optional: {@code value × curve(level)} — the constant's level curve, or the coefficient's, which
 *                    is a scalable float in Unreal too ({@code FAttributeBasedFloat::Coefficient},
 *                    {@code GameplayEffect.h:152-154})
 * @param capture     {@link MagnitudeType#ATTRIBUTE_BASED} only: whose attribute, read how and when
 * @param preAdd      {@link MagnitudeType#ATTRIBUTE_BASED} only: added <b>before</b> the coefficient
 * @param preAddCurve optional, with it: {@code preAdd × preAddCurve(level)} — Unreal's
 *                    {@code PreMultiplyAdditiveValue}, a scalable float ({@code GameplayEffect.h:156-158})
 * @param postAdd     {@link MagnitudeType#ATTRIBUTE_BASED} only: added after it
 * @param postAddCurve optional, with it: {@code postAdd × postAddCurve(level)} — {@code PostMultiplyAdditiveValue}
 *                    ({@code GameplayEffect.h:160-162})
 * @param dataTag     {@link MagnitudeType#SET_BY_CALLER}: the tag the caller passes the number under — Unreal's
 *                    {@code FSetByCallerFloat.DataTag}, and the one an author picks
 * @param dataName    {@link MagnitudeType#SET_BY_CALLER}, read only when there is no tag: a plain name — Unreal's
 *                    {@code DataName}, which its editor shows and does not let anyone set; here only Java sets it
 * @param calculation {@link MagnitudeType#CUSTOM}: which registered calculation
 * @param attributeCurve optional, {@link MagnitudeType#ATTRIBUTE_BASED} only: the captured value is looked up in this
 *                    curve and what it gives is used instead — Unreal's {@code FAttributeBasedFloat::AttributeCurve}
 *                    ({@code GameplayEffect.h:168-170}, {@code GameplayEffect.cpp:1083-1088}): armour that turns into a
 *                    damage reduction with diminishing returns. Read before the pre-add and the coefficient
 */
public record EffectMagnitude(MagnitudeType type, float value, @Nullable ClipCurve curve,
                              AttributeCapture capture, float preAdd, @Nullable ClipCurve preAddCurve, float postAdd,
                              @Nullable ClipCurve postAddCurve, GameplayTag dataTag, String dataName, String calculation,
                              @Nullable ClipCurve attributeCurve) {

    /** A magnitude of nothing — what an unfilled row means. */
    public static final EffectMagnitude ZERO = constant(0f);

    /**
     * Whether this is <b>nothing at all</b>, by value rather than by identity.
     *
     * <p>⚠️⚠️⚠️ {@code EffectDef.isPeriodic()} used to ask {@code period != EffectMagnitude.ZERO},
     * which is a reference comparison on a record: <b>any other</b> {@code constant(0f)} — one a
     * codec read back, one a Java-built asset made — answered "this effect is periodic", and the
     * period then clamped to a millisecond and executed about a thousand times a second.
     *
     * <p>⚠️ A form whose value is only known at runtime ({@code SET_BY_CALLER},
     * {@code ATTRIBUTE_BASED}, {@code CUSTOM}) is <b>never</b> "nothing": its author declared a
     * period, and whether the number comes out zero is a question for the moment it is evaluated —
     * see {@code ActiveEffects.tick}, which says so out loud rather than spinning.
     */
    public boolean isNothing() {
        return type == MagnitudeType.SCALABLE_FLOAT && value == 0f && curve == null;
    }

    public EffectMagnitude {
        type = type == null ? MagnitudeType.SCALABLE_FLOAT : type;
        capture = capture == null
                ? new AttributeCapture(com.lowdragmc.entitystudio.core.attributes.AttributeRef.EMPTY,
                        AttributeCapture.Side.TARGET, AttributeCapture.Calculation.MAGNITUDE, true)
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
        return new EffectMagnitude(MagnitudeType.SCALABLE_FLOAT, value, curve, null, 0f, null, 0f, null, null, null,
                null, null);
    }

    /** {@code coefficient × (preAdd + captured) + postAdd}. */
    public static EffectMagnitude fromAttribute(float coefficient, AttributeCapture capture,
                                                float preAdd, float postAdd) {
        return new EffectMagnitude(MagnitudeType.ATTRIBUTE_BASED, coefficient, null,
                capture, preAdd, null, postAdd, null, null, null, null, null);
    }

    /** The number the caller passes under {@code dataTag} — Unreal's Set By Caller with a {@code DataTag}. */
    public static EffectMagnitude setByCaller(GameplayTag dataTag) {
        return new EffectMagnitude(MagnitudeType.SET_BY_CALLER, 0f, null, null, 0f, null, 0f, null, dataTag, null,
                null, null);
    }

    /** The same under a plain name — Unreal's {@code DataName}, which "the tag version should normally be used" over. */
    public static EffectMagnitude setByCallerName(String dataName) {
        return new EffectMagnitude(MagnitudeType.SET_BY_CALLER, 0f, null, null, 0f, null, 0f, null, null, dataName,
                null, null);
    }

    public static EffectMagnitude custom(String calculationId) {
        return new EffectMagnitude(MagnitudeType.CUSTOM, 0f, null, null, 0f, null, 0f, null, null, null,
                calculationId, null);
    }

    /** This magnitude worth {@code newValue} instead, everything else as it is. */
    public EffectMagnitude withValue(float newValue) {
        return new EffectMagnitude(type, newValue, curve, capture, preAdd, preAddCurve, postAdd, postAddCurve, dataTag,
                dataName, calculation, attributeCurve);
    }

    /** This magnitude with its captured value looked up in {@code lookup} — see {@link #attributeCurve}. */
    public EffectMagnitude withAttributeCurve(@Nullable ClipCurve lookup) {
        return new EffectMagnitude(type, value, curve, capture, preAdd, preAddCurve, postAdd, postAddCurve, dataTag,
                dataName, calculation, lookup);
    }

    /**
     * This attribute-based magnitude with its three numbers scaling with level — the coefficient's curve, the pre-add's
     * and the post-add's, as Unreal's three scalable floats do; null for one that does not.
     */
    public EffectMagnitude withLevelCurves(@Nullable ClipCurve coefficientCurve, @Nullable ClipCurve preAddLevels,
                                           @Nullable ClipCurve postAddLevels) {
        return new EffectMagnitude(type, value, coefficientCurve, capture, preAdd, preAddLevels, postAdd, postAddLevels,
                dataTag, dataName, calculation, attributeCurve);
    }

    /** {@code number × curve(level)}, or the number with no curve — a scalable float. */
    private static float atLevel(float number, @Nullable ClipCurve curve, int level) {
        return curve == null ? number : number * curve.valueAt(level);
    }

    /**
     * ⚠️ Whether this magnitude has to be re-read every time the effect is evaluated, rather than
     * once when the spec was made. Only a non-snapshotting attribute capture does — everything else
     * is decided at creation, which is what makes an instant effect's arithmetic a one-off.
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
    public float compute(int level,
                         @Nullable com.lowdragmc.entitystudio.core.attributes.AttributeContainer source,
                         @Nullable com.lowdragmc.entitystudio.core.attributes.AttributeContainer target,
                         @Nullable SetByCallerMagnitudes caller) {
        return switch (type) {
            case SCALABLE_FLOAT -> atLevel(value, curve, level);
            case ATTRIBUTE_BASED -> {
                var from = capture.side() == AttributeCapture.Side.SOURCE ? source : target;
                float read = capture.read(from);
                // looked up in the curve when there is one, before anything else (GameplayEffect.cpp:1083-1088); then
                // three scalable floats at the spec's level (:1090-1092)
                if (attributeCurve != null) {
                    read = attributeCurve.valueAt(read);
                }
                yield atLevel(value, curve, level) * (atLevel(preAdd, preAddCurve, level) + read)
                        + atLevel(postAdd, postAddCurve, level);
            }
            case SET_BY_CALLER -> {
                // the tag when there is one, the name otherwise — Unreal's order (GameplayEffect.cpp:1242-1250)
                String key = dataTag.isValid() ? dataTag.name() : dataName;
                Float set = caller == null ? null
                        : dataTag.isValid() ? caller.get(dataTag) : caller.getByName(dataName);
                // ⚠️ Missing reads as 0 and says so once. Unreal logs an error and uses 0 too; the
                // alternative — refusing the whole effect — turns one unfilled tag into "the
                // ability silently does nothing", which is harder to find than a zero.
                if (set == null) {
                    com.lowdragmc.entitystudio.core.util.WarnOnce.warn("set-by-caller-" + key,
                            "nothing set the magnitude '{}' this effect asked for; using 0", key);
                    yield 0f;
                }
                yield set;
            }
            case CUSTOM -> CustomMagnitudes.compute(calculation, level, source, target, caller);
        };
    }
}
