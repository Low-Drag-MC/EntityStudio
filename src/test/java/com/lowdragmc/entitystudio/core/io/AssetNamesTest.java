package com.lowdragmc.entitystudio.core.io;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A name out of a model file survives becoming a file name, unless a filesystem really refuses it.
 *
 * <p>The test that would have caught the fault this class was written for is
 * {@link #nonAsciiNamesSurvive}: the previous implementation was an ASCII allowlist, so a model
 * with fourteen Chinese animation names produced fourteen files called {@code _}, {@code ___2},
 * {@code ___3}… — destroyed, and then collided, so which clip got which number depended on the
 * order they were imported in.
 */
class AssetNamesTest {

    /**
     * <b>The one that matters.</b> Names in any script keep their identity and stay distinct.
     *
     * <p>Distinctness is asserted separately from correctness because the two failed differently:
     * an allowlist keeps the names distinct in the <i>library</i> (a numeric suffix is appended)
     * while making them meaningless and order-dependent on <i>disk</i>. A test that only checked
     * "the names differ" would have passed against the fault.
     */
    @Test
    void nonAsciiNamesSurvive() {
        assertEquals("走路", AssetNames.fileSafe("走路"));
        assertEquals("站立", AssetNames.fileSafe("站立"));
        assertEquals("蹲走", AssetNames.fileSafe("蹲走"));
        assertEquals("créature", AssetNames.fileSafe("créature"));
        assertEquals("Бег", AssetNames.fileSafe("Бег"));
        assertEquals("歩く", AssetNames.fileSafe("歩く"));

        assertNotEquals(AssetNames.fileSafe("走路"), AssetNames.fileSafe("站立"));
    }

    /** The nine Windows reserves, and the control range. Mixamo's pipe is one of them. */
    @Test
    void charactersAFilesystemRefusesAreReplaced() {
        assertEquals("Armature_mixamo.com_Layer0",
                AssetNames.fileSafe("Armature|mixamo.com|Layer0"));
        assertEquals("a_b_c_d_e_f_g_h_i", AssetNames.fileSafe("a<b>c:d\"e/f\\g|h?i"));
        assertEquals("tab_here", AssetNames.fileSafe("tab\there"));
        assertEquals("nul_here", AssetNames.fileSafe("nul" + (char) 0 + "here"));
    }

    /** Everything else stays, including the things an allowlist would have taken. */
    @Test
    void ordinaryPunctuationIsLeftAlone() {
        assertEquals("Walk (fast)", AssetNames.fileSafe("Walk (fast)"));
        assertEquals("run+jump", AssetNames.fileSafe("run+jump"));
        assertEquals("attack#2", AssetNames.fileSafe("attack#2"));
        assertEquals("50%_speed", AssetNames.fileSafe("50%_speed"));
        assertEquals("idle.loop", AssetNames.fileSafe("idle.loop"));
    }

    /**
     * Windows strips trailing dots and spaces on the way in, so a name ending in one is a file
     * written under a name it cannot then be found under.
     */
    @Test
    void trailingDotsAndSpacesGo() {
        assertEquals("Idle", AssetNames.fileSafe("Idle."));
        assertEquals("Idle", AssetNames.fileSafe("Idle   "));
        assertEquals("Idle", AssetNames.fileSafe("Idle. . "));
        assertEquals(" leading kept", AssetNames.fileSafe(" leading kept"));
    }

    /**
     * The MS-DOS device names, which Windows refuses <b>with any extension</b> — {@code CON} plus
     * {@code .es_animation.nbt} is still {@code CON}.
     */
    @Test
    void msDosDeviceNamesAreEscaped() {
        assertEquals("CON_", AssetNames.fileSafe("CON"));
        assertEquals("nul_", AssetNames.fileSafe("nul"));
        assertEquals("LPT1_", AssetNames.fileSafe("LPT1"));
        assertEquals("console", AssetNames.fileSafe("console"), "only the exact names");
    }

    /**
     * <b>Writing a name and asking for it back agree.</b>
     *
     * <p>The other half of the same fault, and the one that was still live after the first fix:
     * {@code SourceCache} wrote a texture through a lowercasing ASCII allowlist while
     * {@code ESTextureCache} looked it up under the model's raw name. "Merlin" was written as
     * "merlin.png" and asked for as "Merlin.png" — which a case-insensitive filesystem forgives,
     * so it worked on Windows and lost every texture on Linux. Idempotence is what makes one
     * function usable on both sides.
     */
    @Test
    void sanitisingIsIdempotent() {
        for (String name : new String[]{"Merlin", "走路", "Armature|mixamo.com|Layer0", "CON",
                "Idle.", "a<b>c", "already_safe"}) {
            String once = AssetNames.fileSafe(name);
            assertEquals(once, AssetNames.fileSafe(once),
                    "'" + name + "' does not survive a second pass");
        }
    }

    /**
     * Case is kept, so the same name means the same file on a case-sensitive filesystem.
     *
     * <p>Lowercasing looks harmless and is not: it is a second rule, and the moment only one side
     * applies it the two disagree on every name with a capital in it — silently, and only on
     * Linux.
     */
    @Test
    void caseIsNotChanged() {
        assertEquals("Merlin", AssetNames.fileSafe("Merlin"));
        assertEquals("SKIN_A", AssetNames.fileSafe("SKIN_A"));
    }

    /** Nothing comes back containing something a filesystem would refuse. */
    @Test
    void theResultIsAlwaysUsable() {
        for (String hostile : new String[]{"", "...", "   ", "??", "a/b", "" + (char) 1 + (char) 2,
                "走路|跑步", "CON.", "x".repeat(200)}) {
            String safe = AssetNames.fileSafe(hostile);
            for (char c : safe.toCharArray()) {
                assertTrue(c >= 0x20 && c != 0x7F && "<>:\"/\\|?*".indexOf(c) < 0,
                        "'" + hostile + "' produced an illegal character in '" + safe + "'");
            }
            assertTrue(safe.isEmpty() || (!safe.endsWith(".") && !safe.endsWith(" ")),
                    "'" + hostile + "' produced a name Windows would rewrite: '" + safe + "'");
        }
    }
}
