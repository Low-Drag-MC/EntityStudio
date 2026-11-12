package com.lowdragmc.entitystudio.gui.editor.effects;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.ConditionalEffect;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.ExecutionDef;
import com.lowdragmc.entitystudio.core.effects.MagnitudeType;
import com.lowdragmc.entitystudio.core.effects.ScopedModifier;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.asset.EffectCodec;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>What the editor does to an effect it opens.</b>
 *
 * <h2>⚠️⚠️⚠️ Why this file exists</h2>
 *
 * <p>Because {@code EffectDocument} is a <b>lossy copy</b> of {@code EffectDef} by construction —
 * every field has to be read in {@code of} and written in {@code toDef}, and a field somebody forgot
 * is not a compile error, not a warning and not visible in the inspector. It is an asset that comes
 * back from a Save with part of itself missing.
 *
 * <p>That had already happened: <b>executions were in neither direction</b>. An effect that ran the
 * damage formula lost it the moment anybody opened it and pressed Save, and what a player saw
 * afterwards was a weapon that had stopped hurting.
 *
 * <p>⇒ The first test below is not about executions. It is about <b>every field at once</b>, so the
 * next one somebody forgets fails here instead of in somebody's world.
 */
class EffectDocumentTest {

    /**
     * ⭐⭐⭐ <b>An effect comes back from the editor exactly as it went in</b> — compared as the codec writes it,
     * every byte, not field by field.
     *
     * <p>⚠️⚠️ This used to compare counts and two numbers, and it passed while the editor dropped a duration's Set By
     * Caller form, every level curve, the overflow effects, a scoped modifier's magnitude and capture, and two tag
     * queries — each of them a field this test never looked at. The asset is what the codec writes, so that is what
     * is compared.
     */
    @Test
    void everythingAnEffectHasSurvivesBeingOpenedAndSaved() {
        EffectDef original = everything();

        EffectDef round = EffectDocument.of(original).toDef(original.id());

        assertEquals(EffectCodec.write(original), EffectCodec.write(round));
    }

    /** And one read back from a file, as an author's asset is when it is opened. */
    @Test
    void anEffectReadFromAFileSurvivesBeingOpenedAndSaved() {
        var written = EffectCodec.write(everything());
        EffectDef read = EffectCodec.read("estest:everything", written);

        assertEquals(written, EffectCodec.write(EffectDocument.of(read).toDef(read.id())));
    }

    /**
     * ⚠️⚠️ The fixture above has to <b>be</b> everything, or the round trip proves nothing about what it leaves out:
     * every component of the record differs from what an empty builder makes. A field added to {@link EffectDef}
     * later fails here until the fixture sets it — and then the round trip holds the editor to it.
     */
    @Test
    void theFixtureSetsEveryFieldAnEffectHas() throws ReflectiveOperationException {
        EffectDef full = everything();
        EffectDef empty = EffectDef.builder("estest:empty").build();
        for (var component : EffectDef.class.getRecordComponents()) {
            Object set = component.getAccessor().invoke(full);
            Object unset = component.getAccessor().invoke(empty);
            assertFalse(
                    java.util.Objects.equals(set, unset),
                    "the fixture leaves " + component.getName() + " at its default");
        }
    }

    /**
     * ⚠️⚠️ Every component kind the <b>runtime</b> has, not the editor's own list: a kind the editor did not know would
     * fall through its row and be dropped on Save, and a check against the editor's list could never see that. Each
     * one must be offered by the editor and be in the fixture, so the round trip holds its row to every field.
     */
    @Test
    void everyComponentKindIsOfferedByTheEditorAndHeldToTheRoundTrip() throws ReflectiveOperationException {
        var inFixture = everything().components().stream()
                .map(com.lowdragmc.entitystudio.core.effects.EffectComponent::kind)
                .toList();
        int kinds = 0;
        for (Class<?> nested : EffectComponents.class.getDeclaredClasses()) {
            if (!nested.isRecord()
                    || !com.lowdragmc.entitystudio.core.effects.EffectComponent.class.isAssignableFrom(nested)) {
                continue;
            }
            String kind = (String) nested.getField("KIND").get(null);
            kinds++;
            assertTrue(EffectComponentRow.KINDS.contains(kind), "the editor does not offer " + kind);
            assertTrue(inFixture.contains(kind), "the fixture has no " + kind);
        }
        assertEquals(EffectComponentRow.KINDS.size(), kinds, "and the editor offers nothing the runtime lacks");
    }

