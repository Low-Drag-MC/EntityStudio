package com.lowdragmc.entitystudio.core.animgraph.compile;

import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Lookup structures over one IR graph, shared by the compiler passes. */
final class GraphIndex {
    final IRGraph ir;
    final Map<UUID, IRNode> byId = new HashMap<>();
    private final Map<UUID, Map<String, List<IRWire>>> incoming = new HashMap<>();

    GraphIndex(IRGraph ir, CompileReport report) {
        this.ir = ir;
        for (IRNode node : ir.nodes()) {
            if (byId.put(node.id(), node) != null) {
                report.error(node.id(), "duplicate node uuid");
            }
        }
        for (IRWire wire : ir.wires()) {
            incoming.computeIfAbsent(wire.toNode(), k -> new HashMap<>())
                    .computeIfAbsent(wire.toPort(), k -> new ArrayList<>())
                    .add(wire);
        }
    }


    /** The single wire into (node, port), or {@code null}; more than one is reported as an error. */
    IRWire singleIncoming(UUID node, String port, CompileReport report) {
        Map<String, List<IRWire>> ports = incoming.get(node);
        if (ports == null) {
            return null;
        }
        List<IRWire> wires = ports.get(port);
        if (wires == null || wires.isEmpty()) {
            return null;
        }
        if (wires.size() > 1) {
            report.error(node, "multiple wires into single-connection port '" + port + "'");
        }
        return wires.get(0);
    }
}
