package com.lowdragmc.entitystudio.core.attributes;

import java.util.*;
import org.jetbrains.annotations.Nullable;

/**
 * Every attribute one owner has, with its two values — the runtime side of {@link AttributeSetDef}, and what an
 * {@code AbilitySystemComponent} keeps.
 *
 * <p>The base is what a permanent change moves (damage, a level-up, a spent resource); the current is the base seen
 * through every modifier on it now. Unreal's {@code FGameplayAttributeData} is these two floats. A temporary change
 * never writes the base: it is a modifier in an {@link Aggregator}, and the current is recomputed.
 *
 * <p>Clamping has two levels: the constant bounds on {@link AttributeDef}, always applied, and an optional
 * {@link Clamp} hook for bounds that are themselves attributes. Unreal has only the hooks ({@code PreAttributeChange}
 * for the current, {@code PreAttributeBaseChange} for the base). Both base and current are clamped, and the current
 * again on every recompute; a base the authority sent is the exception ({@link #setFromReplication}).
 *
 * <p>Game thread only; nothing here is synchronised.
 */
public final class AttributeContainer {

    /** A bound decided by other attributes (health's ceiling is max health) — Unreal's {@code PreAttributeChange}. */
    @FunctionalInterface
    public interface Clamp {
        float clamp(AttributeContainer owner, AttributeDef def, float value);
    }

    /** Told after a value has actually moved, so that "health reached zero" has somewhere to live. */
    @FunctionalInterface
    public interface Listener {
        void onAttributeChanged(AttributeContainer owner, AttributeDef def, float oldValue, float newValue);
    }

    /**
     * Told that a base moved through {@link #setBase}, whether or not the current moved with it: under an override
     * the current stays, but the base is a number of its own, sent to clients and saved.
     */
    public interface BaseListener {
        void onBaseChanged(AttributeContainer owner, AttributeDef def);
    }

    private static final class Entry {
        final AttributeDef def;
        final Aggregator aggregator = new Aggregator();
        float base;
        float current;
        /** The authority's current, on a copy; NaN where there is none or a local base change has passed it. */
        float sent = Float.NaN;

        @Nullable
        Clamp clamp;

        Entry(AttributeDef def) {
            this.def = def;
            this.base = def.clamp(def.base());
            this.current = this.base;
        }
    }

    private final Map<String, Entry> entries = new HashMap<>(8);
    private final List<Listener> listeners = new ArrayList<>(0);
    private final List<BaseListener> baseListeners = new ArrayList<>(0);
    private boolean sentEveryModifier = true;

    /**
     * Adds every attribute {@code set} declares that this owner does not already have.
     *
     * <p>Already-present attributes are left alone, not reset: two sets sharing an id is normal
     * ({@link AttributeSetDef}), and granting the second must not heal the body.
     *
     * @return how many attributes this actually added
     */
    public int grant(AttributeSetDef set) {
        return grantNew(set).size();
    }

    /**
     * {@link #grant}, saying which attributes it added: what taking the set back again ({@link #remove}) may take away —
     * never one that was there before it.
     */
    public List<String> grantNew(AttributeSetDef set) {
        if (set == null) {
            return List.of();
        }
        List<String> added = new ArrayList<>(0);
        for (AttributeDef def : set.defs()) {
            if (entries.putIfAbsent(def.id(), new Entry(def)) == null) {
                added.add(def.id());
            }
        }
        return added;
    }

    /**
     * Takes an attribute away, with every modifier on it — Unreal removing an attribute set from its component. Whatever
     * still names it reads it as absent from here on, as one never granted.
     *
     * @return whether this owner had it
     */
    public boolean remove(String id) {
        return entries.remove(key(id)) != null;
    }

    /**
     * These numbers, frozen — what an effect spec keeps so that an arrow's damage is decided at the bow.
     *
     * <p>Base and current are both copied, so a capture's {@code BASE_VALUE} or {@code BONUS_MAGNITUDE}
     * ({@code AttributeCapture.calculation}) reads as at the moment it was taken. Nothing else is copied — no clamps,
     * listeners or modifiers: a snapshot is a reading, not a body.
     */
    public AttributeContainer snapshot() {
        AttributeContainer copy = new AttributeContainer();
        for (Map.Entry<String, Entry> each : entries.entrySet()) {
            Entry frozen = new Entry(each.getValue().def);
            frozen.base = each.getValue().base;
            frozen.current = each.getValue().current;
            copy.entries.put(each.getKey(), frozen);
        }
        return copy;
    }

