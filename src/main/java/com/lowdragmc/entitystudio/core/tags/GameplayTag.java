package com.lowdragmc.entitystudio.core.tags;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * <b>A hierarchical name</b> — Unreal's {@code FGameplayTag} ({@code GameplayTagContainer.h:222}: a
 * single {@code FName}, hierarchical by {@code .}).
 *
 * <p>{@code state.stunned} is a child of {@code state}; {@code ability.attack.heavy} is a child of
 * {@code ability.attack}. The whole gameplay layer above this class is addressed by these names:
 * what an ability <i>is</i>, what blocks it, what a cooldown is, what a cue plays, what an event
 * means. None of them is an enum, because the set is open — an add-on defines its own under any
 * root it likes and every query in the framework keeps working.
 *
 * <h2>Identity</h2>
 *
 * <p>Interned: one object per name, so {@code ==} is equality and a container can hold references.
 * Names are folded to lower case on the way in (Unreal's {@code FName} compares case-insensitively;
 * lower-casing is how this project already folds montage tags and resource locations), so
 * {@code State.Stunned} and {@code state.stunned} are one tag. Segments are {@code [a-z0-9_-]},
 * separated by {@code .}; anything else is refused rather than quietly rewritten.
 *
 * <h2>Registered and not</h2>
 *
 * <p>A tag <b>exists</b> the moment something names it and is <b>registered</b> once a tag table or
 * a mod's own {@link GameplayTags#define} declared it. Registration is what the picker lists and
 * what the network table carries; an unregistered tag still matches, still counts, still persists —
 * an asset naming a tag whose mod is not installed keeps its data and goes quiet, which is the
 * rule {@code ChannelName} set for this project. Unreal instead makes an unregistered request an
 * <i>invalid</i> tag ({@code RequestGameplayTag(…, ErrorIfNotFound)}), and the cost of that shows
 * up as every asset silently losing the tags it names.
 *
 * <h2>Matching</h2>
 *
 * <p>{@link #matches} is hierarchical and reads <i>"is this tag {@code other}, or under it"</i>:
 * {@code state.stunned.hard} matches {@code state.stunned} and {@code state}; {@code state} does
 * <b>not</b> match {@code state.stunned} ({@code GameplayTagContainer.h:84-91}). {@link #matchesExact}
 * is identity. The asymmetry is the whole point of a hierarchy: an ability blocked by {@code state}
 * is blocked by every state there is, and one blocked by {@code state.stunned} only by being stunned.
 */
public final class GameplayTag implements Comparable<GameplayTag> {

    /** The tag that is no tag — Unreal's {@code FGameplayTag::EmptyTag}. Matches nothing, not even itself. */
    public static final GameplayTag NONE = new GameplayTag("", null);

    /** Persists as the bare name, so a field that used to be a {@code String} reads back unchanged. */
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
     * @throws IllegalArgumentException for a name that is not {@code segment(.segment)*} of
     *                                  {@code [a-z0-9_-]} — refused rather than rewritten, so an
     *                                  author sees the mistake where it was made
     */
    public static GameplayTag of(@Nullable String name) {
        if (name == null) {
            return NONE;
        }
        // ⭐ Already a tag's own spelling — what a graph pin hands over every frame: one lookup,
        // not a split and a pattern match per segment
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
     * <p>⚠️⚠️ <b>The spelling, not the destination.</b> {@link #of} resolves redirects, which is
     * right for a <i>reference</i> and wrong for the two places that talk about a name as a name: a
     * tag <b>table</b>, whose rows declare literal names and whose redirects are keyed by the old
     * one. Fold {@code a} through {@code of} while {@code a → b} is live and you get {@code b},
     * so a redirect re-read from its own table reads as {@code b → b} and deletes itself.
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
     * <b>Hierarchical</b>: this tag is {@code other}, or is under it.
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
