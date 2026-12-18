package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.ConditionalEffect;
import com.lowdragmc.entitystudio.core.effects.EffectComponent;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
import com.lowdragmc.entitystudio.core.effects.ExecutionDef;
import com.lowdragmc.entitystudio.core.effects.MagnitudeType;
import com.lowdragmc.entitystudio.core.effects.PeriodInhibitionPolicy;
import com.lowdragmc.entitystudio.core.effects.ScopedModifier;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * NBT form of an {@link EffectDef} — the {@code data} of an {@code es_effect} asset file.
 *
 * <p>Every enum is written by name, never by ordinal: Unreal writes ordinals and is stuck with {@code Override = 3} in
 * the middle of its multiply operators after a reorder.
 *
 * <p>Defaults are omitted, so a diff of an asset shows what an author actually set.
 */
public final class EffectCodec {

    public static final String TYPE = "es_effect";

    private EffectCodec() {}

    // ---- the whole effect -------------------------------------------------------------------

    public static CompoundTag write(EffectDef effect) {
        CompoundTag tag = new CompoundTag();
        if (effect.duration() != EffectDuration.INSTANT) {
            tag.putString("duration", effect.duration().name());
        }
        if (effect.duration() == EffectDuration.HAS_DURATION) {
            tag.put("durationMagnitude", writeMagnitude(effect.durationMagnitude()));
            if (!effect.maxDurationMagnitude().isNothing()) {
                tag.put("maxDurationMagnitude", writeMagnitude(effect.maxDurationMagnitude()));
            }
        }
        // by value (isNothing), not by reference: a zero period read back from a file is not the ZERO instance
        if (!effect.period().isNothing()) {
            tag.put("period", writeMagnitude(effect.period()));
            if (effect.executeOnApplication()) {
                tag.putBoolean("executeOnApplication", true);
            }
            if (effect.periodInhibitionPolicy() != PeriodInhibitionPolicy.NEVER_RESET) {
                tag.putString(
                        "periodInhibitionPolicy",
                        effect.periodInhibitionPolicy().name());
            }
        }
        if (!effect.modifiers().isEmpty()) {
            ListTag modifiers = new ListTag();
            for (EffectModifier modifier : effect.modifiers()) {
                modifiers.add(writeModifier(modifier));
            }
            tag.put("modifiers", modifiers);
        }
        if (!effect.executions().isEmpty()) {
            ListTag executions = new ListTag();
            for (ExecutionDef execution : effect.executions()) {
                executions.add(writeExecution(execution));
            }
            tag.put("executions", executions);
        }
        if (!effect.components().isEmpty()) {
            ListTag components = new ListTag();
            for (EffectComponent component : effect.components()) {
                CompoundTag written = writeComponent(component);
                if (written != null) {
                    components.add(written);
                }
            }
            tag.put("components", components);
        }
        if (effect.stacking() != Stacking.Type.NONE) {
            CompoundTag stacking = new CompoundTag();
            stacking.putString("type", effect.stacking().name());
            stacking.putInt("limit", effect.stackLimit());
            stacking.putString("duration", effect.stackDuration().name());
            stacking.putString("period", effect.stackPeriod().name());
            stacking.putString("expiration", effect.stackExpiration().name());
            if (!effect.overflowEffects().isEmpty()) {
                stacking.put("overflow", strings(effect.overflowEffects()));
            }
            if (effect.denyOverflowApplication()) {
                stacking.putBoolean("denyOverflow", true);
            }
            if (effect.clearStackOnOverflow()) {
                stacking.putBoolean("clearStackOnOverflow", true);
            }
            // written only when off: on is the default
            if (!effect.factorInStackCount()) {
                stacking.putBoolean("factorInStackCount", false);
            }
            tag.put("stacking", stacking);
        }
        if (!effect.cues().isEmpty()) {
            ListTag cues = new ListTag();
            for (EffectCue cue : effect.cues()) {
                CompoundTag each = new CompoundTag();
                each.put("tags", writeTags(cue.tags()));
                if (!cue.magnitudeAttribute().isEmpty()) {
                    each.putString(
                            "magnitudeAttribute", cue.magnitudeAttribute().id());
                }
                if (cue.minLevel() != 0f) {
                    each.putFloat("minLevel", cue.minLevel());
                }
                if (cue.maxLevel() != 0f) {
                    each.putFloat("maxLevel", cue.maxLevel());
                }
                if (cue.atHit()) {
                    each.putBoolean("atHit", true);
                }
                cues.add(each);
            }
            tag.put("cues", cues);
        }
        // written only when off, as factorInStackCount is
        if (!effect.requireModifierSuccessToTriggerCues()) {
            tag.putBoolean("requireModifierSuccessToTriggerCues", false);
        }
        if (effect.suppressStackingCues()) {
            tag.putBoolean("suppressStackingCues", true);
        }
        return tag;
    }

