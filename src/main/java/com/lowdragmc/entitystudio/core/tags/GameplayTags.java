package com.lowdragmc.entitystudio.core.tags;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.CRC32;

/**
 * <b>The registry of gameplay tags</b> — Unreal's {@code UGameplayTagsManager}, minus the parts
 * that only exist because Unreal loads tags from ini files at editor start.
 *
 * <h2>Two things live here</h2>
 *
 * <ol>
 *   <li><b>The intern table.</b> Every {@link GameplayTag} that was ever named, registered or not,
 *       one object per name. This is what makes tags comparable by identity and containers cheap.</li>
 *   <li><b>The declarations.</b> Which of those names a tag table or a mod declared
 *       ({@link #define}), with a comment and a source. This is what the picker lists, what the
 *       network table is built from, and what "did somebody mean this tag" is answered with.</li>
 * </ol>
 *
 * <p>Declaring {@code ability.attack.heavy} declares {@code ability.attack} and {@code ability} with
 * it: a parent is a node in the hierarchy whether or not anyone wrote it down, and Unreal's
 * {@code RequestGameplayTag("ability")} likewise succeeds for a parent that only appears as a
 * prefix ({@code GameplayTagsManager.cpp}, {@code AddTagTableRow} walks every segment).
 *
 * <h2>The shape it copies</h2>
 *
 * <p>{@code NotifyTypes}: a string id, a concurrent map, idempotent registration, a bootstrap on
 * each side. <b>Not</b> {@code CollisionChannels} or {@code MoveFlags}, whose bits are decided by
 * registration order and which therefore require both ends to register the same set in the same
 * order — a rule that holds for four channels and cannot hold for an open, unbounded set of names
 * that resource packs add to. What travels for a tag is decided by {@link #netTable()} instead.
 *
 * <h2>Redirects</h2>
 *
 * <p>{@link #redirect} makes an old name resolve to a new one at {@link GameplayTag#of} time, so an
 * asset written before a rename reads back pointing at the renamed tag — Unreal's
 * {@code GameplayTagRedirects}, applied before the node lookup ({@code GameplayTagsManager.cpp:2372-2427}
 * "Redirects take priority, even if the tag itself may exist").
 *
 * <h2>The network table</h2>
 *
 * <p>Tags cross the wire as an index into a table both ends hold, the way Unreal's
 * {@code FGameplayTagNetIndex} does, because a tag count container on every replicated entity
 * would otherwise spell {@code state.stunned} out in full every time it changed. The table is the
 * sorted list of registered names, built by the server ({@link #buildNetTable}) and sent to a client
 * when it joins ({@link #applyNetTable}), so the two ends agree by construction rather than by
 * having loaded the same mods in the same order. A tag not in the table travels by name
 * ({@link TagWire}); that is the client-only case, and it is rare by design.
 */
public final class GameplayTags {

    private static final Map<String, GameplayTag> INTERNED = new ConcurrentHashMap<>();
    private static final Map<String, String> REDIRECTS = new ConcurrentHashMap<>();
    /** The registered tags, sorted by name; rebuilt on every change and read lock-free. */
    private static volatile List<GameplayTag> registered = List.of();
    /** The network table, in index order; empty until built or applied. */
    private static volatile List<GameplayTag> netTable = List.of();
    private static volatile int netDigest;
    /** Bumped on every declaration and redirect, so a picker knows when to rebuild its list. */
    private static volatile int version;

    private GameplayTags() {
    }

    // ---- interning ----

    /**
     * The one object for a canonical name, made with its parents if new. Package-private: the
     * public door is {@link GameplayTag#of}, which folds and validates first.
     */
    static GameplayTag intern(String canonical) {
        String redirected = REDIRECTS.get(canonical);
        if (redirected != null) {
            canonical = redirected;
        }
        GameplayTag existing = INTERNED.get(canonical);
        if (existing != null) {
            return existing;
        }
        // The parent first, outside computeIfAbsent: ConcurrentHashMap forbids a mapping function
        // that touches the map, and a tag's constructor needs its parent to already exist.
        int dot = canonical.lastIndexOf('.');
        GameplayTag parent = dot < 0 ? null : intern(canonical.substring(0, dot));
        return INTERNED.computeIfAbsent(canonical, name -> new GameplayTag(name, parent));
    }

    /**
     * The tag spelled exactly {@code name} if it has been made — {@link #intern}'s own lookup, without
     * the folding: a name that is not already a tag's spelling is simply not found here.
     */
    @Nullable
    static GameplayTag interned(String name) {
        String redirected = REDIRECTS.get(name);
        return INTERNED.get(redirected != null ? redirected : name);
    }

    /** The tag of that name if anything has named it yet; null otherwise. Does not create. */
    @Nullable
    public static GameplayTag lookup(@Nullable String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        String folded = GameplayTag.canonical(name);
        String redirected = REDIRECTS.get(folded);
        return INTERNED.get(redirected != null ? redirected : folded);
    }

    // ---- declaring ----

