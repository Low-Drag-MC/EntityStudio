package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Java code an Animation Blueprint asset runs before its Event Graph, every update, to write its variables: what a
 * graph cannot see for itself, or would take a page of nodes to work out. The built-in player's reads what vanilla says
 * the player is doing ({@code es:vanilla_player}); a blueprint of any shape that declares the same variables can name
 * it and get them.
 *
 * <p>What one can do: run once per update of a body that is drawn (a client; a server runs no pose graph), before the
 * Event Graph; read anything — the host entity, the components of its prefab, the world; write this blueprint's
 * variables, nothing else (not the graph, not a bone); and hear the blueprint's life as an Event Graph does (initialize,
 * begin play, each game tick, named notifies, after the pose, retire / reopen). On the render thread: a chain with an
 * update in it keeps the blueprint off the worker threads.
 *
 * <p>An asset names any number, in order ({@link ESAssetKinds#BLUEPRINT_JAVA_UPDATES_SEGMENT}); each runs after the
 * one before, and the Event Graph after them all, free to read, change or ignore what they wrote. The editor keeps the
 * variables an update writes declared, under their names and types, for as long as it is picked; an update still
 * tolerates a blueprint without them ({@link #slot}): an asset written elsewhere, or by an older version of the mod
 * that registered it, is written into all the same.
 *
 * <p>Registered on both sides from common setup, like {@link BuiltInBlueprints}: a client that missed it animates the
 * blueprint with its variables at their defaults, and says nothing.
 *
 * @implNote Unreal's equivalent is an Animation Blueprint's parent class, a C++ {@code UAnimInstance} whose
 * {@code NativeUpdateAnimation} runs before the Blueprint's update and fills properties the graph reads.
 */
public final class BlueprintJavaUpdates {

    /**
     * A variable an update writes: what the blueprint declares to receive it.
     *
     * @param defaultValue what the blueprint starts it at (a number; a vector starts at zero): what the editor's
     *                     preview, which has no body for the update to read, plays on
     */
    public record Variable(String name, VarType type, float defaultValue) {

        public Variable(String name, VarType type) {
            this(name, type, 0f);
        }
    }

    /**
     * One update.
     *
     * @param factory   a fresh runner per animated body: a runner keeps that body's memory (timers, smoothed values)
     * @param variables what it writes, which a blueprint picking it declares and may not remove, rename or retype
     */
    public record Update(ResourceLocation id, Supplier<EventGraphRunner> factory, List<Variable> variables) {

        /** The key of its name in the editor, {@code es.abp.java_update.<namespace>.<path>}; {@code .tips} says more. */
        public String translationKey() {
            return "es.abp.java_update." + id.toLanguageKey();
        }

        /** What it writes under {@code name}, or null. */
        @Nullable
        public Variable variable(String name) {
            for (Variable each : variables) {
                if (each.name().equals(name)) {
                    return each;
                }
            }
            return null;
        }
    }

    private static final Map<ResourceLocation, Update> BY_ID = new LinkedHashMap<>();

    private BlueprintJavaUpdates() {}

    /** Declares an update. Registering an id twice keeps the first. */
    public static synchronized void register(
            ResourceLocation id, Supplier<EventGraphRunner> factory, List<Variable> variables) {
        BY_ID.putIfAbsent(id, new Update(id, factory, List.copyOf(variables)));
    }

    /** The update registered under {@code id}, or null (blank, unparsable, or not registered here). */
    @Nullable
    public static synchronized Update get(@Nullable String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        ResourceLocation key = ResourceLocation.tryParse(id);
        return key == null ? null : BY_ID.get(key);
    }

    /** Every registered update, in registration order. */
    public static synchronized List<Update> all() {
        return List.copyOf(BY_ID.values());
    }

    /**
     * Where an update writes {@code name}: the variable's first parameter slot, or -1 when the blueprint has no such
     * variable or declares it with another width (a vector written into a float would run over the next variable).
     * Ints, floats and bools are one slot each and take each other's values as the graph does.
     */
    public static int slot(AnimGraphInstance instance, String name, VarType type) {
        ParameterTable params = instance.binding().graph().params();
        int index = params.indexOf(name);
        if (index < 0 || params.type(index).isReference() != type.isReference()) {
            return -1;
        }
        return params.width(index) == width(type) ? params.slotOf(index) : -1;
    }

    private static int width(VarType type) {
        return type == VarType.VECTOR ? 3 : 1;
    }

    /**
     * The updates in order, then the Event Graph, as one runner; null when there is neither. Each writes before the
     * next runs, so a later update and the graph see what the earlier ones wrote, and of two writing one variable the
     * later wins.
     */
    @Nullable
    public static EventGraphRunner chain(List<EventGraphRunner> updates, @Nullable EventGraphRunner graph) {
        EventGraphRunner chained = graph;
        for (int i = updates.size() - 1; i >= 0; i--) {
            chained = chained == null ? updates.get(i) : new Chained(updates.get(i), chained);
        }
        return chained;
    }

    private record Chained(EventGraphRunner update, EventGraphRunner graph) implements EventGraphRunner {

        @Override
        public void run(AnimGraphInstance instance, float deltaSeconds) {
            update.run(instance, deltaSeconds);
            graph.run(instance, deltaSeconds);
        }

        @Override
        public boolean readyForWorker() {
            return update.readyForWorker() && graph.readyForWorker();
        }

        @Override
        public void onNotify(AnimGraphInstance instance, NotifyFire fire) {
            update.onNotify(instance, fire);
            graph.onNotify(instance, fire);
        }

        @Override
        public void initialize(AnimGraphInstance instance) {
            update.initialize(instance);
            graph.initialize(instance);
        }

        @Override
        public void beginPlay(AnimGraphInstance instance) {
            update.beginPlay(instance);
            graph.beginPlay(instance);
        }

        @Override
        public void tick(AnimGraphInstance instance) {
            update.tick(instance);
            graph.tick(instance);
        }

        @Override
        public void postEvaluate(AnimGraphInstance instance) {
            update.postEvaluate(instance);
            graph.postEvaluate(instance);
        }

        @Override
        public void linkedLayersInitialized(AnimGraphInstance instance) {
            update.linkedLayersInitialized(instance);
            graph.linkedLayersInitialized(instance);
        }

        @Override
        public void retire(AnimGraphInstance instance) {
            update.retire(instance);
            graph.retire(instance);
        }

        @Override
        public void reopen(AnimGraphInstance instance) {
            update.reopen(instance);
            graph.reopen(instance);
        }
    }
}
