package com.lowdragmc.entitystudio.core.statetree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * <b>What compiling a tree had to say</b> — Unreal's {@code FStateTreeCompilerLog}: errors and warnings, each naming the state
 * or node it is about, for the editor to show where they belong.
 */
public final class StateTreeCompilerLog {

    public enum Severity {
        INFO,
        WARNING,
        ERROR
    }

    /** One message; {@code where} is the state's or node's name, or blank for the tree. */
    public record Message(Severity severity, String where, String text) {
        @Override
        public String toString() {
            return severity + (where.isEmpty() ? "" : " [" + where + "]") + ": " + text;
        }
    }

    private final List<Message> messages = new ArrayList<>();

    public void info(String where, String text) {
        messages.add(new Message(Severity.INFO, where == null ? "" : where, text));
    }

    public void error(String where, String text) {
        messages.add(new Message(Severity.ERROR, where == null ? "" : where, text));
    }

    public void warning(String where, String text) {
        messages.add(new Message(Severity.WARNING, where == null ? "" : where, text));
    }

    public List<Message> messages() {
        return Collections.unmodifiableList(messages);
    }

    public boolean hasErrors() {
        for (Message message : messages) {
            if (message.severity() == Severity.ERROR) {
                return true;
            }
        }
        return false;
    }

    public int count(Severity severity) {
        int n = 0;
        for (Message message : messages) {
            if (message.severity() == severity) {
                n++;
            }
        }
        return n;
    }

    @Override
    public String toString() {
        return messages.toString();
    }
}