    /**
     * Declares a tag, and every parent it implies.
     *
     * <p>Idempotent: declaring twice keeps the first comment unless the second is non-empty. Safe
     * from a static initialiser, which is where a mod should declare the tags its code names.
     *
     * @param comment what the tag is for, shown in the picker; may be empty
     * @param source  who declared it — a table's path, a mod id — shown beside it
     * @return the tag
     */
    public static synchronized GameplayTag define(String name, String comment, String source) {
        GameplayTag tag = GameplayTag.of(name);
        if (tag.isNone()) {
            throw new IllegalArgumentException("cannot define the empty tag");
        }
        boolean changed = false;
        for (GameplayTag each = tag; each != null; each = each.parent()) {
            if (!each.registered) {
                each.registered = true;
                changed = true;
            }
            if (each == tag) {
                if (comment != null && !comment.isEmpty()) {
                    each.comment = comment;
                }
                if (source != null && !source.isEmpty() && each.source.isEmpty()) {
                    each.source = source;
                }
            } else if (each.source.isEmpty() && source != null) {
                each.source = source;
            }
        }
        if (changed) {
            rebuildRegistered();
        }
        return tag;
    }

    /** {@link #define} with no comment and no source. */
    public static GameplayTag define(String name) {
        return define(name, "", "");
    }

    /**
     * Makes {@code oldName} resolve to {@code newName} from now on.
     *
     * <p>Applies at {@link GameplayTag#of}, so it covers assets read after this call. A tag object
     * already handed out under the old name is left as it is — the caller of a redirect is a
     * bootstrap, which runs before any asset is read.
     */
    public static synchronized void redirect(String oldName, String newName) {
        String from = GameplayTag.canonical(oldName);
        String to = GameplayTag.canonical(newName);
        if (from.isEmpty() || to.isEmpty() || from.equals(to)) {
            throw new IllegalArgumentException("a redirect needs two different, non-empty names");
        }
        REDIRECTS.put(from, to);
        version++;
    }

    @Nullable
    public static String redirectOf(String name) {
        return REDIRECTS.get(GameplayTag.canonical(name));
    }

    private static void rebuildRegistered() {
        List<GameplayTag> found = new ArrayList<>();
        for (GameplayTag tag : INTERNED.values()) {
            if (tag.registered) {
                found.add(tag);
            }
        }
        Collections.sort(found);
        registered = List.copyOf(found);
        version++;
    }

    // ---- reading ----

    /** Every registered tag, sorted by name — what a picker lists. */
    public static List<GameplayTag> registered() {
        return registered;
    }

    /** The registered tags directly under {@code parent}; the roots for {@link GameplayTag#NONE}. */
    public static List<GameplayTag> children(GameplayTag parent) {
        List<GameplayTag> found = new ArrayList<>();
        for (GameplayTag tag : registered) {
            if (parent.isNone() ? tag.depth() == 1 : tag.parent() == parent) {
                found.add(tag);
            }
        }
        return found;
    }

    /** Every registered tag under {@code parent}, at any depth, excluding {@code parent} itself. */
    public static List<GameplayTag> descendants(GameplayTag parent) {
        List<GameplayTag> found = new ArrayList<>();
        for (GameplayTag tag : registered) {
            if (tag.isChildOf(parent)) {
                found.add(tag);
            }
        }
        return found;
    }

    /** Bumped on every declaration and redirect. */
    public static int version() {
        return version;
    }

    // ---- the network table ----

    /**
     * Builds the table from the registered tags — what the authority does before it has anyone to
     * talk to, and again whenever a declaration arrives after that (a late-loaded data pack).
     *
     * @return the digest a client can compare its copy against
     */
    public static synchronized int buildNetTable() {
        List<GameplayTag> table = registered;   // already sorted, which is what makes it reproducible
        assign(table);
        return netDigest;
    }

    /**
     * Takes the authority's table as this side's — what a client does with the message it is sent
     * on joining. Every name in it is registered here too, so a client that has never seen a tag
     * the server declared can still pick and display it.
     */
    public static synchronized void applyNetTable(List<String> names) {
        List<GameplayTag> table = new ArrayList<>(names.size());
        for (String name : names) {
            table.add(define(name, "", "server"));
        }
        assign(table);
    }

    private static void assign(List<GameplayTag> table) {
        for (GameplayTag tag : netTable) {
            tag.netIndex = -1;
        }
        CRC32 crc = new CRC32();
        for (int i = 0; i < table.size(); i++) {
            GameplayTag tag = table.get(i);
            tag.netIndex = i;
            crc.update(tag.name().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            crc.update('\n');
        }
        netTable = List.copyOf(table);
        netDigest = (int) crc.getValue();
    }

    /** The table in index order; empty until built or applied. */
    public static List<GameplayTag> netTable() {
        return netTable;
    }

    /** A checksum of the table's names, so a mismatch is a number rather than a mystery. */
    public static int netDigest() {
        return netDigest;
    }

    /** The tag at a network index, or null for one outside the table. */
    @Nullable
    public static GameplayTag byNetIndex(int index) {
        List<GameplayTag> table = netTable;
        return index >= 0 && index < table.size() ? table.get(index) : null;
    }

    // ---- lifecycle ----

    /**
     * Forgets every declaration, redirect and network index — <b>tests only</b>. The intern table
     * is kept: identity has to survive, since a test that made a tag still holds it.
     */
    public static synchronized void resetForTests() {
        for (GameplayTag tag : INTERNED.values()) {
            tag.registered = false;
            tag.netIndex = -1;
            tag.comment = "";
            tag.source = "";
        }
        REDIRECTS.clear();
        registered = List.of();
        netTable = List.of();
        netDigest = 0;
        version++;
    }
}
