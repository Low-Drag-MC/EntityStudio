package com.lowdragmc.entitystudio.core.tags;

import static com.lowdragmc.entitystudio.core.tags.GameplayTagQuery.Expr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link GameplayTagQuery}: the nine kinds, the text form, and the empty query. */
class GameplayTagQueryTest {

    private static final GameplayTag STATE = GameplayTag.of("state");
    private static final GameplayTag ARMED = GameplayTag.of("state.armed");
    private static final GameplayTag STUNNED = GameplayTag.of("state.stunned");
    private static final GameplayTag DEAD = GameplayTag.of("state.dead");
    private static final GameplayTag HEAVY = GameplayTag.of("ability.attack.heavy");

    @BeforeEach
    void reset() {
        GameplayTags.resetForTests();
    }

    private static GameplayTagContainer held(GameplayTag... tags) {
        return GameplayTagContainer.of(tags);
    }

    @Test
    void theTagKinds() {
        assertTrue(GameplayTagQuery.of(Expr.anyTags(STUNNED, DEAD)).matches(held(DEAD)));
        assertFalse(GameplayTagQuery.of(Expr.anyTags(STUNNED, DEAD)).matches(held(ARMED)));
        assertTrue(GameplayTagQuery.of(Expr.anyTags(STATE)).matches(held(ARMED)), "any is hierarchical");
        assertTrue(GameplayTagQuery.of(Expr.allTags(STATE, HEAVY)).matches(held(ARMED, HEAVY)));
        assertFalse(GameplayTagQuery.of(Expr.allTags(STUNNED, HEAVY)).matches(held(ARMED, HEAVY)));
        assertTrue(GameplayTagQuery.of(Expr.noTags(STUNNED, DEAD)).matches(held(ARMED)));
        assertFalse(GameplayTagQuery.of(Expr.noTags(STATE)).matches(held(ARMED)), "none is hierarchical too");
        assertFalse(GameplayTagQuery.of(Expr.anyTagsExact(STATE)).matches(held(ARMED)), "exact wants the tag itself");
        assertTrue(GameplayTagQuery.of(Expr.anyTagsExact(STATE, ARMED)).matches(held(ARMED)));
        assertTrue(GameplayTagQuery.of(Expr.allTagsExact(ARMED, HEAVY)).matches(held(ARMED, HEAVY)));
        assertFalse(GameplayTagQuery.of(Expr.allTagsExact(ARMED, STATE)).matches(held(ARMED, HEAVY)));
    }

    @Test
    void theExpressionKinds() {
        Expr armed = Expr.anyTags(ARMED);
        Expr incapacitated = Expr.anyTags(STUNNED, DEAD);
        assertTrue(GameplayTagQuery.of(Expr.anyOf(armed, incapacitated)).matches(held(DEAD)));
        assertFalse(GameplayTagQuery.of(Expr.anyOf(armed, incapacitated)).matches(held(HEAVY)));
        assertTrue(GameplayTagQuery.of(Expr.allOf(armed, Expr.noneOf(incapacitated)))
                .matches(held(ARMED)));
        assertFalse(GameplayTagQuery.of(Expr.allOf(armed, Expr.noneOf(incapacitated)))
                .matches(held(ARMED, STUNNED)));
        assertTrue(GameplayTagQuery.of(Expr.noneOf(armed, incapacitated)).matches(held(HEAVY)));
    }

    @Test
    void emptyOperandsFollowTheContainerRules() {
        GameplayTagContainer any = held(ARMED);
        assertFalse(GameplayTagQuery.of(Expr.anyTags()).matches(any));
        assertTrue(GameplayTagQuery.of(Expr.allTags()).matches(any));
        assertTrue(GameplayTagQuery.of(Expr.noTags()).matches(any));
        assertFalse(GameplayTagQuery.of(Expr.anyOf()).matches(any));
        assertTrue(GameplayTagQuery.of(Expr.allOf()).matches(any));
        assertTrue(GameplayTagQuery.of(Expr.noneOf()).matches(any));
    }

