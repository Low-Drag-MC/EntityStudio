package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * An ability's own graph — Unreal's {@code UGameplayAbility} Blueprint (doc 33 §4.4).
 *
 * <p>A separate graph type, not an entry in the character's script, because an ability is a different asset with its
 * own lifetime — an activation that starts, waits, can be cancelled and ends. The type gives it its own library
 * ({@code Commit Ability}, {@code End Ability} and the ability tasks stay out of a character script, where they would
 * do nothing), its own entries (run by the activation, not a component) and its own variables (the blackboard belongs
 * to the activation).
 *
 * <p>It extends {@link EsScriptGraph} to inherit the graph model, where KilaGraph's wire rules live. The registry is
 * matched by exact class identity ({@code GraphNodeRegistry.create}), so inheriting brings no nodes with it —
 * {@link #getSupportNodes()} has to add them.
 */
public class EsAbilityGraph extends EsScriptGraph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "ability_graph"), EsAbilityGraph.class);

    public EsAbilityGraph() {
        super();
        EsAbilityGraphNodes.init();
    }

    /**
     * The ability's own nodes, the script's, and KilaGraph's.
     *
     * <p>Also the deserialisation whitelist — LDLib2 resolves a saved node by fully-qualified class name against this
     * list and silently drops anything missing, so the script library is included whole rather than filtered.
     */
    @Override
    public List<Class<? extends Node>> getSupportNodes() {
        List<Class<? extends Node>> cached = supportNodes;
        if (cached == null) {
            List<Class<? extends Node>> nodes = new ArrayList<>(NODE_REGISTRY.getNodeClasses());
            nodes.addAll(super.getSupportNodes());
            cached = List.copyOf(nodes);
            supportNodes = cached;
        }
        return cached;
    }

    @Nullable
    private volatile List<Class<? extends Node>> supportNodes;

    /**
     * Every entry only a {@code ScriptComponent} can run ({@code On Begin Play}, {@code On Tick}, an input action, a
     * notify, …) is hidden here: nothing indexes them out of an ability's graph, so they would look like working
     * entries and never fire. Each implements {@link ScriptHostedEntry}.
     */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return super.getLibrarySupportNodes().stream()
                .filter(node -> !ScriptHostedEntry.class.isAssignableFrom(node))
                .toList();
    }

    /** Plain: an ability's variables are its run's, and nothing replicates them. */
    @Override
    protected Class<? extends VariableDeclarationModel> variableDeclarationType() {
        return VariableDeclarationModel.class;
    }
}
