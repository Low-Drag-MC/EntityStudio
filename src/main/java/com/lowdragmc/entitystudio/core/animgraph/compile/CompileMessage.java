package com.lowdragmc.entitystudio.core.animgraph.compile;

import java.util.UUID;

/** One compiler diagnostic. {@code node} (nullable) lets the editor mark the offending node. */
public record CompileMessage(Severity severity, UUID node, String text) {

    public enum Severity {
        ERROR,
        WARNING
    }

    @Override
    public String toString() {
        return severity + (node != null ? " [" + node + "]" : "") + ": " + text;
    }
}
