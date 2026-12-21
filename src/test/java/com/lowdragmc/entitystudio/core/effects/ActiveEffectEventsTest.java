package com.lowdragmc.entitystudio.core.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * What the effect layer tells (doc 33 §26) — Unreal's effect delegates, each at the moment Unreal tells it and
 * on the copies Unreal tells it on: {@link ActiveEffects.Listener} for any effect on a body,
 * {@link ActiveEffect#events()} for one; and the tags one application grants on top of its effect's
 * ({@link EffectSpec#dynamicGrantedTags}), which come and go with the same moments.
 *
 * <p>Every test reads a log of what was told, in order, rather than a count — "told" and "told at the right time" are
 * different claims, and the second is the one Unreal's order is about.
 */
class ActiveEffectEventsTest {

    private static final float EPS = 1e-4f;
    private static final GameplayTag STUNNED = GameplayTag.of("state.stunned");
    private static final GameplayTag BURNING = GameplayTag.of("state.burning");
    private static final GameplayTag TOTEM = GameplayTag.of("buff.totem");
    private static final GameplayTag FIRE = GameplayTag.of("damage.fire");

    /** Writes down every call, as one line each, in the order it came. */
    private static final class Log implements ActiveEffects.Listener {
        final List<String> lines = new ArrayList<>();
        final List<EffectRemovalInfo> removals = new ArrayList<>();

        @Override
        public void applied(EffectSpec spec, int handle) {
            lines.add("applied " + spec.def().id() + " " + (handle > 0 ? "active" : handle == 0 ? "instant" : "?"));
        }

        @Override
        public void added(ActiveEffect effect) {
            lines.add("added " + effect.def().id());
        }

        @Override
        public void periodicExecuted(ActiveEffect effect, EffectSpec executed) {
            lines.add("periodic " + effect.def().id());
        }

        @Override
        public void removed(ActiveEffect effect, EffectRemovalInfo info) {
            lines.add("removed " + effect.def().id());
            removals.add(info);
        }

        @Override
        public void immunityBlocked(EffectSpec blocked, ActiveEffect immunity) {
            lines.add("blocked " + blocked.def().id() + " by " + immunity.def().id());
        }
    }

    private static Log listen(Body body) {
        Log log = new Log();
        body.effects.setListener(log);
        return log;
    }

    private static EffectDef buff(String id, float seconds) {
        return EffectDef.builder(id)
                .lasting(seconds)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 2f))
                .build();
    }

    // ---- the body's ----------------------------------------------------------------------------

    /**
     * Applied is every application that went through — instant, new, a stack onto one already here — and nothing else:
     * not a refusal, not a periodic execution (Unreal tells it at the end of {@code ApplyGameplayEffectSpecToSelf}; the
     * period has its own). Added is narrower than its name: a new lasting effect, not a stack.
     */
    @Test
    void appliedIsEveryApplicationAndAddedOnlyANewLastingOne() {
        Body body = new Body();
        Log log = listen(body);
        EffectDef hit = EffectDef.instant("es:hit", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
        EffectDef stacking = EffectDef.builder("es:stacking")
                .lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 3)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .build();

        body.effects.apply(EffectSpec.of(hit), 0);
        body.effects.apply(EffectSpec.of(stacking), 0);
        body.effects.apply(EffectSpec.of(stacking), 0);

        assertEquals(
                List.of(
                        "applied es:hit instant",
                        "added es:stacking",
                        "applied es:stacking active",
                        "applied es:stacking active"),
                log.lines,
                "the second stacking application is applied, not added");
    }

    /**
     * Told after the effects it brought with it — Unreal applies those in the effect's {@code OnApplied} before it
     * tells anybody.
     */
    @Test
    void anApplicationIsToldAfterWhatItBroughtWithIt() {
        Body body = new Body();
        Log log = listen(body);
        body.library.put(
                "es:scorch",
                EffectDef.instant("es:scorch", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)));
        EffectDef fire = EffectDef.builder("es:fire")
                .lasting(3f)
                .component(new EffectComponents.AdditionalEffects(List.of("es:scorch"), List.of()))
                .build();

        body.effects.apply(EffectSpec.of(fire), 0);

        assertEquals(List.of("added es:fire", "applied es:scorch instant", "applied es:fire active"), log.lines);
    }

    /** A period is its own event, one per execution, on the authority that runs it. */
    @Test
    void eachPeriodicExecutionIsToldAndIsNotAnApplication() {
        Body body = new Body();
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(10f)
                .every(1f, false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();
        body.effects.apply(EffectSpec.of(poison), 0);
        Log log = listen(body);

        body.effects.tick(3.5f);

        assertEquals(List.of("periodic es:poison", "periodic es:poison", "periodic es:poison"), log.lines);
    }

    /**
     * A removal says whether it was premature — a cure, a removal by handle — or the clock running out (Unreal's
     * {@code RemoveActiveGameplayEffect} vs {@code CheckDuration}), and it is told once the effect's tags and modifiers
     * are already gone: the effect's own {@code OnEffectRemoved} first, then the body's
     * ({@code InternalOnActiveGameplayEffectRemoved}).
     */
    @Test
    void aRemovalSaysWhetherItWasPrematureAndIsToldOnceTheEffectIsGone() {
        Body body = new Body();
        Log log = listen(body);
        EffectDef stun = EffectDef.builder("es:stun")
                .lasting(2f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(List.of(STUNNED))))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 4f))
                .build();

        int cured = body.effects.apply(EffectSpec.of(stun), 0);
        ActiveEffect first = body.effects.byHandle(cured);
        List<String> seen = new ArrayList<>();
        first.events()
                .onEffectRemoved
                .add(info -> seen.add("own: stunned=" + body.tags.hasTag(STUNNED) + " armour=" + body.armour()));
        assertTrue(body.effects.remove(cured));

        body.effects.apply(EffectSpec.of(stun), 0);
        body.effects.tick(2.1f);

        assertEquals(
                List.of("own: stunned=false armour=0.0"),
                seen,
                "the effect's own listener heard it after its tag and its armour were gone");
        assertEquals(2, log.removals.size());
        assertTrue(log.removals.get(0).prematureRemoval(), "a removal by handle is premature");
        assertFalse(log.removals.get(1).prematureRemoval(), "running out is not");
        assertSame(first, log.removals.get(0).activeEffect());
        assertEquals(1, log.removals.get(0).stackCount());
    }

    /** Removing by query, and by the effect's own removal requirement, are premature too. */
    @Test
    void aCureAndARemovalRequirementArePremature() {
        Body body = new Body();
        Log log = listen(body);
        EffectDef burn = EffectDef.builder("es:burn")
                .lasting(10f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(List.of(FIRE))))
                .build();
        EffectDef chill = EffectDef.builder("es:chill")
                .lasting(10f)
                .component(new EffectComponents.TargetTagRequirements(
                        null, null, GameplayTagQuery.matchingAny(GameplayTagContainer.of(List.of(BURNING)))))
                .build();

        body.effects.apply(EffectSpec.of(burn), 0);
        body.effects.apply(EffectSpec.of(chill), 0);
        body.effects.removeMatching(
                EffectQuery.ofEffectTags(GameplayTagQuery.matchingAny(GameplayTagContainer.of(List.of(FIRE)))), null);
        body.hold(BURNING);
        body.effects.tick(0.05f);

        assertEquals(
                List.of("es:burn", "es:chill"),
                log.removals.stream()
                        .map(info -> info.activeEffect().def().id())
                        .toList());
        assertTrue(log.removals.stream().allMatch(EffectRemovalInfo::prematureRemoval));
    }

    /** An immunity that turns an application away names itself, and nothing is applied. */
    @Test
    void anImmunityThatTurnsAnEffectAwayIsTold() {
        Body body = new Body();
        Log log = listen(body);
        EffectDef ward = EffectDef.builder("es:ward")
                .infinite()
                .component(new EffectComponents.Immunity(
                        GameplayTagQuery.matchingAny(GameplayTagContainer.of(List.of(FIRE)))))
                .build();
        EffectDef burn = EffectDef.builder("es:burn")
                .lasting(3f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(List.of(FIRE))))
                .build();

        body.effects.apply(EffectSpec.of(ward), 0);
        log.lines.clear();
        assertEquals(-1, body.effects.apply(EffectSpec.of(burn), 0));

        assertEquals(List.of("blocked es:burn by es:ward"), log.lines);
    }

    // ---- sleep and waking --------------------------------------------------------------------

    /**
     * Added is every time an effect's tags and modifiers go on — so every wake, not only the first (Unreal broadcasts
     * it at the end of {@code AddActiveGameplayEffectGrantedTagsAndModifiers}, reached from
     * {@code SetActiveGameplayEffectInhibit}); and the effect's own listener hears each change. An effect that arrives
     * dormant was never awake and tells nobody.
     */
    @Test
    void wakingIsAddedAgainAndTheEffectHearsEachChange() {
        Body body = new Body();
        Log log = listen(body);
        EffectDef regen = EffectDef.builder("es:regen")
                .lasting(30f)
                .component(new EffectComponents.TargetTagRequirements(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.of(List.of(STUNNED)),
                                GameplayTagQuery.EMPTY),
                        null))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 3f))
                .build();

        body.hold(STUNNED);
        int handle = body.effects.apply(EffectSpec.of(regen), 0);
        List<String> own = new ArrayList<>();
        body.effects
                .byHandle(handle)
                .events()
                .onInhibitionChanged
                .add(change -> own.add("inhibited=" + change.inhibited()));
        assertEquals(List.of("applied es:regen active"), log.lines, "it arrived asleep: applied, not added");

        body.drop(STUNNED);
        body.effects.tick(0.05f);
        body.hold(STUNNED);
        body.effects.tick(0.05f);
        body.drop(STUNNED);
        body.effects.tick(0.05f);

        assertEquals(List.of("applied es:regen active", "added es:regen", "added es:regen"), log.lines);
        assertEquals(List.of("inhibited=false", "inhibited=true", "inhibited=false"), own);
        assertEquals(3f, body.armour(), EPS);
    }

    // ---- one effect's stacks and clock ---------------------------------------------------------

    /**
     * A stack onto one already here moves its clock and then its count — Unreal's {@code OnDurationChange} before
     * {@code OnStackCountChange}, both in {@code ApplyGameplayEffectSpec}; a stack that runs out one at a time tells
     * both again.
     */
    @Test
    void aStackMovesTheClockThenTheCount() {
        Body body = new Body();
        long[] now = {100L};
        body.effects.setClock(() -> now[0]);
        EffectDef stacking = EffectDef.builder("es:stacking")
                .lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 3)
                .stackPolicies(
                        Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.REMOVE_SINGLE_STACK_AND_REFRESH_DURATION)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .build();
        int handle = body.effects.apply(EffectSpec.of(stacking), 0);
        List<String> own = new ArrayList<>();
        var events = body.effects.byHandle(handle).events();
        events.onTimeChanged.add(
                change -> own.add("time from " + change.startTick() + " for " + change.durationSeconds()));
        events.onStackChanged.add(
                change -> own.add("stacks " + change.previousStackCount() + "→" + change.newStackCount()));

        now[0] = 120L;
        body.effects.apply(EffectSpec.of(stacking), 0);
        now[0] = 240L;
        body.effects.tick(5.1f);

        assertEquals(List.of("time from 120 for 5.0", "stacks 1→2", "time from 240 for 5.0", "stacks 2→1"), own);
    }

    /** A stack onto one already at its limit, refused, moves nothing and says nothing. */
    @Test
    void aStackTheLimitRefusesTellsNothing() {
        Body body = new Body();
        Log log = listen(body);
        EffectDef capped = EffectDef.builder("es:capped")
                .lasting(5f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 1)
                .stackPolicies(
                        Stacking.DurationPolicy.NEVER_REFRESH,
                        Stacking.PeriodPolicy.NEVER_RESET,
                        Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK)
                .overflow(List.of(), true)
                .build();
        int handle = body.effects.apply(EffectSpec.of(capped), 0);
        List<String> own = new ArrayList<>();
        body.effects.byHandle(handle).events().onStackChanged.add(change -> own.add("stacks"));
        log.lines.clear();

        assertEquals(-1, body.effects.apply(EffectSpec.of(capped), 0));
        assertTrue(own.isEmpty());
        assertTrue(log.lines.isEmpty(), "a refused application is not applied");
    }

    // ---- a client's copies -----------------------------------------------------------------

    /**
     * A client's copy is added, moved and removed as the authority's numbers arrive (Unreal's
     * {@code PostReplicatedAdd / Change}, {@code PreReplicatedRemove}) — but never applied, and never removed
     * prematurely: the copy does not learn why the authority's came off.
     */
    @Test
    void aCopyIsAddedMovedAndRemovedButNeverApplied() {
        Body body = new Body();
        Log log = listen(body);
        EffectDef buff = buff("es:buff", 5f);
        ActiveEffect copy = body.effects.addMirror(7, EffectSpec.of(buff), 0, 1, 5f, 100L, 0f, new float[] {2f});
        List<String> own = new ArrayList<>();
        copy.events().onStackChanged.add(change -> own.add("stacks " + change.newStackCount()));
        copy.events().onTimeChanged.add(change -> own.add("time " + change.startTick()));

        body.effects.updateMirror(copy, 2, 5f, 140L, 0f, new float[] {2f});
        body.effects.removeMirror(copy);

        assertEquals(List.of("added es:buff", "removed es:buff"), log.lines);
        assertEquals(List.of("time 140", "stacks 2"), own);
        assertFalse(log.removals.getFirst().prematureRemoval());
    }

    // ---- the tags one application grants ------------------------------------------------------

    /**
     * Tags granted by the application rather than the asset are held exactly as the asset's are — while it is on and
     * awake, as Unreal's {@code DynamicGrantedTags} go on and off beside the asset's in
     * {@code Add/RemoveActiveGameplayEffectGrantedTagsAndModifiers}: on with it, off while it sleeps, back when it
     * wakes, gone when it goes.
     */
    @Test
    void anApplicationsOwnGrantedTagsAreHeldWhileTheEffectIsOnAndAwake() {
        Body body = new Body();
        EffectDef buff = EffectDef.builder("es:buff")
                .lasting(30f)
                .component(new EffectComponents.TargetTagRequirements(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.of(List.of(STUNNED)),
                                GameplayTagQuery.EMPTY),
                        null))
                .build();

        int handle = body.effects.apply(
                EffectSpec.of(buff).addDynamicGrantedTags(GameplayTagContainer.of(List.of(TOTEM))), 0);
        assertTrue(body.tags.hasTag(TOTEM), "on with it");
        body.hold(STUNNED);
        body.effects.tick(0.05f);
        assertFalse(body.tags.hasTag(TOTEM), "off while it sleeps");
        body.drop(STUNNED);
        body.effects.tick(0.05f);
        assertTrue(body.tags.hasTag(TOTEM), "back when it wakes");
        body.effects.remove(handle);
        assertFalse(body.tags.hasTag(TOTEM), "gone when it goes");

        body.hold(STUNNED);
        body.effects.apply(EffectSpec.of(buff).addDynamicGrantedTags(GameplayTagContainer.of(List.of(TOTEM))), 0);
        assertFalse(body.tags.hasTag(TOTEM), "and never on for one that arrives asleep");
    }

    /** A client's copy holds them too, as it holds the asset's. */
    @Test
    void aCopyHoldsTheApplicationsGrantedTags() {
        Body body = new Body();
        ActiveEffect copy = body.effects.addMirror(
                3,
                EffectSpec.of(buff("es:buff", 5f)).addDynamicGrantedTags(GameplayTagContainer.of(List.of(TOTEM))),
                0,
                1,
                5f,
                0L,
                0f,
                new float[] {2f});
        assertTrue(body.tags.hasTag(TOTEM));
        body.effects.removeMirror(copy);
        assertFalse(body.tags.hasTag(TOTEM));
    }

    /** All the tags an application grants — the asset's and its own — as a query asks them. */
    @Test
    void allGrantedTagsAreTheAssetsAndTheApplications() {
        EffectDef stun = EffectDef.builder("es:stun")
                .lasting(1f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(List.of(STUNNED))))
                .build();
        EffectSpec spec = EffectSpec.of(stun).addDynamicGrantedTags(GameplayTagContainer.of(List.of(TOTEM)));
        assertTrue(spec.allGrantedTags().hasTag(STUNNED));
        assertTrue(spec.allGrantedTags().hasTag(TOTEM));
    }

    // ---- captured tags ------------------------------------------------------------------------

    /**
     * What the receiver held is captured before the effect's own tags go on — Unreal's
     * {@code ApplyGameplayEffectSpec} captures {@code CapturedTargetTags} before it adds the effect — so an effect
     * never sees its own grant as something the target already had.
     */
    @Test
    void theReceiversTagsAreCapturedBeforeTheEffectsOwnGoOn() {
        Body body = new Body();
        body.hold(BURNING);
        EffectDef stun = EffectDef.builder("es:stun")
                .lasting(1f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(List.of(STUNNED))))
                .build();
        EffectSpec spec = EffectSpec.of(stun);

        body.effects.apply(spec, 0);

        assertTrue(spec.capturedTargetTags().hasTag(BURNING));
        assertFalse(spec.capturedTargetTags().hasTag(STUNNED));
        assertTrue(body.tags.hasTag(STUNNED));
    }

    /**
     * A modifier's source requirement asks what the applier held when the spec was made — captured into it, Unreal's
     * {@code CapturedSourceTags} — not what the receiver holds. Before specs carried it, a spec with an applier asked
     * the receiver.
     */
    @Test
    void aSourceRequirementAsksTheAppliersCapturedTags() {
        GameplayTag enraged = GameplayTag.of("state.enraged");
        EffectDef strike = EffectDef.builder("es:strike")
                .lasting(5f)
                .modifier(new EffectModifier(
                        AttributeRef.of(AttributeSets.ARMOR),
                        ModOp.ADD_BASE,
                        EffectMagnitude.constant(3f),
                        GameplayTagContainer.of(List.of(enraged)),
                        GameplayTagContainer.EMPTY))
                .build();
        Body attacker = new Body();
        Body victim = new Body();
        victim.hold(enraged); // the receiver being enraged is not the question

        victim.effects.apply(
                new EffectSpec(strike, 1, EffectContext.NONE, attacker.attributes).captureSourceTags(attacker.tags), 0);
        assertEquals(0f, victim.armour(), EPS, "a calm applier's strike does not count, however the victim feels");

        attacker.hold(enraged);
        victim.effects.apply(
                new EffectSpec(strike, 1, EffectContext.NONE, attacker.attributes).captureSourceTags(attacker.tags), 0);
        assertEquals(3f, victim.armour(), EPS, "an enraged applier's does");

        EffectSpec captured =
                new EffectSpec(strike, 1, EffectContext.NONE, attacker.attributes).captureSourceTags(attacker.tags);
        attacker.drop(enraged);
        assertTrue(captured.aggregatedSourceTags().hasTag(enraged), "captured, not read again later");
    }

    /** What the spec says about itself counts as the source's too — its asset tags, the effect's and its own. */
    @Test
    void theAggregatedSourceTagsIncludeTheSpecsOwn() {
        EffectDef burn = EffectDef.builder("es:burn")
                .lasting(1f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(List.of(FIRE))))
                .build();
        EffectSpec spec = EffectSpec.of(burn)
                .captureSourceTags(GameplayTagContainer.of(List.of(BURNING)))
                .addDynamicAssetTags(GameplayTagContainer.of(List.of(TOTEM)));
        GameplayTagContainer aggregated = spec.aggregatedSourceTags();
        assertTrue(aggregated.hasTag(BURNING));
        assertTrue(aggregated.hasTag(FIRE));
        assertTrue(aggregated.hasTag(TOTEM));
        assertNotNull(spec.capturedSourceTags());
    }
}