    /** @param id the asset's own name, which is not in the payload — the file is the identity */
    public static EffectDef read(String id, CompoundTag tag) {
        EffectDuration duration =
                tag.contains("duration") ? EffectDuration.byName(tag.getString("duration")) : EffectDuration.INSTANT;
        EffectDef.Builder builder = EffectDef.builder(id).duration(duration);
        if (tag.contains("durationMagnitude")) {
            builder.lasting(readMagnitude(tag.getCompound("durationMagnitude")));
            builder.duration(duration);
        }
        if (tag.contains("maxDurationMagnitude")) {
            builder.maxDuration(readMagnitude(tag.getCompound("maxDurationMagnitude")));
        }
        if (tag.contains("period")) {
            builder.every(readMagnitude(tag.getCompound("period")), tag.getBoolean("executeOnApplication"));
            builder.periodInhibitionPolicy(PeriodInhibitionPolicy.byName(tag.getString("periodInhibitionPolicy")));
        }

        List<EffectModifier> modifiers = new ArrayList<>();
        ListTag modifiersTag = tag.getList("modifiers", Tag.TAG_COMPOUND);
        for (int i = 0; i < modifiersTag.size(); i++) {
            modifiers.add(readModifier(modifiersTag.getCompound(i)));
        }
        builder.modifiers(modifiers);

        ListTag executionsTag = tag.getList("executions", Tag.TAG_COMPOUND);
        for (int i = 0; i < executionsTag.size(); i++) {
            builder.execution(readExecution(executionsTag.getCompound(i)));
        }

        ListTag componentsTag = tag.getList("components", Tag.TAG_COMPOUND);
        for (int i = 0; i < componentsTag.size(); i++) {
            EffectComponent component = readComponent(componentsTag.getCompound(i));
            if (component != null) {
                builder.component(component);
            }
        }

        if (tag.contains("stacking")) {
            CompoundTag stacking = tag.getCompound("stacking");
            builder.stacking(Stacking.Type.byName(stacking.getString("type")), stacking.getInt("limit"));
            builder.stackPolicies(
                    Stacking.DurationPolicy.byName(stacking.getString("duration")),
                    Stacking.PeriodPolicy.byName(stacking.getString("period")),
                    Stacking.ExpirationPolicy.byName(stacking.getString("expiration")));
            builder.overflow(readStrings(stacking, "overflow"), stacking.getBoolean("denyOverflow"))
                    .clearStackOnOverflow(stacking.getBoolean("clearStackOnOverflow"));
            builder.factorInStackCount(
                    !stacking.contains("factorInStackCount") || stacking.getBoolean("factorInStackCount"));
        }

        ListTag cuesTag = tag.getList("cues", Tag.TAG_COMPOUND);
        for (int i = 0; i < cuesTag.size(); i++) {
            CompoundTag each = cuesTag.getCompound(i);
            builder.cue(new EffectCue(
                    readTags(each, "tags"),
                    AttributeRef.of(each.getString("magnitudeAttribute")),
                    each.getFloat("minLevel"),
                    each.getFloat("maxLevel"),
                    // missing on everything saved before the switch, which played on the body
                    each.getBoolean("atHit")));
        }
        builder.requireModifierSuccessToTriggerCues(!tag.contains("requireModifierSuccessToTriggerCues")
                || tag.getBoolean("requireModifierSuccessToTriggerCues"));
        builder.suppressStackingCues(tag.getBoolean("suppressStackingCues"));
        return builder.build();
    }