    /**
     * ⚠️ The records an effect is made of below its own fields, by how many fields each has. The reflection guard above
     * sees only {@link EffectDef}'s; a field added to one of these would be rebuilt at its default by the row that
     * edits it, and nothing would notice. When one of these numbers changes, the row that edits that record has to
     * keep the new field, and {@link #everything()} has to set it.
     */
    @Test
    void theRecordsBelowAnEffectHaveTheFieldsTheEditorKeeps() {
        assertEquals(12, EffectMagnitude.class.getRecordComponents().length, "EffectMagnitude → MagnitudeRow");
        assertEquals(
                1,
                EffectComponents.ChanceToApply.class.getRecordComponents().length,
                "ChanceToApply → EffectComponentRow");
        assertEquals(
                4, AttributeCapture.class.getRecordComponents().length, "AttributeCapture → MagnitudeRow, ScopedRow");
        assertEquals(5, EffectModifier.class.getRecordComponents().length, "EffectModifier → EffectDocument.Row");
        assertEquals(
                4, ScopedModifier.class.getRecordComponents().length, "ScopedModifier → EffectExecutionRow.ScopedRow");
        assertEquals(4, ExecutionDef.class.getRecordComponents().length, "ExecutionDef → EffectExecutionRow");
        assertEquals(4, ConditionalEffect.class.getRecordComponents().length, "ConditionalEffect → ConditionalRow");
        // the editor keeps six: the source object, the handles to ignore and the custom match are a running game's
        assertEquals(
                9,
                com.lowdragmc.entitystudio.core.effects.EffectQuery.class.getRecordComponents().length,
                "EffectQuery → EffectQueryRow");
        assertEquals(
                4,
                com.lowdragmc.entitystudio.core.effects.EffectCue.class.getRecordComponents().length,
                "EffectCue → EffectDocument.CueRow");
        assertEquals(
                4,
                EffectComponents.GrantAbilities.AbilityGrant.class.getRecordComponents().length,
                "AbilityGrant → EffectComponentRow.GrantRow");
        assertEquals(
                3,
                EffectComponents.TargetTagRequirements.class.getRecordComponents().length,
                "TargetTagRequirements → EffectComponentRow");
        assertEquals(
                5,
                EffectComponents.AdditionalEffects.class.getRecordComponents().length,
                "AdditionalEffects → EffectComponentRow");
        assertEquals(3, EffectComponents.UIData.class.getRecordComponents().length, "UIData → EffectComponentRow");
    }

    /** A level curve's keys are saved in level order, a repeated level once, so an author may add them in any order. */
    @Test
    void levelCurveKeysAreSavedInOrder() {
        MagnitudeRow row = new MagnitudeRow();
        row.value = 2f;
        row.curve.keys.add(key(3f, 9f));
        row.curve.keys.add(key(1f, 1f));
        row.curve.keys.add(key(3f, 4f));
        row.curve.keys.add(key(2f, 5f));

        ClipCurve curve = row.toMagnitude().curve();

        assertEquals(3, curve.keyCount());
        assertArrayEquals(new float[] {1f, 2f, 3f}, curve.copyTimes());
        assertArrayEquals(new float[] {1f, 5f, 9f}, curve.copyValues(), "the first row at a level wins");
        assertEquals(10f, row.toMagnitude().compute(2, null, null, null), 1e-4f, "2 × curve(2)");
    }

