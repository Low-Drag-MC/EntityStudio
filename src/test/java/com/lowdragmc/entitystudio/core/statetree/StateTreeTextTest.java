package com.lowdragmc.entitystudio.core.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/**
 * <b>What a node says, before the editor draws it</b> ({@link StateTreeText}): literal words, translation keys with their
 * arguments, parts one after another, the bold and subdued styles — and numbers as Unreal's {@code FText::AsNumber} writes
 * them: grouped by thousands, rounded half to even, between a least and a most number of fraction digits
 * ({@code ue-builtin-nodes.md} §0.3).
 */
class StateTreeTextTest {

    private static final Map<String, String> LANG = Map.of(
            "test.word", "Word",
            "test.with_one", "before %s after",
            "test.with_two", "%s then %s",
            "test.broken", "%d is not a string");
    private static final UnaryOperator<String> TRANSLATE = key -> LANG.getOrDefault(key, key);

    // ---- numbers ----

    @Test
    void aNumberIsWrittenWithUnrealsDefaultsNoFractionAtLeastThreeAtMost() {
        assertEquals("0", StateTreeText.number(0));
        assertEquals("2", StateTreeText.number(2));
        assertEquals("1.5", StateTreeText.number(1.5));
        assertEquals("0.123", StateTreeText.number(0.12345), "three fraction digits at most");
        assertEquals("-7.25", StateTreeText.number(-7.25));
    }

    @Test
    void aNumbersDigitsAreGroupedByThousands() {
        assertEquals("1,234,567", StateTreeText.number(1234567));
        assertEquals("1,234,567.891", StateTreeText.number(1234567.891));
        assertEquals("999", StateTreeText.number(999));
        assertEquals("-1,000", StateTreeText.number(-1000));
    }

    @Test
    void aNumberTakesAtLeastTheFractionDigitsAsked() {
        assertEquals("2.0", StateTreeText.number(2, 1, 3));
        assertEquals("0.5", StateTreeText.number(0.5, 1, 3));
        assertEquals("0.50", StateTreeText.number(0.5, 2, 2));
        assertEquals("0.33", StateTreeText.number(1.0 / 3.0, 1, 2));
    }

    @Test
    void aNumberIsRoundedHalfToEven() {
        assertEquals("2", StateTreeText.number(2.5, 0, 0));
        assertEquals("4", StateTreeText.number(3.5, 0, 0));
        assertEquals("0.002", StateTreeText.number(0.0025, 0, 3));
        assertEquals("0.004", StateTreeText.number(0.0035, 0, 3));
        assertEquals("0.12", StateTreeText.number(0.125, 1, 2));
        assertEquals("0.38", StateTreeText.number(0.375, 1, 2));
    }

    @Test
    void aFloatIsRoundedAsTheDecimalItIsWrittenAs() {
        // 0.15f is 0.1500000059604645 as a double: through its decimal it reads 0.15, as Unreal's does
        assertEquals("0.15", StateTreeText.number(0.15f, 1, 3));
        assertEquals("0.1", StateTreeText.number(0.1f, 1, 3));
        assertEquals("2.5", StateTreeText.number(2.5f, 1, 3));
    }

    @Test
    void aNumberThatIsNoNumberIsWrittenAsJavaWritesIt() {
        assertEquals("NaN", StateTreeText.number(Double.NaN));
        assertEquals("Infinity", StateTreeText.number(Double.POSITIVE_INFINITY));
    }

    // ---- the words ----

    @Test
    void aTranslationIsLookedUpAndFilledWithItsArguments() {
        assertEquals("Word", StateTreeText.translatable("test.word").toPlainString(TRANSLATE));
        assertEquals(
                "before 3 after", StateTreeText.translatable("test.with_one", 3).toPlainString(TRANSLATE));
        assertEquals(
                "before Word after",
                StateTreeText.translatable("test.with_one", StateTreeText.translatable("test.word"))
                        .toPlainString(TRANSLATE),
                "a text argument is looked up too");
        assertEquals(
                "a then b",
                StateTreeText.translatable("test.with_two", "a", StateTreeText.literal("b"))
                        .toPlainString(TRANSLATE));
    }

    @Test
    void aTemplateTheArgumentsDoNotFitIsShownAsItIs() {
        assertEquals(
                "%d is not a string",
                StateTreeText.translatable("test.broken", "x").toPlainString(TRANSLATE));
        assertEquals(
                "test.missing",
                StateTreeText.translatable("test.missing").toPlainString(TRANSLATE),
                "a key nobody has: the key, as Minecraft draws it");
    }