    // ---- a modifier -------------------------------------------------------------------------

    private static CompoundTag writeModifier(EffectModifier modifier) {
        CompoundTag each = new CompoundTag();
        each.putString("attribute", modifier.attribute().id());
        if (modifier.op() != ModOp.ADD_BASE) {
            each.putString("op", modifier.op().name());
        }
        each.put("magnitude", writeMagnitude(modifier.magnitude()));
        if (!modifier.sourceTags().isEmpty()) {
            each.put("sourceTags", writeTags(modifier.sourceTags()));
        }
        if (!modifier.targetTags().isEmpty()) {
            each.put("targetTags", writeTags(modifier.targetTags()));
        }
        return each;
    }

    private static EffectModifier readModifier(CompoundTag each) {
        return new EffectModifier(
                AttributeRef.of(each.getString("attribute")),
                each.contains("op") ? ModOp.byName(each.getString("op")) : ModOp.ADD_BASE,
                readMagnitude(each.getCompound("magnitude")),
                readTags(each, "sourceTags"),
                readTags(each, "targetTags"));
    }

    // ---- an execution -----------------------------------------------------------------------

    private static CompoundTag writeExecution(ExecutionDef execution) {
        CompoundTag each = new CompoundTag();
        if (execution.hasCalculation()) {
            each.putString("calculation", execution.calculation());
        }
        if (!execution.passedInTags().isEmpty()) {
            each.put("passedInTags", writeTags(execution.passedInTags()));
        }
        if (!execution.scopedModifiers().isEmpty()) {
            ListTag scoped = new ListTag();
            for (ScopedModifier modifier : execution.scopedModifiers()) {
                CompoundTag row = new CompoundTag();
                if (modifier.isTransient()) {
                    row.putString("transient", modifier.transientName());
                } else {
                    row.put("capture", writeCapture(modifier.capture()));
                }
                if (modifier.op() != ModOp.ADD_BASE) {
                    row.putString("op", modifier.op().name());
                }
                row.put("magnitude", writeMagnitude(modifier.magnitude()));
                scoped.add(row);
            }
            each.put("scoped", scoped);
        }
        if (!execution.conditionalEffects().isEmpty()) {
            each.put("conditional", writeConditionals(execution.conditionalEffects()));
        }
        return each;
    }

    /** Conditional effects, an execution's or an Additional Effects component's — the removal policy only when set. */
    private static ListTag writeConditionals(List<ConditionalEffect> effects) {
        ListTag list = new ListTag();
        for (ConditionalEffect effect : effects) {
            CompoundTag row = new CompoundTag();
            row.putString("effect", effect.effect());
            if (!effect.requiredSourceTags().isEmpty()) {
                row.put("requiredSourceTags", writeTags(effect.requiredSourceTags()));
            }
            if (effect.removedWithItsApplier()) {
                row.putString("removalPolicy", effect.removalPolicy().name());
                row.putInt("stackCountToRemove", effect.stackCountToRemove());
            }
            list.add(row);
        }
        return list;
    }

    private static List<ConditionalEffect> readConditionals(CompoundTag tag, String key) {
        List<ConditionalEffect> conditional = new ArrayList<>();
        ListTag list = tag.getList(key, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag row = list.getCompound(i);
            conditional.add(new ConditionalEffect(
                    row.getString("effect"),
                    readTags(row, "requiredSourceTags"),
                    conditionalRemovalPolicy(row.getString("removalPolicy")),
                    row.contains("stackCountToRemove") ? row.getInt("stackCountToRemove") : -1));
        }
        return conditional;
    }

    private static ExecutionDef readExecution(CompoundTag each) {
        List<ScopedModifier> scoped = new ArrayList<>();
        ListTag scopedTag = each.getList("scoped", Tag.TAG_COMPOUND);
        for (int i = 0; i < scopedTag.size(); i++) {
            CompoundTag row = scopedTag.getCompound(i);
            scoped.add(new ScopedModifier(
                    row.contains("capture") ? readCapture(row.getCompound("capture")) : AttributeCapture.EMPTY,
                    row.getString("transient"),
                    row.contains("op") ? ModOp.byName(row.getString("op")) : ModOp.ADD_BASE,
                    readMagnitude(row.getCompound("magnitude"))));
        }
        return new ExecutionDef(
                each.getString("calculation"),
                readTags(each, "passedInTags"),
                scoped,
                readConditionals(each, "conditional"));
    }

