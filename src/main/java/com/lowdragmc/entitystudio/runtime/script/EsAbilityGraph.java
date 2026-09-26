package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>An ability's own graph</b> — Unreal's {@code UGameplayAbility} Blueprint (doc 33 §4.4).
 *
 * <p>⚠️⚠️ <b>Why this is a second graph type at all</b>, when {@link EsScriptGraph}'s own note argues
 * that a new kind of run should be an entry node and a host rather than a new type. Because an
 * ability is not a new way of entering the character's script — it is a <b>different asset with its
 * own lifetime</b>. One body's six abilities are six files that cannot see each other's variables,
 * each with an activation that starts, waits, can be cancelled and ends; a Custom Event on the
 * character's one script is none of those things. The first cut of this layer did exactly that and
 * the complaint it drew was the right one: what it produced was a pointer to an event name, not an
 * ability.
 *
 * <p>What the type buys, concretely:
 *
 * <ul>
 *   <li><b>Its own library.</b> {@code Commit Ability}, {@code End Ability} and every ability task
 *       are meaningless outside an activation, and declaring them against this class keeps them out
 *       of a character script — where they would compile, run and do nothing.</li>
 *   <li><b>Its own entries.</b> {@code Activate Ability} / {@code On End Ability} are run by the
 *       activation, not by a component.</li>
 *   <li><b>Its own variables.</b> KilaGraph's blackboard belongs to whoever holds the runner, and
 *       for an ability that is the activation — so an ability that counts its own charges keeps that
 *       count out of the character's variable table.</li>
 * </ul>
 *
 * <p>It <b>extends</b> {@link EsScriptGraph} rather than {@code BlueprintGraph} for the reason that
 * class records in its own javadoc: the graph model is where every one of KilaGraph's wire rules
 * lives, composition forgot it once already, and inheriting makes that impossible rather than merely
 * fixed. The registry is matched by exact class identity ({@code GraphNodeRegistry.create}), so
 * inheriting brings no nodes with it — {@link #getSupportNodes()} does that, and has to.
 */
public class EsAbilityGraph extends EsScriptGraph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "ability_graph"),
            EsAbilityGraph.class);

    public EsAbilityGraph() {
        super();
        EsAbilityGraphNodes.init();
        // ⚠️ The task nodes register against this same graph type, so their class has to be loaded
        // before the registry is read — see EsAbilityTaskNodes.
        EsAbilityTaskNodes.init();
    }

    /**
     * The ability's own nodes, the script's, and KilaGraph's.
     *
     * <p>⚠️ Also the deserialisation whitelist — LDLib2 resolves a saved node by fully-qualified
     * class name against this list and <b>silently drops</b> anything missing. A script node saved
     * into an ability graph therefore has to be here, which is the other reason the script library
     * is included whole rather than filtered.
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

    /** A plain declaration: nothing spawns an ability, so an {@code Expose on Spawn} tick here would do nothing. */
    @Override
    protected Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel>
            variableDeclarationType() {
        return com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel.class;
    }

    /**
     * ⚠️⚠️ <b>Every entry only a {@code ScriptComponent} can run is hidden here.</b>
     *
     * <p>{@code On Begin Play}, {@code On Tick}, an input action, a montage callback, a notify, an
     * rpc entry — a component indexes each of those out of <i>its own</i> graph and runs them.
     * Nothing indexes them out of an ability's, so dropped into one they would sit there looking
     * like a working entry and never fire. That is the failure this project keeps meeting from the
     * other direction ("six of the seven ways it breaks look identical: nothing happens"), and the
     * cheapest place to stop it is the library panel.
     *
     * <p>Which entries those are is not a list kept here — it is {@link ScriptHostedEntry}, which
     * each of them implements, so a script entry added later is hidden by having been written rather
     * than by somebody remembering this method. {@code ScriptEntryHostingGameTest} is the guard.
     */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return super.getLibrarySupportNodes().stream()
                .filter(node -> !ScriptHostedEntry.class.isAssignableFrom(node))
                .toList();
    }
}
