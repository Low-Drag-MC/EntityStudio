package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * What a script asset declares, readable from a node while the graph is being edited.
 *
 * <p>This is how {@code Get Script Variable} / {@code Set Script Variable} know the type of the variable they name
 * before anything runs, as Unreal's {@code Cast To BP_Weapon} followed by a typed {@code Get Health}: the author names
 * the script asset, the node reads that asset's blackboard, offers its exposed variables by name and types its value
 * pin from the declaration. The same shape an input action's declared value type gives the input nodes' value pin.
 *
 * <p>Variables are read off the NBT, not by loading the graph: the blackboard's declarations are a plain list in the
 * saved model ({@code _additional.variables[]}: {@code name}, {@code scope}, {@code _additional.dataTypeId}), so nothing
 * needs loading. That also kept clear of a nested deserialisation inside {@code NodeModel.defineNode()} stripping the
 * defining node's ports, which LDLib2 fixed in 2.2.41; {@code customScriptEvents} does load a graph from there and
 * relies on that fix.
 *
 * <p>Answered from whichever side has the library (the client's while editing, the server's on a dedicated server)
 * and cached by the tag's identity, the way {@link ScriptComponent} notices an edit.
 */
public final class ScriptAssets {

    /** One exposed variable of a script: its name and the type its value pin takes. */
    public record Exposed(String name, TypeHandle type) {}

    /** The tag held weakly: an unloaded script is not kept by what was read of it (doc 66 §7.1). */
    private record Parsed(WeakReference<CompoundTag> tag, List<Exposed> exposed) {}

    private record ParsedEvents(WeakReference<CompoundTag> tag, Map<String, List<EventParams.Param>> events) {}

    private static final Map<String, Parsed> CACHE = new ConcurrentHashMap<>();
    private static final Map<String, ParsedEvents> EVENTS = new ConcurrentHashMap<>();

    private ScriptAssets() {}

    /** The script's exposed variables, in blackboard order; empty when no side can resolve the reference. */
    public static List<Exposed> exposedVariables(@Nullable String ref) {
        CompoundTag tag = resolve(ref);
        if (tag == null) {
            return List.of();
        }
        Parsed cached = CACHE.get(ref);
        if (cached != null && cached.tag.get() == tag) {
            return cached.exposed;
        }
        List<Exposed> exposed = read(tag);
        CACHE.put(ref, new Parsed(new WeakReference<>(tag), exposed));
        return exposed;
    }

    /** The type of the named exposed variable, or null when the script does not expose it (or cannot be read). */
    @Nullable
    public static TypeHandle exposedType(@Nullable String ref, @Nullable String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        for (Exposed variable : exposedVariables(ref)) {
            if (name.equals(variable.name())) {
                return variable.type();
            }
        }
        return null;
    }

    /**
     * The script's {@code Custom Script Event}s with their parameters, by name in graph order — what a
     * {@code Call Custom Script Event} aimed at that script lists and mirrors ({@link EventParams}).
     * Empty when no side can resolve the reference or the graph cannot be read. Read by loading
     * the graph, since a declaration is a node option rather than a blackboard entry; cached by
     * the tag's identity like the variables, so an edit is seen on the next ask.
     */
    public static Map<String, List<EventParams.Param>> customScriptEvents(@Nullable String ref) {
        CompoundTag tag = resolve(ref);
        if (tag == null) {
            return Map.of();
        }
        ParsedEvents cached = EVENTS.get(ref);
        if (cached != null && cached.tag.get() == tag) {
            return cached.events;
        }
        // Re-entrancy: loading the graph defines its nodes, and a Call Custom Script Event in it whose script
        // option names this script (or another that names this one back) asks here again for the read under way,
        // before the cache has anything; the stack overflowed once an author pointed a call at its own script.
        // The inner ask answers nothing, and that caller falls back to the declaration it mirrors.
        Set<String> reading = READING.get();
        if (!reading.add(ref)) {
            return Map.of();
        }
        Map<String, List<EventParams.Param>> events;
        try {
            EsScriptGraph graph = new EsScriptGraph();
            graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), tag);
            events = EventParams.declaredIn(graph.graphModel);
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("[es] the script {} could not be read for its custom script events", ref, e);
            events = Map.of();
        } finally {
            reading.remove(ref);
        }
        EVENTS.put(ref, new ParsedEvents(new WeakReference<>(tag), events));
        return events;
    }

    /** The references being read on this thread — see the note in {@link #customScriptEvents}. */
    private static final ThreadLocal<Set<String>> READING = ThreadLocal.withInitial(HashSet::new);

    /** The saved script, from whichever side has it — the client first. */
    @Nullable
    private static CompoundTag resolve(@Nullable String ref) {
        CompoundTag tag = ESAssets.client().get(ESAssetKinds.SCRIPT, ref);
        return tag != null ? tag : ESAssets.server().get(ESAssetKinds.SCRIPT, ref);
    }

    private static List<Exposed> read(CompoundTag graph) {
        List<Exposed> out = new ArrayList<>();
        CompoundTag model = graph.getCompound("_additional");
        ListTag variables = model.getList("variables", Tag.TAG_COMPOUND);
        for (int i = 0; i < variables.size(); i++) {
            CompoundTag variable = variables.getCompound(i);
            if (!"EXPOSED".equals(variable.getString("scope"))) {
                continue;
            }
            String name = variable.getString("name");
            String typeId = variable.getCompound("_additional").getString("dataTypeId");
            if (name.isEmpty() || typeId.isEmpty()) {
                continue;
            }
            out.add(new Exposed(name, TypeHandle.create(typeId)));
        }
        return List.copyOf(out);
    }
}