    // ---- a magnitude ------------------------------------------------------------------------

    /** A magnitude, its defaults omitted — a constant is {@code {value: 3}}, with no type. */
    static CompoundTag writeMagnitude(EffectMagnitude magnitude) {
        CompoundTag tag = new CompoundTag();
        if (magnitude.type() != MagnitudeType.SCALABLE_FLOAT) {
            tag.putString("type", magnitude.type().name());
        }
        if (magnitude.type() == MagnitudeType.SET_BY_CALLER) {
            // a Set By Caller's number is its coefficient, 1 unless it says so — under its own key, so one saved before
            // it had a coefficient reads as 1 rather than as the 0 an absent value would be
            if (magnitude.value() != 1f) {
                tag.putFloat("coefficient", magnitude.value());
            }
        } else if (magnitude.value() != 0f) {
            tag.putFloat("value", magnitude.value());
        }
        if (magnitude.curve() != null) {
            tag.put("curve", ClipCodec.writeCurve(magnitude.curve()));
        }
        if (!magnitude.capture().isEmpty()) {
            tag.put("capture", writeCapture(magnitude.capture()));
        }
        if (magnitude.preAdd() != 0f) {
            tag.putFloat("preAdd", magnitude.preAdd());
        }
        if (magnitude.preAddCurve() != null) {
            tag.put("preAddCurve", ClipCodec.writeCurve(magnitude.preAddCurve()));
        }
        if (magnitude.postAdd() != 0f) {
            tag.putFloat("postAdd", magnitude.postAdd());
        }
        if (magnitude.postAddCurve() != null) {
            tag.put("postAddCurve", ClipCodec.writeCurve(magnitude.postAddCurve()));
        }
        if (magnitude.dataTag().isValid()) {
            tag.putString("dataTag", magnitude.dataTag().name());
        }
        if (!magnitude.dataName().isEmpty()) {
            tag.putString("dataName", magnitude.dataName());
        }
        if (!magnitude.calculation().isEmpty()) {
            tag.putString("calculation", magnitude.calculation());
        }
        if (magnitude.attributeCurve() != null) {
            tag.put("attributeCurve", ClipCodec.writeCurve(magnitude.attributeCurve()));
        }
        if (magnitude.type() == MagnitudeType.SET_BY_CALLER && magnitude.hasWhenUnset()) {
            tag.putFloat("whenUnset", magnitude.whenUnset());
        }
        return tag;
    }

    static EffectMagnitude readMagnitude(CompoundTag tag) {
        MagnitudeType type =
                tag.contains("type") ? MagnitudeType.byName(tag.getString("type")) : MagnitudeType.SCALABLE_FLOAT;
        AttributeCapture capture = tag.contains("capture")
                ? readCapture(tag.getCompound("capture"))
                : new AttributeCapture(
                        AttributeRef.EMPTY, AttributeCapture.Side.TARGET, AttributeCapture.Calculation.MAGNITUDE, true);
        // a tag a file names that is not well formed is read as none, and the magnitude says so when it is asked
        GameplayTag dataTag = GameplayTag.tryOf(tag.getString("dataTag"));
        float value = type == MagnitudeType.SET_BY_CALLER
                ? (tag.contains("coefficient") ? tag.getFloat("coefficient") : 1f)
                : tag.getFloat("value");
        return new EffectMagnitude(
                type,
                value,
                curveIn(tag, "curve"),
                capture,
                tag.getFloat("preAdd"),
                curveIn(tag, "preAddCurve"),
                tag.getFloat("postAdd"),
                curveIn(tag, "postAddCurve"),
                dataTag,
                tag.getString("dataName"),
                tag.getString("calculation"),
                curveIn(tag, "attributeCurve"),
                tag.contains("whenUnset", Tag.TAG_FLOAT) ? tag.getFloat("whenUnset") : EffectMagnitude.NO_VALUE);
    }

