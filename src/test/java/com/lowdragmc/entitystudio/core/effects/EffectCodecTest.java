package com.lowdragmc.entitystudio.core.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.runtime.asset.EffectCodec;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

/** {@link EffectCodec}: what an {@code es_effect} file holds, and what it must survive. */
class EffectCodecTest {

    private static final float EPS = 1e-5f;

    /**
     * A Set By Caller's coefficient (ours, es-builtin-res sheet) survives a save and scales the caller's number:
     * -1 takes a positive
     * {@code data.cost} off. One with no coefficient written — 1, or a file saved before there was one — reads as 1.
     */
    @Test
    void aSetByCallerCoefficientSurvivesTheRoundTripAndScalesTheNumber() {
        GameplayTag cost = GameplayTag.of("data.cost");
        EffectDef written = EffectDef.instant(
                "es:coefficient",
                EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, EffectMagnitude.setByCaller(cost, -1f)),
                EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, EffectMagnitude.setByCaller(cost)));

        CompoundTag saved = EffectCodec.write(written);
        EffectDef read = EffectCodec.read("es:coefficient", saved);

        assertEquals(written.modifiers(), read.modifiers(), "both come back as they were");
        SetByCallerMagnitudes caller = new SetByCallerMagnitudes().set(cost, 3f);
        assertEquals(-3f, read.modifiers().get(0).magnitude().compute(1, null, null, caller), EPS, "-1 takes it off");
        assertEquals(
                3f, read.modifiers().get(1).magnitude().compute(1, null, null, caller), EPS, "1 takes it as it came");
        assertFalse(
                saved.toString().contains("value:0.0f"),
                "a Set By Caller writes no value of 0 that would read back as a coefficient of nothing");
    }

    /**
     * A parameter's default for when nobody passes one (ours, es-builtin-res sheet) survives a save and stands in,
     * before the
     * coefficient; a number passed wins over it; one with none reads 0 as before.
     */
    @Test
    void aParametersDefaultSurvivesTheRoundTripAndStandsIn() {
        GameplayTag duration = GameplayTag.of("data.duration");
        EffectDef written = EffectDef.instant(
                "es:when_unset",
                EffectModifier.of(
                        AttributeSets.STAMINA,
                        ModOp.ADD_BASE,
                        EffectMagnitude.setByCaller(duration, -1f).withWhenUnset(2f)),
                EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, EffectMagnitude.setByCaller(duration)));

        EffectDef read = EffectCodec.read("es:when_unset", EffectCodec.write(written));

        assertEquals(written.modifiers(), read.modifiers(), "both come back as they were");
        SetByCallerMagnitudes none = new SetByCallerMagnitudes();
        assertEquals(-2f, read.modifiers().get(0).magnitude().compute(1, null, null, none), EPS, "the default, -1");
        assertEquals(0f, read.modifiers().get(1).magnitude().compute(1, null, null, none), EPS, "none: 0");
        SetByCallerMagnitudes passed = new SetByCallerMagnitudes().set(duration, 5f);
        assertEquals(-5f, read.modifiers().get(0).magnitude().compute(1, null, null, passed), EPS, "passed wins");
        assertTrue(read.modifiers().get(0).magnitude().hasWhenUnset());
        assertFalse(read.modifiers().get(1).magnitude().hasWhenUnset());
    }

    /** The resource panel's spelling of a calculation registered in Java names it, as its bare id does. */
    @Test
    void theResourcePanelsSpellingOfARegisteredCalculationNamesIt() {
        assertTrue(Executions.has(DamageExecution.ID));
        assertTrue(Executions.has("built-in(registered:" + DamageExecution.ID + ")"));
        assertEquals(
                Executions.parametersOf(DamageExecution.ID),
                Executions.parametersOf("built-in(registered:" + DamageExecution.ID + ")"));
        assertEquals(1, Executions.parametersOf(DamageExecution.ID).size(), "the damage formula reads data.damage");
    }

    @Test
    void anEffectSurvivesTheRoundTrip() {
        EffectDef written = EffectDef.builder("es:complicated")
                .lasting(12f)
                .every(2f, true)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -3.5f))
                .modifier(EffectModifier.of(AttributeSets.MOVE_SPEED, ModOp.MULTIPLY_ADDITIVE, 1.5f))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.OVERRIDE, 0f))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse("state.poisoned")))
                .component(new EffectComponents.ChanceToApply(0.25f))
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .build();
        EffectDef read = EffectCodec.read("es:complicated", EffectCodec.write(written));
        assertEquals(written, read);
    }

    /** Its cues and their two switches (doc 33 §29) — and the switches' defaults leave nothing in the file. */
    @Test
    void theCuesSurviveTheRoundTrip() {
        EffectDef written = EffectDef.builder("es:shiny")
                .lasting(4f)
                .cue(new EffectCue(
                        GameplayTagContainer.parse("gameplaycue.shiny,gameplaycue.sparkle"),
                        AttributeRef.of(AttributeSets.HEALTH),
                        1f,
                        5f))
                .cue(EffectCue.of(GameplayTagContainer.parse("gameplaycue.hum")))
                .requireModifierSuccessToTriggerCues(false)
                .suppressStackingCues(true)
                .build();
        EffectDef read = EffectCodec.read("es:shiny", EffectCodec.write(written));
        assertEquals(written, read);
        assertEquals(0.5f, read.cues().getFirst().normalizeLevel(3f), EPS);

        CompoundTag plain =
                EffectCodec.write(EffectDef.builder("es:plain").lasting(4f).build());
        assertFalse(
                plain.contains("cues")
                        || plain.contains("requireModifierSuccessToTriggerCues")
                        || plain.contains("suppressStackingCues"),
                plain.toString());
        EffectDef defaults = EffectCodec.read("es:plain", plain);
        assertTrue(defaults.requireModifierSuccessToTriggerCues(), "on unless the file says off, as Unreal's is");
        assertFalse(defaults.suppressStackingCues());
    }

    /**
     * A cue played at the hit keeps its switch, and only that one writes it: a cue saved before the switch existed is
     * the same file as one with it off, and reads as played on the body.
     */
    @Test
    void aCuePlayedAtTheHitSurvivesTheRoundTripAndOnlyItWritesTheSwitch() {
        EffectDef written = EffectDef.builder("es:struck")
                .cue(EffectCue.atHit(GameplayTagContainer.parse("gameplaycue.spark")))
                .cue(EffectCue.of(GameplayTagContainer.parse("gameplaycue.thud")))
                .build();
        CompoundTag saved = EffectCodec.write(written);
        EffectDef read = EffectCodec.read("es:struck", saved);
        assertEquals(written, read);
        assertTrue(read.cues().get(0).atHit());
        assertFalse(read.cues().get(1).atHit());
        ListTag cues = saved.getList("cues", Tag.TAG_COMPOUND);
        assertTrue(cues.getCompound(0).getBoolean("atHit"));
        assertFalse(cues.getCompound(1).contains("atHit"), cues.toString());
    }

    /**
     * The four components that act on the body (doc 33 §26) survive a save with every field set — a grant's level
     * curve, its input and its removal policy among them, which a list of ability names used to drop.
     */
    @Test
    void theComponentsThatActOnTheBodySurviveTheRoundTrip() {
        EffectDef written = EffectDef.builder("es:empowered")
                .lasting(10f)
                .component(new EffectComponents.GrantAbilities(List.of(
                        new EffectComponents.GrantAbilities.AbilityGrant(
                                "es:smite",
                                EffectMagnitude.scalable(
                                        2f,
                                        new ClipCurve(
                                                "level", Interpolation.LINEAR, new float[] {1f, 5f}, new float[] {1f, 3f
                                                })),
                                4,
                                GameplayTagContainer.parse("input.estest_codec.smite"),
                                EffectComponents.GrantAbilities.RemovalPolicy.REMOVE_ABILITY_ON_END),
                        EffectComponents.GrantAbilities.AbilityGrant.of("es:guard"))))
                .component(new EffectComponents.BlockAbilityTags(GameplayTagContainer.parse("ability.cast")))
                .component(new EffectComponents.UIData("effect.empowered", "effect.empowered.desc", "es:icons/fist"))
                .component(new EffectComponents.ApplyVanillaMobEffect("minecraft:strength", 2))
                // a block with an exception (es-builtin-res sheet)
                .component(new EffectComponents.BlockAbilityTags(
                        GameplayTagContainer.parse("ability.skill"),
                        GameplayTagContainer.parse("ability.behavior.usable_while_cc")))
                // and a cancel with one
                .component(new EffectComponents.CancelAbilityTags(
                        GameplayTagContainer.parse("ability.skill"),
                        GameplayTagContainer.parse("ability.behavior.usable_while_cc")))
                .build();

        EffectDef read = EffectCodec.read("es:empowered", EffectCodec.write(written));
        int count = written.components().size();
        assertEquals(
                written.components().subList(count - 2, count),
                read.components().subList(count - 2, count),
                "the block and the cancel come back with their exceptions");

        // a ClipCurve compares by identity, so the grants are compared field by field and the curve by what it gives
        assertEquals(written.components().subList(1, 5), read.components().subList(1, 5));
        assertTrue(
                ((EffectComponents.BlockAbilityTags) read.components().get(1))
                        .except()
                        .isEmpty(),
                "a block without an exception reads back without one");
        var grants = EffectComponents.first(read, EffectComponents.GrantAbilities.class)
                .abilities();
        var smite = grants.getFirst();
        assertEquals("es:smite", smite.ability());
        assertEquals(4, smite.inputId());
        assertEquals(GameplayTagContainer.parse("input.estest_codec.smite"), smite.inputTags(), "its keys came back");
        assertEquals(EffectComponents.GrantAbilities.RemovalPolicy.REMOVE_ABILITY_ON_END, smite.removalPolicy());
        assertEquals(6f, smite.level().compute(5, null, null, null), EPS, "its level curve came back");
        assertEquals(EffectComponents.GrantAbilities.AbilityGrant.of("es:guard"), grants.get(1));
        assertEquals(
                EffectComponents.GrantAbilities.RemovalPolicy.CANCEL_ABILITY_IMMEDIATELY,
                grants.get(1).removalPolicy(),
                "a grant that says nothing is Unreal's default");
        assertEquals(-1, grants.get(1).inputId());
        assertTrue(grants.get(1).inputTags().isEmpty(), "no key, as in a file saved before grants had them");
    }

    /**
     * An Additional Effects component with every field of Unreal 5.8's set survives a save — what it brings on
     * application with its condition and removal policy, whether that is made from the application, and the three lists
     * of what it brings as it comes off; and a conditional effect that keeps its own lifetime writes no policy, reading
     * back as Unreal's default.
     */
    @Test
    void anAdditionalEffectsComponentSurvivesTheRoundTripWithEveryFieldSet() {
        EffectComponents.AdditionalEffects additional = new EffectComponents.AdditionalEffects(
                true,
                List.of(
                        new ConditionalEffect(
                                "es:spark",
                                GameplayTagContainer.parse("state.enraged"),
                                ConditionalEffect.RemovalPolicy.REMOVE_GRANTED_EFFECT_ON_END,
                                2),
                        new ConditionalEffect(
                                "es:glow", null, ConditionalEffect.RemovalPolicy.REMOVE_GRANTED_EFFECT_ON_END, -1),
                        ConditionalEffect.of("es:smoke")),
                List.of("es:ash"),
                List.of("es:ember"),
                List.of("es:shatter", "es:shards"));
        EffectDef written =
                EffectDef.builder("es:freeze").lasting(4f).component(additional).build();

        EffectDef read = EffectCodec.read("es:freeze", EffectCodec.write(written));

        assertEquals(additional, EffectComponents.first(read, EffectComponents.AdditionalEffects.class));
        ListTag rows = EffectCodec.write(written)
                .getList("components", 10)
                .getCompound(0)
                .getList("onApplication", 10);
        assertFalse(rows.getCompound(2).contains("removalPolicy"), "a policy left at Unreal's default is not written");
    }

    /**
     * An immunity's and a "removes other effects" component's effect queries survive a save with every part an asset can
     * say set — the four tag queries, the attribute and the definition — and a part left unset reads back unset.
     */
    @Test
    void effectQueriesSurviveTheRoundTripWithEveryPartAnAssetCanSay() {
        EffectQuery full = new EffectQuery(
                GameplayTagQuery.parse("any(state.wet)"),
                GameplayTagQuery.parse("any(effect.frost)"),
                GameplayTagQuery.parse("all(source.spell)"),
                GameplayTagQuery.parse("none(state.calm)"),
                AttributeRef.of(AttributeSets.ARMOR),
                null,
                "es:chill",
                List.of(),
                null);
        EffectQuery bare = EffectQuery.ofDefinition("es:burn");
        EffectDef written = EffectDef.builder("es:ward")
                .lasting(4f)
                .component(new EffectComponents.Immunity(List.of(full, bare)))
                .component(new EffectComponents.RemoveOtherEffects(List.of(bare)))
                .build();

        EffectDef read = EffectCodec.read("es:ward", EffectCodec.write(written));

        assertEquals(written.components(), read.components());
    }

    /**
     * An execution row with everything on it, because a codec loses a field quietly. Comparing the whole record is what
     * makes this assert the fields nobody thought about — a scoped modifier's operator, a conditional effect's required
     * tags, the passed-in tags.
     */
    @Test
    void anExecutionRowSurvivesTheRoundTripWithEveryFieldSet() {
        EffectDef written = EffectDef.builder("es:fire_strike")
                .execution(new ExecutionDef(
                        DamageExecution.ID,
                        GameplayTagContainer.parse("damage.fire"),
                        List.of(
                                ScopedModifier.transientValue(
                                        DamageExecution.MULTIPLIER,
                                        ModOp.MULTIPLY_ADDITIVE,
                                        EffectMagnitude.constant(2f)),
                                ScopedModifier.over(
                                        AttributeCapture.of(AttributeSets.ARMOR, AttributeCapture.Side.TARGET, false),
                                        ModOp.ADD_BASE,
                                        EffectMagnitude.constant(-3f))),
                        List.of(new ConditionalEffect("es:ignite", GameplayTagContainer.parse("state.enraged")))))
                // a second row, with no calculation: the "and also apply these" shape has its own branch in both
                // halves of the codec, which a single-row test misses
                .execution(new ExecutionDef(
                        "", GameplayTagContainer.EMPTY, List.of(), List.of(ConditionalEffect.of("es:always"))))
                .build();

        EffectDef read = EffectCodec.read("es:fire_strike", EffectCodec.write(written));

        assertEquals(written, read);
        assertEquals(2, read.executions().size());
    }

    /**
     * Stacks-scale-modifiers survives a save, and a file without it means "on". A flag the codec drops is one the
     * editor silently resets on the author's next Save.
     */
    @Test
    void theStackScalingFlagSurvivesAndDefaultsToOn() {
        EffectDef off = EffectDef.builder("es:mark")
                .lasting(9f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .factorInStackCount(false)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -2f))
                .build();

        CompoundTag tag = EffectCodec.write(off);
        assertEquals(off, EffectCodec.read("es:mark", tag));

        tag.getCompound("stacking").remove("factorInStackCount");
        assertTrue(
                EffectCodec.read("es:mark", tag).factorInStackCount(),
                "⚠️ a file without the key scales by the stack count");
    }

    /** The period inhibition policy survives a save, and a file without it reads as Unreal's default. */
    @Test
    void thePeriodInhibitionPolicySurvivesAndDefaultsToNeverReset() {
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(9f)
                .every(1f, false)
                .periodInhibitionPolicy(PeriodInhibitionPolicy.EXECUTE_AND_RESET_PERIOD)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();

        CompoundTag tag = EffectCodec.write(poison);
        assertEquals(poison, EffectCodec.read("es:poison", tag));

        tag.remove("periodInhibitionPolicy");
        assertEquals(
                PeriodInhibitionPolicy.NEVER_RESET,
                EffectCodec.read("es:poison", tag).periodInhibitionPolicy());
    }

    /** An effect with no executions must not grow an empty list in its file. */
    @Test
    void anEffectWithoutExecutionsWritesNothingAboutThem() {
        CompoundTag tag = EffectCodec.write(
                EffectDef.instant("es:plain", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)));
        assertFalse(tag.contains("executions"));
    }

    /** The author's first effect: one line, one attribute, one number. */
    @Test
    void theSmallestEffectIsFourStringsAndAFloat() {
        EffectDef damage =
                EffectDef.instant("es:damage_one", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
        CompoundTag tag = EffectCodec.write(damage);
        assertFalse(tag.contains("duration"), "instant is the default and is not written");
        assertFalse(
                tag.getList("modifiers", Tag.TAG_COMPOUND).getCompound(0).contains("op"), "and so is the plain add");
        assertEquals(damage, EffectCodec.read("es:damage_one", tag));
    }

    /**
     * The operator is stored by name, so reordering ours is harmless. Unreal stores its ordinal and is stuck with
     * {@code Override = 3} in the middle of the multiplies because the enum was reordered after assets existed.
     */
    @Test
    void theOperatorIsOnDiskAsAName() {
        CompoundTag tag = EffectCodec.write(
                EffectDef.instant("es:x", EffectModifier.of(AttributeSets.HEALTH, ModOp.MULTIPLY_COMPOUND, 2f)));
        assertEquals(
                "MULTIPLY_COMPOUND",
                tag.getList("modifiers", Tag.TAG_COMPOUND).getCompound(0).getString("op"));
    }

    /** An empty file is an effect that does nothing, not a failure to load. */
    @Test
    void anEmptyFileReadsAsAnEffectWithNoLines() {
        EffectDef read = EffectCodec.read("es:blank", new CompoundTag());
        assertEquals(EffectDuration.INSTANT, read.duration());
        assertTrue(read.modifiers().isEmpty());
    }

    /**
     * A file written by a build that knew an operator this one does not keeps the rest of its modifier rather than
     * failing to load — the same rule an unregistered tag follows.
     */
    @Test
    void anUnknownOperatorDegradesToThePlainAddRatherThanLosingTheLine() {
        CompoundTag tag = new CompoundTag();
        ListTag modifiers = new ListTag();
        CompoundTag line = new CompoundTag();
        line.putString("attribute", AttributeSets.HEALTH);
        line.putString("op", "SOME_FUTURE_OP");
        CompoundTag magnitude = new CompoundTag();
        magnitude.putFloat("value", -2f);
        line.put("magnitude", magnitude);
        modifiers.add(line);
        tag.put("modifiers", modifiers);

        EffectDef read = EffectCodec.read("es:from_the_future", tag);
        assertEquals(1, read.modifiers().size());
        assertEquals(ModOp.ADD_BASE, read.modifiers().getFirst().op());
        assertEquals(-2f, read.modifiers().getFirst().magnitude().value(), EPS);
    }
}
