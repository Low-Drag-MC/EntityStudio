package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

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

    /**
     * One message; {@code where} is the state's or node's name, or blank for the tree; {@code stateId} / {@code stateName}
     * the state being compiled when it was said — what the editor selects when the message is clicked — or none.
     */
    public record Message(Severity severity, String where, String text, @Nullable UUID stateId, String stateName) {
        @Override
        public String toString() {
            return severity + (where.isEmpty() ? "" : " [" + where + "]") + ": " + text;
        }
    }

    private final List<Message> messages = new ArrayList<>();
    @Nullable
    private UUID stateId;
    private String stateName = "";

    /** Unreal's {@code FStateTreeCompilerLogStateScope}: what follows is about {@code state}, or the whole tree for null. */
    public void scopeState(@Nullable StateTreeEditorState state) {
        stateId = state == null ? null : state.id;
        stateName = state == null ? "" : state.name;
    }

    public void info(String where, String text) {
        add(Severity.INFO, where, text);
    }

    public void error(String where, String text) {
        add(Severity.ERROR, where, text);
    }

    public void warning(String where, String text) {
        add(Severity.WARNING, where, text);
    }

    private void add(Severity severity, @Nullable String where, String text) {
        messages.add(new Message(severity, where == null ? "" : where, text, stateId, stateName));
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
