package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings;
import com.lowdragmc.entitystudio.core.ability.EffectReplicationMode;
import com.lowdragmc.entitystudio.core.ability.TagReplicationState;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Who is told about a tag, and how much</b> — Unreal 5.8's {@code EGameplayTagReplicationState}: the authority
 * files each tag under the state it was added with, and a client reads the presence everyone is told, and the counts
 * only its owner is.
 *
 * <p>⚠️ Read into client copies through the fields a client reads — see {@link AbilityCopies}.
 */
@GameTestHolder(EntityStudio.MODID)
public class TagReplicationGameTest {

    private static final String BATCH = "tag_replication";
    private static final String CHARGING_REF = "estest:tag_rep_charging";
    private static final String BURNING_REF = "estest:tag_rep_burning";

    private TagReplicationGameTest() {}

    private static GameplayTag tag(String name) {
        return GameplayTag.of(name);
    }

    /**
     * ⭐ <b>Each state reaches whom it says.</b> Nobody hears of {@code NONE}; everyone but the owner of
     * {@code SIMULATED_TAG_ONLY}; everyone of {@code TAG_ONLY}, as presence; everyone of {@code COUNT_TO_OWNER} as
     * presence and the owner as a count; everyone of {@code TAG_AND_COUNT_TO_ALL} as a count. A tag held under
     * several takes the highest ({@code GameplayEffectTypes.cpp:792-808}).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void eachStateReachesWhomItSays(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy other = loaded(new Copy(false));
        Copy owner = loaded(new Copy(true));
        GameplayTag none = tag("rep.none");
        GameplayTag simulated = tag("rep.simulated");
        GameplayTag tagOnly = tag("rep.tag_only");
        GameplayTag counted = tag("rep.count_to_owner");
        GameplayTag all = tag("rep.all");
        GameplayTag promoted = tag("rep.promoted");
        server.addLooseTag(none, 1, TagReplicationState.NONE);
        server.addLooseTag(simulated, 1, TagReplicationState.SIMULATED_TAG_ONLY);
        server.addLooseTag(tagOnly, 3, TagReplicationState.TAG_ONLY);
        server.addLooseTag(counted, 2, TagReplicationState.COUNT_TO_OWNER);
        server.addLooseTag(all, 2, TagReplicationState.TAG_AND_COUNT_TO_ALL);
        server.addLooseTag(promoted, 1, TagReplicationState.TAG_ONLY);
        server.addLooseTag(promoted, 2, TagReplicationState.COUNT_TO_OWNER);
        assertEq(helper, "the server counts every layer", 3, server.tagCount(promoted));
        assertEq(helper, "whatever state it was held under", 3, server.tagCount(tagOnly));

        tell(server, other);
        tell(server, owner);
        assertEq(helper, "nobody hears of a tag nobody is told", 0, other.tagCount(none) + owner.tagCount(none));
        assertEq(helper, "the others hear a simulated tag is held", 1, other.tagCount(simulated));
        assertEq(helper, "and the owner does not: it is sent the effect itself", 0, owner.tagCount(simulated));
        assertEq(helper, "everyone hears a tag-only tag is held, but not how many times", 1, other.tagCount(tagOnly));
        assertEq(helper, "the owner too", 1, owner.tagCount(tagOnly));
        assertEq(helper, "the others hear a counted tag is held", 1, other.tagCount(counted));
        assertEq(helper, "and the owner how many times", 2, owner.tagCount(counted));
        assertEq(helper, "everyone hears a replicated tag's count", 2, other.tagCount(all));
        assertEq(helper, "the owner too", 2, owner.tagCount(all));
        assertEq(helper, "a tag held under two states is told under the higher", 1, other.tagCount(promoted));
        assertEq(helper, "with every layer's count, to the owner", 3, owner.tagCount(promoted));

        server.removeLooseTag(counted, 1, TagReplicationState.COUNT_TO_OWNER);
        server.addLooseTag(all, 1, TagReplicationState.TAG_AND_COUNT_TO_ALL);
        tell(server, other);
        tell(server, owner);
        assertEq(helper, "the owner follows the count down", 1, owner.tagCount(counted));
        assertEq(helper, "while the others still only know it is held", 1, other.tagCount(counted));
        assertEq(helper, "and everyone follows a replicated count up", 3, other.tagCount(all));

        server.removeLooseTag(counted, 1, TagReplicationState.COUNT_TO_OWNER);
        server.removeLooseTag(all, 3, TagReplicationState.TAG_AND_COUNT_TO_ALL);
        server.removeLooseTag(promoted, 2, TagReplicationState.COUNT_TO_OWNER);
        tell(server, other);
        tell(server, owner);
        assertTrue(
                helper,
                "a tag let go of is gone for everyone",
                !other.hasTag(counted) && !owner.hasTag(counted) && !other.hasTag(all) && !owner.hasTag(all));
        assertEq(helper, "a tag that falls back to a lower state is told under it", 1, owner.tagCount(promoted));
        helper.succeed();
    }

    /**
     * <b>A client takes the larger of what it holds and what it is told</b> — Unreal's client overwrites a told
     * count ({@code SetTagCount}) rather than adding it to one it predicted or re-derived; the server adds its
     * layers.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aClientTakesTheLargerOfWhatItHoldsAndWhatItIsTold(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy client = loaded(new Copy(false));
        GameplayTag stunned = tag("rep.stunned");
        server.addLooseTag(stunned, 1, TagReplicationState.NONE);
        server.addReplicatedTag(stunned, 1);
        assertEq(helper, "the server adds its layers", 2, server.tagCount(stunned));

        AtomicInteger heard = new AtomicInteger();
        client.addTagListener(stunned, EventType.NEW_OR_REMOVED, (tag, now, was) -> heard.incrementAndGet());
        client.addLooseTag(stunned);
        assertEq(helper, "the client holds its own copy", 1, client.tagCount(stunned));
        tell(server, client);
        assertEq(
                helper,
                "and is told the server's count, which it takes over its own rather than adding",
                2,
                client.tagCount(stunned));
        assertEq(helper, "being told of a tag it already held is not news", 1, heard.get());

        server.removeLooseTag(stunned, 1, TagReplicationState.NONE);
        server.removeReplicatedTag(stunned, 1);
        tell(server, client);
        assertEq(helper, "what it holds itself outlives what it was told", 1, client.tagCount(stunned));
        assertEq(helper, "still not news", 1, heard.get());
        client.removeLooseTag(stunned);
        assertTrue(helper, "until it lets go too", !client.hasTag(stunned));
        assertEq(helper, "which is", 2, heard.get());
        helper.succeed();
    }

    /**
     * <b>An effect's tags are told only when its effect is not</b> — Unreal's {@code GESimOnlyTags}: under Full
     * every client works them out from its copy of the effect, under Mixed the others are told them and the owner
     * works them out from its copy. And a tag granted under one mode is let go of under another.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectsTagsAreToldOnlyWhenItsEffectIsNot(GameTestHelper helper) {
        GameplayTag burning = tag("rep.burning");
        EffectDef burn = GameplayEffects.define(EffectDef.builder(BURNING_REF)
                .lasting(30f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(burning)))
                .build());
        AbilitySystemComponent full = loaded(new AbilitySystemComponent());
        AbilitySystemComponent mixed = loaded(new AbilitySystemComponent());
        mixed.setReplicationMode(EffectReplicationMode.MIXED);
        Copy fullOther = loaded(new Copy(false));
        Copy mixedOther = loaded(new Copy(false));
        Copy mixedOwner = loaded(new Copy(true));
        full.applyEffect(EffectSpec.of(burn), 0);
        int handle = mixed.applyEffect(EffectSpec.of(burn), 0);
        assertTrue(helper, "both servers hold the tag", full.hasTag(burning) && mixed.hasTag(burning));

        tell(full, fullOther);
        tell(mixed, mixedOther);
        tell(mixed, mixedOwner);
        assertTrue(helper, "under Full a client holds the tag", fullOther.hasTag(burning));
        assertTrue(
                helper,
                "from its copy of the effect, not from being told",
                !told(fullOther, burning) && fullOther.active().size() == 1);
        assertTrue(helper, "under Mixed the others are told", told(mixedOther, burning));
        assertTrue(helper, "and have no copy of the effect", mixedOther.active().isEmpty());
        assertTrue(
                helper,
                "and the owner is not told: it works it out from its copy",
                mixedOwner.hasTag(burning)
                        && !told(mixedOwner, burning)
                        && mixedOwner.active().size() == 1);

        full.setReplicationMode(EffectReplicationMode.MIXED);
        tell(full, fullOther);
        assertTrue(
                helper,
                "switched to Mixed with the effect on, the others lose their copy",
                fullOther.active().isEmpty());
        assertTrue(helper, "and are told its tag instead", told(fullOther, burning));

        mixed.setReplicationMode(EffectReplicationMode.FULL);
        tell(mixed, mixedOther);
        assertTrue(
                helper,
                "switched to Full, the others hold a copy",
                mixedOther.active().size() == 1);
        assertTrue(helper, "and are no longer told the tag", !told(mixedOther, burning));
        assertTrue(helper, "the effect comes off", mixed.removeEffect(handle));
        assertTrue(helper, "and its tag with it, though it was granted under the other mode", !mixed.hasTag(burning));
        tell(mixed, mixedOther);
        assertTrue(helper, "which the others see", !mixedOther.hasTag(burning));
        helper.succeed();
    }

    /**
     * <b>A tag a listener adds in the middle of another's change is told once, in order</b> — a stun that starts an
     * ability owning a sibling tag, in another layer: the parent's zero crossing used to be lost, the nested
     * change having moved the count the outer one read.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTagAddedInTheMiddleOfAnotherIsToldOnce(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        GameplayTag status = tag("rep.status");
        GameplayTag stunned = tag("rep.status.stunned");
        GameplayTag staggered = tag("rep.status.staggered");
        AtomicInteger came = new AtomicInteger();
        AtomicInteger went = new AtomicInteger();
        server.addTagListener(status, EventType.NEW_OR_REMOVED, (tag, now, was) -> {
            if (was == 0) {
                came.incrementAndGet();
            } else if (now == 0) {
                went.incrementAndGet();
            }
        });
        server.addTagListener(stunned, EventType.NEW_OR_REMOVED, (tag, now, was) -> {
            if (now > 0) {
                server.addLooseTag(staggered, 1, TagReplicationState.COUNT_TO_OWNER);
            } else {
                server.removeLooseTag(staggered, 1, TagReplicationState.COUNT_TO_OWNER);
            }
        });

        server.addLooseTag(stunned);
        assertEq(helper, "the parent is told it came, once", 1, came.get());
        assertEq(helper, "and holds both", 2, server.tagCount(status));
        server.removeLooseTag(stunned);
        assertEq(helper, "and told it went, once", 1, went.get());
        assertTrue(helper, "with nothing left", !server.hasTag(status));
        helper.succeed();
    }

    /**
     * <b>Remove Loose Tag lets go of a tag however it is held</b> — Unreal's one count: an ability's activation-owned
     * tag, told to its owner, is let go of by the two-argument removal. And a loose change of a tag that is told is a
     * change of what is told, declared as one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLooseRemovalLetsGoOfAToldTag(GameTestHelper helper) {
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        GameplayTag casting = tag("rep.casting");
        server.addLooseTag(casting, 1, TagReplicationState.COUNT_TO_OWNER);
        server.clearStateDirty();
        server.addLooseTag(casting);
        assertTrue(helper, "held untold as well, the count that is told moved — and says so", server.isStateDirty());
        server.removeLooseTag(casting, 2);
        assertTrue(helper, "the plain removal let go of both", !server.hasTag(casting));
        server.setLooseTagCount(casting, 1);
        assertEq(helper, "and setting the count sets the count", 1, server.tagCount(casting));
        helper.succeed();
    }

    /** Whether {@code copy} holds {@code tag} because it was told — the layer a client's told tags go in. */
    private static boolean told(AbilitySystemComponent copy, GameplayTag tag) {
        return copy.tagsForDebug(TagReplicationState.TAG_AND_COUNT_TO_ALL).hasTagExact(tag);
    }

