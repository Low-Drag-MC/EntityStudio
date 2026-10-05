package com.lowdragmc.entitystudio.core.navigation;

import com.mojang.serialization.Codec;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * <b>What a body can do</b>, as a field holds it — a set of {@link NavCapability} ids (doc 50 §5.10), drawn as a
 * checkbox per registered capability, so one an add-on registers is ticked on a body the way swimming is.
 *
 * <p>Persists as the list of ids. An id nothing registered is kept and shown, not dropped: an asset that outlives
 * the mod whose capability it names goes quiet rather than being edited by the editor that opened it — it gives the
 * body nothing ({@link #bits}).
 *
 * <p>Mutable — the Inspector writes it in place — so a copy is a new set.
 */
public final class NavCapabilitySet {

    public static final Codec<NavCapabilitySet> CODEC = Codec.STRING.listOf().xmap(NavCapabilitySet::ofIds,
            NavCapabilitySet::ids);

    private final Set<String> ids = new LinkedHashSet<>();

    public NavCapabilitySet() {
    }

    public static NavCapabilitySet of(NavCapability... capabilities) {
        NavCapabilitySet set = new NavCapabilitySet();
        for (NavCapability capability : capabilities) {
            set.ids.add(capability.id());
        }
        return set;
    }

    public static NavCapabilitySet ofIds(Collection<String> ids) {
        NavCapabilitySet set = new NavCapabilitySet();
        for (String id : ids) {
            if (id != null && !id.isEmpty()) {
                set.ids.add(id);
            }
        }
        return set;
    }

    public boolean has(NavCapability capability) {
        return ids.contains(capability.id());
    }

    public boolean hasId(String id) {
        return ids.contains(id);
    }

    /** Gives it {@code capability}, or takes it away. */
    public NavCapabilitySet set(NavCapability capability, boolean has) {
        return setId(capability.id(), has);
    }

    /** The same by id — one nothing registered included. */
    public NavCapabilitySet setId(String id, boolean has) {
        if (has) {
            ids.add(id);
        } else {
            ids.remove(id);
        }
        return this;
    }

    /**
     * The ids it holds, in one order whatever order they were ticked in — the registered ones by their bits, then the
     * rest by name — so a set saved twice is saved the same, and a prefab instance whose ticks match its prefab's
     * stores no override for them.
     */
    public List<String> ids() {
        List<String> known = new ArrayList<>(ids.size());
        List<String> unknown = new ArrayList<>(0);
        for (String id : ids) {
            (NavCapabilities.byId(id) != null ? known : unknown).add(id);
        }
        known.sort(Comparator.comparingInt(id -> NavCapabilities.byId(id).bit()));
        Collections.sort(unknown);
        known.addAll(unknown);
        return Collections.unmodifiableList(known);
    }

    /** The bits of the registered capabilities it holds, for {@link NavAgent#capabilities}. */
    public int bits() {
        int bits = 0;
        for (String id : ids) {
            NavCapability capability = NavCapabilities.byId(id);
            if (capability != null) {
                bits |= 1 << capability.bit();
            }
        }
        return bits;
    }

    public NavCapabilitySet copy() {
        NavCapabilitySet copy = new NavCapabilitySet();
        copy.ids.addAll(ids);
        return copy;
    }

    /** Comma-separated ids, {@link #parse} reads it back. */
    public String write() {
        return String.join(",", ids());
    }

    public static NavCapabilitySet parse(@Nullable String text) {
        List<String> ids = new ArrayList<>();
        if (text != null) {
            for (String part : text.split(",")) {
                String id = part.trim();
                if (!id.isEmpty()) {
                    ids.add(id);
                }
            }
        }
        return ofIds(ids);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof NavCapabilitySet other && ids.equals(other.ids);
    }

    @Override
    public int hashCode() {
        return ids.hashCode();
    }

    @Override
    public String toString() {
        return ids().toString();
    }
}
