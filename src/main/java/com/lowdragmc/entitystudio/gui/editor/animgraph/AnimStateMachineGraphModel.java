package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.ElementsByType;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Graph model of a state machine graph. On top of {@link AnimGraphModel}:
 *
 * <ul>
 *   <li>{@code es_state} node discriminator for {@link StateNodeModel};
 *   <li>TRANSITION wires connect only to TRANSITION ports;
 *   <li>every state→state wire eagerly gets a nested {@link TransitionRuleGraph} (a LOCAL subgraph), tracked by a
 *       wire-uid → rule-graph-uid map persisted as an extra {@code es_transitions} tag. Transition attributes live as
 *       options on the rule graph's fixed Result node, so no custom wire class is needed (the framework deserializes
 *       wires as plain {@code WireModel}).
 * </ul>
 */
public class AnimStateMachineGraphModel extends AnimGraphModel {

    private final Map<UUID, UUID> wireToRule = new HashMap<>();

    public AnimStateMachineGraphModel(Graph graph) {
        super(graph);
    }

    // ---- discriminators

    @Override
    protected String getNodeDiscriminator(AbstractNodeModel node) {
        if (node instanceof StateNodeModel) return "es_state";
        return super.getNodeDiscriminator(node);
    }

    @Override
    protected AbstractNodeModel createNodeFromDiscriminator(String type) {
        if ("es_state".equals(type)) return new StateNodeModel();
        return super.createNodeFromDiscriminator(type);
    }

    // ---- wire typing

    @Override
    public boolean canAssignTo(PortModel destination, PortModel source) {
        boolean dstTransition = destination.getDataTypeHandle().equals(AnimTypeHandles.TRANSITION);
        boolean srcTransition = source.getDataTypeHandle().equals(AnimTypeHandles.TRANSITION);
        if (dstTransition || srcTransition) {
            return dstTransition && srcTransition;
        }
        return super.canAssignTo(destination, source);
    }

    // ---- transition rule graphs

    /** Every state→state wire gets its rule graph the moment it is created. */
    @Override
    protected WireModel instantiateWire(
            Class<? extends WireModel> wireType, PortModel toPort, PortModel fromPort, @Nullable UUID uid) {
        WireModel wire = super.instantiateWire(wireType, toPort, fromPort, uid);
        if (isStateToState(wire)) {
            getOrCreateRuleGraph(wire.getUid());
        }
        return wire;
    }

    /**
     * A transition's rule graph belongs to the transition: when the wire goes, so does the rule. Otherwise it stays in
     * {@code localSubGraphs}, saved and loaded forever.
     *
     * <p>Undo-safe: {@code UndoableGraphCommand} snapshots the whole model before executing, rule graph and
     * {@code es_transitions} mapping included. That is also why the sweep lives here and not in {@code serializeNBT},
     * which the dirty poll calls several times a second, outside any snapshot.
     */
    @Override
    protected void onElementsDeleting(ElementsByType elementsByType) {
        super.onElementsDeleting(elementsByType);
        for (WireModel wire : elementsByType.wireModels) {
            if (wire == null || !isStateToState(wire)) {
                continue;
            }
            GraphModel rule = ruleGraphFor(wire.getUid());
            if (rule != null) {
                removeLocalSubgraph(rule);
            }
            wireToRule.remove(wire.getUid());
        }
    }

    private static boolean isStateToState(WireModel wire) {
        return wire.getFromPort() != null
                && wire.getToPort() != null
                && wire.getFromPort().getNodeModel() instanceof StateNodeModel
                && wire.getToPort().getNodeModel() instanceof StateNodeModel;
    }

    /** The rule graph model for a transition wire, creating (and registering) it if needed. */
    public GraphModel getOrCreateRuleGraph(UUID wireUid) {
        GraphModel existing = ruleGraphFor(wireUid);
        if (existing != null) {
            return existing;
        }
        TransitionRuleGraph rule = new TransitionRuleGraph(true);
        addLocalSubgraph(rule.graphModel);
        wireToRule.put(wireUid, rule.graphModel.getUid());
        return rule.graphModel;
    }

    @Nullable
    public GraphModel ruleGraphFor(UUID wireUid) {
        UUID ruleUid = wireToRule.get(wireUid);
        return ruleUid == null ? null : findLocalSubgraphByUid(ruleUid);
    }

    // ---- persistence of the wire → rule map

    @Override
    public CompoundTag serializeNBT(HolderLookup.Provider provider) {
        CompoundTag tag = super.serializeNBT(provider);
        ListTag transitions = new ListTag();
        for (Map.Entry<UUID, UUID> entry : wireToRule.entrySet()) {
            // drop entries whose wire no longer exists
            boolean wireAlive = false;
            for (WireModel wire : getWireModels()) {
                if (wire != null && entry.getKey().equals(wire.getUid())) {
                    wireAlive = true;
                    break;
                }
            }
            if (!wireAlive) {
                continue;
            }
            CompoundTag pair = new CompoundTag();
            pair.putUUID("wire", entry.getKey());
            pair.putUUID("rule", entry.getValue());
            transitions.add(pair);
        }
        tag.put("es_transitions", transitions);
        return tag;
    }

    @Override
    public void deserializeNBT(HolderLookup.Provider provider, CompoundTag tag) {
        super.deserializeNBT(provider, tag);
        wireToRule.clear();
        if (tag.contains("es_transitions", Tag.TAG_LIST)) {
            ListTag transitions = tag.getList("es_transitions", Tag.TAG_COMPOUND);
            for (int i = 0; i < transitions.size(); i++) {
                CompoundTag pair = transitions.getCompound(i);
                try {
                    wireToRule.put(pair.getUUID("wire"), pair.getUUID("rule"));
                } catch (Exception e) {
                    EntityStudio.LOGGER.warn("dropping malformed transition mapping", e);
                }
            }
        }
    }
}