    @Nullable
    private static ClipCurve curveIn(CompoundTag tag, String key) {
        return tag.contains(key) ? ClipCodec.readCurve(tag.getCompound(key)) : null;
    }

    /** One capture, written the same way wherever it appears — also by {@code CalculationCodec}. */
    static CompoundTag writeCapture(AttributeCapture capture) {
        CompoundTag tag = new CompoundTag();
        tag.putString("attribute", capture.attribute().id());
        tag.putString("side", capture.side().name());
        tag.putString("calculation", capture.calculation().name());
        tag.putBoolean("snapshot", capture.snapshot());
        return tag;
    }

    static AttributeCapture readCapture(CompoundTag tag) {
        return new AttributeCapture(
                AttributeRef.of(tag.getString("attribute")),
                AttributeCapture.Side.byName(tag.getString("side")),
                AttributeCapture.Calculation.byName(tag.getString("calculation")),
                !tag.contains("snapshot") || tag.getBoolean("snapshot"));
    }

    // ---- a component ------------------------------------------------------------------------

    /**
     * A component this build does not know is dropped with a warning, not refused: an asset carrying
     * a rule from a mod that is not installed loses that rule and keeps the rest.
     */
    static CompoundTag writeComponent(EffectComponent component) {
        CompoundTag tag = new CompoundTag();
        tag.putString("kind", component.kind());
        switch (component) {
            case EffectComponents.AssetTags c -> tag.put("tags", writeTags(c.tags()));
            case EffectComponents.GrantTagsToTarget c -> tag.put("tags", writeTags(c.tags()));
            case EffectComponents.BlockAbilityTags c -> {
                tag.put("tags", writeTags(c.tags()));
                if (!c.except().isEmpty()) {
                    tag.put("except", writeTags(c.except()));
                }
            }
            case EffectComponents.CancelAbilityTags c -> {
                tag.put("tags", writeTags(c.tags()));
                if (!c.except().isEmpty()) {
                    tag.put("except", writeTags(c.except()));
                }
            }
            case EffectComponents.TargetTagRequirements c -> {
                tag.put("application", writeRequirements(c.application()));
                tag.put("ongoing", writeRequirements(c.ongoing()));
                tag.putString("removal", c.removal() == null ? "" : c.removal().toString());
            }
            case EffectComponents.Immunity c -> tag.put("queries", writeEffectQueries(c.queries()));
            case EffectComponents.RemoveOtherEffects c -> tag.put("queries", writeEffectQueries(c.queries()));
            case EffectComponents.ChanceToApply c -> tag.put("chance", writeMagnitude(c.chance()));
            case EffectComponents.Knockback c -> tag.put("strength", writeMagnitude(c.strength()));
            case EffectComponents.Knockup c -> tag.put("height", writeMagnitude(c.height()));
            case EffectComponents.AdditionalEffects c -> {
                if (c.onApplicationCopyDataFromOriginalSpec()) {
                    tag.putBoolean("copyDataFromOriginalSpec", true);
                }
                tag.put("onApplication", writeConditionals(c.onApplication()));
                tag.put("onCompleteAlways", strings(c.onCompleteAlways()));
                tag.put("onCompleteNormal", strings(c.onCompleteNormal()));
                tag.put("onCompletePrematurely", strings(c.onCompletePrematurely()));
            }
            case EffectComponents.GrantAbilities c -> {
                ListTag grants = new ListTag();
                for (EffectComponents.GrantAbilities.AbilityGrant grant : c.abilities()) {
                    CompoundTag each = new CompoundTag();
                    each.putString("ability", grant.ability());
                    each.put("level", writeMagnitude(grant.level()));
                    each.putInt("inputId", grant.inputId());
                    if (!grant.inputTags().isEmpty()) {
                        each.put("inputTags", writeTags(grant.inputTags()));
                    }
                    each.putString("removalPolicy", grant.removalPolicy().name());
                    grants.add(each);
                }
                tag.put("abilities", grants);
            }
            case EffectComponents.UIData c -> {
                tag.putString("name", c.nameKey());
                tag.putString("description", c.descriptionKey());
                tag.putString("icon", c.icon());
            }
            case EffectComponents.ApplyVanillaMobEffect c -> {
                tag.putString("effect", c.effectId());
                tag.putInt("amplifier", c.amplifier());
            }
            case EffectComponents.DamageType c -> tag.putString("damageType", c.damageType());
            default -> {
                WarnOnce.warn(
                        "effect-component-write-" + component.kind(),
                        "the effect component '%s' has no file form and was not written",
                        component.kind());
                return null;
            }
        }
        return tag;
    }

