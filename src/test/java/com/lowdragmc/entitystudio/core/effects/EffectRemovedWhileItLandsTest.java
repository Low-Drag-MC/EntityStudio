package com.lowdragmc.entitystudio.core.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * An effect taken off while it is still going on (doc 33 §26.7): a cure whose ability starts on the tag the poison
 * grants — a tag-triggered ability doing exactly what it is for — runs inside the poison's own application. The tag
 * goes on, the trigger fires, the cure takes the poison off, and only then does the application get back to the rest
 * of it.
 *
 * <p>Unreal holds its list under a scope lock for the whole application ({@code GAMEPLAYEFFECT_SCOPE_LOCK} in
 * {@code ApplyGameplayEffectSpec}) and executes a period "on application" on the next tick, against a handle that by
 * then names nothing ({@code SetTimerForNextTick}, {@code ExecutePeriodicGameplayEffect}). So in Unreal a poison cured
 * as it lands never bites. But Unreal adds the effect's tags one at a time, each tag's delegates running at once
 * ({@code UAbilitySystemComponent::UpdateTagMap_Internal}): the cure fires on the first tag and takes the effect off,
 * the removal's decrement of a tag not yet held is dropped ({@code UpdateExplicitTags}), and the add loop then grants
 * the second tag for good. Unreal leaks it; we hold the removal until the effect has finished going on, so nothing it
 * held is left behind. Stricter than Unreal, on purpose.
 */
class EffectRemovedWhileItLandsTest {

    private static final GameplayTag POISON = GameplayTag.of("effect.poison");
    private static final GameplayTag POISONED = GameplayTag.of("state.poisoned");
    private static final GameplayTag SICK = GameplayTag.of("state.sick");

    private static final class Log implements ActiveEffects.Listener {
        final List<String> lines = new ArrayList<>();
        final List<EffectRemovalInfo> removals = new ArrayList<>();

        @Override
        public void applied(EffectSpec spec, int handle) {
            lines.add("applied " + spec.def().id());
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
    }

    /** Takes off every poison the moment {@link #POISONED} goes on — the cure's whole graph. */
    private static void cureOn(Body body, GameplayTag tag) {
        body.onTagAdded = added -> {
            if (added.equals(tag)) {
                body.effects.removeMatching(EffectQuery.matchAnyEffectTags(GameplayTagContainer.of(POISON)), null);
            }
        };
    }

    /**
     * A poison that bites on application, cured by the first of the two tags it grants: it comes off whole — neither
     * tag held — it never bites, and what it tells says it went on and then came off, in that order.
     *
     * <p>The second tag is the trap: it was never granted when the cure ran. An effect undone as though it had finished
     * going on releases what it never took, and then the rest of its going on takes it for good.
     */
    @Test
    void aPoisonCuredAsItLandsComesOffWholeAndNeverBites() {
        Body body = new Body();
        Log log = new Log();
        body.effects.setListener(log);
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(5f)
                .every(1f, true)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(POISON)))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(POISONED, SICK)))
                .build();
        float before = body.health();
        cureOn(body, POISONED);

        body.effects.apply(EffectSpec.of(poison), 0);

        assertTrue(body.effects.list().isEmpty(), "the poison is off");
        assertEquals(before, body.health(), 1e-4f, "and it never bit");
        assertEquals(0, body.tagCount(POISONED), "the tag the cure answered is not held");
        assertEquals(0, body.tagCount(SICK), "nor the one it had not granted yet, which is not held either");
        assertEquals(
                List.of("added es:poison", "removed es:poison", "applied es:poison"),
                log.lines,
                "it went on, came off, and the application that did both is told last");
        assertTrue(log.removals.getFirst().prematureRemoval(), "a cure is a premature removal");
    }

    /** The same for a buff that holds a number: cured as it lands, the number goes back to what it was. */
    @Test
    void aBuffCuredAsItLandsLeavesNoModifierBehind() {
        Body body = new Body();
        EffectDef buff = EffectDef.builder("es:tainted_ward")
                .lasting(5f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 4f))
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(POISON)))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(POISONED)))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(SICK)))
                .build();
        float before = body.armour();
        cureOn(body, POISONED);

        body.effects.apply(EffectSpec.of(buff), 0);

        assertTrue(body.effects.list().isEmpty(), "the buff is off");
        assertEquals(before, body.armour(), 1e-4f, "and its armour with it");
        assertEquals(0, body.tagCount(POISONED));
        assertEquals(0, body.tagCount(SICK), "the second component's tag, granted by nobody, is held by nobody");
    }

    /**
     * And taken off twice over — the cure answers both tags — it comes off once: one removal told, nothing released
     * twice.
     */
    @Test
    void curedTwiceAsItLandsItComesOffOnce() {
        Body body = new Body();
        Log log = new Log();
        body.effects.setListener(log);
        EffectDef poison = EffectDef.builder("es:poison")
                .lasting(5f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(POISON)))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(POISONED, SICK)))
                .build();
        body.onTagAdded = added ->
                body.effects.removeMatching(EffectQuery.matchAnyEffectTags(GameplayTagContainer.of(POISON)), null);

        body.effects.apply(EffectSpec.of(poison), 0);

        assertEquals(1, log.removals.size(), "one removal: " + log.lines);
        assertEquals(0, body.tagCount(POISONED));
        assertEquals(0, body.tagCount(SICK));
    }
}