    /** {@code GameplayTagContainer.cpp:1769-1778}: an empty query matches nothing. */
    @Test
    void theEmptyQueryMatchesNothing() {
        assertTrue(GameplayTagQuery.EMPTY.isEmpty());
        assertFalse(GameplayTagQuery.EMPTY.matches(held(ARMED)));
        assertFalse(GameplayTagQuery.EMPTY.matches(new GameplayTagContainer()));
        assertFalse(GameplayTagQuery.of(Expr.allTags()).matches(null));
        assertSame(GameplayTagQuery.EMPTY, GameplayTagQuery.parse(""));
        assertSame(GameplayTagQuery.EMPTY, GameplayTagQuery.parse("   "));
        assertSame(GameplayTagQuery.EMPTY, GameplayTagQuery.parse(null));
        assertSame(GameplayTagQuery.EMPTY, GameplayTagQuery.of(null));
        assertEquals("", GameplayTagQuery.EMPTY.write());
        assertTrue(GameplayTagQuery.EMPTY.tags().isEmpty());
        assertNull(GameplayTagQuery.EMPTY.root());
    }

    @Test
    void textIsTheTree() {
        String text = "allOf(any(state.armed), none(state.stunned, state.dead))";
        GameplayTagQuery query = GameplayTagQuery.parse(text);
        assertEquals(text, query.write());
        assertEquals(GameplayTagQuery.of(Expr.allOf(Expr.anyTags(ARMED), Expr.noTags(STUNNED, DEAD))), query);
        assertTrue(query.matches(held(ARMED)));
        assertFalse(query.matches(held(ARMED, DEAD)));
        assertFalse(query.matches(held(HEAVY)));
        assertEquals(List.of(ARMED, STUNNED, DEAD), query.tags());
    }

    @Test
    void whitespaceAndCaseAreFree() {
        GameplayTagQuery loose =
                GameplayTagQuery.parse("  allOf ( any( State.Armed ) ,none(state.stunned ,state.dead) ) ");
        assertEquals("allOf(any(state.armed), none(state.stunned, state.dead))", loose.write());
    }

    @Test
    void everyKeywordParsesAndPrints() {
        for (GameplayTagQuery.ExprType type : GameplayTagQuery.ExprType.values()) {
            String text = type.keyword() + (type.isOverExpressions() ? "(any(a))" : "(a, b)");
            GameplayTagQuery query = GameplayTagQuery.parse(text);
            assertEquals(text, query.write(), type.name());
            assertEquals(type, query.root().type());
        }
    }

    @Test
    void emptyParenthesesAreAnEmptyOperandList() {
        GameplayTagQuery query = GameplayTagQuery.parse("all()");
        assertEquals("all()", query.write());
        assertTrue(query.matches(held(ARMED)));
        assertTrue(GameplayTagQuery.parse("allOf( )").matches(held()));
    }

    @Test
    void parseErrorsSayWhere() {
        assertProblem("any(state.armed", "expected ')'");
        assertProblem("foo(a)", "'foo' is not an expression kind");
        assertProblem("any(a,)", "expected a tag");
        assertProblem("any(a) b", "unexpected 'b'");
        assertProblem("anyOf(a)", "not an expression kind");
        assertProblem("any(a..b)", "not a gameplay tag");
        assertProblem("(a)", "expected an expression");
        assertProblem("any a", "expected '('");
        assertNull(GameplayTagQuery.problemWith("any(a)"));
        assertNull(GameplayTagQuery.problemWith(""));
        assertNull(GameplayTagQuery.tryParse("any(a"));
        assertNotNull(GameplayTagQuery.tryParse("any(a)"));
    }

    private static void assertProblem(String text, String expected) {
        String problem = GameplayTagQuery.problemWith(text);
        assertNotNull(problem, text);
        assertTrue(problem.contains(expected), text + " → " + problem);
        assertTrue(problem.contains(" at "), "the position is part of the message: " + problem);
        assertThrows(IllegalArgumentException.class, () -> GameplayTagQuery.parse(text));
    }

