package com.lowdragmc.entitystudio.scriptprocessor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * <b>A javadoc comment as the text a script author reads</b> — what Unreal's UHT does to a header comment
 * before it becomes a node's tooltip ({@code Parsers/UhtParsingScope.cs:260} {@code FormatCommentForToolTip}):
 * the body, each {@code @param}, and {@code @return}, with the markup taken out.
 *
 * <p>Inline tags become their text ({@code {@code x}} is {@code x}, {@code {@link A#b}} is {@code A.b} or its
 * label), HTML is dropped except that a {@code <p>} starts a paragraph and an {@code <li>} a bullet, and
 * whitespace inside a paragraph collapses to one space. Paragraphs are separated by a blank line. Any other block
 * tag — {@code @implNote} for what only a Java reader needs — is left out.
 *
 * <p>⚠️ Inline tags are lifted out <b>before</b> the HTML is stripped and put back after, because what they
 * hold is code — {@code {@code List<Entity>}} — and a tag stripper would eat the {@code <Entity>}.
 */
final class Javadocs {

    /** A parsed comment. Every part is cleaned text; absent parts are empty. */
    record Doc(String body, Map<String, String> params, String returns) {
        static final Doc EMPTY = new Doc("", Map.of(), "");
    }

    /** What an {@code <li>} starts its line with: U+2022. */
    private static final char BULLET = 0x2022;
    /** Around a lifted inline tag's index — control characters no comment holds. */
    private static final char LIFT_OPEN = 1;

    private static final char LIFT_CLOSE = 2;

    private Javadocs() {}

    static Doc parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Doc.EMPTY;
        }
        // the body, then one block per tag, each running to the next tag — javadoc's own rule: a line
        // that starts with @ starts a block, unless it is inside an inline tag ({@code ...} over lines)
        StringBuilder body = new StringBuilder();
        List<StringBuilder> blocks = new ArrayList<>();
        StringBuilder current = body;
        int open = 0;
        for (String line : raw.split("\\R", -1)) {
            String trimmed = line.strip();
            if (open == 0
                    && trimmed.length() > 1
                    && trimmed.charAt(0) == '@'
                    && Character.isLetter(trimmed.charAt(1))) {
                current = new StringBuilder();
                blocks.add(current);
            }
            current.append(line).append('\n');
            open = inlineDepthAfter(line, open);
        }
        Map<String, String> params = new LinkedHashMap<>();
        String returns = "";
        for (StringBuilder block : blocks) {
            String text = block.toString().strip();
            if (text.startsWith("@param")) {
                String rest = text.substring("@param".length()).strip();
                int space = firstWhitespace(rest);
                String name = space < 0 ? rest : rest.substring(0, space);
                params.put(name, clean(space < 0 ? "" : rest.substring(space)));
            } else if (text.startsWith("@return")) {
                returns = clean(text.substring("@return".length()));
            }
        }
        if (returns.isEmpty()) {
            // {@return x} says it in the body and is the result's doc as well
            String inline = inlineReturn(body.toString());
            if (inline != null) {
                returns = clean(inline);
            }
        }
        return new Doc(clean(body.toString()), params, returns);
    }

    /**
     * How deep inside an inline tag the comment is after {@code line}, from {@code depth} before it. Only braces
     * inside a {@code {@...}} count: a brace in the prose opens nothing.
     */
    private static int inlineDepthAfter(String line, int depth) {
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (depth == 0) {
                if (line.startsWith("{@", i)) {
                    depth = 1;
                    i++;
                }
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
            }
        }
        return depth;
    }

    /** What a {@code {@return ...}} in {@code text} says, or null. */
    private static String inlineReturn(String text) {
        int start = text.indexOf("{@return");
        if (start < 0) {
            return null;
        }
        int depth = 0;
        for (int j = start; j < text.length(); j++) {
            char c = text.charAt(j);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return text.substring(start + "{@return".length(), j);
            }
        }
        return null;
    }

    private static int firstWhitespace(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isWhitespace(text.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    /** Inline tags to text, HTML out, whitespace collapsed; paragraphs kept apart by a blank line. */
    static String clean(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        List<String> lifted = new ArrayList<>();
        String marked = liftInlineTags(text, lifted);
        String html = stripHtml(marked);
        String collapsed = collapse(decodeEntities(html));
        StringBuilder out = new StringBuilder(collapsed.length());
        for (int i = 0; i < collapsed.length(); i++) {
            char c = collapsed.charAt(i);
            if (c == LIFT_OPEN) {
                int end = collapsed.indexOf(LIFT_CLOSE, i);
                int index = Integer.parseInt(collapsed.substring(i + 1, end));
                out.append(lifted.get(index));
                i = end;
            } else {
                out.append(c);
            }
        }
        return out.toString().strip();
    }

    /** Replaces every {@code {@tag ...}} with a marker holding the index of its text in {@code lifted}. */
    private static String liftInlineTags(String text, List<String> lifted) {
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            if (text.startsWith("{@", i)) {
                int depth = 0;
                int end = -1;
                for (int j = i; j < text.length(); j++) {
                    char c = text.charAt(j);
                    if (c == '{') {
                        depth++;
                    } else if (c == '}') {
                        depth--;
                        if (depth == 0) {
                            end = j;
                            break;
                        }
                    }
                }
                if (end < 0) {
                    out.append(text, i, text.length());
                    break;
                }
                String inner = text.substring(i + 2, end);
                int space = firstWhitespace(inner);
                String tag = space < 0 ? inner : inner.substring(0, space);
                String content = space < 0 ? "" : inner.substring(space).strip();
                lifted.add(inlineText(tag, content));
                out.append(LIFT_OPEN).append(lifted.size() - 1).append(LIFT_CLOSE);
                i = end + 1;
            } else {
                out.append(text.charAt(i));
                i++;
            }
        }
        return out.toString();
    }

    private static String inlineText(String tag, String content) {
        return switch (tag) {
            // {@value #MAX} names a constant: its name is what the text can say
            case "link", "linkplain", "value" -> linkText(content);
            case "inheritDoc" -> "";
            // javadoc's own rendering of it in a description
            case "return" -> "Returns " + collapse(content) + ".";
            default -> collapse(content); // code, literal, and anything unknown: its text
        };
    }

    /** The named entities a doc comment uses, and every numeric one ({@code &#64;}, {@code &#x2014;}). */
    private static String decodeEntities(String text) {
        if (text.indexOf('&') < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            int semi = c == '&' ? text.indexOf(';', i) : -1;
            String decoded = semi > i && semi - i <= 10 ? entity(text.substring(i + 1, semi)) : null;
            if (decoded != null) {
                out.append(decoded);
                i = semi + 1;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static String entity(String name) {
        if (name.startsWith("#")) {
            try {
                int code = name.length() > 1 && (name.charAt(1) == 'x' || name.charAt(1) == 'X')
                        ? Integer.parseInt(name.substring(2), 16)
                        : Integer.parseInt(name.substring(1));
                return Character.isValidCodePoint(code) ? new String(Character.toChars(code)) : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return switch (name) {
            case "lt" -> "<";
            case "gt" -> ">";
            case "amp" -> "&";
            case "quot" -> "\"";
            case "apos" -> "'";
            case "nbsp" -> " ";
            case "mdash" -> String.valueOf((char) 0x2014);
            case "ndash" -> String.valueOf((char) 0x2013);
            case "hellip" -> String.valueOf((char) 0x2026);
            case "times" -> String.valueOf((char) 0xD7);
            case "le" -> String.valueOf((char) 0x2264);
            case "ge" -> String.valueOf((char) 0x2265);
            case "rarr" -> String.valueOf((char) 0x2192);
            case "larr" -> String.valueOf((char) 0x2190);
            default -> null;
        };
    }

    /** {@code {@link A#b(c) label}} is its label; without one, {@code A.b} — or {@code b} for a member of this class. */
    private static String linkText(String content) {
        String reference = content;
        String label = "";
        int depth = 0;
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (Character.isWhitespace(c) && depth == 0) {
                reference = content.substring(0, i);
                label = content.substring(i).strip();
                break;
            }
        }
        if (!label.isEmpty()) {
            return collapse(label);
        }
        int paren = reference.indexOf('(');
        if (paren >= 0) {
            reference = reference.substring(0, paren);
        }
        int hash = reference.indexOf('#');
        String type = hash < 0 ? reference : reference.substring(0, hash);
        String member = hash < 0 ? "" : reference.substring(hash + 1);
        int dot = type.lastIndexOf('.');
        String simple = dot < 0 ? type : type.substring(dot + 1);
        if (member.isEmpty()) {
            return simple;
        }
        return simple.isEmpty() ? member : simple + "." + member;
    }

    /**
     * HTML out: a paragraph break for {@code <p>} and headings, a bullet for {@code <li>}, nothing for the rest.
     * A closing {@code </li>} is not another bullet.
     */
    private static String stripHtml(String text) {
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            int close = c == '<' ? text.indexOf('>', i) : -1;
            if (close > i && isTag(text.substring(i + 1, close))) {
                String inside = text.substring(i + 1, close);
                String name = tagName(inside);
                switch (name) {
                    case "p", "h1", "h2", "h3", "h4", "table", "pre", "blockquote" -> out.append("\n\n");
                    case "li" -> {
                        if (!inside.strip().startsWith("/")) {
                            out.append('\n').append(BULLET).append(' ');
                        }
                    }
                    case "br", "ul", "ol", "tr" -> out.append('\n');
                    case "td", "th" -> out.append(' ');
                    default -> {}
                }
                i = close + 1;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /**
     * Whether {@code <inside>} is a tag: a letter right after the {@code <} (or the {@code /}), as HTML has it. What
     * a sentence says — {@code x < 10 and y > 5} — is not one, and stays.
     */
    private static boolean isTag(String inside) {
        int start = inside.startsWith("/") ? 1 : 0;
        return inside.length() > start && Character.isLetter(inside.charAt(start));
    }

    private static String tagName(String inside) {
        String tag = inside;
        if (tag.startsWith("/")) {
            tag = tag.substring(1);
        }
        int end = 0;
        while (end < tag.length() && Character.isLetterOrDigit(tag.charAt(end))) {
            end++;
        }
        return tag.substring(0, end).toLowerCase(Locale.ROOT);
    }

    /**
     * Whitespace runs to one space inside a paragraph; a blank line — or a {@code <p>} turned into one —
     * separates paragraphs; a bullet stays on its own line, under whatever it follows, with no blank line
     * between it and the one before however the list was laid out in the source.
     */
    private static String collapse(String text) {
        StringBuilder out = new StringBuilder(text.length());
        String[] paragraphs =
                text.replaceAll("\\s*\\n\\s*(?=" + BULLET + ")", "\n").split("\\n\\s*\\n");
        for (String paragraph : paragraphs) {
            String[] lines = paragraph.split("\\n(?=\\s*" + BULLET + ")");
            StringBuilder joined = new StringBuilder();
            for (String line : lines) {
                String flat = line.replaceAll("\\s+", " ").strip();
                if (flat.isEmpty()) {
                    continue;
                }
                if (!joined.isEmpty()) {
                    joined.append('\n');
                }
                joined.append(flat);
            }
            if (joined.isEmpty()) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append("\n\n");
            }
            out.append(joined);
        }
        return out.toString();
    }
}
