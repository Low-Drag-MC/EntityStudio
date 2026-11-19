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
 * A damage formula as a graph — Unreal's {@code UGameplayEffectExecutionCalculation} Blueprint (doc 33 §4.3 / §15).
 * Unreal's is {@code Blueprintable} with a {@code BlueprintNativeEvent} {@code Execute}; this lets a game write its
 * own formula without Java.
 *
 * <p>A calculation is a pure function: handed the attacker's and victim's numbers, some tags, the level and the stack
 * count, it answers with modifiers and does not act — as in Unreal, it runs in the middle of applying an effect,
 * where changing the world would change what the rest of the application is reading.
 *
 * <p>The script library is included anyway, a deliberate trade: arithmetic, branching and variables are most of a
 * formula. The cost is that a body-shaped node ({@code Apply Effect}, {@code Play Montage}) can be dropped in and will
 * silently do nothing; only the entries are filtered (below). Narrowing the calls wants a marker interface across
 * every body-scoped node.
 *
 * <p>It extends {@link EsScriptGraph} for the reason {@link EsAbilityGraph} gives.
 */
public class EsCalculationGraph extends EsScriptGraph implements EsFunctionGraph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "calculation_graph"), EsCalculationGraph.class);

    public EsCalculationGraph() {
        super();
        EsCalculationNodes.init();
    }

    /**
     * The calculation's own nodes, the script's, and KilaGraph's.
     *
     * <p>Also the deserialisation whitelist — see {@link EsAbilityGraph#getSupportNodes()}.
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
     * Every entry only a {@code ScriptComponent} can run is hidden, as in {@link EsAbilityGraph}. The ability entries
     * need no filter: they are registered against {@link EsAbilityGraph}, which this does not extend, so they never
     * appear here.
     */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return super.getLibrarySupportNodes().stream()
                .filter(node -> !ScriptHostedEntry.class.isAssignableFrom(node))
                .toList();
    }

    /** Plain: a calculation's variables are its run's, and nothing replicates them. */
    @Override
    protected Class<? extends VariableDeclarationModel> variableDeclarationType() {
        return VariableDeclarationModel.class;
    }
}
