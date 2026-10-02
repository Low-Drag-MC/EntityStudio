package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.ConditionalEffect;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.ExecutionDef;
import com.lowdragmc.entitystudio.core.effects.ScopedModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
     * ⭐ <b>A full effect survives a round trip through the editor.</b> Every list, every policy,
     * every number.
     */
    @Test
    void everythingAnEffectHasSurvivesBeingOpenedAndSaved() {
        EffectDef original = full();

        EffectDef round = EffectDocument.of(original).toDef(original.id());

        assertEquals(original.duration(), round.duration());
        assertEquals(original.durationMagnitude().value(), round.durationMagnitude().value(), 1e-4f);
        assertEquals(original.period().value(), round.period().value(), 1e-4f);
        assertEquals(original.executeOnApplication(), round.executeOnApplication());
        assertEquals(original.stacking(), round.stacking());
        assertEquals(original.stackLimit(), round.stackLimit());
        assertEquals(original.stackDuration(), round.stackDuration());
        assertEquals(original.stackPeriod(), round.stackPeriod());
        assertEquals(original.stackExpiration(), round.stackExpiration());
        assertEquals(original.modifiers().size(), round.modifiers().size(), "modifiers");
        assertEquals(original.components().size(), round.components().size(), "components");
        assertEquals(original.executions().size(), round.executions().size(), "executions");
    }

    /** Its cues and their two switches (doc 33 §29), field by field — and a cue row with no tags is not saved. */
    @Test
    void theCuesSurviveBeingOpenedAndSaved() {
        EffectDef original = EffectDef.builder("estest:cued").lasting(3f)
                .cue(new com.lowdragmc.entitystudio.core.effects.EffectCue(
                        com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse("gameplaycue.cued"),
                        com.lowdragmc.entitystudio.core.attributes.AttributeRef.of("es:health"), 2f, 4f))
                .requireModifierSuccessToTriggerCues(false).suppressStackingCues(true).build();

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
        assertTrue(execution.passedInTags().hasTag(
                com.lowdragmc.entitystudio.core.tags.GameplayTag.of("damage.fire")), "passed-in tags");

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
        assertTrue(execution.conditionalEffects().getFirst().requiredSourceTags().hasTag(
                com.lowdragmc.entitystudio.core.tags.GameplayTag.of("state.enraged")));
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

    /** An effect with one of everything. */
    private static EffectDef full() {
        return EffectDef.builder("estest:full")
                .lasting(6f)
                .every(1.5f, true)
                .stacking(com.lowdragmc.entitystudio.core.effects.Stacking.Type.AGGREGATE_BY_TARGET, 3)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -2f))
                .component(new com.lowdragmc.entitystudio.core.effects.EffectComponents.AssetTags(
                        GameplayTagContainer.parse("effect.poison")))
                .execution(new ExecutionDef(DamageExecution.ID,
                        GameplayTagContainer.parse("damage.fire"),
                        List.of(ScopedModifier.over(
                                        new AttributeCapture(AttributeRef.of(AttributeSets.ARMOR),
                                                AttributeCapture.Side.TARGET,
                                                AttributeCapture.Calculation.MAGNITUDE, false),
                                        ModOp.ADD_BASE, EffectMagnitude.constant(-5f)),
                                ScopedModifier.transientValue(DamageExecution.MULTIPLIER,
                                        ModOp.ADD_BASE, EffectMagnitude.constant(2f))),
                        List.of(new ConditionalEffect("estest:ignite",
                                GameplayTagContainer.parse("state.enraged")))))
                .build();
    }
}
