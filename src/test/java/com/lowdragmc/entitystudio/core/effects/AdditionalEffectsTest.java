package com.lowdragmc.entitystudio.core.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>Unreal 5.8's Additional Effects component</b> ({@code AdditionalEffectsGameplayEffectComponent.cpp}) — what an
 * effect brings on application, under the applier's tags and made afresh or from the application, and what it brings as
 * it comes off by how it ended; what it brought that comes off with it; and a count taken down rather than the whole
 * effect (doc 33 §38a).
 */
class AdditionalEffectsTest {

    private static final float EPS = 1e-4f;
    private static final GameplayTag AMOUNT = GameplayTag.of("data.test.additional_amount");
    private static final GameplayTag ENRAGED = GameplayTag.of("state.test.enraged");

    /** One armour a stack, stacking to five on the target, lasting ten seconds. */
    private static EffectDef plate(String id) {
        return EffectDef.builder(id)
                .lasting(10f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .build();
    }

    /** As much health as the Set By Caller says, at once. */
    private static EffectDef jolt(String id) {
        return EffectDef.instant(
                id, EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, EffectMagnitude.setByCaller(AMOUNT)));
    }

    private static EffectDef with(String id, float seconds, EffectComponents.AdditionalEffects additional) {
        return EffectDef.builder(id).lasting(seconds).component(additional).build();
    }

    // ---- on application ----

    /**
     * ⭐ <b>What it brings on application waits for the applier's tags</b> — Unreal's {@code CanApply} on the captured
     * source's actor tags ({@code .cpp:44}, {@code GameplayEffect.cpp:1507-1511}): an enraged attacker's strike brings
     * the burn, a calm one's does not.
     */
    @Test
    void whatItBringsOnApplicationWaitsForTheAppliersTags() {
        Body body = new Body();
        body.library.put("es:plate", plate("es:plate"));
        EffectDef strike = with(
                "es:strike",
                5f,
                new EffectComponents.AdditionalEffects(
                        false,
                        List.of(new ConditionalEffect("es:plate", GameplayTagContainer.of(ENRAGED))),
                        List.of(),
                        List.of(),
                        List.of()));

        body.effects.apply(EffectSpec.of(strike).captureSourceTags(GameplayTagContainer.of()), 0);
        assertEquals(0f, body.armour(), EPS, "a calm applier: nothing");
        body.effects.apply(EffectSpec.of(strike).captureSourceTags(GameplayTagContainer.of(ENRAGED)), 0);
        assertEquals(1f, body.armour(), EPS, "an enraged one: the plate");
    }

    /**
     * ⭐ <b>Made from the application when the component says so</b> — Unreal's
     * {@code bOnApplicationCopyDataFromOriginalSpec} and {@code InitializeFromLinkedSpec} ({@code .cpp:47-51}): the
     * follow-up reads the application's Set By Caller numbers, where one made afresh reads none.
     */
    @Test
    void madeFromTheApplicationItReadsItsSetByCaller() {
        Body body = new Body();
        body.library.put("es:jolt", jolt("es:jolt"));
        EffectDef copied = with(
                "es:copied",
                5f,
                new EffectComponents.AdditionalEffects(
                        true, List.of(ConditionalEffect.of("es:jolt")), List.of(), List.of(), List.of()));
        EffectDef fresh = with(
                "es:fresh",
                5f,
                new EffectComponents.AdditionalEffects(
                        false, List.of(ConditionalEffect.of("es:jolt")), List.of(), List.of(), List.of()));

        body.effects.apply(EffectSpec.of(fresh).setByCaller(AMOUNT, -3f), 0);
        assertEquals(20f, body.health(), EPS, "made afresh, it reads no Set By Caller");
        body.effects.apply(EffectSpec.of(copied).setByCaller(AMOUNT, -3f), 0);
        assertEquals(17f, body.health(), EPS, "made from the application, it reads its −3");
    }

    // ---- as it comes off ----

    /**
     * ⭐⭐ <b>What comes on as it comes off goes by how it ended</b> — Unreal's {@code OnCompleteNormal} when it runs out,
     * {@code OnCompletePrematurely} when it is taken off early, {@code OnCompleteAlways} either way ({@code .cpp:99-115}).
     */
    @Test
    void whatComesOnAsItComesOffGoesByHowItEnded() {
        Body body = new Body();
        for (String id : List.of("es:always", "es:normal", "es:early")) {
            body.library.put(id, EffectDef.builder(id).lasting(30f).build());
        }
        EffectDef freeze = with(
                "es:freeze",
                1f,
                new EffectComponents.AdditionalEffects(
                        false, List.of(), List.of("es:always"), List.of("es:normal"), List.of("es:early")));

        body.effects.apply(EffectSpec.of(freeze), 0);
        body.effects.tick(1.1f);
        assertEquals(List.of("es:normal", "es:always"), ids(body), "ran out: Normal, then Always");

        for (ActiveEffect effect : List.copyOf(body.effects.list())) {
            body.effects.remove(effect.handle());
        }
        int handle = body.effects.apply(EffectSpec.of(freeze), 0);
        body.effects.remove(handle);
        assertEquals(List.of("es:early", "es:always"), ids(body), "taken off early: Prematurely, then Always");
    }

