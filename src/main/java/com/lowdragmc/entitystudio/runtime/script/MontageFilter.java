package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.montage.Montage;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * <b>Which montages an entry node wants to hear about.</b> One authored string, three ways of
 * naming a set of montages — and the empty string, which is all of them.
 *
 * <pre>
 *   ""                      every montage
 *   "file(./…es_montage…)"  that one asset, by the reference the library and the wire both use
 *   "#attack"               every montage tagged {@code attack}
 *   "HfManLight"            a montage whose own name field is that
 * </pre>
 *
 * <h2>Why the reference is the one to prefer, and why the name still works</h2>
 *
 * <p>A montage's {@code name} is a free-text field in its Basic Settings, decoupled from where the
 * asset lives — two montages in two folders share one readily, and renaming one silently unhooks
 * every entry that named it. It is also <b>not</b> what anything else in the system calls a montage
 * by: replication sends {@code assetRef}, a {@code Play Montage} pin holds {@code assetRef}. Filtering
 * by name was the one place that disagreed, and it has already cost a chain that never ran once
 * ({@code SwordInputExample}, where the reference was typed into a filter that compares names).
 *
 * <p>The name form stays because every graph on disk uses it and because typing one is still the
 * quickest thing to try. It is the third choice in the editor, not the first.
 *
 * <p>⚠️ <b>The grammar lives in the value, not in a second option.</b> Adding a mode option would
 * mean either a default that reads old files wrongly, or changing the type of an option that
 * already holds authored values — and LDLib2 drops a saved value whose type no longer fits its pin,
 * silently. The shapes are already distinguishable, so nothing has to be migrated at all.
 */
public final class MontageFilter {

    /** What kind of thing the authored string names. Also the order the editor offers them in. */
    public enum Kind {
        /** Empty: every montage. */
        ANY,
        /** A library reference: exactly that asset. */
        MONTAGE,
        /** {@code #tag}: every montage carrying it. */
        TAG,
        /** Anything else: the montage's own name field. */
        NAME
    }

    /** What a tag filter starts with — Minecraft's own mark for "a set of these, not one". */
    public static final String TAG_PREFIX = "#";
    /** What a serialized library reference starts with ({@code AssetRef} / {@code IResourcePath}). */
    private static final String REF_PREFIX = "file(";

    private MontageFilter() {
    }

    /** Which of the four an authored value is. */
    public static Kind kindOf(@Nullable String filter) {
        if (filter == null || filter.isEmpty()) {
            return Kind.ANY;
        }
        if (filter.startsWith(TAG_PREFIX)) {
            return Kind.TAG;
        }
        return filter.startsWith(REF_PREFIX) ? Kind.MONTAGE : Kind.NAME;
    }

    /** The part after the {@code #}, for a tag filter; empty otherwise. */
    public static String tagOf(@Nullable String filter) {
        return kindOf(filter) == Kind.TAG ? filter.substring(TAG_PREFIX.length()).trim().toLowerCase(Locale.ROOT) : "";
    }

    /** The authored value for a tag. */
    public static String forTag(String tag) {
        return TAG_PREFIX + (tag == null ? "" : tag.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Whether an event about {@code montage} (played from {@code assetRef}) is one this filter wants.
     *
     * @param montage the montage the event is about, null when the event does not know it — an
     *                entry filtered to anything in particular then hears nothing, which is the
     *                honest answer rather than "everything"
     */
    public static boolean accepts(@Nullable String filter, @Nullable Montage montage, @Nullable String assetRef) {
        return switch (kindOf(filter)) {
            case ANY -> true;
            case MONTAGE -> filter.equals(assetRef);
            case TAG -> montage != null && montage.hasTag(tagOf(filter));
            case NAME -> montage != null && filter.equals(montage.name());
        };
    }
}
