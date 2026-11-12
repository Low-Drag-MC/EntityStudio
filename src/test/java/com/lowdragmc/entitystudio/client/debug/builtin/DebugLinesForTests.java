package com.lowdragmc.entitystudio.client.debug.builtin;

import com.lowdragmc.entitystudio.client.debug.DebugLine;
import java.util.List;

/**
 * <b>Reading a debugger's lines in a test</b> — the few ways every debugger test looks at what a debugger said, once,
 * so a failure prints the lines the same way in all of them.
 */
final class DebugLinesForTests {

    private DebugLinesForTests() {}

    /** The lines' text, one to a line — what an assertion compares a stretch of lines with, and what it prints. */
    static String text(List<DebugLine> lines) {
        StringBuilder text = new StringBuilder();
        lines.forEach(line -> text.append(line.text()).append('\n'));
        return text.toString();
    }

    /** Each line's text, in order. */
    static List<String> texts(List<DebugLine> lines) {
        return lines.stream().map(DebugLine::text).toList();
    }

    /** The first line containing {@code part}; fails, printing every line, when none does. */
    static DebugLine line(List<DebugLine> lines, String part) {
        return lines.stream()
                .filter(line -> line.text().contains(part))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no line with '" + part + "' in:\n" + text(lines)));
    }

    /** How many lines contain {@code part}. */
    static long count(List<DebugLine> lines, String part) {
        return lines.stream().filter(line -> line.text().contains(part)).count();
    }
}
