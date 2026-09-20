package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.clip.ClipCurve;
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
 * @param curve       optional, {@link MagnitudeType#SCALABLE_FLOAT} only: {@code value × curve(level)}
 * @param capture     {@link MagnitudeType#ATTRIBUTE_BASED} only: whose attribute, read how and when
 * @param preAdd      {@link MagnitudeType#ATTRIBUTE_BASED} only: added <b>before</b> the coefficient
 * @param postAdd     {@link MagnitudeType#ATTRIBUTE_BASED} only: added after it
 * @param name        {@link MagnitudeType#SET_BY_CALLER}: the name the caller passes it under.
 *                    {@link MagnitudeType#CUSTOM}: which registered calculation
 */
public record EffectMagnitude(MagnitudeType type, float value, @Nullable ClipCurve curve,
                              AttributeCapture capture, float preAdd, float postAdd, String name) {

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
        name = name == null ? "" : name;
    }

    public static EffectMagnitude constant(float value) {
        return new EffectMagnitude(MagnitudeType.SCALABLE_FLOAT, value, null, null, 0f, 0f, "");
    }

    /** {@code value × curve(level)} — the flat number that scales with how strong the caster is. */
    public static EffectMagnitude scalable(float value, @Nullable ClipCurve curve) {
        return new EffectMagnitude(MagnitudeType.SCALABLE_FLOAT, value, curve, null, 0f, 0f, "");
    }

    /** {@code coefficient × (preAdd + captured) + postAdd}. */
    public static EffectMagnitude fromAttribute(float coefficient, AttributeCapture capture,
                                                float preAdd, float postAdd) {
        return new EffectMagnitude(MagnitudeType.ATTRIBUTE_BASED, coefficient, null,
                capture, preAdd, postAdd, "");
    }

    public static EffectMagnitude setByCaller(String name) {
        return new EffectMagnitude(MagnitudeType.SET_BY_CALLER, 0f, null, null, 0f, 0f, name);
    }

    public static EffectMagnitude custom(String calculationId) {
        return new EffectMagnitude(MagnitudeType.CUSTOM, 0f, null, null, 0f, 0f, calculationId);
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
     * @param level   the spec's level, for a scalable float's curve
     * @param source  the applier's attributes, or null
     * @param target  the receiver's attributes, or null
     * @param caller  what the caller set by name, or null
     * @return the computed magnitude; 0 for anything that cannot be worked out, said once by the caller
     */
    public float compute(int level,
                         @Nullable com.lowdragmc.entitystudio.core.attributes.AttributeContainer source,
                         @Nullable com.lowdragmc.entitystudio.core.attributes.AttributeContainer target,
                         @Nullable java.util.Map<String, Float> caller) {
        return switch (type) {
            case SCALABLE_FLOAT -> curve == null ? value : value * curve.valueAt(level);
            case ATTRIBUTE_BASED -> {
                var from = capture.side() == AttributeCapture.Side.SOURCE ? source : target;
                yield value * (preAdd + capture.read(from)) + postAdd;
            }
            case SET_BY_CALLER -> {
                Float set = caller == null ? null : caller.get(name);
                // ⚠️ Missing reads as 0 and says so once. Unreal logs an error and uses 0 too; the
                // alternative — refusing the whole effect — turns one unfilled name into "the
                // ability silently does nothing", which is harder to find than a zero.
                if (set == null) {
                    com.lowdragmc.entitystudio.core.util.WarnOnce.warn("set-by-caller-" + name,
                            "[es] nothing set the magnitude '%s' this effect asked for; using 0", name);
                    yield 0f;
                }
                yield set;
            }
            case CUSTOM -> CustomMagnitudes.compute(name, level, source, target, caller);
        };
    }
}
