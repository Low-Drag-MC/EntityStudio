package com.lowdragmc.entitystudio.core.animgraph.compile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Collected compiler diagnostics. Any error means no compiled graph is produced.
 *
 * <p><b>Deduplicated.</b> An animation layer's body is compiled once per call site plus once as
 * the linkable root, so a single mistake in it reports as many times as the layer is used — three
 * identical lines under one node, which reads like three problems. Same severity, same node, same
 * text is the same problem however many times the compiler walked past it.
 */
public final class CompileReport {
    private final List<CompileMessage> messages = new ArrayList<>();
    private final java.util.Set<CompileMessage> seen = new java.util.HashSet<>();

    public void error(UUID node, String text) {
        add(new CompileMessage(CompileMessage.Severity.ERROR, node, text));
    }

    public void warning(UUID node, String text) {
        add(new CompileMessage(CompileMessage.Severity.WARNING, node, text));
    }

    private void add(CompileMessage message) {
        if (seen.add(message)) {
            messages.add(message);
        }
    }

    public boolean hasErrors() {
        for (CompileMessage message : messages) {
            if (message.severity() == CompileMessage.Severity.ERROR) {
                return true;
            }
        }
        return false;
    }

    public List<CompileMessage> messages() {
        return Collections.unmodifiableList(messages);
    }

    public List<CompileMessage> errors() {
        List<CompileMessage> out = new ArrayList<>();
        for (CompileMessage message : messages) {
            if (message.severity() == CompileMessage.Severity.ERROR) {
                out.add(message);
            }
        }
        return out;
    }
}
