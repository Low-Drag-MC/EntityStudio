package com.lowdragmc.entitystudio.core.tags;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.CRC32;
import org.jetbrains.annotations.Nullable;

/**
 * The registry of gameplay tags — Unreal's {@code UGameplayTagsManager}, minus the ini-loading parts.
 *
 * <p>Two things live here: the intern table — every {@link GameplayTag} ever named, registered or not, one object
 * per name, so tags compare by identity — and the declarations ({@link #define}), with a comment and a source, which
 * the picker lists and the network table is built from.
 *
 * <p>Declaring {@code ability.attack.heavy} declares {@code ability.attack} and {@code ability} with it, as Unreal's
 * {@code AddTagTableRow} walks every segment.
 *
 * <p>Registration is by name, not order: unlike {@code CollisionChannels} or {@code MoveFlags}, both ends need not
 * register the same set in the same order. What travels for a tag is decided by {@link #netTable()}.
 *
 * <p>{@link #redirect} makes an old name resolve to a new one at {@link GameplayTag#of} time — Unreal's
 * {@code GameplayTagRedirects}, applied before the node lookup in {@code RequestGameplayTag} ("Redirects take priority,
 * even if the tag itself may exist").
 *
 * <p>Tags cross the wire as an index into a table both ends hold, as Unreal's {@code FGameplayTagNetIndex} does: the
 * sorted registered names, built by the server ({@link #buildNetTable}) and sent to a client when it joins
 * ({@link #applyNetTable}), so the two ends agree by construction. A tag not in the table travels by name
 * ({@link TagWire}) — the rare client-only case.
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

    private GameplayTags() {}

    // ---- interning ----

    /**
     * The one object for a canonical name, made with its parents if new. Package-private: the public door is
     * {@link GameplayTag#of}, which folds and validates first.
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
        // The parent first, outside computeIfAbsent: ConcurrentHashMap forbids a mapping function that touches the
        // map, and a tag's constructor needs its parent to already exist.
        int dot = canonical.lastIndexOf('.');
        GameplayTag parent = dot < 0 ? null : intern(canonical.substring(0, dot));
        return INTERNED.computeIfAbsent(canonical, name -> new GameplayTag(name, parent));
    }

    /**
     * The tag spelled exactly {@code name} if it has been made — {@link #intern}'s own lookup, without the folding: a
     * name that is not already a tag's spelling is simply not found here.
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
     * <p>Idempotent: declaring twice keeps the first comment unless the second is non-empty. Safe from a static
     * initialiser, which is where a mod should declare the tags its code names.
     *
     * @param comment what the tag is for, shown in the picker; may be empty
     * @param source  who declared it — a table's path, a mod id — shown beside it. The first one stays, except that a
     *                table's path takes the place of {@link #LIBRARY_SOURCE}, so which of the two reads of a table came
     *                first does not decide what the picker says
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
                if (source != null && !source.isEmpty() && takesSource(each.source, source)) {
                    each.source = source;
                }
            } else if (source != null && takesSource(each.source, source)) {
                each.source = source;
            }
        }
        if (changed) {
            rebuildRegistered();
        }
        return tag;
    }

    /**
     * The source of a table the editor's library read, which does not say its file: any table's path is more exact,
     * and takes its place.
     */
    public static final String LIBRARY_SOURCE = "library";

    private static boolean takesSource(String held, String offered) {
        return held.isEmpty() || (LIBRARY_SOURCE.equals(held) && !offered.isEmpty() && !LIBRARY_SOURCE.equals(offered));
    }

    /** {@link #define} with no comment and no source. */
    public static GameplayTag define(String name) {
        return define(name, "", "");
    }

    /**
     * Makes {@code oldName} resolve to {@code newName} from now on.
     *
     * <p>Applies at {@link GameplayTag#of}, so only to assets read after this call — call it from a bootstrap. A tag
     * object already handed out under the old name is left as it is.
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
     * Builds the table from the registered tags — what the authority does before it has anyone to talk to. A tag
     * declared after that is not in the table, and travels by name ({@link TagWire}).
     *
     * @return the digest a client can compare its copy against
     */
    public static synchronized int buildNetTable() {
        List<GameplayTag> table = registered; // already sorted, which is what makes it reproducible
        assign(table);
        return netDigest;
    }

    /**
     * Takes the authority's table as this side's — what a client does with the message it is sent on joining. Every
     * name in it is registered here too, so a client that has never seen a tag the server declared can still pick and
     * display it.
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
            crc.update(tag.name().getBytes(StandardCharsets.UTF_8));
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
     * Forgets every declaration, redirect and network index — tests only. The intern table is kept: a test that made
     * a tag still holds it.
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
