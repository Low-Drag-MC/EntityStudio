package com.lowdragmc.entitystudio.gui.editor.importer;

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
            "con", "prn", "aux", "nul",
            "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
            "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    private AssetNames() {
    }

    /**
     * {@code name} with the characters no filesystem will take replaced by {@code _}.
     *
     * <p>Letters of any script, digits, spaces and ordinary punctuation survive. Mixamo's
     * {@code Armature|mixamo.com|Layer0} still becomes {@code Armature_mixamo.com_Layer0}, because
     * {@code |} really is illegal.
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