    static EffectComponent readComponent(CompoundTag tag) {
        String kind = tag.getString("kind");
        return switch (kind) {
            case EffectComponents.AssetTags.KIND -> new EffectComponents.AssetTags(readTags(tag, "tags"));
            case EffectComponents.GrantTagsToTarget.KIND ->
                new EffectComponents.GrantTagsToTarget(readTags(tag, "tags"));
            case EffectComponents.BlockAbilityTags.KIND ->
                new EffectComponents.BlockAbilityTags(readTags(tag, "tags"), readTags(tag, "except"));
            case EffectComponents.CancelAbilityTags.KIND ->
                new EffectComponents.CancelAbilityTags(readTags(tag, "tags"), readTags(tag, "except"));
            case EffectComponents.TargetTagRequirements.KIND ->
                new EffectComponents.TargetTagRequirements(
                        readRequirements(tag.getCompound("application")),
                        readRequirements(tag.getCompound("ongoing")),
                        GameplayTagQuery.parse(tag.getString("removal")));
            case EffectComponents.Immunity.KIND -> new EffectComponents.Immunity(readEffectQueries(tag, "queries"));
            case EffectComponents.RemoveOtherEffects.KIND ->
                new EffectComponents.RemoveOtherEffects(readEffectQueries(tag, "queries"));
            case EffectComponents.ChanceToApply.KIND ->
                new EffectComponents.ChanceToApply(readMagnitude(tag.getCompound("chance")));
            case EffectComponents.Knockback.KIND ->
                new EffectComponents.Knockback(readMagnitude(tag.getCompound("strength")));
            case EffectComponents.Knockup.KIND ->
                new EffectComponents.Knockup(readMagnitude(tag.getCompound("height")));
            case EffectComponents.AdditionalEffects.KIND ->
                new EffectComponents.AdditionalEffects(
                        tag.getBoolean("copyDataFromOriginalSpec"),
                        readConditionals(tag, "onApplication"),
                        readStrings(tag, "onCompleteAlways"),
                        readStrings(tag, "onCompleteNormal"),
                        readStrings(tag, "onCompletePrematurely"));
            case EffectComponents.GrantAbilities.KIND -> {
                List<EffectComponents.GrantAbilities.AbilityGrant> grants = new ArrayList<>();
                ListTag list = tag.getList("abilities", Tag.TAG_COMPOUND);
                for (int i = 0; i < list.size(); i++) {
                    CompoundTag each = list.getCompound(i);
                    grants.add(new EffectComponents.GrantAbilities.AbilityGrant(
                            each.getString("ability"),
                            each.contains("level") ? readMagnitude(each.getCompound("level")) : null,
                            each.contains("inputId") ? each.getInt("inputId") : -1,
                            // absent from files saved before grants had input tags: none
                            readTags(each, "inputTags"),
                            removalPolicy(each.getString("removalPolicy"))));
                }
                yield new EffectComponents.GrantAbilities(grants);
            }
            case EffectComponents.UIData.KIND ->
                new EffectComponents.UIData(tag.getString("name"), tag.getString("description"), tag.getString("icon"));
            case EffectComponents.ApplyVanillaMobEffect.KIND ->
                new EffectComponents.ApplyVanillaMobEffect(tag.getString("effect"), tag.getInt("amplifier"));
            case EffectComponents.DamageType.KIND -> new EffectComponents.DamageType(tag.getString("damageType"));
            default -> {
                WarnOnce.warn(
                        "effect-component-read-" + kind,
                        "an effect names the component '%s', which this build has not got; "
                                + "the rest of the effect is kept",
                        kind);
                yield null;
            }
        };
    }

