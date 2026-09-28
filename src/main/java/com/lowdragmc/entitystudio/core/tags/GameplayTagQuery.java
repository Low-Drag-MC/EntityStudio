package com.lowdragmc.entitystudio.core.tags;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * <b>A boolean expression over a tag container</b> — Unreal's {@code FGameplayTagQuery}
 * ({@code GameplayTagContainer.h:716}), with the same nine expression kinds
 * ({@code EGameplayTagQueryExprType}, {@code :688-701}).
 *
 * <p>Where a {@link GameplayTagRequirements} says "all of these, none of those", a query says
 * anything: <i>armed, and not (stunned or dead), and exactly one of the two stances</i>. It is the
 * ten percent case; most gates are requirements.
 *
 * <h2>Authored as text</h2>
 *
 * <p>Unreal edits the tree in a dedicated widget. Here the tree <b>is</b> its text, in function
 * form, one function per expression kind:
 *
 * <pre>
 *   any(a, b)            AnyTagsMatch        — the container has a tag under a, or under b
 *   all(a, b)            AllTagsMatch        — has one under a and one under b
 *   none(a, b)           NoTagsMatch         — has nothing under either
 *   anyExact(a, b)       AnyTagsExactMatch   — has a itself, or b itself
 *   allExact(a, b)       AllTagsExactMatch   — has both, exactly
 *   anyOf(e1, e2)        AnyExprMatch        — some sub-expression holds
 *   allOf(e1, e2)        AllExprMatch        — every sub-expression holds
 *   noneOf(e1, e2)       NoExprMatch         — no sub-expression holds
 * </pre>
 *
 * <p>{@code allOf(any(state.armed), none(state.stunned, state.dead))} reads as it runs. Names and
 * parentheses only, so the printed form of a parsed query is the query — {@link #write} then
 * {@link #parse} is the identity, which is what lets it live in a node option and an asset field
 * as one string. Whitespace is free; a name is a {@link GameplayTag}.
 *
 * <h2>The empty query</h2>
 *
 * <p>Matches <b>nothing</b> ({@code GameplayTagContainer.cpp:1769-1778}). The places that treat an
 * absent query as "no condition" — {@link GameplayTagRequirements} — check {@link #isEmpty} first,
 * exactly as Unreal's {@code FGameplayTagRequirements::RequirementsMet} does.
 */
public final class GameplayTagQuery {

    /** The query that matches nothing. */
    public static final GameplayTagQuery EMPTY = new GameplayTagQuery(null, "");

    public static final Codec<GameplayTagQuery> CODEC = Codec.STRING.comapFlatMap(
            text -> {
                try {
                    return DataResult.success(parse(text));
                } catch (IllegalArgumentException e) {
                    return DataResult.error(e::getMessage);
                }
            },
            GameplayTagQuery::write);

    /** One node of the tree. */
    public enum ExprType {
        ANY_TAGS_MATCH("any", false),
        ALL_TAGS_MATCH("all", false),
        NO_TAGS_MATCH("none", false),
        ANY_TAGS_EXACT_MATCH("anyExact", false),
        ALL_TAGS_EXACT_MATCH("allExact", false),
        ANY_EXPR_MATCH("anyOf", true),
        ALL_EXPR_MATCH("allOf", true),
        NO_EXPR_MATCH("noneOf", true);

        final String keyword;
        /** Whether the operands are sub-expressions rather than tags. */
        final boolean overExpressions;

        ExprType(String keyword, boolean overExpressions) {
            this.keyword = keyword;
            this.overExpressions = overExpressions;
        }

        public String keyword() {
            return keyword;
        }

        public boolean isOverExpressions() {
            return overExpressions;
        }

        @Nullable
        static ExprType byKeyword(String keyword) {
            for (ExprType type : values()) {
                if (type.keyword.equals(keyword)) {
                    return type;
                }
            }
            return null;
        }
    }

    /** A node: a kind, and either tags or sub-expressions. Immutable. */
    public static final class Expr {
        private final ExprType type;
        private final List<GameplayTag> tags;
        private final List<Expr> exprs;

        private Expr(ExprType type, List<GameplayTag> tags, List<Expr> exprs) {
            this.type = type;
            this.tags = List.copyOf(tags);
            this.exprs = List.copyOf(exprs);
        }

        public static Expr anyTags(GameplayTag... tags) {
            return new Expr(ExprType.ANY_TAGS_MATCH, List.of(tags), List.of());
        }

        public static Expr allTags(GameplayTag... tags) {
            return new Expr(ExprType.ALL_TAGS_MATCH, List.of(tags), List.of());
        }

        public static Expr noTags(GameplayTag... tags) {
            return new Expr(ExprType.NO_TAGS_MATCH, List.of(tags), List.of());
        }

        public static Expr anyTagsExact(GameplayTag... tags) {
            return new Expr(ExprType.ANY_TAGS_EXACT_MATCH, List.of(tags), List.of());
        }

        public static Expr allTagsExact(GameplayTag... tags) {
            return new Expr(ExprType.ALL_TAGS_EXACT_MATCH, List.of(tags), List.of());
        }

        public static Expr anyOf(Expr... exprs) {
            return new Expr(ExprType.ANY_EXPR_MATCH, List.of(), List.of(exprs));
        }

        public static Expr allOf(Expr... exprs) {
            return new Expr(ExprType.ALL_EXPR_MATCH, List.of(), List.of(exprs));
        }

        public static Expr noneOf(Expr... exprs) {
            return new Expr(ExprType.NO_EXPR_MATCH, List.of(), List.of(exprs));
        }

        public static Expr of(ExprType type, List<GameplayTag> tags, List<Expr> exprs) {
            return new Expr(type, tags, exprs);
        }

        public ExprType type() {
            return type;
        }

        public List<GameplayTag> tags() {
            return tags;
        }

        public List<Expr> exprs() {
            return exprs;
        }

        /**
         * Unreal's {@code FQueryEvaluator::EvalExpr}, kind by kind. An {@code any} over no tags is
         * false and an {@code all} over no tags is true, the container rules; the same for the
         * expression forms.
         */
        public boolean matches(GameplayTagContainer container) {
            switch (type) {
                case ANY_TAGS_MATCH -> {
                    for (GameplayTag tag : tags) {
                        if (container.hasTag(tag)) {
                            return true;
                        }
                    }
                    return false;
                }
                case ALL_TAGS_MATCH -> {
                    for (GameplayTag tag : tags) {
                        if (!container.hasTag(tag)) {
                            return false;
                        }
                    }
                    return true;
                }
                case NO_TAGS_MATCH -> {
                    for (GameplayTag tag : tags) {
                        if (container.hasTag(tag)) {
                            return false;
                        }
                    }
                    return true;
                }
                case ANY_TAGS_EXACT_MATCH -> {
                    for (GameplayTag tag : tags) {
                        if (container.hasTagExact(tag)) {
                            return true;
                        }
                    }
                    return false;
                }
                case ALL_TAGS_EXACT_MATCH -> {
                    for (GameplayTag tag : tags) {
                        if (!container.hasTagExact(tag)) {
                            return false;
                        }
                    }
                    return true;
                }
                case ANY_EXPR_MATCH -> {
                    for (Expr expr : exprs) {
                        if (expr.matches(container)) {
                            return true;
                        }
                    }
                    return false;
                }
                case ALL_EXPR_MATCH -> {
                    for (Expr expr : exprs) {
                        if (!expr.matches(container)) {
                            return false;
                        }
                    }
                    return true;
                }
                case NO_EXPR_MATCH -> {
                    for (Expr expr : exprs) {
                        if (expr.matches(container)) {
                            return false;
                        }
                    }
                    return true;
                }
                default -> throw new IllegalStateException(type.name());
            }
        }

        /** Every tag named anywhere in the tree — Unreal's {@code TagDictionary}. */
        public void collectTags(List<GameplayTag> into) {
            for (GameplayTag tag : tags) {
                if (!into.contains(tag)) {
                    into.add(tag);
                }
            }
            for (Expr expr : exprs) {
                expr.collectTags(into);
            }
        }

        void write(StringBuilder into) {
            into.append(type.keyword).append('(');
            boolean first = true;
            if (type.overExpressions) {
                for (Expr expr : exprs) {
                    if (!first) {
                        into.append(", ");
                    }
                    first = false;
                    expr.write(into);
                }
            } else {
                for (GameplayTag tag : tags) {
                    if (!first) {
                        into.append(", ");
                    }
                    first = false;
                    into.append(tag.name());
                }
            }
            into.append(')');
        }

        @Override
        public String toString() {
            StringBuilder text = new StringBuilder();
            write(text);
            return text.toString();
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof Expr other && other.type == type && other.tags.equals(tags)
                    && other.exprs.equals(exprs);
        }

        @Override
        public int hashCode() {
            return type.hashCode() * 31 + tags.hashCode() * 17 + exprs.hashCode();
        }
    }

    @Nullable
    private final Expr root;
    private final String text;

    private GameplayTagQuery(@Nullable Expr root, String text) {
        this.root = root;
        this.text = text;
    }

    /** A query with that root. */
    public static GameplayTagQuery of(@Nullable Expr root) {
        if (root == null) {
            return EMPTY;
        }
        return new GameplayTagQuery(root, root.toString());
    }

    // ---- Unreal's shortcuts ({@code GameplayTagContainer.h:854-860}) ----
    //
    // ⚠️ Over no tags each is still a query, as Unreal's are ({@code GameplayTagContainer.cpp:1844-1905}): not
    // empty, and matching as its kind does over none — all() and none() everything, any() nothing

    /** Unreal's {@code MakeQuery_MatchAnyTags}: the container has a tag under any of these. */
    public static GameplayTagQuery matchingAny(GameplayTagContainer tags) {
        return of(new Expr(ExprType.ANY_TAGS_MATCH, tags.explicit(), List.of()));
    }

    /** Unreal's {@code MakeQuery_MatchAllTags}: the container has a tag under each of these. */
    public static GameplayTagQuery matchingAll(GameplayTagContainer tags) {
        return of(new Expr(ExprType.ALL_TAGS_MATCH, tags.explicit(), List.of()));
    }

    /** Unreal's {@code MakeQuery_MatchNoTags}: the container has nothing under any of these. */
    public static GameplayTagQuery matchingNone(GameplayTagContainer tags) {
        return of(new Expr(ExprType.NO_TAGS_MATCH, tags.explicit(), List.of()));
    }

    /** Unreal's {@code MakeQuery_ExactMatchAnyTags}: the container has one of these itself. */
    public static GameplayTagQuery matchingAnyExact(GameplayTagContainer tags) {
        return of(new Expr(ExprType.ANY_TAGS_EXACT_MATCH, tags.explicit(), List.of()));
    }

    /** Unreal's {@code MakeQuery_ExactMatchAllTags}: the container has each of these itself. */
    public static GameplayTagQuery matchingAllExact(GameplayTagContainer tags) {
        return of(new Expr(ExprType.ALL_TAGS_EXACT_MATCH, tags.explicit(), List.of()));
    }

    /**
     * Unreal's {@code MakeQuery_MatchTag}: the container has a tag under this one. Over {@link GameplayTag#NONE} it
     * matches nothing, as Unreal's over an invalid tag does — {@code anyOf()}, since {@code all()} of no tag would
     * match everything.
     */
    public static GameplayTagQuery matchingTag(GameplayTag tag) {
        return of(tag.isNone() ? Expr.anyOf() : Expr.allTags(tag));
    }

    // ---- reading ----

    /** Whether the container satisfies the query. <b>False for the empty query.</b> */
    public boolean matches(@Nullable GameplayTagContainer container) {
        return root != null && container != null && root.matches(container);
    }

    /** The empty query: no expression, matches nothing, and is skipped by a requirements check. */
    public boolean isEmpty() {
        return root == null;
    }

    @Nullable
    public Expr root() {
        return root;
    }

    /** Every tag the query names. */
    public List<GameplayTag> tags() {
        if (root == null) {
            return List.of();
        }
        List<GameplayTag> found = new ArrayList<>();
        root.collectTags(found);
        return Collections.unmodifiableList(found);
    }

    /** The canonical text; empty for the empty query. */
    public String write() {
        return text;
    }

    // ---- parsing ----

    /**
     * Reads the function form. Whitespace is ignored; names are folded by {@link GameplayTag#of}.
     *
     * @throws IllegalArgumentException with the position, for anything that is not the grammar
     */
    public static GameplayTagQuery parse(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return EMPTY;
        }
        Parser parser = new Parser(text);
        Expr root = parser.expression();
        parser.skipSpace();
        if (!parser.atEnd()) {
            throw parser.error("unexpected '" + parser.peek() + "'");
        }
        return new GameplayTagQuery(root, root.toString());
    }

    /** {@link #parse}, or null when the text is not a query — for validating what is being typed. */
    @Nullable
    public static GameplayTagQuery tryParse(@Nullable String text) {
        try {
            return parse(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The message {@link #parse} would fail with, or null when the text is fine. */
    @Nullable
    public static String problemWith(@Nullable String text) {
        try {
            parse(text);
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    private static final class Parser {
        private final String text;
        private int at;

        Parser(String text) {
            this.text = text;
        }

        Expr expression() {
            skipSpace();
            int start = at;
            String word = identifier();
            ExprType type = ExprType.byKeyword(word);
            if (type == null) {
                at = start;
                throw error(word.isEmpty() ? "expected an expression" : "'" + word + "' is not an expression kind");
            }
            skipSpace();
            expect('(');
            List<GameplayTag> tags = new ArrayList<>(2);
            List<Expr> exprs = new ArrayList<>(2);
            skipSpace();
            if (!consume(')')) {
                do {
                    skipSpace();
                    if (type.overExpressions) {
                        exprs.add(expression());
                    } else {
                        int tagStart = at;
                        String name = identifier();
                        if (name.isEmpty()) {
                            at = tagStart;
                            throw error("expected a tag");
                        }
                        try {
                            tags.add(GameplayTag.of(name));
                        } catch (IllegalArgumentException e) {
                            at = tagStart;
                            throw error(e.getMessage());
                        }
                    }
                    skipSpace();
                } while (consume(','));
                expect(')');
            }
            return new Expr(type, tags, exprs);
        }

        /** Letters, digits, {@code _}, {@code -} and {@code .} — a keyword or a tag name. */
        String identifier() {
            int start = at;
            while (at < text.length()) {
                char c = text.charAt(at);
                if (Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.') {
                    at++;
                } else {
                    break;
                }
            }
            return text.substring(start, at);
        }

        void skipSpace() {
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
                at++;
            }
        }

        boolean consume(char c) {
            skipSpace();
            if (at < text.length() && text.charAt(at) == c) {
                at++;
                return true;
            }
            return false;
        }

        void expect(char c) {
            if (!consume(c)) {
                throw error("expected '" + c + "'");
            }
        }

        boolean atEnd() {
            return at >= text.length();
        }

        char peek() {
            return text.charAt(at);
        }

        IllegalArgumentException error(String message) {
            return new IllegalArgumentException("tag query: " + message + " at " + at + " in '" + text + "'");
        }
    }

    // ---- object ----

    @Override
    public boolean equals(Object obj) {
        return obj instanceof GameplayTagQuery other && java.util.Objects.equals(other.root, root);
    }

    @Override
    public int hashCode() {
        return root == null ? 0 : root.hashCode();
    }

    @Override
    public String toString() {
        return text;
    }
}
