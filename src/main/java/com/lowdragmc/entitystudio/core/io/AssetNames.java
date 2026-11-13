package com.lowdragmc.entitystudio.core.io;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Turns a name from a model file into one a filesystem accepts, and no more than that: a blocklist. What a filesystem
 * refuses goes; everything else stays.
 *
 * <p>Asset names become file names in the cache. This used to keep only {@code [A-Za-z0-9_.- ]} "for Windows", which
 * is not what Windows forbids (nine characters and the control range); Chinese, Japanese, Cyrillic or Greek names are
 * legal on NTFS, ext4 and APFS alike. The allowlist did more than make names ugly: a model's fourteen Chinese-named
 * animations became {@code _}, {@code ___2}, {@code ___3}…, numbered by import order, so a blueprint naming one
 * silently followed a different animation after a re-import.
 */
public final class AssetNames {

    /**
     * The characters Windows reserves, the strictest of the three platforms. POSIX forbids only {@code /} (here) and
     * NUL (with the control range, in {@link #fileSafe}).
     */
    private static final String ILLEGAL = "<>:\"/\\|?*";

    /**
     * MS-DOS device names, which Windows refuses with any extension ({@code CON.es_animation.nbt} cannot be created).
     * Unlikely from an exporter, but the failure is an import that throws on one file out of forty.
     */
    private static final Set<String> RESERVED = Set.of(
            "con", "prn", "aux", "nul", "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9", "lpt1",
            "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    private AssetNames() {}

    /**
     * The file-name stems an asset of this name may be on disk under, best first. {@link #fileSafe} writes the file
     * and this asks for it back, so the two cannot drift apart. The later entries find caches written before that
     * rule: the raw name, and the lowercasing ASCII allowlist this class used to be.
     *
     * <p>The current rule must be asked first, and the caller must not apply the old one before asking: a texture
     * called {@code 大黑蜘蛛} once became {@code ____} before the lookup started while the file on disk was
     * {@code 大黑蜘蛛.png}, and the model rendered untextured, which reads as a broken material or shader, not a name.
     */
    public static List<String> fileCandidates(String name) {
        List<String> stems = new ArrayList<>(3);
        for (String candidate : new String[] {fileSafe(name), name, legacyAscii(name)}) {
            if (!candidate.isEmpty() && !stems.contains(candidate)) {
                stems.add(candidate);
            }
        }
        return stems;
    }

    /** The allowlist this class used to be: finds caches written by it, and reduces a name for {@link #asciiPath}. */
    private static String legacyAscii(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
    }

    /**
     * An ASCII path segment for a file name, kept apart from its neighbours by {@code qualifier}.
     *
     * <p>A {@code ResourceLocation} takes only {@code [a-z0-9_.-/]}, so a texture called {@code 大黑蜘蛛.png} has to be
     * reduced, and the reduction collides: every all-Chinese name becomes the same run of underscores, and registering
     * a texture at a location that already exists replaces it, so two models would quietly share one skin. Hashing
     * something unique (the file's path) into the segment keeps them apart.
     */
    public static String asciiPath(String fileName, String qualifier) {
        return Integer.toHexString(qualifier.hashCode()) + "_" + legacyAscii(fileName);
    }

    /**
     * {@code name} with the characters no filesystem takes replaced by {@code _}. Letters of any script, digits, spaces
     * and ordinary punctuation survive; Mixamo's {@code Armature|mixamo.com|Layer0} still becomes
     * {@code Armature_mixamo.com_Layer0}, because {@code |} really is illegal.
     */
    public static String fileSafe(String name) {
        StringBuilder out = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            // control characters are illegal everywhere and invisible in a filename, which is worse
            out.append(c < 0x20 || c == 0x7F || ILLEGAL.indexOf(c) >= 0 ? '_' : c);
        }
        // Windows silently strips trailing dots and spaces, so a name ending in one is a name that
        // does not round-trip — the file is written and then not found under the name asked for
        int end = out.length();
        while (end > 0 && (out.charAt(end - 1) == '.' || out.charAt(end - 1) == ' ')) {
            end--;
        }
        out.setLength(end);
        String result = out.toString();
        if (RESERVED.contains(result.toLowerCase(Locale.ROOT))) {
            return result + "_";
        }
        return result;
    }
}
