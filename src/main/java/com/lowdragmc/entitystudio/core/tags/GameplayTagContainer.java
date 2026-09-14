package com.lowdragmc.entitystudio.core.tags;

import com.mojang.serialization.Codec;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * <b>A set of tags</b> — Unreal's {@code FGameplayTagContainer}.
 *
 * <p>Two things are kept, as Unreal keeps them ({@code GameplayTagContainer.h:618-624}): the tags
 * that were <b>added</b>, in order, and the closure of those with every ancestor, so that the
 * hierarchical question — "is anything in here under {@code state}" — is one set lookup and not a
 * walk per tag per query. Adding is rare and querying is every activation check, so the closure is
 * maintained on write.
 *
 * <h2>The empty-argument rules, which every caller gets wrong once</h2>
 *
 * <ul>
 *   <li>{@link #hasAny} of an <b>empty</b> argument is <b>false</b> — there is nothing to have.</li>
 *   <li>{@link #hasAll} of an <b>empty</b> argument is <b>true</b> — every requirement of none is met.</li>
 * </ul>
 *
 * <p>These are Unreal's ({@code GameplayTagContainer.h:326-416}) and they are what makes an empty
 * {@code ActivationRequiredTags} mean "no requirement" and an empty {@code ActivationBlockedTags}
 * mean "nothing blocks", without either being a special case.
 *
 * <h2>Mutable, with an immutable door</h2>
 *
 * <p>A container on an asset is edited in place by the Inspector and read by everything else, so
 * it is mutable; {@link #EMPTY} and {@link #immutable()} are for the places a shared constant is
 * handed round. Equality is set equality: the order tags were added does not make two containers
 * different.
 */
public class GameplayTagContainer implements Iterable<GameplayTag> {

    /** The container with nothing in it; refuses to be added to. */
    public static final GameplayTagContainer EMPTY = new Immutable(new GameplayTagContainer());

    /**
     * Persists as a list of names — the same {@code ListTag} of {@code StringTag}s a montage's
     * tags were written as before this type existed, so those files read back unchanged.
     */
    public static final Codec<GameplayTagContainer> CODEC = GameplayTag.CODEC.listOf()
            .xmap(GameplayTagContainer::of, GameplayTagContainer::explicit);

    private final List<GameplayTag> explicit;
    /** {@link #explicit} and every ancestor of each. */
    private final Set<GameplayTag> closure;

    public GameplayTagContainer() {
        explicit = new ArrayList<>(4);
        closure = new HashSet<>(8);
    }

    /** Shares another container's storage — the immutable view's constructor. */
    private GameplayTagContainer(GameplayTagContainer backing) {
        explicit = backing.explicit;
        closure = backing.closure;
    }

    public GameplayTagContainer(Collection<GameplayTag> tags) {
        this();
        for (GameplayTag tag : tags) {
            add(tag);
        }
    }

    public static GameplayTagContainer of(GameplayTag... tags) {
        GameplayTagContainer container = new GameplayTagContainer();
        for (GameplayTag tag : tags) {
            container.add(tag);
        }
        return container;
    }

    public static GameplayTagContainer of(Collection<GameplayTag> tags) {
        return new GameplayTagContainer(tags);
    }

    /** From names — {@link GameplayTag#of} each; a blank is skipped. */
    public static GameplayTagContainer ofNames(Collection<String> names) {
        GameplayTagContainer container = new GameplayTagContainer();
        for (String name : names) {
            container.add(GameplayTag.of(name));
        }
        return container;
    }

    // ---- writing ----

    /**
     * Adds a tag. {@link GameplayTag#NONE} and a tag already present are no-ops.
     *
     * @return whether the container changed
     */
    public boolean add(@Nullable GameplayTag tag) {
        if (tag == null || tag.isNone() || explicitContains(tag)) {
            return false;
        }
        explicit.add(tag);
        for (GameplayTag each = tag; each != null; each = each.parent()) {
            closure.add(each);
        }
        return true;
    }

    public boolean addAll(@Nullable GameplayTagContainer other) {
        if (other == null) {
            return false;
        }
        boolean changed = false;
        for (GameplayTag tag : other.explicit) {
            changed |= add(tag);
        }
        return changed;
    }

    /**
     * Removes an explicit tag. Removing a parent does not remove its children: {@code state} is
     * not in a container that holds only {@code state.stunned}, so there is nothing to remove.
     *
     * @return whether the container changed
     */
    public boolean remove(@Nullable GameplayTag tag) {
        if (tag == null || !explicit.remove(tag)) {
            return false;
        }
        rebuildClosure();
        return true;
    }

    public boolean removeAll(@Nullable GameplayTagContainer other) {
        if (other == null || other.explicit.isEmpty()) {
            return false;
        }
        boolean changed = explicit.removeAll(other.explicit);
        if (changed) {
            rebuildClosure();
        }
        return changed;
    }

    public void clear() {
        explicit.clear();
        closure.clear();
    }

    /** Replaces the contents with another container's. */
    public void set(@Nullable GameplayTagContainer other) {
        if (other == this) {
            return;
        }
        clear();
        addAll(other);
    }

    private void rebuildClosure() {
        closure.clear();
        for (GameplayTag tag : explicit) {
            for (GameplayTag each = tag; each != null; each = each.parent()) {
                closure.add(each);
            }
        }
    }

    // ---- reading ----

    /** The tags that were added, in the order they were added. */
    public List<GameplayTag> explicit() {
        return Collections.unmodifiableList(explicit);
    }

    public int size() {
        return explicit.size();
    }

    public boolean isEmpty() {
        return explicit.isEmpty();
    }

    /** The first tag added, or {@link GameplayTag#NONE} for an empty container — Unreal's {@code First}. */
    public GameplayTag first() {
        return explicit.isEmpty() ? GameplayTag.NONE : explicit.get(0);
    }

    /** <b>Hierarchical</b>: whether any tag here is {@code tag} or under it. */
    public boolean hasTag(@Nullable GameplayTag tag) {
        return tag != null && !tag.isNone() && closure.contains(tag);
    }

    /** Whether {@code tag} itself was added. */
    public boolean hasTagExact(@Nullable GameplayTag tag) {
        return tag != null && !tag.isNone() && explicitContains(tag);
    }

    /** Hierarchical; <b>false</b> for an empty argument. */
    public boolean hasAny(@Nullable GameplayTagContainer other) {
        if (other == null) {
            return false;
        }
        for (GameplayTag tag : other.explicit) {
            if (closure.contains(tag)) {
                return true;
            }
        }
        return false;
    }

    /** Hierarchical; <b>true</b> for an empty argument. */
    public boolean hasAll(@Nullable GameplayTagContainer other) {
        if (other == null) {
            return true;
        }
        for (GameplayTag tag : other.explicit) {
            if (!closure.contains(tag)) {
                return false;
            }
        }
        return true;
    }

    /** Exact; <b>false</b> for an empty argument. */
    public boolean hasAnyExact(@Nullable GameplayTagContainer other) {
        if (other == null) {
            return false;
        }
        for (GameplayTag tag : other.explicit) {
            if (explicitContains(tag)) {
                return true;
            }
        }
        return false;
    }

    /** Exact; <b>true</b> for an empty argument. */
    public boolean hasAllExact(@Nullable GameplayTagContainer other) {
        if (other == null) {
            return true;
        }
        for (GameplayTag tag : other.explicit) {
            if (!explicitContains(tag)) {
                return false;
            }
        }
        return true;
    }

    /** The tags here that are under any tag of {@code other} — Unreal's {@code Filter}. */
    public GameplayTagContainer filter(GameplayTagContainer other) {
        GameplayTagContainer found = new GameplayTagContainer();
        for (GameplayTag tag : explicit) {
            for (GameplayTag wanted : other.explicit) {
                if (tag.matches(wanted)) {
                    found.add(tag);
                    break;
                }
            }
        }
        return found;
    }

    /** The tags here that are exactly in {@code other}. */
    public GameplayTagContainer filterExact(GameplayTagContainer other) {
        GameplayTagContainer found = new GameplayTagContainer();
        for (GameplayTag tag : explicit) {
            if (other.explicitContains(tag)) {
                found.add(tag);
            }
        }
        return found;
    }

    /** The explicit tags plus every ancestor — what {@link #hasTag} looks in. */
    public Set<GameplayTag> withParents() {
        return Collections.unmodifiableSet(closure);
    }

    public GameplayTagContainer copy() {
        return new GameplayTagContainer(explicit);
    }

    /** A view of this container that cannot be changed. Not a copy: it follows later edits. */
    public GameplayTagContainer immutable() {
        return this instanceof Immutable ? this : new Immutable(this);
    }

    private boolean explicitContains(GameplayTag tag) {
        // Linear on purpose: containers hold a handful of tags and identity comparison is one
        // reference test; a second set per container would cost more than it saved.
        for (int i = 0, n = explicit.size(); i < n; i++) {
            if (explicit.get(i) == tag) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Iterator<GameplayTag> iterator() {
        return explicit().iterator();
    }

    // ---- text ----

    /**
     * Comma-separated names — the form an option or a text row holds. {@link #parse} reads it
     * back; a name that is not well-formed is skipped there rather than failing the whole row.
     */
    public String write() {
        StringBuilder text = new StringBuilder();
        for (GameplayTag tag : explicit) {
            if (text.length() > 0) {
                text.append(", ");
            }
            text.append(tag.name());
        }
        return text.toString();
    }

    /** See {@link #write}. */
    public static GameplayTagContainer parse(@Nullable String text) {
        GameplayTagContainer container = new GameplayTagContainer();
        if (text == null || text.isBlank()) {
            return container;
        }
        for (String part : text.split("[,;\\s]+")) {
            GameplayTag tag = GameplayTag.tryOf(part);
            if (tag != null) {
                container.add(tag);
            }
        }
        return container;
    }

    // ---- object ----

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof GameplayTagContainer other) || other.explicit.size() != explicit.size()) {
            return false;
        }
        for (GameplayTag tag : explicit) {
            if (!other.explicitContains(tag)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int hash = 0;
        for (GameplayTag tag : explicit) {
            hash += tag.hashCode();   // order-independent
        }
        return hash;
    }

    @Override
    public String toString() {
        return "[" + write() + "]";
    }

    /** The view that refuses every write and reads the container it was made from. */
    private static final class Immutable extends GameplayTagContainer {
        Immutable(GameplayTagContainer backing) {
            super(backing);
        }

        @Override
        public boolean add(@Nullable GameplayTag tag) {
            throw new UnsupportedOperationException("immutable tag container");
        }

        @Override
        public boolean remove(@Nullable GameplayTag tag) {
            throw new UnsupportedOperationException("immutable tag container");
        }

        @Override
        public boolean removeAll(@Nullable GameplayTagContainer other) {
            throw new UnsupportedOperationException("immutable tag container");
        }

        @Override
        public void clear() {
            throw new UnsupportedOperationException("immutable tag container");
        }
    }
}
