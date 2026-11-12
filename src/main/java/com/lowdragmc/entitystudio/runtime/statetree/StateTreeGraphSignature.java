package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeNodeGraphCodec;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeVariableDeclarationModel;
import com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a state tree node graph's payload says of a node made of it</b> — Unreal's Blueprint class as a StateTree node
 * sees it ({@code 52-research/ue-blueprint-nodes.md} §1, §3, §7): its settings; its variables, each a property of the
 * node — its id, name, type, default, what it is to the tree and whether a Parameter is shown; and which entries it has,
 * which decide what the node calls (Unreal's {@code bHas*}). Read once per payload, which a save replaces rather than
 * changes.
 */
public final class StateTreeGraphSignature {

    /**
     * One variable as a property of the node: its graph name, and the property's — the same but for the characters a
     * binding path cannot hold ({@code .}, {@code [}, {@code ]}), each a {@code _}, as Unreal's property bag sanitizes a
     * name ({@code PropertyBag.cpp:3515-3534}).
     */
    public record Variable(
            UUID id,
            String name,
            String property,
            TypeHandle handle,
            StateTreePropertyType type,
            @Nullable Object defaultValue,
            StateTreeProperty.Usage usage,
            boolean instanceEditable) {}

    private static final Map<CompoundTag, StateTreeGraphSignature> OF =
            Collections.synchronizedMap(new WeakHashMap<>());

    private final StateTreeNodeGraphSettings settings;
    private final List<Variable> variables;
    private final Set<Class<?>> entries;
    private final StateTreePropertyBag layout;

    private StateTreeGraphSignature(
            StateTreeNodeGraphSettings settings, List<Variable> variables, Set<Class<?>> entries) {
        this.settings = settings;
        this.variables = List.copyOf(variables);
        this.entries = Set.copyOf(entries);
        StateTreePropertyBag bag = new StateTreePropertyBag();
        for (Variable variable : variables) {
            bag.add(variable.id(), variable.property(), variable.type(), variable.usage());
            // a variable of a type its graph keeps no default for — a state link — starts as the tree's empty one
            if (variable.defaultValue() != null) {
                bag.set(variable.property(), StateTreeStructs.copyValue(variable.defaultValue()));
            }
        }
        this.layout = bag;
    }

    /** The signature of a payload, or null when its graph cannot be read. */
    @Nullable
    public static StateTreeGraphSignature of(@Nullable CompoundTag payload) {
        if (payload == null) {
            return null;
        }
        synchronized (OF) {
            StateTreeGraphSignature known = OF.get(payload);
            if (known != null || OF.containsKey(payload)) {
                return known;
            }
        }
        StateTreeGraphSignature read = read(payload);
        OF.put(payload, read);
        return read;
    }

    @Nullable
    private static StateTreeGraphSignature read(CompoundTag payload) {
        StateTreeNodeGraphSettings settings = StateTreeNodeGraphCodec.settingsOf(payload);
        CompoundTag graph = StateTreeNodeGraphCodec.graphOf(payload);
        if (graph.isEmpty()) {
            return new StateTreeGraphSignature(settings, List.of(), Set.of());
        }
        EsScriptRunner runner = EsScriptRunner.of(graph, EsStateTreeNodeGraph.factory(settings.base));
        if (runner == null) {
            return null;
        }
        List<Variable> variables = new ArrayList<>();
        Set<String> taken = new HashSet<>();
        for (VariableDeclarationModelBase declaration :
                runner.graph().graphModel.getGraphVariableModels()) {
            if (declaration == null
                    || declaration.getName() == null
                    || declaration.getName().isEmpty()) {
                continue;
            }
            TypeHandle handle = declaration.getDataTypeHandle();
            variables.add(new Variable(
                    declaration.getUid(),
                    declaration.getName(),
                    propertyName(declaration.getName(), taken),
                    handle,
                    StateTreeGraphTypes.propertyType(handle),
                    StateTreeGraphTypes.toTree(ScriptVariableKinds.declaredDefault(declaration), handle),
                    EsStateTreeVariableDeclarationModel.usageOf(declaration),
                    declaration.getScope() == VariableScope.EXPOSED));
        }
        Set<Class<?>> entries = new HashSet<>();
        for (var model : runner.graph().graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom && custom.getNode() != null) {
                entries.add(custom.getNode().getClass());
            }
        }
        return new StateTreeGraphSignature(settings, variables, entries);
    }

    /** The property name for a variable called {@code name}: path-safe, and another than those {@code taken} already. */
    private static String propertyName(String name, Set<String> taken) {
        String safe = name.replace('.', '_').replace('[', '_').replace(']', '_');
        String property = safe;
        for (int i = 1; !taken.add(property.toLowerCase(Locale.ROOT)); i++) {
            property = safe + "_" + i;
        }
        return property;
    }

    public StateTreeNodeGraphSettings settings() {
        return settings;
    }

    /** The variables in blackboard order. */
    public List<Variable> variables() {
        return variables;
    }

    /** The variable a property of the node is, by the property's name. */
    @Nullable
    public Variable variable(String property) {
        for (Variable variable : variables) {
            if (variable.property().equals(property)) {
                return variable;
            }
        }
        return null;
    }

    /** Whether the graph has a node of {@code entry}'s class — Unreal's {@code bHas*}, an implemented event. */
    public boolean has(Class<?> entry) {
        return entries.contains(entry);
    }

    /** The node's properties as a bag, each at its default — ⚠️ shared: copy it before changing anything. */
    public StateTreePropertyBag layout() {
        return layout;
    }
}
