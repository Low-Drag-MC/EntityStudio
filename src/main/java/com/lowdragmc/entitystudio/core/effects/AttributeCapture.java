package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * <b>Which body's attribute, read which way, and when</b> — Unreal's
 * {@code FGameplayEffectAttributeCaptureDefinition}.
 *
 * <p>Three questions, and each of them is a real design decision rather than a detail:
 *
 * <ul>
 *   <li><b>Whose</b> — {@link Side#SOURCE} is whoever applied the effect, {@link Side#TARGET} is
 *       whoever has it. "Damage scales with the attacker's attack power" and "…is reduced by the
 *       victim's armour" are the same mechanism pointed two ways.</li>
 *   <li><b>Which value</b> — see {@link Calculation}.</li>
 *   <li><b>⚠️⚠️ When</b> — {@link #snapshot}. Snapshotted means the number is read once, when the
 *       spec is <b>created</b>, and never again; not snapshotted means it is read every time the
 *       effect is evaluated. An arrow's damage is snapshotted at the bow (buffing the archer after
 *       it has left changes nothing); a poison's damage is not (curing the poisoner's rage should
 *       weaken the poison). Getting this backwards is a bug nobody sees until a buff expires.</li>
 * </ul>
 *
 * @param attribute  which attribute
 * @param side       whose
 * @param calculation which of its values
 * @param snapshot   read once at spec creation, or every evaluation
 */
public record AttributeCapture(AttributeRef attribute, Side side, Calculation calculation, boolean snapshot) {

    /** Whose attribute — Unreal's {@code EGameplayEffectAttributeCaptureSource}. */
    public enum Side {
        /** Whoever applied the effect. */
        SOURCE,
        /** Whoever has it. */
        TARGET;

        public static final Codec<Side> CODEC = Codec.STRING.xmap(Side::byName, Side::name);

        public static Side byName(String name) {
            return "SOURCE".equalsIgnoreCase(name) ? SOURCE : TARGET;
        }
    }

    /**
     * Which of an attribute's numbers — Unreal's {@code EAttributeBasedFloatCalculationType}
     * ({@code GameplayEffect.h:81}).
     *
     * <p>⚠️ Unreal's fourth value, {@code AttributeMagnitudeEvaluatedUpToChannel}, is not here:
     * evaluation channels ship switched off and doc 33 §4.2 keeps them out. Three is the whole set
     * that means anything without them.
     */
    public enum Calculation {
        /** The current value — base seen through every modifier. The ordinary one. */
        MAGNITUDE,
        /** The base alone, ignoring every buff. */
        BASE_VALUE,
        /** ⚠️ {@code current − base}: the buffs and nothing else. "Scales with how buffed you are". */
        BONUS_MAGNITUDE;

        public static final Codec<Calculation> CODEC =
                Codec.STRING.xmap(Calculation::byName, Calculation::name);

        public static Calculation byName(String name) {
            if (name != null) {
                for (Calculation value : values()) {
                    if (value.name().equalsIgnoreCase(name)) {
                        return value;
                    }
                }
            }
            return MAGNITUDE;
        }
    }

    public static final Codec<AttributeCapture> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            AttributeRef.CODEC.optionalFieldOf("attribute", AttributeRef.EMPTY).forGetter(AttributeCapture::attribute),
            Side.CODEC.optionalFieldOf("side", Side.TARGET).forGetter(AttributeCapture::side),
            Calculation.CODEC.optionalFieldOf("calculation", Calculation.MAGNITUDE)
                    .forGetter(AttributeCapture::calculation),
            Codec.BOOL.optionalFieldOf("snapshot", true).forGetter(AttributeCapture::snapshot)
    ).apply(instance, AttributeCapture::new));

    public AttributeCapture {
        attribute = attribute == null ? AttributeRef.EMPTY : attribute;
        side = side == null ? Side.TARGET : side;
        calculation = calculation == null ? Calculation.MAGNITUDE : calculation;
    }

    public static AttributeCapture of(String attributeId, Side side, boolean snapshot) {
        return new AttributeCapture(AttributeRef.of(attributeId), side, Calculation.MAGNITUDE, snapshot);
    }

    public boolean isEmpty() {
        return attribute.isEmpty();
    }

    /** The captured number, out of a container that has the attribute. */
    public float read(com.lowdragmc.entitystudio.core.attributes.AttributeContainer from) {
        if (from == null || attribute.isEmpty()) {
            return 0f;
        }
        String id = attribute.id();
        return switch (calculation) {
            case MAGNITUDE -> from.current(id);
            case BASE_VALUE -> from.base(id);
            case BONUS_MAGNITUDE -> from.current(id) - from.base(id);
        };
    }
}