    /**
     * ⚠️ An effect without a duration carries no length at all (the file keeps one for Has Duration alone), so opening
     * it must not invent a zero: an author who makes it last finds the editor's default, not an effect that ends as it
     * lands. The editor opens every effect through a round trip, so a new one is exactly this case.
     */
    @Test
    void anEffectMadeToLastAfterOpeningLastsTheDefaultRatherThanNothing() {
        EffectDocument document = EffectDocument.of(new EffectDocument().toDef("estest:new"));

        document.setDuration(com.lowdragmc.entitystudio.core.effects.EffectDuration.HAS_DURATION);

        assertEquals(5f, document.toDef("estest:new").durationMagnitude().compute(1, null, null, null), 1e-4f);
    }

    /** No keys is no curve: the number does not scale with level. */
    @Test
    void aMagnitudeWithNoKeysHasNoCurve() {
        assertNull(new MagnitudeRow().toMagnitude().curve());
    }

    /** An Infinite effect stays one — the fixture lasts for a while, which leaves the third policy to this. */
    @Test
    void anInfiniteEffectStaysInfinite() {
        EffectDef infinite = EffectDef.builder("estest:infinite")
                .infinite()
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .build();

        assertEquals(
                EffectCodec.write(infinite),
                EffectCodec.write(EffectDocument.of(infinite).toDef(infinite.id())));
    }

    /** And made to last for a while after opening, it lasts the default — an Infinite effect says no length either. */
    @Test
    void anInfiniteEffectMadeToLastLastsTheDefault() {
        EffectDocument document = EffectDocument.of(
                EffectDef.builder("estest:infinite").infinite().build());

        document.setDuration(com.lowdragmc.entitystudio.core.effects.EffectDuration.HAS_DURATION);

        assertEquals(5f, document.toDef("estest:infinite").durationMagnitude().compute(1, null, null, null), 1e-4f);
    }

    /**
     * ⚠️ An effect whose period is nothing says nothing about Execute On Application, whatever its builder was told —
     * the file keeps the flag beside the period alone — so opening it must not invent a "no": a period given after
     * opening executes on application, Unreal's default.
     */
    @Test
    void aPeriodGivenToAnEffectBuiltWithNoneExecutesOnApplicationByDefault() {
        EffectDocument document = EffectDocument.of(
                EffectDef.builder("estest:still").lasting(3f).every(0f, false).build());

        document.period().value = 1f;

        assertTrue(document.toDef("estest:still").executeOnApplication());
    }

    /** A period in a form Java gave it — the editor offers a scalable float alone, as Unreal does — is kept, not lost. */
    @Test
    void aPeriodInAnotherFormIsKept() {
        EffectDef paced = EffectDef.builder("estest:paced")
                .lasting(3f)
                .every(EffectMagnitude.setByCaller(AMOUNT), true)
                .build();

        assertEquals(
                EffectCodec.write(paced),
                EffectCodec.write(EffectDocument.of(paced).toDef(paced.id())));
    }

    /** A requirement that asks nothing is written as nothing, whether it is null or empty. */
    @Test
    void anEmptyRequirementIsWrittenAsNothing() {
        assertTrue(com.lowdragmc.entitystudio.runtime.asset.TagNbt.writeRequirements(null)
                .isEmpty());
        assertTrue(com.lowdragmc.entitystudio.runtime.asset.TagNbt.writeRequirements(new GameplayTagRequirements(
                        GameplayTagContainer.EMPTY, GameplayTagContainer.EMPTY, GameplayTagQuery.EMPTY))
                .isEmpty());
    }

    /** A key at level 0 is a key — the lowest a curve can have, and kept. */
    @Test
    void aKeyAtLevelZeroIsKept() {
        MagnitudeRow row = new MagnitudeRow();
        row.value = 1f;
        row.curve.keys.add(key(0f, 2f));
        row.curve.keys.add(key(1f, 3f));

        assertArrayEquals(new float[] {0f, 1f}, row.toMagnitude().curve().copyTimes());
    }

