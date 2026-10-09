package com.lowdragmc.entitystudio.core.tags;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A hierarchical name — Unreal's {@code FGameplayTag} ({@code GameplayTagContainer.h:222}: a single {@code FName},
 * hierarchical by {@code .}). {@code state.stunned} is a child of {@code state}.
 *
 * <p>Interned: one object per name, so {@code ==} is equality. Names are folded to lower case on the way in (Unreal's
 * {@code FName} compares case-insensitively). Segments are {@code [a-z0-9_-]}, separated by {@code .}; anything else
 * is refused rather than rewritten.
 *
 * <p>A tag exists the moment something names it and is registered once a tag table or {@link GameplayTags#define}
 * declares it. Registration is what the picker lists and the network table carries; an unregistered tag still
 * matches, counts and persists, so an asset naming a tag whose mod is missing keeps its data. ⚠️ Differs: Unreal makes
 * an unregistered request an invalid tag ({@code RequestGameplayTag(…, ErrorIfNotFound)}).
 *
 * <p>{@link #matches} reads "is this tag {@code other}, or under it": {@code state.stunned.hard} matches
 * {@code state.stunned} and {@code state}; {@code state} does not match {@code state.stunned}
 * ({@code GameplayTagContainer.h:84-91}). {@link #matchesExact} is identity.
 */
public final class GameplayTag implements Comparable<GameplayTag> {

    /** The tag that is no tag — Unreal's {@code FGameplayTag::EmptyTag}. Matches nothing, not even itself. */
    public static final GameplayTag NONE = new GameplayTag("", null);

    /** Persists as the bare name. */
    public static final Codec<GameplayTag> CODEC = Codec.STRING.comapFlatMap(
            name -> {
                try {
                    return DataResult.success(of(name));
                } catch (IllegalArgumentException e) {
                    return DataResult.error(e::getMessage);
                }
            },
            GameplayTag::name);

    private static final Pattern SEGMENT = Pattern.compile("[a-z0-9_\\-]+");

    private final String name;
    @Nullable
    private final GameplayTag parent;
    private final int depth;
    private final String leaf;
    private final int hash;

    /** Set by {@link GameplayTags}; read without a lock, which a boolean can be. */
    volatile boolean registered;
    /** The index in the network table, or {@code -1} when it is not in one. See {@link GameplayTags}. */
    volatile int netIndex = -1;
    /** What the author who declared it wrote about it; empty when nothing was said. */
    volatile String comment = "";
    /** Which table or mod declared it; empty for a tag only ever named. */
    volatile String source = "";

    GameplayTag(String name, @Nullable GameplayTag parent) {
        this.name = name;
        this.parent = parent;
        this.depth = parent == null ? (name.isEmpty() ? 0 : 1) : parent.depth + 1;
        int dot = name.lastIndexOf('.');
        this.leaf = dot < 0 ? name : name.substring(dot + 1);
        this.hash = name.hashCode();
    }

    /**
     * The tag with that name, made if it does not exist yet.
     *
     * @param name a dotted name; folded to lower case; empty or null gives {@link #NONE}
     * @throws IllegalArgumentException for a name that is not {@code segment(.segment)*} of {@code [a-z0-9_-]}
     */
    public static GameplayTag of(@Nullable String name) {
        if (name == null) {
            return NONE;
        }
        // Fast path for a tag's own spelling (what a graph pin hands over every frame): one lookup,
        // no split and pattern match
        GameplayTag known = GameplayTags.interned(name);
        if (known != null) {
            return known;
        }
        String folded = canonical(name);
        if (folded.isEmpty()) {
            return NONE;
        }
        return GameplayTags.intern(folded);
    }

    /** {@link #of}, but null for a name that is not well-formed — for input an author is still typing. */
    @Nullable
    public static GameplayTag tryOf(@Nullable String name) {
        try {
            return of(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Whether a name would be accepted by {@link #of} — the same rule, without making the tag.
     */
    public static boolean isWellFormed(@Nullable String name) {
        if (name == null) {
            return false;
        }
        String folded = name.trim().toLowerCase(Locale.ROOT);
        if (folded.isEmpty()) {
            return true;
        }
        for (String segment : folded.split("\\.", -1)) {
            if (!SEGMENT.matcher(segment).matches()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Lower-cased and trimmed, validated — the one spelling a name has.
     *
     * <p>⚠️ The spelling, not the destination: {@link #of} resolves redirects, which is wrong for a tag table's rows
     * and redirect keys — re-reading {@code a → b} through {@code of} would give {@code b → b}.
     *
     * @throws IllegalArgumentException when the name is not well-formed
     */
    public static String canonical(String name) {
        String folded = name.trim().toLowerCase(Locale.ROOT);
        if (folded.isEmpty()) {
            return "";
        }
        for (String segment : folded.split("\\.", -1)) {
            if (!SEGMENT.matcher(segment).matches()) {
                throw new IllegalArgumentException("'" + name + "' is not a gameplay tag: segments are "
                        + "[a-z0-9_-] separated by '.', and none may be empty");
            }
        }
        return folded;
    }

    // ---- identity ----

    /** The full dotted name; empty for {@link #NONE}. */
    public String name() {
        return name;
    }

    /** The last segment — {@code heavy} of {@code ability.attack.heavy}. */
    public String leaf() {
        return leaf;
    }

    /** The tag one level up, or null for a root and for {@link #NONE}. */
    @Nullable
    public GameplayTag parent() {
        return parent;
    }

    /** How many segments: 1 for a root, 0 for {@link #NONE}. */
    public int depth() {
        return depth;
    }

    /** The first segment's tag — {@code ability} of {@code ability.attack.heavy}; {@link #NONE} for none. */
    public GameplayTag root() {
        GameplayTag tag = this;
        while (tag.parent != null) {
            tag = tag.parent;
        }
        return tag;
    }

    /** {@code true} for every tag but {@link #NONE} — Unreal's {@code IsValid}. */
    public boolean isValid() {
        return depth > 0;
    }

    public boolean isNone() {
        return depth == 0;
    }

    /** Whether a table or a mod declared it — see the class note. */
    public boolean isRegistered() {
        return registered;
    }

    /** The registering author's note; empty when none. */
    public String comment() {
        return comment;
    }

    /** Where it was declared; empty for a tag only ever named. */
    public String source() {
        return source;
    }

    /** Its position in the network table, or {@code -1} — see {@link GameplayTags#netTable()}. */
    public int netIndex() {
        return netIndex;
    }

    // ---- matching ----

    /**
     * Hierarchical: this tag is {@code other}, or is under it.
     *
     * <p>{@code ability.attack.heavy.matches(ability.attack)} is true; {@code ability.attack.matches(ability.attack.heavy)}
     * is false. {@link #NONE} matches nothing and nothing matches it.
     */
    public boolean matches(@Nullable GameplayTag other) {
        if (other == null || other.depth == 0 || other.depth > depth) {
            return false;
        }
        GameplayTag tag = this;
        while (tag.depth > other.depth) {
            tag = tag.parent;
        }
        return tag == other;
    }

    /** Identity. {@link #NONE} never matches, not even {@link #NONE}. */
    public boolean matchesExact(@Nullable GameplayTag other) {
        return other != null && this == other && depth > 0;
    }

    /** {@code other} is a strict ancestor of this tag. */
    public boolean isChildOf(@Nullable GameplayTag other) {
        return other != null && other != this && matches(other);
    }

    /**
     * The nearest tag both are under, or {@link #NONE} when they share no root.
     */
    public GameplayTag commonAncestor(GameplayTag other) {
        GameplayTag a = this;
        GameplayTag b = other;
        while (a.depth > b.depth) {
            a = a.parent;
        }
        while (b.depth > a.depth) {
            b = b.parent;
        }
        while (a != b && a != null) {
            a = a.parent;
            b = b.parent;
        }
        return a == null ? NONE : a;
    }

    // ---- object ----

    @Override
    public int compareTo(GameplayTag other) {
        return name.compareTo(other.name);
    }

    @Override
    public int hashCode() {
        return hash;
    }

    @Override
    public boolean equals(Object obj) {
        return this == obj;   // interned
    }

    @Override
    public String toString() {
        return name;
    }
}
