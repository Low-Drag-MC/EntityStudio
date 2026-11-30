package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.shared;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.EffectReplicationMode;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.effects.*;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.combat.KeptHit;
import com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>A client's copies of the authority's effects</b> — Unreal's replicated {@code ActiveGameplayEffects}: who is
 * sent the list under each replication mode, and what a client does with it (its own handles, the authority's
 * numbers and clock, its own inhibition, nothing the authority did along the way).
 *
 * <p>Read into client copies through the fields a client reads — see {@link AbilityCopies}.
 */
@GameTestHolder(EntityStudio.MODID)
public class EffectReplicationGameTest {

    private static final String BATCH = "effect_replication";
    private static final float EPS = 1e-4f;
    private static final GameplayTag MIGHTY = GameplayTag.of("rep.mighty");
    private static final GameplayTag STUNNED = GameplayTag.of("rep.stunned");

    private EffectReplicationGameTest() {}

    /** +5 max health for thirty seconds, stacking to three, granting a tag — registered, so a client can find it. */
    private static EffectDef might() {
        return GameplayEffects.register(EffectDef.builder("estest:rep_might")
                .lasting(30f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 3)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 5f))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(MIGHTY)))
                .build());
    }

    /**
     * <b>Under Full every client holds a copy</b>, and works out from it what the effect does: the modifier at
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
            assertTrue(
                    helper,
                    who + "'s is a copy, filed under the server's handle",
                    held.isMirror() && held.replicationId() == handle);
            assertEq(helper, who + "'s copy has both stacks", 2, held.stacks());
            assertEq(
                    helper,
                    who + " works out the modifier at two stacks",
                    30f,
                    copy.attribute(AttributeSets.MAX_HEALTH),
                    EPS);
            assertTrue(helper, who + " holds the tag it grants", copy.hasTag(MIGHTY));
        }

        server.applyEffect(EffectSpec.of(might()), 0);
        tell(server, other);
        assertEq(helper, "a third stack reaches the copy", 35f, other.attribute(AttributeSets.MAX_HEALTH), EPS);

        assertTrue(helper, "the server takes it off", server.removeEffect(handle));
        tell(server, other);
        tell(server, owner);
        assertTrue(
                helper,
                "and every copy goes with it",
                other.active().isEmpty() && owner.active().isEmpty());
        assertEq(helper, "with its modifier", 20f, other.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertTrue(helper, "and its tag", !other.hasTag(MIGHTY) && !owner.hasTag(MIGHTY));
        helper.succeed();
    }

    /**
     * <b>Mixed sends the list to the owner alone, Minimal to nobody</b> — Unreal's {@code COND_OwnerOnly} and
     * {@code COND_Never} ({@code FActiveGameplayEffectsContainer::GetReplicationCondition}); the others are told the
     * tags instead, and under Minimal the owner is told nothing, which is why Unreal says Minimal is not for a body a
     * player owns. A client not sent the list still reads what it does to an attribute, off the current it is sent.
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
        // as both sides load it from the prefab
        mixedOther.setReplicationMode(EffectReplicationMode.MIXED);
        mixedOwner.setReplicationMode(EffectReplicationMode.MIXED);
        minimalOther.setReplicationMode(EffectReplicationMode.MINIMAL);
        minimalOwner.setReplicationMode(EffectReplicationMode.MINIMAL);
        int mixedHandle = mixed.applyEffect(EffectSpec.of(might()), 0);
        minimal.applyEffect(EffectSpec.of(might()), 0);
        tell(mixed, mixedOther);
        tell(mixed, mixedOwner);
        tell(minimal, minimalOther);
        tell(minimal, minimalOwner);

        assertEq(
                helper,
                "under Mixed the owner holds a copy",
                1,
                mixedOwner.active().size());
        assertEq(helper, "and works out its modifier", 25f, mixedOwner.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertTrue(helper, "the others hold none", mixedOther.active().isEmpty());
        assertTrue(helper, "but are told the tag", mixedOther.hasTag(MIGHTY));
        assertTrue(
                helper,
                "under Minimal nobody holds one",
                minimalOther.active().isEmpty() && minimalOwner.active().isEmpty());
        assertTrue(helper, "the others are told the tag", minimalOther.hasTag(MIGHTY));
        assertTrue(helper, "and the owner is told nothing at all", !minimalOwner.hasTag(MIGHTY));

        assertEq(
                helper,
                "the others under Mixed read the modifier off the current they are sent",
                25f,
                mixedOther.attribute(AttributeSets.MAX_HEALTH),
                EPS);
        assertEq(helper, "and everyone under Minimal", 25f, minimalOther.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertEq(helper, "its owner too", 25f, minimalOwner.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertTrue(helper, "the server takes it off", mixed.removeEffect(mixedHandle));
        tell(mixed, mixedOther);
        tell(mixed, mixedOwner);
        assertEq(helper, "and the others lose it", 20f, mixedOther.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertEq(helper, "as does the owner", 20f, mixedOwner.attribute(AttributeSets.MAX_HEALTH), EPS);
        helper.succeed();
    }

    private static final GameplayTag AMOUNT = GameplayTag.of("data.estest.amount");

    /**
     * <b>A copy keeps the authority's numbers and clock</b> — Unreal's {@code EvaluatedMagnitude} and
     * {@code StartServerWorldTime}: a client has no set-by-caller values to work a number out from, and counts
     * the time left from when the server started the clock. What crosses the wire is when, not how long is left,
     * so a clock running down is not a change.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCopyKeepsTheServersNumbersAndClock(GameTestHelper helper) {
        EffectDef boon = GameplayEffects.register(EffectDef.builder("estest:rep_boon")
                .lasting(10f)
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
        assertEq(
                helper,
                "the copy installs the number the server worked out",
                7f,
                copy.attribute(AttributeSets.ARMOR),
                EPS);

        byte[] before = shared(server);
        now[0] += 60;
        server.effects().tick(3f);
        assertTrue(
                helper, "three seconds of a clock running down is not a change", Arrays.equals(before, shared(server)));
        ActiveEffect held = copy.active().getFirst();
        assertEq(
                helper,
                "the copy counts the time left from the server's start",
                7f,
                copy.effects().timeRemaining(held),
                EPS);
        assertEq(
                helper,
                "which is what the server has left",
                7f,
                server.effects().timeRemaining(server.active().getFirst()),
                EPS);

        server.applyEffect(EffectSpec.of(boon).setByCaller(AMOUNT, 7f), 0);
        tell(server, copy);
        assertEq(
                helper,
                "a stack that starts the clock over reaches the copy",
                10f,
                copy.effects().timeRemaining(held),
                EPS);
        assertEq(
                helper, "and the copy scales the server's number by it", 14f, copy.attribute(AttributeSets.ARMOR), EPS);
        assertTrue(
                helper,
                "still one copy, updated rather than replaced",
                copy.active().getFirst() == held);

        // the body stops ticking for four seconds (out of simulation distance): its clock keeps its time
        now[0] += 80;
        server.effects().tick(0.05f);
        now[0] += 1;
        server.effects().tick(0.05f);
        tell(server, copy);
        ActiveEffect onServer = server.active().getFirst();
        assertEq(
                helper,
                "the server's clock did not run while it did not tick",
                9.9f,
                server.effects().timeRemaining(onServer),
                EPS);
        assertEq(
                helper,
                "and the copy counts from where it is, not past it",
                9.9f,
                copy.effects().timeRemaining(held),
                EPS);
        helper.succeed();
    }

    private static final GameplayTag FROSTED = GameplayTag.of("rep.frosted");
    private static final GameplayTag SCORCHED = GameplayTag.of("rep.scorched");

    /**
     * <b>A stack that lands with an application of its own reaches the copy in place</b> — Unreal replaces the
     * active effect's spec with every stack ({@code FActiveGameplayEffectsContainer::ApplyGameplayEffectSpec}) and
     * replicates it with the effect. So the copy takes the new level, the new tags it grants and the new context; and
     * it is the same copy, updated: a copy removed and added again would play its cues as if the effect had just gone
     * on, which is what a new level used to do.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aStackWithANewApplicationReachesTheCopyInPlace(GameTestHelper helper) {
        ClipCurve byLevel = new ClipCurve("level", Interpolation.LINEAR, new float[] {1f, 2f}, new float[] {1f, 3f});
        EffectDef rally = GameplayEffects.register(EffectDef.builder("estest:rep_rally")
                .lasting(30f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .factorInStackCount(false)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, EffectMagnitude.scalable(2f, byLevel)))
                .build());
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy copy = loaded(new Copy(false));
        server.applyEffect(
                new EffectSpec(rally, 1, EffectContext.NONE, null)
                        .addDynamicGrantedTags(GameplayTagContainer.of(FROSTED)),
                0);
        tell(server, copy);
        ActiveEffect held = copy.active().getFirst();
        assertEq(helper, "the copy works out the first level", 2f, copy.attribute(AttributeSets.ARMOR), EPS);
        assertTrue(helper, "and holds the tag its application grants", copy.hasTag(FROSTED));

        server.applyEffect(
                new EffectSpec(rally, 2, EffectContext.NONE.withAbility("estest:rally_ability", 2), null)
                        .addDynamicGrantedTags(GameplayTagContainer.of(SCORCHED)),
                0);
        tell(server, copy);
        assertTrue(
                helper,
                "still one copy, the same one",
                copy.active().size() == 1 && copy.active().getFirst() == held);
        assertEq(
                helper,
                "made of the second application: its level",
                2,
                held.spec().level());
        assertEq(
                helper,
                "and its context",
                "estest:rally_ability",
                held.spec().context().abilityId());
        assertEq(helper, "worth what the server's level-two stack is", 6f, copy.attribute(AttributeSets.ARMOR), EPS);
        assertTrue(
                helper,
                "holding the second application's tag and not the first's",
                copy.hasTag(SCORCHED) && !copy.hasTag(FROSTED));

        assertTrue(
                helper,
                "the server takes it off",
                server.removeEffect(server.active().getFirst().handle()));
        tell(server, copy);
        assertTrue(helper, "and the copy lets go of the tag with it", !copy.hasTag(SCORCHED) && !copy.hasTag(FROSTED));
        helper.succeed();
    }

    private static final GameplayTag HEAVY = GameplayTag.of("rep.heavy");

    /**
     * <b>A copy is re-made of the application only when what crossed the wire says it changed</b> — each of the four
     * on its own (the tags it was given, the tags it grants, the context, the level), and not at all for a stack that
     * came as the last one did, nor for a list that says again what it was last sent. A context is compared as the
     * bytes it was sent — see {@link #aHitInTheContextDoesNotReMakeTheCopyEveryList}.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCopyIsReMadeOnlyWhenItsApplicationChanged(GameTestHelper helper) {
        EffectDef mark = GameplayEffects.register(EffectDef.builder("estest:rep_mark")
                .lasting(30f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 0)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .build());
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy copy = loaded(new Copy(false));
        var none = EffectContext.NONE;
        server.applyEffect(new EffectSpec(mark, 1, none, null), 0);
        tell(server, copy);
        ActiveEffect held = copy.active().getFirst();
        EffectSpec first = held.spec();

        tell(server, copy);
        assertTrue(helper, "told again, nothing changed: the same spec", held.spec() == first);
        server.applyEffect(new EffectSpec(mark, 1, none, null), 0);
        tell(server, copy);
        assertTrue(helper, "a stack made as the last one was: still the same spec", held.spec() == first);
        assertEq(helper, "with the second stack", 2, held.stacks());

        server.applyEffect(new EffectSpec(mark, 1, none, null).addDynamicAssetTags(GameplayTagContainer.of(HEAVY)), 0);
        tell(server, copy);
        assertTrue(
                helper,
                "a stack said to be heavy: a new spec, saying so",
                held.spec() != first && held.spec().dynamicAssetTags().hasTagExact(HEAVY));
        EffectSpec heavy = held.spec();

        server.applyEffect(
                new EffectSpec(mark, 1, none, null)
                        .addDynamicAssetTags(GameplayTagContainer.of(HEAVY))
                        .addDynamicGrantedTags(GameplayTagContainer.of(SCORCHED)),
                0);
        tell(server, copy);
        assertTrue(
                helper,
                "one granting a tag besides: a new spec, and the copy holds the tag",
                held.spec() != heavy && copy.hasTag(SCORCHED));
        EffectSpec scorching = held.spec();

        server.applyEffect(
                new EffectSpec(mark, 1, none.withAbility("estest:rep_ability"), null)
                        .addDynamicAssetTags(GameplayTagContainer.of(HEAVY))
                        .addDynamicGrantedTags(GameplayTagContainer.of(SCORCHED)),
                0);
        tell(server, copy);
        assertTrue(
                helper,
                "one from another ability and nothing else: a new spec, with that context",
                held.spec() != scorching
                        && "estest:rep_ability".equals(held.spec().context().abilityId()));
        EffectSpec contexted = held.spec();
        tell(server, copy);
        assertTrue(
                helper,
                "told that again, it is kept: what it is compared with is what it was last sent",
                held.spec() == contexted);

        server.applyEffect(
                new EffectSpec(mark, 2, none.withAbility("estest:rep_ability"), null)
                        .addDynamicAssetTags(GameplayTagContainer.of(HEAVY))
                        .addDynamicGrantedTags(GameplayTagContainer.of(SCORCHED)),
                0);
        tell(server, copy);
        assertTrue(
                helper,
                "one at another level and nothing else: a new spec, at that level",
                held.spec() != contexted && held.spec().level() == 2);
        assertTrue(
                helper,
                "and still the one copy",
                copy.active().size() == 1 && copy.active().getFirst() == held);
        helper.succeed();
    }

    /**
     * <b>A hit in the context does not re-make the copy on every list</b>: it decodes to a new hit each time, which
     * no comparison of decoded contexts calls equal — the copy compares the bytes it was sent. A copy re-made on every
     * list takes off and puts back what its application grants, every list, on every client.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aHitInTheContextDoesNotReMakeTheCopyEveryList(GameTestHelper helper) {
        var host = helper.spawn(EntityType.SHEEP, new BlockPos(1, 2, 1));
        var struck = helper.spawn(EntityType.SHEEP, new BlockPos(2, 2, 1));
        try {
            EffectDef mark = GameplayEffects.register(EffectDef.builder("estest:rep_struck")
                    .lasting(30f)
                    .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                    .build());
            AbilitySystemComponent server = loaded(new AbilitySystemComponent());
            Copy copy = loaded(new Copy(false)).hostedBy(host);
            var hit = HitResult.found(struck, null, new Vec3(0, 1, 0), null, true);
            server.applyEffect(
                    new EffectSpec(mark, 1, EffectContext.from(host, host).withKeptHit(KeptHit.of(hit), true), null),
                    0);
            tell(server, copy);
            ActiveEffect held = copy.active().getFirst();
            assertTrue(
                    helper,
                    "the copy's context carries the hit",
                    held.spec().context().hit() != null);
            EffectSpec first = held.spec();

            tell(server, copy);
            assertTrue(helper, "told again, the hit decoded anew — and still the same spec", held.spec() == first);
        } finally {
            host.discard();
            struck.discard();
        }
        helper.succeed();
    }

    /**
     * An effect is found by the tags its application grants as well as its own — Unreal's owning tags,
     * {@code GetAllGrantedTags} (as {@code FGameplayEffectQuery::Matches} reads them): one cooldown effect each ability
     * gives a tag of its own at runtime, as Unreal's samples do, is a cooldown with time left under that tag.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectIsFoundByTheTagsItsApplicationGrants(GameTestHelper helper) {
        EffectDef cooldown = GameplayEffects.register(
                EffectDef.builder("estest:rep_shared_cooldown").lasting(3f).build());
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        server.applyEffect(EffectSpec.of(cooldown).addDynamicGrantedTags(GameplayTagContainer.of(FROSTED)), 0);
        assertEq(
                helper,
                "the time left of the effect that grants it",
                3f,
                server.longestEffectTime(GameplayTagContainer.of(FROSTED)).remaining(),
                EPS);
        helper.succeed();
    }

    /**
     * <b>A client that stops owning the body lets go of what only the owner was sent</b> — under Mixed, a rider who
     * dismounts is sent none of the owner's fields again, not even that the effects ended. It reads the attributes
     * as every other client then does, off the current it is sent.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aClientThatStopsOwningLetsGoOfTheOwnersCopies(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        server.setReplicationMode(EffectReplicationMode.MIXED);
        Copy rider = loaded(new Copy(true));
        rider.setReplicationMode(EffectReplicationMode.MIXED);
        server.applyEffect(EffectSpec.of(might()), 0);
        tell(server, rider);
        rider.updateTick(0.05f);
        assertEq(helper, "the owner holds a copy", 1, rider.active().size());
        assertEq(helper, "and its modifier", 25f, rider.attribute(AttributeSets.MAX_HEALTH), EPS);

        rider.setOwner(false);
        rider.updateTick(0.05f);
        assertTrue(
                helper, "no longer the owner, the copy is gone", rider.active().isEmpty());
        assertTrue(
                helper,
                "with its modifier",
                rider.attributes().modifiers(AttributeSets.MAX_HEALTH).isEmpty());
        assertTrue(helper, "and its tag", !rider.hasTag(MIGHTY));
        assertEq(
                helper,
                "the max health is the server's, as the others read it",
                25f,
                rider.attribute(AttributeSets.MAX_HEALTH),
                EPS);
        server.removeEffect(server.active().getFirst().handle());
        tell(server, rider);
        assertEq(helper, "and follows it", 20f, rider.attribute(AttributeSets.MAX_HEALTH), EPS);
        helper.succeed();
    }

    /**
     * <b>The hurt sound's dial reaches every client</b>, since each client plays the sound itself: under Mixed another
     * player's client holds no copy of the effect that muted it, under Minimal nobody does, and both read the number off
     * the current they are sent. A dial only the server reads (fall damage) is not sent: the control, which shows a
     * client left to work it out stays at Minecraft's whole.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theHurtSoundDialReachesEveryClient(GameTestHelper helper) {
        String sound = VanillaRule.HURT_SOUND.attribute();
        String fall = VanillaRule.FALL_DAMAGE.attribute();
        EffectDef mute = GameplayEffects.register(EffectDef.builder("estest:rep_mute")
                .lasting(30f)
                .modifier(EffectModifier.of(sound, ModOp.OVERRIDE, 0f))
                .modifier(EffectModifier.of(fall, ModOp.OVERRIDE, 0f))
                .build());
        for (EffectReplicationMode mode : List.of(EffectReplicationMode.MIXED, EffectReplicationMode.MINIMAL)) {
            AbilitySystemComponent server = loaded(new AbilitySystemComponent());
            server.setReplicationMode(mode);
            Copy other = loaded(new Copy(false));
            Copy owner = loaded(new Copy(true));
            other.setReplicationMode(mode);
            owner.setReplicationMode(mode);
            assertTrue(
                    helper,
                    "the bodies carry the vanilla set",
                    server.attributes().has(sound));
            server.applyEffect(EffectSpec.of(mute), 0);
            tell(server, other);
            tell(server, owner);
            assertEq(helper, mode + ": the server's sound is muted", 0f, server.attribute(sound), EPS);
            assertEq(helper, mode + ": another client hears it muted", 0f, other.attribute(sound), EPS);
            assertEq(helper, mode + ": so does the owner's", 0f, owner.attribute(sound), EPS);
            assertEq(helper, mode + ": the fall dial is not sent", 1f, other.attribute(fall), EPS);
        }
        helper.succeed();
    }

    /**
     * <b>An attribute declared owner only reaches the owner's client alone</b> — Unreal's {@code COND_OwnerOnly}
     * on the attribute. Every other client is sent nothing of it and works it out as if it were not replicated, while
     * the attribute beside it reaches everybody.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOwnerOnlyAttributeReachesTheOwnerAlone(GameTestHelper helper) {
        String mana = "estest:rep_owner_mana";
        String armor = "estest:rep_owner_armor";
        AttributeSetDef set = AttributeSetDef.of(
                "estest:rep_owner_set",
                AttributeDef.of(mana, 50f, 0f, 100f).withOwnerOnly(true),
                AttributeDef.of(armor, 5f, 0f, 100f));
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy other = loaded(new Copy(false));
        Copy owner = loaded(new Copy(true));
        for (AbilitySystemComponent system : List.of(server, other, owner)) {
            system.attributes().grant(set);
        }
        server.attributes().setBase(mana, 20f);
        server.attributes().setBase(armor, 9f);
        tell(server, other);
        tell(server, owner);

        assertEq(helper, "the owner is sent the mana", 20f, owner.attribute(mana), EPS);
        assertEq(helper, "nobody else is: its own starting value", 50f, other.attribute(mana), EPS);
        assertEq(helper, "the armor reaches the owner", 9f, owner.attribute(armor), EPS);
        assertEq(helper, "and everybody else", 9f, other.attribute(armor), EPS);
        assertTrue(
                helper,
                "the mana is not in what every client is sent",
                !new String(shared(server), StandardCharsets.UTF_8).contains(mana));

        server.applyEffect(
                EffectSpec.of(GameplayEffects.register(EffectDef.builder("estest:rep_owner_focus")
                        .lasting(30f)
                        .modifier(EffectModifier.of(mana, ModOp.ADD_BASE, 10f))
                        .build())),
                0);
        tell(server, other);
        tell(server, owner);
        assertEq(helper, "the owner is sent the server's sum", 30f, owner.attribute(mana), EPS);
        assertEq(helper, "anybody else works it out from the effect", 60f, other.attribute(mana), EPS);
        helper.succeed();
    }

    /**
     * <b>A copy decides its own inhibition, and nothing else</b> — Unreal's client re-evaluates ongoing tag
     * requirements itself ({@code UTargetTagRequirementsGameplayEffectComponent::OnActiveGameplayEffectAdded}); its
     * clock, its removal and its ticks are the server's, and nothing the server did along the way — effects on removal,
     * a periodic execution — happens again on a client.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCopyDecidesItsOwnInhibitionAndNothingElse(GameTestHelper helper) {
        EffectDef afterglow = GameplayEffects.register(EffectDef.builder("estest:rep_afterglow")
                .lasting(5f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f))
                .build());
        EffectDef ward = GameplayEffects.register(EffectDef.builder("estest:rep_ward")
                .lasting(1f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 4f))
                .component(new EffectComponents.TargetTagRequirements(
                        new GameplayTagRequirements(),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY, GameplayTagContainer.of(STUNNED), GameplayTagQuery.EMPTY),
                        GameplayTagQuery.EMPTY))
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(MIGHTY)))
                .component(new EffectComponents.AdditionalEffects(List.of(), List.of(afterglow.id())))
                .build());
        EffectDef bleed = GameplayEffects.register(EffectDef.builder("estest:rep_bleed")
                .infinite()
                .every(0.5f, false)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f))
                .build());
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy copy = loaded(new Copy(false));
        int listening = copy.tagListenerCount();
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
        assertTrue(
                helper,
                "and leaves the server's alone",
                !server.active().getFirst().isInhibited());

        copy.effects().tick(5f);
        assertEq(
                helper,
                "the copy's clock runs out nothing, and the bleed never bites here",
                2,
                copy.active().size());
        assertEq(helper, "not even once", 0f, copy.attribute(AttributeSets.ARMOR), EPS);

        copy.removeLooseTag(STUNNED);
        copy.effects().tick(0.05f);
        assertEq(helper, "woken, the copy puts its modifier back", 4f, copy.attribute(AttributeSets.ARMOR), EPS);

        server.effects().tick(1.1f);
        assertTrue(
                helper,
                "the server's ward runs out, and brings its afterglow",
                server.effectStacks("estest:rep_afterglow") == 1);
        tell(server, copy);
        assertTrue(helper, "the copy lets go of the ward", copy.effectStacks("estest:rep_ward") == 0);
        assertEq(
                helper,
                "and holds the afterglow once — the server's, not one of its own",
                1,
                copy.effectStacks("estest:rep_afterglow"));
        assertTrue(helper, "the ward's tag went with it", !copy.hasTag(MIGHTY));
        assertEq(helper, "and its copy listens to no tag any more", listening, copy.tagListenerCount());
        helper.succeed();
    }

    /**
     * <b>An effect a client cannot find is skipped</b>, and says so — the two sides disagree about the asset,
     * which Unreal meets the same way ({@code FActiveGameplayEffect::PostReplicatedAdd}); the rest of the list still
     * arrives.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectAClientCannotFindIsSkipped(GameTestHelper helper) {
        EffectDef unknown = EffectDef.builder("estest:rep_nowhere")
                .lasting(9f)
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 3f))
                .build();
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