    /**
     * <b>An ability's activation-owned tags are counted to its owner</b> — Unreal's
     * {@code ReplicateActivationOwnedTags}, on by default: the others see the ability is running, the owner how
     * many times; turned off, only the server holds them.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void activationOwnedTagsAreCountedToTheOwner(GameTestHelper helper) {
        GameplayAbilities.resetForTests();
        GameplayTag charging = tag("rep.charging");
        AbilityDef def = GameplayAbilities.define(
                CHARGING_REF,
                AbilitySettings.of(null, null, GameplayTagContainer.of(charging), null, null, "", ""),
                () -> new GameplayAbility() {
                    @Override
                    public void onActivate(AbilityActivation run) {}
                });
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy other = loaded(new Copy(false));
        Copy owner = loaded(new Copy(true));
        try {
            assertTrue(helper, "the first grant runs", server.tryActivateAbility(server.grantAbility(def, 1)));
            assertTrue(helper, "and so does the second", server.tryActivateAbility(server.grantAbility(def, 1)));
            tell(server, other);
            tell(server, owner);
            assertEq(helper, "the server holds the tag once per run", 2, server.tagCount(charging));
            assertEq(helper, "the others see it is held", 1, other.tagCount(charging));
            assertEq(helper, "the owner sees how many times", 2, owner.tagCount(charging));

            AbilitySystemSettings.replicateActivationOwnedTags = false;
            AbilitySystemComponent quiet = loaded(new AbilitySystemComponent());
            Copy quietOther = loaded(new Copy(false));
            assertTrue(helper, "a run with the setting off", quiet.tryActivateAbility(quiet.grantAbility(def, 1)));
            tell(quiet, quietOther);
            assertTrue(helper, "holds its tag on the server", quiet.hasTag(charging));
            assertTrue(helper, "and tells nobody", !quietOther.hasTag(charging));
        } finally {
            AbilitySystemSettings.replicateActivationOwnedTags = true;
            GameplayAbilities.resetForTests();
        }
        helper.succeed();
    }
}