    /** A grant's removal policy by its name; one this build does not know is Unreal's default. */
    private static EffectComponents.GrantAbilities.RemovalPolicy removalPolicy(String name) {
        for (EffectComponents.GrantAbilities.RemovalPolicy policy :
                EffectComponents.GrantAbilities.RemovalPolicy.values()) {
            if (policy.name().equals(name)) {
                return policy;
            }
        }
        return EffectComponents.GrantAbilities.RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY;
    }

    /**
     * Effect queries as an immunity or a "removes other effects" component holds them: the four tag queries, the
     * attribute and the definition. A source object, handles to ignore and a custom match are runtime-only, as in
     * Unreal's details panel.
     */
    private static ListTag writeEffectQueries(List<EffectQuery> queries) {
        ListTag list = new ListTag();
        for (EffectQuery query : queries) {
            CompoundTag row = new CompoundTag();
            putQuery(row, "owningTagQuery", query.owningTagQuery());
            putQuery(row, "effectTagQuery", query.effectTagQuery());
            putQuery(row, "sourceSpecTagQuery", query.sourceSpecTagQuery());
            putQuery(row, "sourceAggregateTagQuery", query.sourceAggregateTagQuery());
            if (query.modifyingAttribute() != null) {
                row.putString("modifyingAttribute", query.modifyingAttribute().id());
            }
            if (!query.effectDefinition().isEmpty()) {
                row.putString("effectDefinition", query.effectDefinition());
            }
            list.add(row);
        }
        return list;
    }

    private static void putQuery(CompoundTag row, String key, GameplayTagQuery query) {
        if (!query.isEmpty()) {
            row.putString(key, query.toString());
        }
    }

    private static List<EffectQuery> readEffectQueries(CompoundTag tag, String key) {
        List<EffectQuery> queries = new ArrayList<>();
        ListTag list = tag.getList(key, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag row = list.getCompound(i);
            queries.add(new EffectQuery(
                    GameplayTagQuery.parse(row.getString("owningTagQuery")),
                    GameplayTagQuery.parse(row.getString("effectTagQuery")),
                    GameplayTagQuery.parse(row.getString("sourceSpecTagQuery")),
                    GameplayTagQuery.parse(row.getString("sourceAggregateTagQuery")),
                    row.contains("modifyingAttribute") ? AttributeRef.of(row.getString("modifyingAttribute")) : null,
                    null,
                    row.getString("effectDefinition"),
                    List.of(),
                    null));
        }
        return queries;
    }

    /** A conditional effect's removal policy by its name; one this build does not know is Unreal's default. */
    private static ConditionalEffect.RemovalPolicy conditionalRemovalPolicy(String name) {
        for (ConditionalEffect.RemovalPolicy policy : ConditionalEffect.RemovalPolicy.values()) {
            if (policy.name().equals(name)) {
                return policy;
            }
        }
        return ConditionalEffect.RemovalPolicy.GRANTED_EFFECT_CONTROLS_OWN_LIFETIME;
    }

    // ---- small shared forms -----------------------------------------------------------------

    // the tag forms live in TagNbt, shared with the ability codec
    private static ListTag writeTags(GameplayTagContainer tags) {
        return TagNbt.writeTags(tags);
    }

    private static GameplayTagContainer readTags(CompoundTag tag, String key) {
        return TagNbt.readTags(tag, key);
    }

    private static CompoundTag writeRequirements(GameplayTagRequirements requirements) {
        return TagNbt.writeRequirements(requirements);
    }

    private static GameplayTagRequirements readRequirements(CompoundTag tag) {
        return TagNbt.readRequirements(tag);
    }

    private static ListTag strings(List<String> values) {
        ListTag list = new ListTag();
        for (String value : values) {
            list.add(StringTag.valueOf(value));
        }
        return list;
    }

    private static List<String> readStrings(CompoundTag tag, String key) {
        ListTag list = tag.getList(key, Tag.TAG_STRING);
        List<String> values = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            values.add(list.getString(i));
        }
        return values;
    }
}
