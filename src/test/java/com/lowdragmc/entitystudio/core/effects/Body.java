package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.core.util.Subscription;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * A body as the effect layer sees one, with no world. That the whole effect layer can be exercised against this is the
 * point of {@link EffectComponent.EffectTarget}, and why these tests run in milliseconds.
 *
 * <p>Its tags are counted as the real body's are — a holder each, in the runtime's own
 * {@link GameplayTagCountContainer} — and heard as it tells them: a tag its last holder lets go of is gone, one another
 * still holds is not.
 */
final class Body implements EffectComponent.EffectTarget {

    final AttributeContainer attributes = new AttributeContainer();
    private final GameplayTagCountContainer counts = new GameplayTagCountContainer();
    private final GameplayTagContainer held = new GameplayTagContainer();
    /**
     * What it holds, for a test to read — brought in step with the counts after each change. Read only: a tag the world
     * puts on or takes off goes through {@link #hold} / {@link #drop}, which is heard as the real body's is.
     */
    final GameplayTagContainer tags = held.immutable();
    /** Who the tags coming off together tell ({@link #removeTags}), gathered as their counts move — or null. */
    private List<Runnable> gathered;

    final Map<String, EffectDef> library = new HashMap<>();
    final ActiveEffects effects = new ActiveEffects(this);
    final List<String> cancelled = new ArrayList<>();
    /** Told of each tag as it goes on, after it went on — where a tag-triggered ability would start. */
    Consumer<GameplayTag> onTagAdded = tag -> {};
    /** Told of each tag as it comes off — where a tag-held ability would be cancelled. */
    Consumer<GameplayTag> onTagRemoved = tag -> {};

    float nextRandom = 0f;
    /** Whether this copy decides — false for a client predicting, which may not take an effect off. */
    boolean authority = true;
    /** Whether it refuses every hit, as an invulnerable body does. */
    boolean refusesDamage;
    /** What the applier holds now, as a world would say — null for no world to look it up in. */
    GameplayTagContainer instigatorTagsNow;
    /** How many listen to a tag — what a leaked subscription shows up in. */
    private int tagListeners;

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
        return counts.explicitTags();
    }

    @Override
    public Subscription onTagNewOrRemoved(GameplayTag tag, Runnable changed) {
        GameplayTagCountContainer.Registration registration =
                counts.addListener(tag, GameplayTagCountContainer.EventType.NEW_OR_REMOVED, (moved, now, was) -> {
                    if (gathered != null) {
                        gathered.add(changed);
                    } else {
                        changed.run();
                    }
                });
        tagListeners++;
        boolean[] stopped = new boolean[1];
        return () -> {
            if (!stopped[0]) {
                stopped[0] = true;
                tagListeners--;
                counts.removeListener(registration);
            }
        };
    }

    int tagListenerCount() {
        return tagListeners;
    }

    /** A tag the world puts on the body — a stun landing — one holder more, heard as the real body's is. */
    void hold(GameplayTag tag) {
        count(tag, 1);
    }

    /** And one holder of it fewer. */
    void drop(GameplayTag tag) {
        count(tag, -1);
    }

    @Override
    public void addTag(GameplayTag tag, int count) {
        count(tag, count);
        onTagAdded.accept(tag);
    }

    @Override
    public void removeTag(GameplayTag tag, int count) {
        // never below none, as the counts are: a release of what nobody holds is lost, so a grant that comes after it
        // is held for good
        count(tag, -count);
        onTagRemoved.accept(tag);
    }

    /** As one change, as the real bodies' are: an effect's tags coming off are told once all of them are off. */
    @Override
    public void removeTags(GameplayTagContainer tags) {
        if (gathered != null) {
            tags.forEach(tag -> removeTag(tag, 1));
            return;
        }
        List<Runnable> told = new ArrayList<>(0);
        gathered = told;
        try {
            tags.forEach(tag -> removeTag(tag, 1));
        } finally {
            gathered = null;
        }
        told.forEach(Runnable::run);
    }

    private void count(GameplayTag tag, int delta) {
        counts.updateCount(tag, delta);
        held.clear();
        held.addAll(counts.explicitTags());
    }

    @Override
    public boolean hasAuthority() {
        return authority;
    }

    /** How many hold {@code tag} — what a leak shows up in. */
    int tagCount(GameplayTag tag) {
        return counts.explicitCount(tag);
    }

    @Override
    public boolean apply(EffectSpec spec, int sourceId) {
        return effects.apply(spec, sourceId) >= 0;
    }

    @Override
    public int removeMatching(EffectQuery query, @Nullable String sparedId) {
        return effects.removeMatching(query, sparedId);
    }

    @Override
    public int cancelAbilities(GameplayTagContainer wanted, GameplayTagContainer except) {
        for (GameplayTag tag : wanted) {
            cancelled.add(tag.name());
        }
        return wanted.size();
    }

    @Override
    public boolean damage(float amount, EffectSpec spec) {
        return !refusesDamage && EffectComponent.EffectTarget.super.damage(amount, spec);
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

    /** Sets a base value outright — a fixture writing the state a test starts from. */
    Body with(String attribute, float value) {
        attributes.setBase(attribute, value);
        return this;
    }
}
