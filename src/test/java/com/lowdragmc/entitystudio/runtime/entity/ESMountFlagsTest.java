package com.lowdragmc.entitystudio.runtime.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The two axes, the names a person types, and the two very different tolerances.
 *
 * <p>Pure Java, so it runs in {@code ./gradlew test}: the flag set is deliberately free of Minecraft
 * — the only reason it lives in {@code runtime.entity} is that everything reading it does.
 */
class ESMountFlagsTest {

    /**
     * Nothing said means nothing done.
     *
     * <p>The property the whole design rests on: every bit is an opt-in departure, so the zero value is the quiet case
     * rather than a mount that does nothing at all. Get this wrong and the codec's missing-field default, the
     * command's no-argument default and a mod's {@code new ESMount(...)} all land somewhere surprising at once.
     */
    @Test
    void zeroIsTheQuietCaseAndNotAnInertOne() {
        assertEquals(0, ESMountFlags.NONE);
        assertEquals(ESMountFlags.NONE, ESMountFlags.ADDITIVE);
        assertFalse(ESMountFlags.has(ESMountFlags.ADDITIVE, ESMountFlags.CONTROL));
        assertFalse(ESMountFlags.has(ESMountFlags.ADDITIVE, ESMountFlags.SUPPRESS_HOST_AI));
        assertFalse(ESMountFlags.has(ESMountFlags.ADDITIVE, ESMountFlags.HIDE_HOST_RENDER));
        // and it draws, which is the half a "HIDE" naming makes true by default
        assertFalse(ESMountFlags.has(ESMountFlags.ADDITIVE, ESMountFlags.HIDE_SELF_RENDER));
    }

    /** The two axes are independent, which is the whole reason this stopped being an enum. */
    @Test
    void theAxesAreIndependent() {
        assertTrue(ESMountFlags.has(ESMountFlags.SKIN, ESMountFlags.HIDE_HOST_RENDER));
        assertFalse(
                ESMountFlags.has(ESMountFlags.SKIN, ESMountFlags.CONTROL),
                "skin replaces the look and leaves the behaviour alone — the cell the old enum "
                        + "could not express at all");
        assertFalse(ESMountFlags.has(ESMountFlags.SKIN, ESMountFlags.SUPPRESS_HOST_AI));

        assertTrue(ESMountFlags.has(ESMountFlags.LOGIC, ESMountFlags.CONTROL));
        assertTrue(ESMountFlags.has(ESMountFlags.LOGIC, ESMountFlags.HIDE_SELF_RENDER));
        assertFalse(
                ESMountFlags.has(ESMountFlags.LOGIC, ESMountFlags.HIDE_HOST_RENDER),
                "logic drives the body from a prefab nobody sees, and the host keeps its own look");
        assertFalse(ESMountFlags.has(ESMountFlags.LOGIC, ESMountFlags.SUPPRESS_HOST_AI));

        assertEquals(
                ESMountFlags.CONTROL | ESMountFlags.HIDE_HOST_RENDER | ESMountFlags.SUPPRESS_HOST_AI,
                ESMountFlags.REPLACE);
    }

    @Test
    void presetsParseAndPrintBackAsThemselves() {
        for (String name : List.of("additive", "control", "skin", "logic", "replace")) {
            int flags = ESMountFlags.parse(name);
            assertEquals(name, ESMountFlags.describe(flags), name + " must round-trip");
        }
    }

    @Test
    void bitsCombineWithPlus() {
        assertEquals(ESMountFlags.LOGIC, ESMountFlags.parse("control+hide_self_render"));
        assertEquals(ESMountFlags.REPLACE, ESMountFlags.parse("hide_host_render+control+suppress_host_ai"));
        assertEquals(ESMountFlags.SUPPRESS_HOST_AI, ESMountFlags.parse("suppress_host_ai"));
        // a combination nobody named still prints, as its bits
        int odd = ESMountFlags.HIDE_HOST_RENDER | ESMountFlags.HIDE_SELF_RENDER;
        assertEquals("hide_host_render+hide_self_render", ESMountFlags.describe(odd));
        assertEquals(odd, ESMountFlags.parse(ESMountFlags.describe(odd)));
        int withoutAi = ESMountFlags.CONTROL | ESMountFlags.HIDE_HOST_RENDER;
        assertEquals("control+hide_host_render", ESMountFlags.describe(withoutAi));
        assertEquals(withoutAi, ESMountFlags.parse(ESMountFlags.describe(withoutAi)));
    }