    @Test
    void partsAreWrittenOneAfterAnotherWhateverTheirStyle() {
        StateTreeText text = StateTreeText.join(
                StateTreeText.translatable("test.word").bold(),
                StateTreeText.literal(" "),
                StateTreeText.join(StateTreeText.literal("±"), StateTreeText.literal("0.5"))
                        .subdued());
        assertEquals("Word ±0.5", text.toPlainString(TRANSLATE));
        assertEquals(StateTreeText.Style.BOLD, text.parts().get(0).style());
        assertEquals(StateTreeText.Style.PLAIN, text.parts().get(1).style());
        assertEquals(StateTreeText.Style.SUBDUED, text.parts().get(2).style());
        assertEquals("test.word", text.parts().get(0).key());
    }

    @Test
    void aTextIsEmptyOnlyWhenNothingInItSaysAnything() {
        assertTrue(StateTreeText.EMPTY.isEmpty());
        assertTrue(StateTreeText.literal("").isEmpty());
        assertTrue(StateTreeText.join(StateTreeText.EMPTY, StateTreeText.literal(""))
                .isEmpty());
        assertFalse(StateTreeText.literal(" ").isEmpty());
        assertFalse(
                StateTreeText.translatable("test.word").isEmpty(), "a key says something, whatever it turns out to be");
        assertFalse(StateTreeText.join(StateTreeText.EMPTY, StateTreeText.literal("x"))
                .isEmpty());
    }

    @Test
    void twoTextsAreTheSameWhenTheySayTheSameInTheSameStyle() {
        assertEquals(StateTreeText.translatable("test.with_one", 1), StateTreeText.translatable("test.with_one", 1));
        assertEquals(
                StateTreeText.translatable("test.with_one", 1).hashCode(),
                StateTreeText.translatable("test.with_one", 1).hashCode());
        assertNotEquals(StateTreeText.translatable("test.with_one", 1), StateTreeText.translatable("test.with_one", 2));
        assertNotEquals(StateTreeText.literal("a"), StateTreeText.literal("a").bold());
        assertEquals(
                "test.with_one(1, x)",
                StateTreeText.translatable("test.with_one", 1, "x").toString());
    }

    // ---- marked up ----

    @Test
    void markupMakesBoldAndSubduedPartsAndLeavesTheRestPlain() {
        StateTreeText text = StateTreeText.markup("<b>Run</> to <s>the</> door");
        assertEquals(
                List.of(
                        StateTreeText.literal("Run").bold(),
                        StateTreeText.literal(" to "),
                        StateTreeText.literal("the").subdued(),
                        StateTreeText.literal(" door")),
                text.parts());
        assertEquals("Run to the door", text.toPlainString(TRANSLATE));
        assertEquals(StateTreeText.literal("no tags"), StateTreeText.markup("no tags"), "one plain part, as it is");
    }

    @Test
    void markupDoesNotNestATagEndsAtTheFirstClose() {
        // Unreal's rich text is not nested: "<b>a <s>b</>" is one bold run, the rest after it as written
        StateTreeText text = StateTreeText.markup("<b>a <s>b</> c</>");
        assertEquals(List.of(StateTreeText.literal("a <s>b").bold(), StateTreeText.literal(" c</>")), text.parts());
    }

    @Test
    void markupShowsAnotherTagsWordsPlainAndKeepsWhatIsNoTag() {
        assertEquals(
                StateTreeText.literal("slanted"),
                StateTreeText.markup("<i>slanted</>"),
                "no decorator for it: its words, its tags dropped");
        assertEquals(StateTreeText.literal("<b>never closed"), StateTreeText.markup("<b>never closed"));
        assertEquals(StateTreeText.literal("a < b"), StateTreeText.markup("a < b"));
        assertEquals(
                StateTreeText.literal("an <img src=\"x\"/> here"),
                StateTreeText.markup("an <img src=\"x\"/> here"),
                "a tag that closes itself, as written");
        assertEquals(
                StateTreeText.literal("big").bold(),
                StateTreeText.markup("<b size=\"2\">big</>"),
                "a tag's attributes are no part of its words");
    }

    @Test
    void markupTurnsItsEscapesBackIntoTheirCharacters() {
        assertEquals(StateTreeText.literal("\"a\" <b> & c"), StateTreeText.markup("&quot;a&quot; &lt;b&gt; &amp; c"));
        assertEquals(StateTreeText.literal("x < y").bold(), StateTreeText.markup("<b>x &lt; y</>"));
    }

    @Test
    void theArgumentsGivenAreNotTheTextsToChange() {
        Object[] args = {"a"};
        StateTreeText text = StateTreeText.translatable("test.with_one", args);
        args[0] = "changed";
        assertEquals("before a after", text.toPlainString(TRANSLATE));
        text.args()[0] = "changed";
        assertEquals("before a after", text.toPlainString(TRANSLATE));
    }
}
