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
 * A sense as a graph — Unreal's {@code UAISense_Blueprint} (doc 50 §6): a sense a game writes instead of a Java
 * class, as an ability or a damage formula is written. Its own asset with its own entries — {@code On Update} and the
 * listener and pawn notifications ({@link EsSenseNodes}) — run by the level's {@code ScriptSense} made of it; its own
 * functions, the sense's ({@code ScriptSense}), found only in its graph.
 *
 * <p>Extends {@link EsScriptGraph} for the reason {@link EsAbilityGraph} gives: the graph model is where KilaGraph's wire
 * rules live. The script library comes along, so a sense can branch, loop and ask the world; its entries do not — only a
 * {@code ScriptComponent} runs them.
 */
public class EsSenseGraph extends EsScriptGraph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "sense_graph"), EsSenseGraph.class);

    public EsSenseGraph() {
        super();
        EsSenseNodes.init();
    }

    /** The sense's own nodes, the script's, and KilaGraph's — also the whitelist a saved graph is read against. */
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

    /** Every entry only a {@code ScriptComponent} runs is hidden, as in {@link EsAbilityGraph}: nothing runs it here. */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return super.getLibrarySupportNodes().stream()
                .filter(node -> !ScriptHostedEntry.class.isAssignableFrom(node))
                .toList();
    }

    /** Plain: a sense's variables are its run's, and nothing replicates them. */
    @Override
    protected Class<? extends VariableDeclarationModel> variableDeclarationType() {
        return VariableDeclarationModel.class;
    }
}
