package com.lowdragmc.entitystudio.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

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
        assertEquals("Armature_mixamo.com_Layer0", AssetNames.fileSafe("Armature|mixamo.com|Layer0"));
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
        for (String name :
                new String[] {"Merlin", "走路", "Armature|mixamo.com|Layer0", "CON", "Idle.", "a<b>c", "already_safe"}) {
            String once = AssetNames.fileSafe(name);
            assertEquals(once, AssetNames.fileSafe(once), "'" + name + "' does not survive a second pass");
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

    /**
     * <b>Asking for a file goes through the rule that wrote it, first.</b>
     *
     * <p>The fault: {@code ESTextureCache} reduced the name to lowercase ASCII <i>before</i> it
     * looked, so a texture called {@code 大黑蜘蛛} was searched for as {@code ____} while the
     * importer had written {@code 大黑蜘蛛.png}. Every model with a non-ASCII texture name rendered
     * untextured, which reads as a material or shader problem and sent the search nowhere near a
     * file name. The older forms stay in the list — a cache on disk from before is still a cache —
     * but they come after.
     */
    @Test
    void theCurrentNameIsAskedForFirstAndTheOldOnesStillWork() {
        assertEquals("大黑蜘蛛", AssetNames.fileCandidates("大黑蜘蛛").getFirst());
        assertTrue(
                AssetNames.fileCandidates("大黑蜘蛛").contains("____"),
                "a cache written by the old ASCII rule must still be found");

        assertEquals("Merlin", AssetNames.fileCandidates("Merlin").getFirst());
        assertTrue(
                AssetNames.fileCandidates("Merlin").contains("merlin"),
                "and the lowercased one it used to be written as");

        assertEquals(
                java.util.List.of("skin_a"),
                AssetNames.fileCandidates("skin_a"),
                "a name the rules agree on is asked for once");
    }

    /**
     * Two textures whose names are both non-ASCII get two different {@code ResourceLocation}s.
     *
     * <p>A location can only hold {@code [a-z0-9_.-/]}, so the name has to be reduced there — and
     * the reduction maps every all-Chinese name onto the same underscores. Registering a texture
     * under a location that exists REPLACES it, so without a qualifier two models would share one
     * skin, each one looking right depending on which loaded last.
     */
    @Test
    void reducedTextureNamesDoNotCollide() {
        String one = AssetNames.asciiPath("大黑蜘蛛.png", "/cache/aaaa/textures/大黑蜘蛛.png");
        String two = AssetNames.asciiPath("小白蜘蛛.png", "/cache/bbbb/textures/小白蜘蛛.png");
        assertNotEquals(one, two);
        for (String path : new String[] {one, two}) {
            for (char c : path.toCharArray()) {
                assertTrue(
                        (c >= 'a' && c <= 'z')
                                || (c >= '0' && c <= '9')
                                || c == '_'
                                || c == '.'
                                || c == '-'
                                || c == '/',
                        "'" + path + "' is not a legal ResourceLocation path");
            }
        }
    }

    /** Nothing comes back containing something a filesystem would refuse. */
    @Test
    void theResultIsAlwaysUsable() {
        for (String hostile :
                new String[] {"", "...", "   ", "??", "a/b", "" + (char) 1 + (char) 2, "走路|跑步", "CON.", "x".repeat(200)
                }) {
            String safe = AssetNames.fileSafe(hostile);
            for (char c : safe.toCharArray()) {
                assertTrue(
                        c >= 0x20 && c != 0x7F && "<>:\"/\\|?*".indexOf(c) < 0,
                        "'" + hostile + "' produced an illegal character in '" + safe + "'");
            }
            assertTrue(
                    safe.isEmpty() || (!safe.endsWith(".") && !safe.endsWith(" ")),
                    "'" + hostile + "' produced a name Windows would rewrite: '" + safe + "'");
        }
    }
}
