package com.lowdragmc.entitystudio.gui.editor.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The search the Hierarchy and the Runtime pane share ({@link TreeSearch}): a word, a path of them, a regular
 * expression, an exact number — and which rows that keeps.
 */
class TreeSearchTest {

    /** A row and the rows under it. */
    private record Row(String text, List<Row> children) {
        Row(String text, Row... children) {
            this(text, List.of(children));
        }

        @Override
        public String toString() {
            return text;
        }
    }

    // World
    // ├ Dev  #6
    // │ └ Body
    // │   ├ Arm_L
    // │   │ └ Hand_L
    // │   └ CameraBoom
    // └ Pig  #60
    //   └ Arm_L
    private static final Row HAND = new Row("Hand_L");
    private static final Row DEV_ARM = new Row("Arm_L", HAND);
    private static final Row CAMERA = new Row("CameraBoom");
    private static final Row BODY = new Row("Body", DEV_ARM, CAMERA);
    private static final Row DEV = new Row("Dev  #6", BODY);
    private static final Row PIG_ARM = new Row("Arm_L");
    private static final Row PIG = new Row("Pig  #60", PIG_ARM);
    private static final Row WORLD = new Row(null, DEV, PIG);

    private static TreeSearch.Result<Row> run(String text) {
        return TreeSearch.of(text).run(WORLD, Row::children, Row::text);
    }

    @Test
    void aWordFindsEveryRowWithItIgnoringCase() {
        var result = run("camera");
        assertEquals(List.of(CAMERA), result.found());
        // and the rows above it, but not its siblings
        assertEquals(Set.of(WORLD, DEV, BODY, CAMERA), result.kept());
    }

    @Test
    void everythingUnderARowFoundIsKept() {
        var result = run("body");
        assertEquals(List.of(BODY), result.found());
        assertEquals(Set.of(WORLD, DEV, BODY, DEV_ARM, HAND, CAMERA), result.kept());
    }

    @Test
    void aPathFindsTheLastPartUnderTheOnesBefore() {
        // the pig's arm is not under #6
        assertEquals(List.of(DEV_ARM), run("#6 > arm").found());
        // each at any depth, and spaces around > as they come
        assertEquals(List.of(HAND), run("dev>hand").found());
        assertEquals(List.of(), run("pig > hand").found());
        assertEquals(List.of(HAND), run("dev > body > arm > hand").found());
    }

    @Test
    void aNumberIsThatNumberAndNoLongerOne() {
        assertEquals(List.of(DEV), run("#6").found());
        assertEquals(List.of(PIG), run("#60").found());
    }

    @Test
    void aPartBetweenSlashesIsARegularExpression() {
        assertEquals(List.of(DEV_ARM, PIG_ARM), run("/^arm_[lr]$/").found());
        assertEquals(List.of(PIG_ARM), run("#60 > /arm_./").found());
    }

    @Test
    void aRegularExpressionThatDoesNotCompileFindsNothing() {
        var result = run("/arm[/");
        assertTrue(result.found().isEmpty());
        assertTrue(result.kept().isEmpty());
    }

    @Test
    void aMinusKeepsEveryRowButThoseFoundAndWhatIsUnderThem() {
        var result = run("-arm");
        // nothing found to unfold to
        assertEquals(List.of(), result.found());
        assertEquals(Set.of(WORLD, DEV, BODY, CAMERA, PIG), result.kept());
        // what follows the minus is a search like any other
        assertEquals(
                Set.of(WORLD, DEV, BODY, CAMERA, PIG, PIG_ARM),
                run(" - #6 > arm").kept());
        // one that finds nothing leaves everything
        assertEquals(
                Set.of(WORLD, DEV, BODY, DEV_ARM, HAND, CAMERA, PIG, PIG_ARM),
                run("-/arm[/").kept());
        // the tree's own root found is not left out with everything under it
        assertEquals(
                Set.of(DEV, BODY, CAMERA),
                TreeSearch.of("-/^(dev|arm)/")
                        .run(DEV, Row::children, Row::text)
                        .kept());
    }

    @Test
    void blankIsNotSearching() {
        assertTrue(TreeSearch.of("  ").isEmpty());
        assertTrue(TreeSearch.of(" > ").isEmpty());
        assertTrue(TreeSearch.of(" - ").isEmpty());
        assertTrue(run("").kept().isEmpty());
    }
}
