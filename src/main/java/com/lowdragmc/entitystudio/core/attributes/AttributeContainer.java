package com.lowdragmc.entitystudio.core.attributes;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * <b>Every attribute one owner has, with its two values</b> — the runtime side of
 * {@link AttributeSetDef}, and what an {@code AbilitySystemComponent} keeps.
 *
 * <h2>Two values, and why</h2>
 *
 * <p>Each attribute has a <b>base</b> and a <b>current</b>. The base is what a permanent change
 * moves: damage taken, a level-up, a spent resource. The current is the base seen through every
 * modifier on it right now: a buff, a piece of armour, a stance. Unreal's
 * {@code FGameplayAttributeData} is exactly these two floats ({@code AttributeSet.h:21}).
 *
 * <p>⚠️ <b>A buff must never write the base.</b> If a {@code +10 max health} buff wrote the number,
 * removing it would have to remember what the value was before — and by then something else has
 * changed it, so it restores a number that was never right. Every temporary change is a modifier in
 * an {@link Aggregator} and the current value is recomputed. This is the single thing GAS is for
 * and the commonest bug in the ad-hoc stats system it replaces.
 *
 * <h2>Clamping</h2>
 *
 * <p>Two levels: the constant bounds on {@link AttributeDef}, always applied, and an optional
 * {@link Clamp} hook for the bounds that are themselves attributes — health against max health.
 * Unreal has only the hooks ({@code PreAttributeChange} for the current, {@code PreAttributeBaseChange}
 * for the base, {@code AttributeSet.h:213-231}), which is why "never below zero" is hand-written per
 * attribute in every project that uses it, and why it is occasionally forgotten.
 *
 * <p>⚠️ Clamping applies to <b>both</b> base and current, and is re-applied every time the current
 * is recomputed — a max-health buff expiring has to pull the current health down with it. A base the
 * authority sent is the exception ({@link #setBaseFromReplication}).
 *
 * <h2>Threading</h2>
 *
 * <p>Owned by its component and touched on the game thread. Nothing here is synchronised; the
 * animation side never reads it.
 */
public final class AttributeContainer {

    /**
     * The bound that is itself an attribute — Unreal's {@code PreAttributeChange}.
     *
     * <p>Handed the whole container because that is the entire point: health's ceiling is max
     * health, and a shield's is whatever the shield generator says this frame.
     */
    @FunctionalInterface
    public interface Clamp {
        float clamp(AttributeContainer owner, AttributeDef def, float value);
    }

    /** Told after a value has actually moved, so that "health reached zero" has somewhere to live. */
    @FunctionalInterface
    public interface Listener {
        void onAttributeChanged(AttributeContainer owner, AttributeDef def, float oldValue, float newValue);
    }

    private static final class Entry {
        final AttributeDef def;
        final Aggregator aggregator = new Aggregator();
        float base;
        float current;
        @Nullable
        Clamp clamp;

        Entry(AttributeDef def) {
            this.def = def;
            this.base = def.clamp(def.base());
            this.current = this.base;
        }
    }

    private final Map<String, Entry> entries = new HashMap<>(8);
    private final List<String> granted = new ArrayList<>(2);
    private final List<Listener> listeners = new ArrayList<>(0);

    /**
     * Adds every attribute {@code set} declares that this owner does not already have.
     *
     * <p>⚠️ Already-present attributes are <b>left alone</b>, not reset. Granting the vitals set to
     * something that already has health must not heal it — two sets sharing an id is the normal
     * case (see {@link AttributeSetDef}), and a grant that silently restored a boss to full health
     * because a second set mentioned it is the kind of bug that only shows up in a boss fight.
     *
     * @return how many attributes this actually added
     */
    public int grant(AttributeSetDef set) {
        if (set == null) {
            return 0;
        }
        if (!granted.contains(set.id())) {
            granted.add(set.id());
        }
        int added = 0;
        for (AttributeDef def : set.defs()) {
            if (entries.putIfAbsent(def.id(), new Entry(def)) == null) {
                added++;
            }
        }
        return added;
    }

    /**
     * <b>These numbers, frozen</b> — what an effect spec keeps so that an arrow's damage is decided
     * at the bow.
     *
     * <p>Both halves are copied, so a capture reading {@link AttributeCapture#calculation()} of
     * {@code BASE_VALUE} or {@code BONUS_MAGNITUDE} off a snapshot gets what it would have got at
     * the moment it was taken, not a base with the bonus already folded in.
     *
     * <p>⚠️ <b>Nothing else is copied</b> — no clamps, no listeners, no modifiers. A snapshot is a
     * reading, not a body: writing to one is meaningless and nothing is watching it.
     */
    public AttributeContainer snapshot() {
        AttributeContainer copy = new AttributeContainer();
        copy.granted.addAll(granted);
        for (Map.Entry<String, Entry> each : entries.entrySet()) {
            Entry frozen = new Entry(each.getValue().def);
            frozen.base = each.getValue().base;
            frozen.current = each.getValue().current;
            copy.entries.put(each.getKey(), frozen);
        }
        return copy;
    }

    /** Every attribute id this owner has, unordered. */
    public java.util.Set<String> ids() {
        return java.util.Set.copyOf(entries.keySet());
    }

    public boolean has(String id) {
        return entries.containsKey(key(id));
    }

    @Nullable
    public AttributeDef def(String id) {
        Entry entry = entries.get(key(id));
        return entry == null ? null : entry.def;
    }

    /**
     * Gives {@code id} a bound that other attributes decide. Replaces any previous hook.
     *
     * <p>It is not applied to the value the container already holds — it takes effect on the next change. A caller
     * that wants what is there brought under it at once writes the value again, as
     * {@link AttributeSets#installCeilings} does at load.
     */
    public void setClamp(String id, @Nullable Clamp clamp) {
        Entry entry = entries.get(key(id));
        if (entry != null) {
            entry.clamp = clamp;
        }
    }

    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** What a permanent change has left this at. {@code 0} for an attribute this owner has not got. */
    public float base(String id) {
        Entry entry = entries.get(key(id));
        return entry == null ? 0f : entry.base;
    }

    /** The base seen through every modifier on it. This is the number gameplay reads. */
    public float current(String id) {
        Entry entry = entries.get(key(id));
        return entry == null ? 0f : entry.current;
    }

    public float current(AttributeRef ref) {
        return ref == null ? 0f : current(ref.id());
    }

    /**
     * Moves the base — damage, healing, a level-up, a resource spent.
     *
     * <p>Clamped, then the current is recomputed, then listeners hear about the current having
     * moved. ⚠️ Listeners are told about the <b>current</b>, not the base: a UI bar, a death check
     * and an ability gate all care about the number that is in effect.
     */
    public void setBase(String id, float value) {
        Entry entry = entries.get(key(id));
        if (entry == null) {
            return;
        }
        entry.base = clamp(entry, value);
        recompute(entry);
    }

    /**
     * <b>Takes the base the authority sent, as it is</b> — no bound applied to it — then recomputes the current, which
     * is bounded as ever. Unreal's {@code SetBaseAttributeValueFromReplication} sets the aggregator's base with no
     * {@code PreAttributeBaseChange} ({@code GameplayEffect.cpp:3743-3770}).
     *
     * <p>⚠️ The authority already bounded it. A copy bounding it again would bound it by its own ceilings, which may
     * not have arrived yet: the bases are read one by one, and mana read before the max mana that rose with it would be
     * held under the old max mana — for good, as a ceiling that rises lets what is under it rise but does not raise it.
     */
    public void setBaseFromReplication(String id, float value) {
        Entry entry = entries.get(key(id));
        if (entry == null) {
            return;
        }
        entry.base = value;
        recompute(entry);
    }

    /** {@link #setBase} by a delta — the form damage and healing actually want. */
    public void addToBase(String id, float delta) {
        Entry entry = entries.get(key(id));
        if (entry != null) {
            setBase(id, entry.base + delta);
        }
    }

    /**
     * Puts a modifier on {@code id}, owned by {@code source}.
     *
     * @param source what put it there, so that {@link #removeSource} can take exactly it away
     */
    public void addModifier(int source, String id, ModOp op, float magnitude) {
        Entry entry = entries.get(key(id));
        if (entry == null) {
            return;
        }
        entry.aggregator.add(source, op, magnitude);
        recompute(entry);
    }

    /**
     * Drops every modifier {@code source} put anywhere in this container.
     *
     * @return how many attributes changed as a result
     */
    public int removeSource(int source) {
        int changed = 0;
        for (Entry entry : entries.values()) {
            if (entry.aggregator.removeAll(source)) {
                recompute(entry);
                changed++;
            }
        }
        return changed;
    }

    /** The modifiers currently on {@code id}, for a debug readout or a test. */
    public Aggregator modifiers(String id) {
        Entry entry = entries.get(key(id));
        return entry == null ? new Aggregator() : entry.aggregator;
    }

    /**
     * Re-evaluates {@code id}'s current value.
     *
     * <p>Public because a {@link Clamp} that reads another attribute makes that attribute's change a
     * reason to recompute this one — max health moving has to pull health down. ⚠️ Unreal solves the
     * same problem with a two-level dirty notification ({@code OnDirty} / {@code OnDirtyRecursive},
     * {@code GameplayEffectAggregator.h:329-330}) because doing it naively is a delegate storm when
     * A depends on B depends on A. Ours has no dependency graph yet: a copy's ceilings call this by
     * hand ({@link AttributeSets#installCeilings}), and the general answer waits until something needs it.
     */
    public void recompute(String id) {
        Entry entry = entries.get(key(id));
        if (entry != null) {
            recompute(entry);
        }
    }

    private void recompute(Entry entry) {
        float updated = clamp(entry, entry.aggregator.evaluate(entry.base));
        if (updated == entry.current) {
            return;
        }
        float previous = entry.current;
        entry.current = updated;
        // ⚠️⚠️⚠️ Copied before dispatch, as GameplayTagCountContainer and
        // AbilitySystemComponent.onLayerChanged both do. Indexing the live list skips the listener
        // AFTER any that removes itself while being called: the one at i is gone, i+1 shifts down
        // into i, and i++ steps over it. Nothing removed itself here until the ability layer's
        // Wait Attribute Change did, and the symptom is the worst kind — a second ability waiting
        // on the same attribute never hears the change and hangs, silently.
        for (Listener listener : listeners.toArray(new Listener[0])) {
            listener.onAttributeChanged(this, entry.def, previous, updated);
        }
    }

    private float clamp(Entry entry, float value) {
        float bounded = entry.def.clamp(value);
        return entry.clamp == null ? bounded : entry.def.clamp(entry.clamp.clamp(this, entry.def, bounded));
    }

    private static String key(String id) {
        return id == null ? "" : id.toLowerCase(Locale.ROOT);
    }
}
