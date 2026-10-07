package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>A body, as the effect layer sees one</b> — thirty lines, no world.
 *
 * <p>That the whole effect layer can be exercised against this is the point of
 * {@link EffectComponent.EffectTarget} and the reason these tests run in milliseconds. It lives in
 * its own file rather than inside one test because two of them need it now, and a helper copied
 * into the second file is a helper that drifts from the first.
 */
final class Body implements EffectComponent.EffectTarget {

    final AttributeContainer attributes = new AttributeContainer();
    final GameplayTagContainer tags = new GameplayTagContainer();
    final Map<String, EffectDef> library = new HashMap<>();
    final ActiveEffects effects = new ActiveEffects(this);
    final List<String> cancelled = new ArrayList<>();
    /** How many holders each tag has — what the real body counts, and what a leak shows up in. */
    final Map<GameplayTag, Integer> tagCounts = new HashMap<>();
    /** Told of each tag as it goes on, after it went on — where a tag-triggered ability would start. */
    java.util.function.Consumer<GameplayTag> onTagAdded = tag -> { };
    /** Told of each tag as it comes off — where a tag-held ability would be cancelled. */
    java.util.function.Consumer<GameplayTag> onTagRemoved = tag -> { };
    float nextRandom = 0f;
    /** Whether this copy decides — false for a client predicting, which may not take an effect off. */
    boolean authority = true;
    /** What the applier holds now, as a world would say — null for no world to look it up in. */
    GameplayTagContainer instigatorTagsNow;

    Body() {
        attributes.grant(AttributeSets.get(AttributeSets.VITALS));
        attributes.grant(AttributeSets.get(AttributeSets.COMBAT));
        AttributeSets.installCeilings(attributes, true);
        effects.setResolver(library::get);
    }

    @Override
    public AttributeContainer attributes() {
        return attributes;
    }

    @Override
    public GameplayTagContainer ownedTags() {
        return tags;
    }

    @Override
    public void addTag(GameplayTag tag, int count) {
        tags.add(tag);
        tagCounts.merge(tag, count, Integer::sum);
        onTagAdded.accept(tag);
    }

    @Override
    public void removeTag(GameplayTag tag, int count) {
        tags.remove(tag);
        // never below none, as GameplayTagCountContainer counts: a release of what nobody holds is lost, so a grant
        // that comes after it is held for good
        tagCounts.put(tag, Math.max(0, tagCount(tag) - count));
        onTagRemoved.accept(tag);
    }

    @Override
    public boolean hasAuthority() {
        return authority;
    }

    int tagCount(GameplayTag tag) {
        return tagCounts.getOrDefault(tag, 0);
    }

    @Override
    public boolean apply(EffectSpec spec) {
        return effects.apply(spec, 0) >= 0;
    }

    @Override
    public int removeMatching(EffectQuery query, @org.jetbrains.annotations.Nullable String sparedId) {
        return effects.removeMatching(query, sparedId);
    }

    @Override
    public int cancelAbilities(GameplayTagContainer wanted) {
        for (GameplayTag tag : wanted) {
            cancelled.add(tag.name());
        }
        return wanted.size();
    }

    @Override
    public float random() {
        return nextRandom;
    }

    @Override
    public GameplayTagContainer instigatorTags(EffectContext context) {
        return instigatorTagsNow;
    }

    @Override
    public List<ActiveEffect> active() {
        return effects.list();
    }

    float health() {
        return attributes.current(AttributeSets.HEALTH);
    }

    float maxHealth() {
        return attributes.current(AttributeSets.MAX_HEALTH);
    }

    float armour() {
        return attributes.current(AttributeSets.ARMOR);
    }

    float attackPower() {
        return attributes.current(AttributeSets.ATTACK_POWER);
    }

    /** Sets a base value outright — a fixture writing the state a test starts from. */
    Body with(String attribute, float value) {
        attributes.setBase(attribute, value);
        return this;
    }
}
