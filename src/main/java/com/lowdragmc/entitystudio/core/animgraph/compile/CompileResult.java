package com.lowdragmc.entitystudio.core.animgraph.compile;

import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;

/** Compiler output: {@code graph} is {@code null} when the report contains errors. */
public record CompileResult(CompiledAnimGraph graph, CompileReport report) {

    public boolean success() {
        return graph != null;
    }
}