    /** The effects on the body, in the order they went on. */
    private static List<String> ids(Body body) {
        List<String> ids = new ArrayList<>();
        for (ActiveEffect effect : body.effects.list()) {
            ids.add(effect.def().id());
        }
        return ids;
    }

    /**
     * ⭐⭐ <b>What it brought comes off with it, as many stacks as it says</b> — {@code RemoveGrantedEffectOnEnd} with
     * {@code StackCountToRemove} ({@code .cpp:117-127}, {@code GameplayEffect.h:510-518}): two of three stacks; all of
     * them at -1; none when it keeps its own lifetime.
     */
    @Test
    void whatItBroughtComesOffWithItAsManyStacksAsItSays() {
        Body body = new Body();
        body.library.put("es:plate", plate("es:plate"));
        body.library.put("es:mail", plate("es:mail"));
        body.library.put("es:hide", plate("es:hide"));
        EffectDef armoured = with(
                "es:armoured",
                10f,
                new EffectComponents.AdditionalEffects(
                        false,
                        List.of(
                                new ConditionalEffect(
                                        "es:plate",
                                        null,
                                        ConditionalEffect.RemovalPolicy.REMOVE_GRANTED_EFFECT_ON_END,
                                        2),
                                new ConditionalEffect(
                                        "es:mail",
                                        null,
                                        ConditionalEffect.RemovalPolicy.REMOVE_GRANTED_EFFECT_ON_END,
                                        -1),
                                ConditionalEffect.of("es:hide")),
                        List.of(),
                        List.of(),
                        List.of()));

        int first = body.effects.apply(EffectSpec.of(armoured), 0);
        body.effects.apply(EffectSpec.of(armoured), 0);
        body.effects.apply(EffectSpec.of(armoured), 0);
        assertEquals(9f, body.armour(), EPS, "three of each");
        body.effects.remove(first);

        assertEquals(1, stacksOf(body, "es:plate"), "two of the plate's three stacks off");
        assertEquals(-1, stacksOf(body, "es:mail"), "the whole mail off");
        assertEquals(3, stacksOf(body, "es:hide"), "the hide keeps its own lifetime");
        assertEquals(4f, body.armour(), EPS);
    }

    /**
     * ⚠️ As Unreal's, <b>every</b> effect of that definition on the body comes off — a query by definition
     * ({@code .cpp:123-125}), not a list of what this one applied: a plate somebody else put on goes too.
     */
    @Test
    void everyEffectOfThatDefinitionComesOffWhoeverAppliedIt() {
        Body body = new Body();
        body.library.put(
                "es:plate",
                EffectDef.builder("es:plate")
                        .lasting(10f)
                        .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                        .build());
        EffectDef armoured = with(
                "es:armoured",
                10f,
                new EffectComponents.AdditionalEffects(
                        false,
                        List.of(new ConditionalEffect(
                                "es:plate", null, ConditionalEffect.RemovalPolicy.REMOVE_GRANTED_EFFECT_ON_END, -1)),
                        List.of(),
                        List.of(),
                        List.of()));
        body.effects.apply(EffectSpec.of(body.library.get("es:plate")), 0);
        int handle = body.effects.apply(EffectSpec.of(armoured), 0);
        assertEquals(2f, body.armour(), EPS);

        body.effects.remove(handle);
        assertEquals(0f, body.armour(), EPS, "both plates");
    }

    /**
     * ⭐⭐ <b>A removal that sets off another takes each stack once</b> — Unreal holds the list still while it takes
     * effects off by query ({@code GameplayEffect.cpp:5697-5698}). The blessing comes off, and a stack of every slow with
     * it: the newest slow, two stacks, loses one; the older one comes off whole and shatters, and the shatter takes off
     * the ward under both — which must not bring the newest slow round again.
     */
    @Test
    void aRemovalThatSetsOffAnotherTakesEachStackOnce() {
        Body body = new Body();
        body.library.put("es:ward", EffectDef.builder("es:ward").lasting(30f).build());
        body.library.put(
                "es:shatter",
                EffectDef.builder("es:shatter")
                        .component(
                                new EffectComponents.RemoveOtherEffects(List.of(EffectQuery.ofDefinition("es:ward"))))
                        .build());
        body.library.put(
                "es:slow",
                EffectDef.builder("es:slow")
                        .lasting(30f)
                        .stacking(Stacking.Type.AGGREGATE_BY_SOURCE, 5)
                        .component(new EffectComponents.AdditionalEffects(
                                false, List.of(), List.of(), List.of(), List.of("es:shatter")))
                        .build());
        EffectDef blessing = with(
                "es:blessing",
                30f,
                new EffectComponents.AdditionalEffects(
                        false,
                        List.of(new ConditionalEffect(
                                "es:slow", null, ConditionalEffect.RemovalPolicy.REMOVE_GRANTED_EFFECT_ON_END, 1)),
                        List.of(),
                        List.of(),
                        List.of()));

        body.effects.apply(EffectSpec.of(body.library.get("es:ward")), 0);
        int handle = body.effects.apply(EffectSpec.of(blessing), 0);
        body.effects.apply(EffectSpec.of(body.library.get("es:slow")), 5);
        body.effects.apply(EffectSpec.of(body.library.get("es:slow")), 5);
        assertEquals(List.of("es:ward", "es:blessing", "es:slow", "es:slow"), ids(body));

        body.effects.remove(handle);
        assertEquals(List.of("es:slow"), ids(body), "the older slow and the ward gone");
        assertEquals(1, stacksOf(body, "es:slow"), "⭐⭐ the newest slow lost one stack, not two");
    }