    /**
     * Going to Cubic while no key has a tangent gives them all automatic ones — the central difference through the
     * neighbours by level, flat at both ends ({@code FRichCurve::AutoSetTangents}, as the clip editor does) — and a curve
     * with any tangent of an author's is left as it is, every key of it.
     */
    @Test
    void switchingToCubicGivesAutomaticTangentsWhenNoKeyHasAny() {
        MagnitudeRow row = new MagnitudeRow();
        row.curve.keys.add(key(3f, 4f));
        row.curve.keys.add(key(1f, 1f));
        row.curve.keys.add(key(2f, 2f));

        row.curve.setInterp(Interpolation.CUBIC);

        // by level 1 → 1, 2 → 2, 3 → 4: the middle key's slope is (4 − 1) / (3 − 1)
        MagnitudeRow.CurveKey middle = row.curve.keys.get(2);
        assertEquals(1.5f, middle.inTangent, 1e-4f);
        assertEquals(1.5f, middle.outTangent, 1e-4f);
        assertEquals(0f, row.curve.keys.get(0).inTangent, 1e-4f, "flat at the ends");
        assertEquals(0f, row.curve.keys.get(1).outTangent, 1e-4f);

        // one tangent of an author's, on an end key: the middle one, which would have had an automatic one, keeps its 0
        MagnitudeRow authored = new MagnitudeRow();
        authored.curve.keys.add(key(1f, 1f));
        authored.curve.keys.add(key(2f, 2f));
        authored.curve.keys.add(key(3f, 4f));
        authored.curve.keys.getFirst().outTangent = 7f;
        authored.curve.setInterp(Interpolation.CUBIC);
        assertEquals(7f, authored.curve.keys.getFirst().outTangent, 1e-4f, "an author's tangent stays");
        assertEquals(0f, authored.curve.keys.get(1).inTangent, 1e-4f, "and no key is given one");
        assertEquals(0f, authored.curve.keys.get(1).outTangent, 1e-4f);
    }

    /**
     * ⭐ <b>An attribute-based magnitude's number and curve are its coefficient's</b>, held apart from a scalable
     * float's: switching the form one way and back loses neither — a −5 damage with its level curve does not become a
     * coefficient of −5 with that curve, and the coefficient's curve comes back as it was.
     */
    @Test
    void theCoefficientsCurveIsHeldApartFromTheNumbers() {
        MagnitudeRow row = MagnitudeRow.of(EffectMagnitude.scalable(-5f, linear(1f, 3f, 1f, 3f)));
        row.type = MagnitudeType.ATTRIBUTE_BASED;
        assertEquals(1f, row.toMagnitude().value(), 1e-4f, "the coefficient's own 1");
        assertNull(row.toMagnitude().curve(), "and no curve of its own yet");
        row.coefficientCurve.keys.add(key(1f, 2f));
        row.type = MagnitudeType.SCALABLE_FLOAT;
        assertEquals(-5f, row.toMagnitude().value(), 1e-4f, "⭐ the number as it was");
        assertEquals(3f, row.toMagnitude().curve().valueAt(3f), 1e-4f, "⭐ and its curve");
        row.type = MagnitudeType.ATTRIBUTE_BASED;
        assertEquals(2f, row.toMagnitude().curve().valueAt(1f), 1e-4f, "⭐ the coefficient's curve back");
    }

    /**
     * An attribute-based magnitude's coefficient starts at 1, as Unreal's {@code FAttributeBasedFloat::Coefficient}
     * does — not at the number a scalable float had, which a −5 damage would make a coefficient of −5. And each form
     * keeps its own number through a switch and back.
     */
    @Test
    void anAttributeBasedMagnitudeStartsAtACoefficientOfOne() {
        MagnitudeRow row = new MagnitudeRow();
        row.value = -5f;

        row.type = com.lowdragmc.entitystudio.core.effects.MagnitudeType.ATTRIBUTE_BASED;
        assertEquals(1f, row.toMagnitude().value(), 1e-4f);

        row.type = com.lowdragmc.entitystudio.core.effects.MagnitudeType.SCALABLE_FLOAT;
        assertEquals(-5f, row.toMagnitude().value(), 1e-4f);
    }

