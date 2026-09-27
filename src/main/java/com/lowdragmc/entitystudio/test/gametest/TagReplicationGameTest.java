package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings;
import com.lowdragmc.entitystudio.core.ability.EffectReplicationMode;
import com.lowdragmc.entitystudio.core.ability.TagReplicationState;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.concurrent.atomic.AtomicInteger;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>Who is told about a tag, and how much</b> — Unreal 5.8's {@code EGameplayTagReplicationState}: the authority
 * files each tag under the state it was added with, and a client reads the presence everyone is told, and the counts
 * only its owner is.
 *
 * <p>⚠️ Read into client copies through the fields a client reads, because a GameTest has no client; that the
 * fields reach the right connections is {@code ESStateSync}'s, and {@code OwnerStateGameTest}'s.
 */
@GameTestHolder(EntityStudio.MODID)
public class TagReplicationGameTest {

    private static final String BATCH = "tag_replication";
    private static final String CHARGING_REF = "estest:tag_rep_charging";
    private static final String BURNING_REF = "estest:tag_rep_burning";

    private TagReplicationGameTest() {
    }

    /** A client's copy: the owner's, or somebody else's. */
    private static final class Copy extends AbilitySystemComponent {
        private final boolean owner;

        Copy(boolean owner) {
            this.owner = owner;
        }

        @Override
        public boolean isAuthority() {
            return false;
        }

        @Override
        public boolean isOwnerCopy() {
            return owner;
        }
    }

    private static <T extends AbilitySystemComponent> T loaded(T system) {
        ESObject root = new ESObject();
        root.addComponent(system);
        PrefabInstance.in(ESGameTestHelpers.clipLibrary()).editor(true).adopt(root);
        return system;
    }

    /** What {@code to} would be sent: the shared fields, then the owner's if it is the owner's copy. */
    private static void tell(AbilitySystemComponent from, Copy to) {
        var schema = from.stateSchema();
        read(from, to, schema.netMask());
        if (to.isOwnerCopy()) {
            read(from, to, schema.ownerMask());
        }
    }

    private static void read(AbilitySystemComponent from, AbilitySystemComponent to, long mask) {
        var schema = from.stateSchema();
        ESStateBytes bytes = new ESStateBytes();
        schema.write(from, mask, bytes);
        schema.read(to, mask, ESStateBytes.reading(bytes.toByteArray()));
    }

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
        assertEq(helper, "everyone hears a tag-only tag is held, but not how many times", 1,
                other.tagCount(tagOnly));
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
        assertTrue(helper, "a tag let go of is gone for everyone",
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
        assertEq(helper, "and is told the server's count, which it takes over its own rather than adding", 2,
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
     * every client re-derives them, under Mixed the others are told them and the owner is sent the effect.
     * And a tag granted under one mode is let go of under another.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectsTagsAreToldOnlyWhenItsEffectIsNot(GameTestHelper helper) {
        GameplayTag burning = tag("rep.burning");
        EffectDef burn = EffectDef.builder(BURNING_REF).lasting(30f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(burning)))
                .build();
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
        assertTrue(helper, "under Full nobody is told: every client works it out from the effect",
                !fullOther.hasTag(burning));
        assertTrue(helper, "under Mixed the others are told", mixedOther.hasTag(burning));
        assertTrue(helper, "and the owner is not: it is sent the effect", !mixedOwner.hasTag(burning));

        mixed.setReplicationMode(EffectReplicationMode.FULL);
        assertTrue(helper, "the effect comes off", mixed.removeEffect(handle));
        assertTrue(helper, "and its tag with it, though it was granted under the other mode", !mixed.hasTag(burning));
        tell(mixed, mixedOther);
        assertTrue(helper, "which the others are told", !mixedOther.hasTag(burning));
        helper.succeed();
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
        AbilityDef def = GameplayAbilities.define(CHARGING_REF,
                AbilitySettings.of(null, null, GameplayTagContainer.of(charging), null, null, "", ""),
                () -> new GameplayAbility() {
                    @Override
                    public void onActivate(AbilityActivation run) {
                    }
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