    /** Every attribute id this owner has, unordered. */
    public Set<String> ids() {
        return Set.copyOf(entries.keySet());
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
     * <p>Not applied to the value already held — only from the next change; {@link AttributeSets#installCeilings}
     * writes the value again to bring it under at once.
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

    public void addBaseListener(BaseListener listener) {
        baseListeners.add(listener);
    }

    public void removeBaseListener(BaseListener listener) {
        baseListeners.remove(listener);
    }

    /**
     * Nobody is told any more. The owner is gone, and an effect it put on somebody goes on reading these numbers
     * ({@code EffectSpec.liveSource}): what listens would keep the owner, and its level, for as long as that lasts.
     */
    public void forgetListeners() {
        listeners.clear();
        baseListeners.clear();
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
     * <p>Clamped, then the current is recomputed. Listeners are told about the current; {@link BaseListener}s about
     * the base, after them.
     */
    public void setBase(String id, float value) {
        Entry entry = entries.get(key(id));
        if (entry == null) {
            return;
        }
        float before = entry.base;
        entry.base = clamp(entry, value);
        entry.sent = Float.NaN;
        recompute(entry);
        if (entry.base != before) {
            for (BaseListener listener : baseListeners.toArray(new BaseListener[0])) {
                listener.onBaseChanged(this, entry.def);
            }
        }
    }

    /**
     * Takes the base and current the authority sent — Unreal's {@code FGameplayAttributeData}, both floats — then
     * recomputes the current, which is bounded as ever.
     *
     * <p>The base is taken unbounded, as Unreal's {@code SetBaseAttributeValueFromReplication} sets the aggregator's
     * base with no {@code PreAttributeBaseChange}: the authority already bounded it, and bounding again by a copy's own
     * ceilings, read one by one, could hold mana under a max mana that has not arrived yet — for good, since a rising
     * ceiling does not raise what is under it.
     *
     * <p>The current is only shown by a copy not sent every modifier ({@link #setSentEveryModifier}), on an attribute
     * it holds none of its own on. Every other copy evaluates its modifiers over the base, as Unreal does when the
     * client has an aggregator: the current would count a predicted modifier twice, and undo an effect this copy
     * inhibited itself.
     */
    public void setFromReplication(String id, float base, float current) {
        Entry entry = entries.get(key(id));
        if (entry == null) {
            return;
        }
        entry.base = base;
        entry.sent = current;
        recompute(entry);
    }

    /**
     * Whether this copy is sent every modifier the authority holds — the effect list. One that is not (another
     * client's under Mixed, anyone's under Minimal) cannot work out what the effects do, and shows the current it is
     * sent instead. True for the authority and by default.
     */
    public void setSentEveryModifier(boolean sent) {
        if (sentEveryModifier == sent) {
            return;
        }
        sentEveryModifier = sent;
        for (Entry entry : entries.values()) {
            recompute(entry);
        }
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

    /** Whether any attribute here has a modifier on it. */
    public boolean hasModifiers() {
        for (Entry entry : entries.values()) {
            if (!entry.aggregator.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** The modifiers currently on {@code id}, for a debug readout or a test. */
    public Aggregator modifiers(String id) {
        Entry entry = entries.get(key(id));
        return entry == null ? new Aggregator() : entry.aggregator;
    }

    /**
     * Re-evaluates {@code id}'s current value.
     *
     * <p>Public because a {@link Clamp} that reads another attribute makes that attribute's change a reason to
     * recompute this one. Unreal propagates this with a two-level dirty notification ({@code OnDirty} /
     * {@code OnDirtyRecursive}); ours has no dependency graph, and a copy's ceilings call this by hand
     * ({@link AttributeSets#installCeilings}).
     */
    public void recompute(String id) {
        Entry entry = entries.get(key(id));
        if (entry != null) {
            recompute(entry);
        }
    }

    private void recompute(Entry entry) {
        float raw = !sentEveryModifier && entry.aggregator.isEmpty() && !Float.isNaN(entry.sent)
                ? entry.sent
                : entry.aggregator.evaluate(entry.base);
        float updated = clamp(entry, raw);
        if (updated == entry.current) {
            return;
        }
        float previous = entry.current;
        entry.current = updated;
        // Copied before dispatch, as GameplayTagCountContainer and AbilitySystemComponent.onLayerChanged do: a
        // listener may remove itself while called (Wait Attribute Change), and indexing the live list would then
        // skip the one after it.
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