    /**
     * A capture an author starts reads the source's attribute, live — Unreal's
     * {@code FGameplayEffectAttributeCaptureDefinition} defaults ({@code GameplayEffectAttributeCaptureDefinition.h:27-31}),
     * for a magnitude's and a scoped modifier's alike.
     */
    @Test
    void aNewCaptureIsTheSourcesAndLive() {
        MagnitudeRow row = new MagnitudeRow();
        assertEquals(AttributeCapture.Side.SOURCE, row.captureSide);
        assertFalse(row.snapshot);
        EffectExecutionRow.ScopedRow scoped = new EffectExecutionRow.ScopedRow();
        assertEquals(AttributeCapture.Side.SOURCE, scoped.side);
        assertFalse(scoped.snapshot);
    }

    private static MagnitudeRow.CurveKey key(float level, float multiplier) {
        MagnitudeRow.CurveKey key = new MagnitudeRow.CurveKey();
        key.level = level;
        key.multiplier = multiplier;
        return key;
    }

    /** Its cues and their two switches (doc 33 §29), field by field — and a cue row with no tags is not saved. */
    @Test
    void theCuesSurviveBeingOpenedAndSaved() {
        EffectDef original = EffectDef.builder("estest:cued")
                .lasting(3f)
                .cue(new com.lowdragmc.entitystudio.core.effects.EffectCue(
                        com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse("gameplaycue.cued"),
                        com.lowdragmc.entitystudio.core.attributes.AttributeRef.of("es:health"),
                        2f,
                        4f))
                .requireModifierSuccessToTriggerCues(false)
                .suppressStackingCues(true)
                .build();

        EffectDocument document = EffectDocument.of(original);
        document.cueRows().add(new EffectDocument.CueRow());
        EffectDef round = document.toDef(original.id());

        assertEquals(original.cues(), round.cues());
        assertFalse(round.requireModifierSuccessToTriggerCues());
        assertTrue(round.suppressStackingCues());
    }

    /**
     * And the execution's own contents, field by field — the count matching is not enough, because
     * an empty row counts too.
     */
    @Test
    void anExecutionKeepsItsFormulaItsTagsItsScopedModifiersAndItsFollowUps() {
        EffectDef round = EffectDocument.of(full()).toDef("estest:round");

        assertEquals(1, round.executions().size());
        ExecutionDef execution = round.executions().getFirst();
        assertEquals(DamageExecution.ID, execution.calculation());
        assertTrue(
                execution.passedInTags().hasTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of("damage.fire")),
                "passed-in tags");

        assertEquals(2, execution.scopedModifiers().size(), "scoped modifiers");
        ScopedModifier overArmour = execution.scopedModifiers().getFirst();
        assertEquals(AttributeSets.ARMOR, overArmour.capture().attribute().id());
        assertEquals(AttributeCapture.Side.TARGET, overArmour.capture().side());
        assertEquals(ModOp.ADD_BASE, overArmour.op());
        assertEquals(-5f, overArmour.magnitude().value(), 1e-4f);
        assertTrue(overArmour.transientName().isEmpty(), "the first one is capture-backed");

        ScopedModifier crit = execution.scopedModifiers().get(1);
        assertEquals(DamageExecution.MULTIPLIER, crit.transientName());
        assertEquals(2f, crit.magnitude().value(), 1e-4f);

