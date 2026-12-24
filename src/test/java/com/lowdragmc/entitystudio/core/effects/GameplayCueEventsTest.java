package com.lowdragmc.entitystudio.core.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * When an effect's cues play (doc 33 §29) — Unreal's {@code InvokeGameplayCueEvent} call sites, each read off a
 * log in order: going on and coming off, waking and sleeping, executing (behind its gate), a stack landing again, a
 * client's copy that arrives new or late, and a prediction the server's copy takes over.
 */
class GameplayCueEventsTest {

    private static final GameplayTag CUE = GameplayTag.of("gameplaycue.test.glow");
    private static final GameplayTag SECOND_CUE = GameplayTag.of("gameplaycue.test.hum");
    private static final GameplayTag CALM = GameplayTag.of("state.calm");

    /** Every cue event and the two delegates around it, one line each. */
    private static final class Log implements ActiveEffects.Listener {
        final List<String> lines = new ArrayList<>();
        Map<String, Float> lastModified = Map.of();

        @Override
        public void added(ActiveEffect effect) {
            lines.add("added");
        }

        @Override
        public void removed(ActiveEffect effect, EffectRemovalInfo info) {
            lines.add("removed");
        }

        @Override
        public void gameplayCue(
                EffectSpec spec, int handle, GameplayCueEvent event, Map<String, Float> modified, boolean sent) {
            lines.add(event.name() + (sent ? " sent" : ""));
            lastModified = modified;
        }
    }

    private static Body body(Log log) {
        Body body = new Body();
        body.effects.setListener(log);
        return body;
    }

    private static EffectDef.Builder glowing(String id) {
        return EffectDef.builder(id).cue(EffectCue.of(GameplayTagContainer.of(CUE)));
    }

    @Test
    void aLastingEffectsCuesGoOnBeforeItIsToldAddedAndComeOffBeforeItIsToldRemoved() {
        Log log = new Log();
        Body body = body(log);
        EffectDef buff = glowing("es:glow")
                .lasting(10f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 4f))
                .build();

        int handle = body.effects.apply(EffectSpec.of(buff), 0);
        assertEquals(List.of("ON_ACTIVE", "WHILE_ACTIVE", "added"), log.lines);
        assertEquals(4f, log.lastModified.get(AttributeSets.ARMOR), 1e-4f, "what it does, for the cue's magnitude");
        assertEquals(1, body.tagCount(CUE), "the body holds the cue's tag while the effect is on it");

