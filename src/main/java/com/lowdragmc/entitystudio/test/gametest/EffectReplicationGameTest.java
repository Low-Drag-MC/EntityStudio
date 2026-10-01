package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.EffectReplicationMode;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.shared;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>A client's copies of the authority's effects</b> — Unreal's replicated {@code ActiveGameplayEffects}: who is
 * sent the list under each replication mode, and what a client does with it (its own handles, the authority's
 * numbers and clock, its own inhibition, nothing the authority did along the way).
 *
 * <p>⚠️ Read into client copies through the fields a client reads — see {@link AbilityCopies}.
 */
@GameTestHolder(EntityStudio.MODID)
public class EffectReplicationGameTest {

    private static final String BATCH = "effect_replication";
    private static final float EPS = 1e-4f;
    private static final GameplayTag MIGHTY = GameplayTag.of("rep.mighty");
    private static final GameplayTag STUNNED = GameplayTag.of("rep.stunned");

    private EffectReplicationGameTest() {
    }

    /** +5 max health for thirty seconds, stacking to three, granting a tag — registered, so a client can find it. */
    private static EffectDef might() {
        return GameplayEffects.define(EffectDef.builder("estest:rep_might").lasting(30f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 3)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 5f))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(MIGHTY)))
                .build());
    }

    /**
     * ⭐ <b>Under Full every client holds a copy</b>, and works out from it what the effect does: the modifier at
     * the stack count, the tag. The copy is filed under the authority's handle and carries one of its own.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void underFullEveryClientHoldsACopy(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy other = loaded(new Copy(false));
        Copy owner = loaded(new Copy(true));
        int handle = server.applyEffect(EffectSpec.of(might()), 0);
        server.applyEffect(EffectSpec.of(might()), 0);
        tell(server, other);
        tell(server, owner);

        for (Copy copy : List.of(other, owner)) {
            String who = copy == owner ? "the owner" : "another client";
            assertEq(helper, who + " holds one copy", 1, copy.active().size());
            ActiveEffect held = copy.active().getFirst();
            assertTrue(helper, who + "'s is a copy, filed under the server's handle",
                    held.isMirror() && held.replicationId() == handle);
            assertEq(helper, who + "'s copy has both stacks", 2, held.stacks());
            assertEq(helper, who + " works out the modifier at two stacks", 30f,
                    copy.attribute(AttributeSets.MAX_HEALTH), EPS);
            assertTrue(helper, who + " holds the tag it grants", copy.hasTag(MIGHTY));
        }

        server.applyEffect(EffectSpec.of(might()), 0);
        tell(server, other);
        assertEq(helper, "a third stack reaches the copy", 35f, other.attribute(AttributeSets.MAX_HEALTH), EPS);

        assertTrue(helper, "the server takes it off", server.removeEffect(handle));
        tell(server, other);
        tell(server, owner);
        assertTrue(helper, "and every copy goes with it", other.active().isEmpty() && owner.active().isEmpty());
        assertEq(helper, "with its modifier", 20f, other.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertTrue(helper, "and its tag", !other.hasTag(MIGHTY) && !owner.hasTag(MIGHTY));
        helper.succeed();
    }

    /**
     * <b>Mixed sends the list to the owner alone, Minimal to nobody</b> — Unreal's {@code COND_OwnerOnly} and
     * {@code COND_Never} ({@code GameplayEffect.cpp:5183-5217}); the others are told the tags instead, and under
     * Minimal the owner is told nothing, which is why Unreal says Minimal is not for a body a player owns.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void mixedSendsTheListToTheOwnerAloneAndMinimalToNobody(GameTestHelper helper) {
        AbilitySystemComponent mixed = loaded(new AbilitySystemComponent());
        mixed.setReplicationMode(EffectReplicationMode.MIXED);
        AbilitySystemComponent minimal = loaded(new AbilitySystemComponent());
        minimal.setReplicationMode(EffectReplicationMode.MINIMAL);
        Copy mixedOther = loaded(new Copy(false));
        Copy mixedOwner = loaded(new Copy(true));
        Copy minimalOther = loaded(new Copy(false));
        Copy minimalOwner = loaded(new Copy(true));
        mixed.applyEffect(EffectSpec.of(might()), 0);
        minimal.applyEffect(EffectSpec.of(might()), 0);
        tell(mixed, mixedOther);
        tell(mixed, mixedOwner);
        tell(minimal, minimalOther);
        tell(minimal, minimalOwner);

        assertEq(helper, "under Mixed the owner holds a copy", 1, mixedOwner.active().size());
        assertEq(helper, "and works out its modifier", 25f, mixedOwner.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertTrue(helper, "the others hold none", mixedOther.active().isEmpty());
        assertTrue(helper, "but are told the tag", mixedOther.hasTag(MIGHTY));
        assertTrue(helper, "under Minimal nobody holds one",
                minimalOther.active().isEmpty() && minimalOwner.active().isEmpty());
        assertTrue(helper, "the others are told the tag", minimalOther.hasTag(MIGHTY));
        assertTrue(helper, "and the owner is told nothing at all", !minimalOwner.hasTag(MIGHTY));
        helper.succeed();
    }

    private static final com.lowdragmc.entitystudio.core.tags.GameplayTag AMOUNT =
            com.lowdragmc.entitystudio.core.tags.GameplayTag.of("data.estest.amount");

    /**
     * <b>A copy keeps the authority's numbers and clock</b> — Unreal's {@code EvaluatedMagnitude} and
     * {@code StartServerWorldTime}: a client has no set-by-caller values to work a number out from, and counts
     * the time left from when the server started the clock. What crosses the wire is when, not how long is left,
     * so a clock running down is not a change.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCopyKeepsTheServersNumbersAndClock(GameTestHelper helper) {
        EffectDef boon = GameplayEffects.define(EffectDef.builder("estest:rep_boon").lasting(10f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 2)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, EffectMagnitude.setByCaller(AMOUNT)))
                .build());
        long[] now = {100L};
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy copy = loaded(new Copy(false));
        server.effects().setClock(() -> now[0]);
        copy.effects().setClock(() -> now[0]);
        server.applyEffect(EffectSpec.of(boon).setByCaller(AMOUNT, 7f), 0);
        tell(server, copy);
        assertEq(helper, "the copy installs the number the server worked out", 7f,
                copy.attribute(AttributeSets.ARMOR), EPS);

        byte[] before = shared(server);
        now[0] += 60;
        server.effects().tick(3f);
        assertTrue(helper, "three seconds of a clock running down is not a change",
                Arrays.equals(before, shared(server)));
        ActiveEffect held = copy.active().getFirst();
        assertEq(helper, "the copy counts the time left from the server's start", 7f,
                copy.effects().timeRemaining(held), EPS);
        assertEq(helper, "which is what the server has left", 7f,
                server.effects().timeRemaining(server.active().getFirst()), EPS);

        server.applyEffect(EffectSpec.of(boon).setByCaller(AMOUNT, 7f), 0);
        tell(server, copy);
        assertEq(helper, "a stack that starts the clock over reaches the copy", 10f,
                copy.effects().timeRemaining(held), EPS);
        assertEq(helper, "and the copy scales the server's number by it", 14f,
                copy.attribute(AttributeSets.ARMOR), EPS);
        assertTrue(helper, "still one copy, updated rather than replaced", copy.active().getFirst() == held);

        // the body stops ticking for four seconds (out of simulation distance): its clock keeps its time
        now[0] += 80;
        server.effects().tick(0.05f);
        now[0] += 1;
        server.effects().tick(0.05f);
        tell(server, copy);
        ActiveEffect onServer = server.active().getFirst();
        assertEq(helper, "the server's clock did not run while it did not tick", 9.9f,
                server.effects().timeRemaining(onServer), EPS);
        assertEq(helper, "and the copy counts from where it is, not past it", 9.9f,
                copy.effects().timeRemaining(held), EPS);
        helper.succeed();
    }

    /**
     * <b>A client that stops owning the body lets go of what only the owner was sent</b> — under Mixed, a rider who
     * dismounts is sent none of the owner's fields again, not even that the effects ended.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aClientThatStopsOwningLetsGoOfTheOwnersCopies(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        server.setReplicationMode(EffectReplicationMode.MIXED);
        Copy rider = loaded(new Copy(true));
        server.applyEffect(EffectSpec.of(might()), 0);
        tell(server, rider);
        rider.updateTick(0.05f);
        assertEq(helper, "the owner holds a copy", 1, rider.active().size());
        assertEq(helper, "and its modifier", 25f, rider.attribute(AttributeSets.MAX_HEALTH), EPS);

        rider.setOwner(false);
        rider.updateTick(0.05f);
        assertTrue(helper, "no longer the owner, the copy is gone", rider.active().isEmpty());
        assertEq(helper, "with its modifier", 20f, rider.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertTrue(helper, "and its tag", !rider.hasTag(MIGHTY));
        helper.succeed();
    }

    /**
     * <b>A copy decides its own inhibition, and nothing else</b> — Unreal's client re-evaluates ongoing tag
     * requirements itself ({@code TargetTagRequirementsGameplayEffectComponent.cpp:74-95}); its clock, its removal
     * and its ticks are the server's, and nothing the server did along the way — effects on removal, a periodic
     * execution — happens again on a client.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCopyDecidesItsOwnInhibitionAndNothingElse(GameTestHelper helper) {
        EffectDef afterglow = GameplayEffects.define(EffectDef.builder("estest:rep_afterglow").lasting(5f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .build());
        EffectDef ward = GameplayEffects.define(EffectDef.builder("estest:rep_ward").lasting(1f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 4f))
                .component(new EffectComponents.TargetTagRequirements(new GameplayTagRequirements(),
                        new GameplayTagRequirements(GameplayTagContainer.EMPTY, GameplayTagContainer.of(STUNNED),
                                GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(MIGHTY)))
                .component(new EffectComponents.AdditionalEffects(List.of(), List.of(afterglow.id())))
                .build());
        EffectDef bleed = GameplayEffects.define(EffectDef.builder("estest:rep_bleed").infinite().every(0.5f, false)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f))
                .build());
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy copy = loaded(new Copy(false));
        server.applyEffect(EffectSpec.of(ward), 0);
        server.applyEffect(EffectSpec.of(bleed), 0);
        tell(server, copy);
        assertEq(helper, "the copy installs the ward", 4f, copy.attribute(AttributeSets.ARMOR), EPS);

        copy.addLooseTag(STUNNED);
        copy.effects().tick(0.05f);
        ActiveEffect ward2 = copy.active().getFirst();
        assertTrue(helper, "a stun this client holds inhibits its copy", ward2.isInhibited());
        assertEq(helper, "which takes its modifier out", 0f, copy.attribute(AttributeSets.ARMOR), EPS);
        assertTrue(helper, "and its tag", !copy.hasTag(MIGHTY));
        assertTrue(helper, "and leaves the server's alone", !server.active().getFirst().isInhibited());

        copy.effects().tick(5f);
        assertEq(helper, "the copy's clock runs out nothing, and the bleed never bites here", 2,
                copy.active().size());
        assertEq(helper, "not even once", 0f, copy.attribute(AttributeSets.ARMOR), EPS);

        copy.removeLooseTag(STUNNED);
        copy.effects().tick(0.05f);
        assertEq(helper, "woken, the copy puts its modifier back", 4f, copy.attribute(AttributeSets.ARMOR), EPS);

        server.effects().tick(1.1f);
        assertTrue(helper, "the server's ward runs out, and brings its afterglow",
                server.effectStacks("estest:rep_afterglow") == 1);
        tell(server, copy);
        assertTrue(helper, "the copy lets go of the ward", copy.effectStacks("estest:rep_ward") == 0);
        assertEq(helper, "and holds the afterglow once — the server's, not one of its own", 1,
                copy.effectStacks("estest:rep_afterglow"));
        assertTrue(helper, "the ward's tag went with it", !copy.hasTag(MIGHTY));
        helper.succeed();
    }

    /**
     * <b>An effect a client cannot find is skipped</b>, and says so — the two sides disagree about the asset,
     * which Unreal meets the same way ({@code GameplayEffect.cpp:2811-2823}); the rest of the list still arrives.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectAClientCannotFindIsSkipped(GameTestHelper helper) {
        EffectDef unknown = EffectDef.builder("estest:rep_nowhere").lasting(9f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 3f)).build();
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy copy = loaded(new Copy(false));
        server.applyEffect(EffectSpec.of(unknown), 0);
        server.applyEffect(EffectSpec.of(might()), 0);
        tell(server, copy);
        assertEq(helper, "only the one it knows arrives", 1, copy.active().size());
        assertTrue(helper, "which is that one", copy.effectStacks("estest:rep_might") == 1);
        helper.succeed();
    }
}
