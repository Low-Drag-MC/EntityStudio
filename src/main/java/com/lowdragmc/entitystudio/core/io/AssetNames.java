package com.lowdragmc.entitystudio.core.io;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Turning a name out of a model file into one a filesystem will accept — <b>and no more than that.</b>
 *
 * <p>Asset names become file names in the cache, so something has to be removed. What was removed
 * before was everything outside {@code [A-Za-z0-9_.- ]}, under a comment about Windows. That is not
 * what Windows forbids: it forbids nine characters and the control range, and a name in Chinese,
 * Japanese, Cyrillic or Greek is perfectly legal in NTFS, ext4 and APFS alike.
 *
 * <p><b>The consequence was not "names look worse".</b> A model whose fourteen animations are named
 * in Chinese produced fourteen files called {@code _}, {@code ___2}, {@code ___3}… — every name
 * destroyed, and then <i>collided</i>, so which clip got which number depended on import order. A
 * blueprint referring to one of them by name would silently follow a different animation after a
 * re-import. Measured on a real model: {@code 走路} and {@code 站立} came out as {@code ___2} and
 * {@code ___3}.
 *
 * <p>So this is a blocklist. Everything a filesystem genuinely refuses goes; everything else stays.
 */
public final class AssetNames {

    /**
     * The characters Windows reserves — the strictest of the three platforms, so this is the
     * portable set. {@code /} and NUL are all POSIX forbids and both are in here.
     */
    private static final String ILLEGAL = "<>:\"/\\|?*";

    /**
     * Device names MS-DOS claimed, which Windows still refuses <b>with any extension</b>:
     * {@code CON.es_animation.nbt} cannot be created. Vanishingly unlikely from an exporter and
     * cheap to rule out, and the failure mode is an import that throws on one file out of forty.
     */
    private static final Set<String> RESERVED = Set.of(
            "con", "prn", "aux", "nul", "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9", "lpt1",
            "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    private AssetNames() {}

    /**
     * {@code name} with the characters no filesystem will take replaced by {@code _}.
     *
     * <p>Letters of any script, digits, spaces and ordinary punctuation survive. Mixamo's
     * {@code Armature|mixamo.com|Layer0} still becomes {@code Armature_mixamo.com_Layer0}, because
     * {@code |} really is illegal.
     */
    /**
     * The file-name stems an asset of this name may be on disk under, best first.
     *
     * <p>One rule writes the file ({@link #fileSafe}) and this is how the other side asks for it
     * back, so the two cannot drift apart. The later entries are for caches written before that
     * rule: the raw name, and the lowercasing ASCII allowlist this used to be. A cache on
     * somebody's disk from before is still a valid cache.
     *
     * <p>⚠️ Asking through the CURRENT rule has to come first, and the fault this was written for
     * is what happens when the caller applies the old rule before asking: a texture called
     * {@code 大黑蜘蛛} became {@code ____} before the lookup ever started, the file on disk was
     * {@code 大黑蜘蛛.png}, and the model rendered untextured — which reads as a broken material
     * or a broken shader, not as a name.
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

    /** What this class was before it was a blocklist — kept only to find caches written by it. */
    private static String legacyAscii(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
    }

    /**
     * An ASCII path segment for a file name, kept distinct from its neighbours by {@code qualifier}.
     *
     * <p>Minecraft's {@code ResourceLocation} takes {@code [a-z0-9_.-/]} and nothing else, so a
     * texture file called {@code 大黑蜘蛛.png} cannot be registered under its own name and has to be
     * reduced. ⚠️ <b>That reduction both loses the name and collides:</b> every all-Chinese name
     * reduces to the same run of underscores, and registering a texture under a location that
     * already exists REPLACES it — two models would quietly share one skin. Hashing something that
     * IS unique (the file's path) into the segment is what keeps them apart.
     */
    public static String asciiPath(String fileName, String qualifier) {
        return Integer.toHexString(qualifier.hashCode()) + "_" + legacyAscii(fileName);
    }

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