        log.lines.clear();
        body.effects.remove(handle);
        assertEquals(List.of("REMOVED", "removed"), log.lines);
        assertEquals(0, body.tagCount(CUE));
    }

    @Test
    void anInstantEffectPlaysItsExecutionOnlyWhenSomethingItDidLanded() {
        Log log = new Log();
        Body body = body(log);
        body.with(AttributeSets.HEALTH, 20f);

        body.effects.apply(
                EffectSpec.of(glowing("es:hit")
                        .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -3f))
                        .build()),
                0);
        assertEquals(List.of("EXECUTED sent"), log.lines, "an execution is sent: no copy can see it");
        assertEquals(-3f, log.lastModified.get(AttributeSets.HEALTH), 1e-4f);

        // a modifier on an attribute this body has not got lands nowhere — Unreal's InternalExecuteMod fails
        log.lines.clear();
        EffectModifier nowhere = new EffectModifier(
                AttributeRef.of("estest:mana"),
                ModOp.ADD_BASE,
                EffectMagnitude.constant(-1f),
                GameplayTagContainer.EMPTY,
                GameplayTagContainer.EMPTY);
        body.effects.apply(EffectSpec.of(glowing("es:miss").modifier(nowhere).build()), 0);
        assertEquals(List.of(), log.lines, "nothing landed, so nothing plays");

        body.effects.apply(
                EffectSpec.of(glowing("es:miss_anyway")
                        .modifier(nowhere)
                        .requireModifierSuccessToTriggerCues(false)
                        .build()),
                0);
        assertEquals(List.of("EXECUTED sent"), log.lines, "unless the effect does not ask for success");

        // and an effect with nothing to execute at all always plays — a pure "flash"
        log.lines.clear();
        body.effects.apply(EffectSpec.of(glowing("es:flash").build()), 0);
        assertEquals(List.of("EXECUTED sent"), log.lines);
    }

    /**
     * Damage the body refused did not land: its cue does not play, and what else the effect did still does — told
     * without the damage. An effect that does not ask for success plays all the same.
     */
    @Test
    void damageTheBodyRefusedPlaysNoCue() {
        Log log = new Log();
        Body body = body(log);
        body.with(AttributeSets.HEALTH, 20f);
        EffectModifier three = EffectModifier.of(AttributeSets.DAMAGE, ModOp.ADD_BASE, 3f);
        EffectDef blow = glowing("es:blow").modifier(three).build();

        body.effects.apply(EffectSpec.of(blow), 0);
        assertEquals(List.of("EXECUTED sent"), log.lines, "taken: seen");
        assertEquals(17f, body.health(), 1e-4f);

        log.lines.clear();
        body.refusesDamage = true;
        body.effects.apply(EffectSpec.of(blow), 0);
        assertEquals(List.of(), log.lines, "refused: nothing to see");
        assertEquals(17f, body.health(), 1e-4f);

        body.effects.apply(
                EffectSpec.of(glowing("es:blow_and_sunder")
                        .modifier(three)
                        .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 2f))
                        .build()),
                0);
        assertEquals(List.of("EXECUTED sent"), log.lines, "the armour changed, and is seen");
        assertEquals(Map.of(AttributeSets.ARMOR, 2f), log.lastModified, "the refused damage is not in what it did");

        log.lines.clear();
        body.effects.apply(
                EffectSpec.of(glowing("es:blow_anyway")
                        .modifier(three)
                        .requireModifierSuccessToTriggerCues(false)
                        .build()),
                0);
        assertEquals(List.of("EXECUTED sent"), log.lines, "unless the effect does not ask for success");
    }

    /** Each tick of a poison is asked for itself: quiet while the body refuses it, seen again once it does not. */
    @Test
    void aTickTheBodyRefusedPlaysNoCue() {
        Log log = new Log();
        Body body = body(log);
        body.with(AttributeSets.HEALTH, 20f);
        body.effects.apply(
                EffectSpec.of(glowing("es:poison")
                        .lasting(10f)
                        .every(1f, false)
                        .modifier(EffectModifier.of(AttributeSets.DAMAGE, ModOp.ADD_BASE, 1f))
                        .build()),
                0);
        log.lines.clear();

        body.refusesDamage = true;
        body.effects.tick(1f);
        assertEquals(List.of(), log.lines);
        body.refusesDamage = false;
        body.effects.tick(1f);
        assertEquals(List.of("EXECUTED sent"), log.lines);
        assertEquals(19f, body.health(), 1e-4f);
    }

    @Test
    void aCalculationThatPlayedTheCuesItselfStopsTheEngineFromPlayingThem() {
        Executions.register("estest:cue_handled", (context, output) -> {
            output.add(AttributeSets.HEALTH, -1f);
            output.markGameplayCuesHandledManually();
        });
        Log log = new Log();
        Body body = body(log);
        body.with(AttributeSets.HEALTH, 20f);

        body.effects.apply(
                EffectSpec.of(
                        glowing("es:handled").execution("estest:cue_handled").build()),
                0);

        assertEquals(19f, body.health(), 1e-4f, "it ran");
        assertEquals(List.of(), log.lines);
    }

    @Test
    void eachPeriodicTickIsAnExecution() {
        Log log = new Log();
        Body body = body(log);
        body.with(AttributeSets.HEALTH, 20f);
        EffectDef poison = glowing("es:poison_cue")
                .lasting(10f)
                .every(1f, false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();

        body.effects.apply(EffectSpec.of(poison), 0);
        log.lines.clear();
        body.effects.tick(1f);
        body.effects.tick(1f);

        assertEquals(List.of("EXECUTED sent", "EXECUTED sent"), log.lines);
    }

    @Test
    void anEffectWithTwoCuesTellsEachEventOnce() {
        // the listener plays every cue of the effect; told once per cue as well, each would play twice — Unreal's
        // AddActiveGameplayEffectGrantedTagsAndModifiers loops the cues around a call that loops them again
        Log log = new Log();
        Body body = body(log);
        EffectDef twice = EffectDef.builder("es:two_cues")
                .lasting(5f)
                .cue(EffectCue.of(GameplayTagContainer.of(CUE)))
                .cue(EffectCue.of(GameplayTagContainer.of(SECOND_CUE)))
                .build();

        body.effects.apply(EffectSpec.of(twice), 0);

        assertEquals(List.of("ON_ACTIVE", "WHILE_ACTIVE", "added"), log.lines);
        assertEquals(1, body.tagCount(CUE));
        assertEquals(1, body.tagCount(SECOND_CUE));
    }

    @Test
    void aStackLandingPlaysTheCuesAgainAndSendsThemUnlessTheEffectSuppressesIt() {
        Log log = new Log();
        Body body = body(log);
        EffectDef stacking = glowing("es:stacks")
                .lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 3)
                .build();
        body.effects.apply(EffectSpec.of(stacking), 0);
        log.lines.clear();

        body.effects.apply(EffectSpec.of(stacking), 0);
        assertEquals(List.of("ON_ACTIVE sent", "WHILE_ACTIVE sent"), log.lines);
        assertEquals(1, body.tagCount(CUE), "still one effect holding the tag");

        Log quiet = new Log();
        Body other = body(quiet);
        EffectDef suppressed = glowing("es:quiet_stacks")
                .lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 3)
                .suppressStackingCues(true)
                .build();
        other.effects.apply(EffectSpec.of(suppressed), 0);
        quiet.lines.clear();
        other.effects.apply(EffectSpec.of(suppressed), 0);
        assertEquals(List.of(), quiet.lines);
    }

    @Test
    void goingToSleepTakesTheCuesOffAndWakingPutsThemBack() {
        Log log = new Log();
        Body body = body(log);
        body.addTag(CALM, 1);
        EffectDef focus = glowing("es:focus")
                .infinite()
                .component(new EffectComponents.TargetTagRequirements(
                        null,
                        new GameplayTagRequirements(GameplayTagContainer.of(CALM), GameplayTagContainer.EMPTY, null),
                        null))
                .build();
        body.effects.apply(EffectSpec.of(focus), 0);
        log.lines.clear();

        body.removeTag(CALM, 1);
        body.effects.tick(0.05f);
        assertEquals(List.of("REMOVED"), log.lines, "asleep");
        assertEquals(0, body.tagCount(CUE));

        log.lines.clear();
        body.addTag(CALM, 1);
        body.effects.tick(0.05f);
        assertEquals(List.of("ON_ACTIVE", "WHILE_ACTIVE", "added"), log.lines, "awake again");
        assertEquals(1, body.tagCount(CUE));
    }

    @Test
    void aClientsCopyPlaysAfterItsListAndOnlySeesANewOneGoOn() {
        Log log = new Log();
        Body body = body(log);
        long[] now = {1_000L};
        body.effects.setClock(() -> now[0]);
        EffectDef buff = glowing("es:copy_glow").lasting(100f).build();

        ActiveEffect fresh = body.effects.addMirror(5, EffectSpec.of(buff), 0, 1, 100f, 990L, 0f, new float[0]);
        assertEquals(List.of("added"), log.lines, "nothing until the rest of the list is in");
        body.effects.flushMirrorCues();
        assertEquals(List.of("added", "ON_ACTIVE", "WHILE_ACTIVE"), log.lines, "new: it went on in front of us");

        log.lines.clear();
        body.effects.removeMirror(fresh);
        assertEquals(List.of("REMOVED", "removed"), log.lines);

        // a body that came into view with it on, a minute in: it is on, and nobody saw it go on
        log.lines.clear();
        body.effects.addMirror(6, EffectSpec.of(buff), 0, 1, 100f, 0L, 0f, new float[0]);
        body.effects.flushMirrorCues();
        assertEquals(List.of("added", "WHILE_ACTIVE"), log.lines);
    }

    @Test
    void aPredictionTheServersCopyTakesOverPlaysOnceAndComesOffWithTheCopy() {
        Log log = new Log();
        Body body = body(log);
        long[] now = {500L};
        body.effects.setClock(() -> now[0]);
        EffectDef buff = glowing("es:predicted_glow").lasting(10f).build();
        List<ActiveEffect> made = new ArrayList<>();
        body.effects.applyPredicted(EffectSpec.of(buff), 0, new ActiveEffects.PredictionSink() {
            @Override
            public void added(ActiveEffect effect) {
                made.add(effect);
            }

            @Override
            public void stacked(ActiveEffect effect, int stacks) {}
        });
        assertEquals(List.of("ON_ACTIVE", "WHILE_ACTIVE", "added"), log.lines, "played as it was predicted");

        log.lines.clear();
        ActiveEffect copy = body.effects.addMirror(9, EffectSpec.of(buff), 0, 1, 10f, 500L, 0f, new float[0]);
        body.effects.flushMirrorCues();
        assertEquals(List.of("added"), log.lines, "the server's copy does not play it again");

        log.lines.clear();
        body.effects.remove(made.getFirst().handle()); // the key caught up
        assertEquals(List.of("removed"), log.lines, "and the prediction going takes nothing off");
        assertEquals(1, body.tagCount(CUE), "the copy still holds the tag");

        log.lines.clear();
        body.effects.removeMirror(copy);
        assertEquals(List.of("REMOVED", "removed"), log.lines);
    }

    @Test
    void aPredictedInstantEffectPlaysItsExecutionAndNothingElse() {
        Log log = new Log();
        Body body = body(log);
        body.with(AttributeSets.HEALTH, 20f);
        EffectDef hit = glowing("es:predicted_hit")
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -2f))
                .build();
        List<ActiveEffect> made = new ArrayList<>();
        body.effects.applyPredicted(EffectSpec.of(hit), 0, new ActiveEffects.PredictionSink() {
            @Override
            public void added(ActiveEffect effect) {
                made.add(effect);
            }

            @Override
            public void stacked(ActiveEffect effect, int stacks) {}
        });
        assertEquals(List.of("added", "EXECUTED sent"), log.lines);
        assertEquals(-2f, log.lastModified.get(AttributeSets.HEALTH), 1e-4f, "what it would do, for the magnitude");
        assertEquals(0, body.tagCount(CUE), "nothing went on, so no tag is held");

        log.lines.clear();
        body.effects.remove(made.getFirst().handle());
        assertEquals(List.of("removed"), log.lines, "a cue that never went on does not come off");
    }
}