        assertEquals(1, execution.conditionalEffects().size());
        assertEquals("estest:ignite", execution.conditionalEffects().getFirst().effect());
        assertTrue(execution
                .conditionalEffects()
                .getFirst()
                .requiredSourceTags()
                .hasTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of("state.enraged")));
    }

    /**
     * ⚠️ A row an author added and changed their mind about does not become an execution.
     *
     * <p>{@code ArrayConfiguratorGroup}'s add button makes a blank row immediately, so "added one and
     * left it" is the ordinary state of a list somebody is halfway through editing — and a blank
     * execution row that reached the asset would be a calculation-less row, which in Unreal's rules
     * means "apply my conditional effects unconditionally". Of nothing. Every time.
     */
    @Test
    void aBlankExecutionRowIsNotSaved() {
        EffectDocument document = new EffectDocument();
        document.executionRows().add(new EffectExecutionRow());

        assertTrue(document.toDef("estest:blank").executions().isEmpty());
    }

    /** ⚠️ And a conditional row with no effect named is dropped rather than saved as an empty ref. */
    @Test
    void aConditionalRowWithNoEffectIsDropped() {
        EffectExecutionRow row = new EffectExecutionRow();
        row.calculation = DamageExecution.ID;
        row.conditionals.add(new EffectExecutionRow.ConditionalRow());

        assertTrue(row.toDef().conditionalEffects().isEmpty());
    }

    /**
     * ⚠️⚠️ The document holds <b>copies</b>. It goes on being edited after {@code toDef}, and an
     * asset that changed under the runtime because somebody typed in the inspector would be a bug
     * nobody could reproduce.
     */
    @Test
    void whatWasBuiltDoesNotChangeWhenTheDocumentDoes() {
        EffectDocument document = EffectDocument.of(full());
        EffectDef built = document.toDef("estest:built");

        document.executionRows().getFirst().passedInTags.clear();
        document.executionRows().getFirst().calculation = "estest:something_else";

        assertEquals(DamageExecution.ID, built.executions().getFirst().calculation());
        assertFalse(built.executions().getFirst().passedInTags().explicit().isEmpty());
    }

    private static final GameplayTag AMOUNT = GameplayTag.of("data.test.amount");

    private static ClipCurve linear(float... levelsThenValues) {
        int n = levelsThenValues.length / 2;
        float[] times = java.util.Arrays.copyOfRange(levelsThenValues, 0, n);
        float[] values = java.util.Arrays.copyOfRange(levelsThenValues, n, levelsThenValues.length);
        return new ClipCurve("level", Interpolation.LINEAR, times, values);
    }

    /**
     * <b>Every field an effect has, each away from its default</b> — {@link #theFixtureSetsEveryFieldAnEffectHas}
     * holds it to that. Every magnitude form somewhere, curves linear and cubic, every component kind with its fields
     * filled, an execution with both scoped shapes and a conditional effect, the overflow, a cue.
     */
    private static EffectDef everything() {
        GameplayTagContainer fire = GameplayTagContainer.parse("damage.fire");
        GameplayTagContainer enraged = GameplayTagContainer.parse("state.enraged");
        // ⚠️ a curve name and an interpolation of their own: the document's defaults are "level" and Linear, and a
        // field held at its default is a field the round trip cannot tell was dropped
        ClipCurve cubic = new ClipCurve(
                "by_rank", Interpolation.CUBIC, new float[] {1f, 4f}, new float[] {0f, 1f, 0.5f, 0.25f, 3f, 0f});
        ClipCurve steps = new ClipCurve("level", Interpolation.STEP, new float[] {1f, 3f}, new float[] {2f, 4f});
        return EffectDef.builder("estest:everything")
                .lasting(EffectMagnitude.setByCaller(AMOUNT))
                .maxDuration(EffectMagnitude.scalable(20f, steps))
                // false: the document's own default is Unreal's true
                .every(EffectMagnitude.scalable(1.5f, cubic), false)
                .periodInhibitionPolicy(com.lowdragmc.entitystudio.core.effects.PeriodInhibitionPolicy.RESET_PERIOD)
                .modifier(new EffectModifier(
                        AttributeRef.of(AttributeSets.HEALTH),
                        ModOp.ADD_BASE,
                        EffectMagnitude.scalable(-2f, linear(1f, 5f, 1f, 3f)),
                        fire,
                        enraged))
                .modifier(EffectModifier.of(
                        AttributeSets.ARMOR,
                        ModOp.MULTIPLY_ADDITIVE,
                        EffectMagnitude.fromAttribute(
                                        0.5f,
                                        new AttributeCapture(
                                                AttributeRef.of(AttributeSets.MAX_HEALTH),
                                                AttributeCapture.Side.SOURCE,
                                                AttributeCapture.Calculation.BASE_VALUE,
                                                false),
                                        1f,
                                        2f)
                                // each of the three numbers its own curve, one of them a step curve
                                .withLevelCurves(linear(1f, 4f, 1f, 2f), steps, linear(2f, 6f, 1f, 0.5f))
                                // a name and a cubic of its own, and a key at zero, where a fresh row lands
                                .withAttributeCurve(new ClipCurve(
                                        "armour_to_reduction",
                                        Interpolation.CUBIC,
                                        new float[] {0f, 10f, 50f},
                                        new float[] {0f, 0f, 0f, 0f, 0.5f, 0.01f, 0f, 0.8f, 0f}))))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, EffectMagnitude.setByCaller(AMOUNT)))
                .modifier(EffectModifier.of(
                        AttributeSets.ARMOR, ModOp.ADD_BASE, EffectMagnitude.setByCallerName("legacy_amount")))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, EffectMagnitude.custom("estest:calc")))
                .execution(new ExecutionDef(
                        DamageExecution.ID,
                        fire,
                        List.of(
                                ScopedModifier.over(
                                        new AttributeCapture(
                                                AttributeRef.of(AttributeSets.ARMOR),
                                                AttributeCapture.Side.SOURCE,
                                                AttributeCapture.Calculation.BASE_VALUE,
                                                true),
                                        ModOp.MULTIPLY_ADDITIVE,
                                        EffectMagnitude.setByCaller(AMOUNT)),
                                ScopedModifier.transientValue(
                                        DamageExecution.MULTIPLIER,
                                        ModOp.DIVIDE_ADDITIVE,
                                        EffectMagnitude.scalable(2f, steps))),
                        List.of(new ConditionalEffect("estest:ignite", enraged))))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse("state.burning")))
                .component(new EffectComponents.AssetTags(GameplayTagContainer.parse("effect.poison")))
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(
                                GameplayTagContainer.parse("state.wet"),
                                GameplayTagContainer.parse("state.dry"),
                                GameplayTagQuery.parse("any(state.cold)")),
                        new GameplayTagRequirements(
                                GameplayTagContainer.parse("state.alive"),
                                GameplayTagContainer.parse("state.warded"),
                                GameplayTagQuery.parse("none(state.immune)")),
                        GameplayTagQuery.parse("any(state.cured)")))
                .component(new EffectComponents.BlockAbilityTags(GameplayTagContainer.parse("ability.cast")))
                .component(new EffectComponents.CancelAbilityTags(GameplayTagContainer.parse("ability.channel")))
                .component(new EffectComponents.Immunity(List.of(
                        new com.lowdragmc.entitystudio.core.effects.EffectQuery(
                                GameplayTagQuery.parse("any(state.wet)"),
                                GameplayTagQuery.parse("any(effect.frost)"),
                                GameplayTagQuery.parse("all(source.spell)"),
                                GameplayTagQuery.parse("none(state.calm)"),
                                AttributeRef.of(AttributeSets.ARMOR),
                                null,
                                "estest:chill",
                                List.of(),
                                null),
                        com.lowdragmc.entitystudio.core.effects.EffectQuery.ofEffectTags(
                                GameplayTagQuery.parse("any(effect.ice)")))))
                .component(new EffectComponents.RemoveOtherEffects(GameplayTagQuery.parse("any(effect.regen)")))
                .component(new EffectComponents.ChanceToApply(EffectMagnitude.scalable(0.25f, linear(1f, 3f, 1f, 3f))))
                .component(new EffectComponents.AdditionalEffects(
                        true,
                        List.of(
                                new ConditionalEffect(
                                        "estest:spark",
                                        GameplayTagContainer.parse("state.enraged"),
                                        ConditionalEffect.RemovalPolicy.REMOVE_GRANTED_EFFECT_ON_END,
                                        2),
                                ConditionalEffect.of("estest:glow")),
                        List.of("estest:ash"),
                        List.of("estest:ember"),
                        List.of("estest:shatter")))
                .component(new EffectComponents.GrantAbilities(List.of(new EffectComponents.GrantAbilities.AbilityGrant(
                        "estest:flame",
                        EffectMagnitude.scalable(1f, linear(1f, 2f, 1f, 2f)),
                        3,
                        EffectComponents.GrantAbilities.RemovalPolicy.REMOVE_ABILITY_ON_END))))
                .component(new EffectComponents.UIData("estest.name", "estest.description", "estest:icon"))
                .component(new EffectComponents.ApplyVanillaMobEffect("minecraft:slowness", 2))
                .stacking(Stacking.Type.AGGREGATE_BY_SOURCE, 3)
                .stackPolicies(
                        Stacking.DurationPolicy.EXTEND_DURATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.REMOVE_SINGLE_STACK_AND_REFRESH_DURATION)
                .overflow(List.of("estest:burst"), true)
                .clearStackOnOverflow(true)
                .factorInStackCount(false)
                .cue(new com.lowdragmc.entitystudio.core.effects.EffectCue(
                        GameplayTagContainer.parse("gameplaycue.burn"), AttributeRef.of(AttributeSets.HEALTH), 1f, 5f))
                .requireModifierSuccessToTriggerCues(false)
                .suppressStackingCues(true)
                .build();
    }

    /** An effect with one of everything. */
    private static EffectDef full() {
        return EffectDef.builder("estest:full")
                .lasting(6f)
                .every(1.5f, true)
                .stacking(com.lowdragmc.entitystudio.core.effects.Stacking.Type.AGGREGATE_BY_TARGET, 3)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -2f))
                .component(new com.lowdragmc.entitystudio.core.effects.EffectComponents.AssetTags(
                        GameplayTagContainer.parse("effect.poison")))
                .execution(new ExecutionDef(
                        DamageExecution.ID,
                        GameplayTagContainer.parse("damage.fire"),
                        List.of(
                                ScopedModifier.over(
                                        new AttributeCapture(
                                                AttributeRef.of(AttributeSets.ARMOR),
                                                AttributeCapture.Side.TARGET,
                                                AttributeCapture.Calculation.MAGNITUDE,
                                                false),
                                        ModOp.ADD_BASE,
                                        EffectMagnitude.constant(-5f)),
                                ScopedModifier.transientValue(
                                        DamageExecution.MULTIPLIER, ModOp.ADD_BASE, EffectMagnitude.constant(2f))),
                        List.of(new ConditionalEffect("estest:ignite", GameplayTagContainer.parse("state.enraged")))))
                .build();
    }

    /**
     * An effect the editor made is the same definition as its file read back — not just the same bytes: a second
     * application stacks only onto the same definition, so one applied from the editor's copy and one from the file
     * were two effects where a stack limit of one said one.
     */
    @Test
    void anEffectFromTheEditorIsTheSameDefinitionAsItsFile() {
        EffectDocument document = new EffectDocument();
        document.setDuration(com.lowdragmc.entitystudio.core.effects.EffectDuration.HAS_DURATION);
        document.setDurationSeconds(30f);
        document.setStacking(Stacking.Type.AGGREGATE_BY_TARGET, 1);
        EffectDef made = document.toDef("estest:trail");
        assertEquals(made, EffectCodec.read("estest:trail", EffectCodec.write(made)));
    }
}
