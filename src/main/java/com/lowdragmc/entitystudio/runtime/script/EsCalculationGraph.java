package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A damage formula as a graph</b> — Unreal's {@code UGameplayEffectExecutionCalculation}
 * Blueprint (doc 33 §4.3 / §15).
 *
 * <h2>Why this exists</h2>
 *
 * <p>Because Unreal's does, and not as an afterthought:
 * {@code UGameplayEffectExecutionCalculation} is {@code Blueprintable} and its {@code Execute} is a
 * {@code BlueprintNativeEvent} (verified on this machine, {@code UE_5.8}). An execution that can
 * only be written in Java is the same shape as an attribute that can only be declared in C++ —
 * which is the loudest complaint about Unreal's version and the thing {@code es_attribute_set}
 * exists to answer. M3a shipped the engine with a registry of two built-in formulas; this is the
 * half that lets a game write its own.
 *
 * <h2>⚠️ A calculation is a pure function, and that is a real constraint</h2>
 *
 * <p>It is handed two sets of numbers (the attacker's and the victim's), some tags, the level and
 * the stack count, and it answers with modifiers. It does <b>not</b> act: it cannot apply an effect,
 * play a montage, move a body or start an ability. Unreal's has the same shape for the same reason —
 * the engine runs it in the middle of applying a gameplay effect, and a calculation that changed the
 * world halfway through that would be changing the world the rest of the application is reading.
 *
 * <p>⚠️⚠️ <b>The script library is included anyway</b>, which is a deliberate trade and the sharp
 * edge of this type. Arithmetic, comparison, branching and variables are the bulk of what a formula
 * is made of and re-declaring them here would be a second copy of thirty nodes. The cost is that a
 * body-shaped node — {@code Apply Effect}, {@code Play Montage} — can be dropped into a calculation,
 * where it will find no owner and do nothing. The entries are filtered (below) because an entry that
 * never fires is worse still, but the calls are not, and an author who reaches for one gets silence.
 * ⇒ Marked here rather than discovered later; narrowing the library properly wants a marker
 * interface across every body-scoped node, which is its own piece of work.
 *
 * <p>It extends {@link EsScriptGraph} for the reason {@link EsAbilityGraph} gives: the graph model is
 * where every one of KilaGraph's wire rules lives, and inheriting makes forgetting them impossible
 * rather than merely fixed.
 */
public class EsCalculationGraph extends EsScriptGraph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "calculation_graph"),
            EsCalculationGraph.class);

    public EsCalculationGraph() {
        super();
        EsCalculationNodes.init();
    }

    /**
     * The calculation's own nodes, the script's, and KilaGraph's.
     *
     * <p>⚠️ Also the deserialisation whitelist — LDLib2 resolves a saved node by fully-qualified
     * class name against this list and <b>silently drops</b> anything missing.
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
     * ⚠️ Every entry only a {@code ScriptComponent} can run is hidden, as in {@link EsAbilityGraph} —
     * nothing indexes {@code On Begin Play} out of a calculation's graph, so dropped into one it
     * would sit there looking like a working entry and never fire.
     *
     * <p>⚠️⚠️ And the ability entries too. An ability's {@code Activate} is run by an activation,
     * and a calculation has none; the filter is by interface for the script ones and by class for
     * these, because {@link EsAbilityGraph}'s nodes are declared against that type and so would not
     * appear here at all were it not for {@code getSupportNodes} pulling the script library in.
     */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return super.getLibrarySupportNodes().stream()
                .filter(node -> !ScriptHostedEntry.class.isAssignableFrom(node))
                .toList();
    }
}