    /**
     * ⭐⭐ <b>What comes on as it comes off sees the applier as it is then</b> — Unreal reads the instigator's tags again
     * for every spec it makes ({@code RecaptureSourceActorTags}, {@code GameplayEffect.cpp:1859-1863}), the linked one a
     * removal brings included: the attacker who froze them calm and is enraged by the time the freeze breaks gets the
     * shatter's enraged bonus. When the body cannot look the applier up, what the freeze captured stands.
     */
    @Test
    void whatComesOnAsItComesOffSeesTheApplierAsItIsThen() {
        Body body = new Body();
        body.library.put(
                "es:shatter",
                EffectDef.instant(
                        "es:shatter",
                        new EffectModifier(
                                AttributeRef.of(AttributeSets.HEALTH),
                                ModOp.ADD_BASE,
                                EffectMagnitude.constant(-5f),
                                GameplayTagContainer.of(ENRAGED),
                                GameplayTagContainer.EMPTY)));
        EffectDef freeze = with(
                "es:freeze",
                30f,
                new EffectComponents.AdditionalEffects(false, List.of(), List.of("es:shatter"), List.of(), List.of()));

        body.effects.remove(body.effects.apply(EffectSpec.of(freeze).captureSourceTags(GameplayTagContainer.of()), 0));
        assertEquals(20f, body.health(), EPS, "nobody to look up: calm, as the freeze captured them");

        body.instigatorTagsNow = GameplayTagContainer.of(ENRAGED);
        body.effects.remove(body.effects.apply(EffectSpec.of(freeze).captureSourceTags(GameplayTagContainer.of()), 0));
        assertEquals(15f, body.health(), EPS, "⭐⭐ enraged by the time it broke: the shatter's bonus");
    }

    /** What comes off with it is the authority's to take off, as what comes on is ({@code .cpp:12-19}). */
    @Test
    void aCopyThatDoesNotDecideTakesNothingOff() {
        Body body = new Body();
        body.library.put("es:plate", plate("es:plate"));
        EffectDef armoured = with(
                "es:armoured",
                10f,
                new EffectComponents.AdditionalEffects(
                        false,
                        List.of(new ConditionalEffect(
                                "es:plate", null, ConditionalEffect.RemovalPolicy.REMOVE_GRANTED_EFFECT_ON_END, -1)),
                        List.of(),
                        List.of(),
                        List.of()));
        int handle = body.effects.apply(EffectSpec.of(armoured), 0);
        body.authority = false;
        body.effects.remove(handle);
        assertEquals(1, stacksOf(body, "es:plate"));
    }

    // ---- a count taken down ----

    /**
     * ⭐ <b>Taking stacks off is not taking the effect off</b> — Unreal's {@code RemoveActiveGameplayEffect(Handle,
     * StacksToRemove)} ({@code GameplayEffect.cpp:4834-4840}): fewer stacks, the modifiers worth fewer, the count's
     * listeners told — and none of what a removal brings; as many or more stacks than it has, or none named, and the
     * whole effect comes off.
     */
    @Test
    void takingStacksOffIsNotTakingTheEffectOff() {
        Body body = new Body();
        body.library.put(
                "es:always", EffectDef.builder("es:always").lasting(30f).build());
        EffectDef plate = EffectDef.builder("es:plate")
                .lasting(10f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .component(new EffectComponents.AdditionalEffects(List.of(), List.of("es:always")))
                .build();
        int handle = 0;
        for (int i = 0; i < 4; i++) {
            handle = body.effects.apply(EffectSpec.of(plate), 0);
        }
        List<Integer> told = new ArrayList<>();
        body.effects.byHandle(handle).events().onStackChanged.add(change -> told.add(change.newStackCount()));

        assertFalse(body.effects.remove(handle, 3), "a count taken down is no removal");
        assertEquals(1, stacksOf(body, "es:plate"));
        assertEquals(1f, body.armour(), EPS, "its modifiers worth one stack");
        assertEquals(List.of(1), told, "the count's listeners told");
        assertEquals(-1, stacksOf(body, "es:always"), "and nothing a removal brings");

        assertTrue(body.effects.remove(handle, 1), "as many as it has: the whole effect");
        assertNull(body.effects.byHandle(handle));
        assertEquals(1, stacksOf(body, "es:always"), "and now what a removal brings");
    }

    private static int stacksOf(Body body, String id) {
        for (ActiveEffect effect : body.effects.list()) {
            if (effect.def().id().equals(id)) {
                return effect.stacks();
            }
        }
        return -1;
    }
}
