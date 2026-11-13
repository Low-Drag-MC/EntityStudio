package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Nullable;

/**
 * Which montages an entry node wants to hear about: one authored string, three ways of naming a set of montages, and
 * the empty string, which is all of them.
 *
 * <pre>
 *   ""                      every montage
 *   "file(./…es_montage…)"  that one asset, by the reference the library and the wire both use
 *   "#attack"               every montage tagged {@code attack}
 *   "HfManLight"            a montage whose own name field is that
 * </pre>
 *
 * <p>The reference is the one to prefer. A montage's {@code name} is a free-text field in its Basic Settings,
 * decoupled from where the asset lives: two montages in two folders share one readily, and renaming one silently
 * unhooks every entry that named it. Nothing else calls a montage by it either: replication sends {@code assetRef}, a
 * {@code Play Montage} pin holds {@code assetRef}. A reference typed into a filter that compared names once left a
 * chain that never ran. The name form stays because every graph on disk uses it and typing one is the quickest thing
 * to try; it is the third choice in the editor, not the first.
 *
 * <p>The grammar lives in the value, not in a second option: a mode option would mean either a default that reads old
 * files wrongly, or changing the type of an option that already holds authored values, and LDLib2 silently drops a
 * saved value whose type no longer fits its pin. The shapes are already distinguishable, so nothing has to be
 * migrated.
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

    /**
     * What a serialized library reference looks like: {@code typeName(path)}.
     *
     * <p>A copy of {@code IResourcePath.PATH_WITH_TYPE_PATTERN}, and it has to be one: that lives in LDLib2's editor
     * package, which the runtime layer may not import
     * ({@code ArchitectureGuardTest.runtimeDoesNotDependOnSceneEditorOrRendering}; these classes also run on a
     * dedicated server). {@code MontageScriptGameTest.theFilterRecognisesAReferenceTheWayLDLib2WritesOne} asserts the
     * two are the same string, so the copy cannot drift.
     *
     * <p>A pattern rather than the literal {@code "file("}: the provider types are an open registry ({@code builtin}
     * ships with LDLib2, {@code pack} is read by its parser, a mod may add its own), and matching one name by hand
     * read every other kind of reference as a montage name, which silently never matched.
     */
    private static final Pattern REFERENCE = Pattern.compile("^([a-zA-Z0-9-_]+)\\((.+)\\)$");

    private MontageFilter() {}

    /** The shape a reference filter has; see {@link #REFERENCE}. */
    public static String referencePattern() {
        return REFERENCE.pattern();
    }

    /** Which of the four an authored value is. */
    public static Kind kindOf(@Nullable String filter) {
        if (filter == null || filter.isEmpty()) {
            return Kind.ANY;
        }
        if (filter.startsWith(TAG_PREFIX)) {
            return Kind.TAG;
        }
        return REFERENCE.matcher(filter).matches() ? Kind.MONTAGE : Kind.NAME;
    }

    /** The part after the {@code #}, for a tag filter; empty otherwise. */
    public static String tagOf(@Nullable String filter) {
        return kindOf(filter) == Kind.TAG
                ? filter.substring(TAG_PREFIX.length()).trim().toLowerCase(Locale.ROOT)
                : "";
    }

    /** The authored value for a tag. */
    public static String forTag(String tag) {
        return TAG_PREFIX + (tag == null ? "" : tag.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Whether an event about {@code montage} (played from {@code assetRef}) is one this filter wants.
     *
     * @param montage the montage the event is about, null when the event does not know it: an entry filtered to
     *                anything in particular then hears nothing, the honest answer rather than "everything"
     */
    public static boolean accepts(@Nullable String filter, @Nullable Montage montage, @Nullable String assetRef) {
        return switch (kindOf(filter)) {
            case ANY -> true;
            case MONTAGE -> filter.equals(assetRef);
            // hierarchical, as every tag question is: "#ability.attack" hears the light and the heavy
            case TAG -> montage != null && montage.hasTag(GameplayTag.tryOf(tagOf(filter)));
            case NAME -> montage != null && filter.equals(montage.name());
        };
    }
}