    /**
     * A person's typo is refused; a file's unknown bit is not.
     *
     * <p>The two directions are deliberately different: "be lenient" is the wrong answer on exactly one of them. A
     * silent fallback at the command line answers "mounted (additive)" to a misspelled {@code replace} and the author
     * concludes the flag does not work.
     */
    @Test
    void aTypoIsRefusedAndAnUnknownBitIsNot() {
        assertEquals(-1, ESMountFlags.parse("replce"));
        assertEquals(-1, ESMountFlags.parse("control+nonsense"));

        assertEquals(ESMountFlags.CONTROL, ESMountFlags.fromNames(List.of("control", "from_a_later_version")));
    }

    /**
     * The persisted form is bits, never presets.
     *
     * <p>So that adding a preset cannot change what an existing save means: a file holding
     * {@code ["replace"]} would quietly gain a bit the day {@code REPLACE} did.
     */
    @Test
    void theSavedFormIsBitsSoAddingAPresetCannotRewriteHistory() {
        assertEquals(
                List.of("control", "hide_host_render", "suppress_host_ai"), ESMountFlags.toNames(ESMountFlags.REPLACE));
        assertEquals(List.of(), ESMountFlags.toNames(ESMountFlags.ADDITIVE));
        assertEquals(List.of("suppress_host_ai"), ESMountFlags.toNames(ESMountFlags.SUPPRESS_HOST_AI));

        for (int flags : new int[] {
            ESMountFlags.ADDITIVE,
            ESMountFlags.CONTROL_ONLY,
            ESMountFlags.SKIN,
            ESMountFlags.LOGIC,
            ESMountFlags.REPLACE,
            ESMountFlags.SUPPRESS_HOST_AI,
            ESMountFlags.SKIN | ESMountFlags.FALLBACK
        }) {
            assertEquals(flags, ESMountFlags.fromNames(ESMountFlags.toNames(flags)));
        }
    }

    /**
     * The extension point has to survive the wire, or it is not one.
     *
     * <p>{@link ESMountFlags#CUSTOM_0} is {@code 1 << 8}, and a first draft of {@code ESMount.STREAM_CODEC} sent the
     * flags as a {@code BYTE}: a third party's bit would have been offered, accepted, persisted, and then silently
     * dropped the moment it crossed a connection. The codec is a varint, which costs the same single byte for every
     * value this mod produces.
     */
    @Test
    void aThirdPartyBitDoesNotFitAByteWhichIsWhyTheWireIsAVarint() {
        int ours = ESMountFlags.CONTROL
                | ESMountFlags.HIDE_HOST_RENDER
                | ESMountFlags.HIDE_SELF_RENDER
                | ESMountFlags.FIT_HOST
                | ESMountFlags.SUPPRESS_HOST_AI
                | ESMountFlags.FALLBACK;
        assertTrue(ESMountFlags.CUSTOM_0 > ours, "third-party bits start above ours");
        assertEquals(
                0,
                (byte) ESMountFlags.CUSTOM_0,
                "CUSTOM_0 truncates to nothing in a byte — ESMount.STREAM_CODEC must stay a varint");
        assertTrue(ours < 128, "and everything we define still costs one varint byte");
    }

    /** Names are suggested to a person, so the presets come first. */
    @Test
    void thePresetsAreSuggestedBeforeTheRawBits() {
        List<String> names = ESMountFlags.names();
        assertEquals("replace", names.getFirst());
        assertTrue(names.contains("skin"));
        assertTrue(names.contains("hide_self_render"));
        assertTrue(names.indexOf("additive") < names.indexOf("hide_self_render"));
    }
}
