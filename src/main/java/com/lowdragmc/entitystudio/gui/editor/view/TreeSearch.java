package com.lowdragmc.entitystudio.gui.editor.view;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * What the Hierarchy's and the Runtime pane's search boxes say, and the rows it finds in a tree.
 *
 * <ul>
 *   <li>{@code camera}: a row whose text has it, ignoring case.
 *   <li>{@code #6 > body > hand}: a row with {@code hand} somewhere under one with {@code body}, under one with
 *       {@code #6} — each at any depth.
 *   <li>{@code /arm_[lr]/}: a regular expression, ignoring case; a part of a path like any other.
 *   <li>{@code #6}: that number and no longer one — not {@code #60}.
 *   <li>{@code -grass}: every row but those the rest finds and everything under them, so that what is left can be
 *       selected in one go.
 * </ul>
 *
 * <p>A pattern that does not compile, half typed, finds nothing rather than complaining.
 */
public final class TreeSearch {

    private final List<Pattern> path;
    private final boolean excluding;

    private TreeSearch(List<Pattern> path, boolean excluding) {
        this.path = path;
        this.excluding = excluding;
    }

    /** {@code text} read as a search; blank is one that is not searching. */
    public static TreeSearch of(String text) {
        String search = text.trim();
        boolean excluding = search.startsWith("-");
        if (excluding) {
            search = search.substring(1);
        }
        List<Pattern> path = new ArrayList<>();
        for (String part : search.split(">")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                path.add(compile(trimmed));
            }
        }
        return new TreeSearch(List.copyOf(path), excluding);
    }

    public boolean isEmpty() {
        return path.isEmpty();
    }

    /** What a pattern that does not compile is: one that matches nothing. */
    private static final Pattern NOTHING = Pattern.compile("(?!)");

    private static Pattern compile(String part) {
        int flags = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        if (part.length() >= 2 && part.startsWith("/") && part.endsWith("/")) {
            try {
                return Pattern.compile(part.substring(1, part.length() - 1), flags);
            } catch (PatternSyntaxException e) {
                return NOTHING;
            }
        }
        String literal = Pattern.quote(part);
        // a number is that number: "#6" is not the start of "#60"
        return Pattern.compile(part.matches("#\\d+") ? literal + "(?!\\d)" : literal, flags);
    }

    /**
     * The rows a search keeps — those it finds, everything under them and the rows above them — and those found. An
     * excluding search finds none: there is nothing to unfold to.
     */
    public record Result<N>(Set<N> kept, List<N> found) {}

    /**
     * Searches the tree under {@code root}. {@code text} is what a row says, null for one that says nothing to search
     * (the Runtime pane's World).
     */
    public <N> Result<N> run(N root, Function<N, ? extends Iterable<N>> children, Function<N, String> text) {
        Result<N> result = new Result<>(new HashSet<>(), new ArrayList<>());
        if (!isEmpty()) {
            walk(root, 0, false, children, text, result);
        }
        if (!excluding || isEmpty()) {
            return result;
        }
        Set<N> left = new HashSet<>(result.found());
        // the root found is not everything gone: an imported "grassland" searched for -grass keeps what is not grass
        left.remove(root);
        Result<N> rest = new Result<>(new HashSet<>(), List.of());
        keepAllBut(root, left, children, rest.kept());
        return rest;
    }

    private static <N> void keepAllBut(N node, Set<N> left, Function<N, ? extends Iterable<N>> children, Set<N> kept) {
        if (left.contains(node)) {
            return;
        }
        kept.add(node);
        for (N child : children.apply(node)) {
            keepAllBut(child, left, children, kept);
        }
    }

    /**
     * Whether {@code node} or a row under it is found. {@code matched} is how many parts of the path the rows above
     * have matched, in order; a row matching the next one passes the rest on to its children.
     */
    private <N> boolean walk(
            N node,
            int matched,
            boolean underFound,
            Function<N, ? extends Iterable<N>> children,
            Function<N, String> text,
            Result<N> result) {
        String says = text.apply(node);
        Pattern part = path.get(matched);
        boolean hit = says != null && part.matcher(says).find();
        boolean last = matched == path.size() - 1;
        boolean found = hit && last;
        if (found) {
            result.found().add(node);
        }
        int next = hit && !last ? matched + 1 : matched;
        boolean any = found;
        for (N child : children.apply(node)) {
            any |= walk(child, next, underFound || found, children, text, result);
        }
        if (any || underFound) {
            result.kept().add(node);
        }
        return any;
    }
}