    @Test
    void theShortcuts() {
        assertEquals(
                GameplayTagQuery.parse("any(state.stunned, state.dead)"),
                GameplayTagQuery.matchingAny(held(STUNNED, DEAD)));
        assertEquals(
                GameplayTagQuery.parse("all(state.stunned, state.dead)"),
                GameplayTagQuery.matchingAll(held(STUNNED, DEAD)));
        assertEquals(GameplayTagQuery.parse("none(state.stunned)"), GameplayTagQuery.matchingNone(held(STUNNED)));
        assertEquals(
                GameplayTagQuery.parse("anyExact(state.stunned)"), GameplayTagQuery.matchingAnyExact(held(STUNNED)));
        assertEquals(
                GameplayTagQuery.parse("allExact(state.stunned, state.dead)"),
                GameplayTagQuery.matchingAllExact(held(STUNNED, DEAD)));
        assertEquals(GameplayTagQuery.parse("all(state.stunned)"), GameplayTagQuery.matchingTag(STUNNED));
    }

    /**
     * Over no tags a shortcut is still a query, as Unreal's ({@code GameplayTagContainer.cpp:1844-1905}): not empty,
     * and matching as its kind over none does — all and none everything, any nothing; one tag that is no tag, nothing.
     */
    @Test
    void aShortcutOverNoTagsIsStillAQuery() {
        GameplayTagContainer anything = held(STUNNED);
        assertTrue(!GameplayTagQuery.matchingAll(held()).isEmpty()
                && GameplayTagQuery.matchingAll(held()).matches(anything));
        assertTrue(GameplayTagQuery.matchingNone(held()).matches(anything));
        assertTrue(!GameplayTagQuery.matchingAny(held()).isEmpty());
        assertFalse(GameplayTagQuery.matchingAny(held()).matches(anything));
        assertFalse(GameplayTagQuery.matchingTag(GameplayTag.NONE).isEmpty());
        assertFalse(GameplayTagQuery.matchingTag(GameplayTag.NONE).matches(anything));
        assertEquals(
                GameplayTagQuery.matchingAll(held()),
                GameplayTagQuery.parse(GameplayTagQuery.matchingAll(held()).write()),
                "and it survives its text");
    }

    @Test
    void codecIsTheText() {
        GameplayTagQuery query = GameplayTagQuery.parse("none(state.dead)");
        var encoded =
                GameplayTagQuery.CODEC.encodeStart(JsonOps.INSTANCE, query).getOrThrow();
        assertEquals(new JsonPrimitive("none(state.dead)"), encoded);
        assertEquals(
                query, GameplayTagQuery.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow());
        assertTrue(GameplayTagQuery.CODEC
                .parse(JsonOps.INSTANCE, new JsonPrimitive("none("))
                .isError());
        assertSame(
                GameplayTagQuery.EMPTY,
                GameplayTagQuery.CODEC
                        .parse(JsonOps.INSTANCE, new JsonPrimitive(""))
                        .getOrThrow());
    }

    @Test
    void equalityIsStructural() {
        assertEquals(GameplayTagQuery.parse("any(a, b)"), GameplayTagQuery.parse("any(a, b)"));
        assertEquals(
                GameplayTagQuery.parse("any(a, b)").hashCode(),
                GameplayTagQuery.parse("any(a, b)").hashCode());
        assertFalse(
                GameplayTagQuery.parse("any(a, b)").equals(GameplayTagQuery.parse("any(b, a)")),
                "operand order is part of the expression");
        assertFalse(GameplayTagQuery.parse("any(a)").equals(GameplayTagQuery.parse("all(a)")));
    }

    @Test
    void exprOfBuildsAnyKind() {
        Expr expr = Expr.of(GameplayTagQuery.ExprType.NO_TAGS_MATCH, List.of(DEAD), List.of());
        assertEquals("none(state.dead)", expr.toString());
        assertEquals(List.of(DEAD), expr.tags());
        assertTrue(expr.exprs().isEmpty());
    }
}
