package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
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
        if (index < 0 || type.isReference() || params.type(index).isReference()) {
            return -1;
        }
        return params.width(index) == type.width() ? params.slotOf(index) : -1;
    }

    /**
     * A fresh runner of {@code update} for one body, or null when its factory throws. A callback of it that throws is
     * logged once with its stack and switches the update off for that body; the rest of the chain and the Event Graph
     * run on, as the Event Graph's own runner stops at its first failure instead of taking the frame down with it.
     */
    @Nullable
    public static EventGraphRunner instantiate(Update update) {
        try {
            EventGraphRunner runner = update.factory().get();
            return runner == null ? null : new Guarded(update.id(), runner);
        } catch (RuntimeException | LinkageError e) {
            WarnOnce.warn(
                    "abp-java-update-create-" + update.id(),
                    e,
                    "the Java update '{}' could not be made; what it writes stays at its defaults",
                    update.id());
            return null;
        }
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

    private static final class Guarded implements EventGraphRunner {

        private final ResourceLocation id;
        private final EventGraphRunner update;
        private boolean failed;

        private Guarded(ResourceLocation id, EventGraphRunner update) {
            this.id = id;
            this.update = update;
        }

        private void fail(Throwable thrown) {
            failed = true;
            WarnOnce.warn(
                    "abp-java-update-failed-" + id,
                    thrown,
                    "the Java update '{}' threw and is switched off for this body; what it writes stays as it was",
                    id);
        }

        private void guard(Runnable call) {
            if (failed) {
                return;
            }
            try {
                call.run();
            } catch (RuntimeException | LinkageError e) {
                fail(e);
            }
        }

        @Override
        public void run(AnimGraphInstance instance, float deltaSeconds) {
            if (failed) {
                return;
            }
            // not through guard: this one runs every frame, and a lambda capturing its arguments is an allocation
            try {
                update.run(instance, deltaSeconds);
            } catch (RuntimeException | LinkageError e) {
                fail(e);
            }
        }

        @Override
        public boolean readyForWorker() {
            return update.readyForWorker();
        }

        @Override
        public void onNotify(AnimGraphInstance instance, NotifyFire fire) {
            guard(() -> update.onNotify(instance, fire));
        }

        @Override
        public void initialize(AnimGraphInstance instance) {
            guard(() -> update.initialize(instance));
        }

        @Override
        public void beginPlay(AnimGraphInstance instance) {
            guard(() -> update.beginPlay(instance));
        }

        @Override
        public void tick(AnimGraphInstance instance) {
            guard(() -> update.tick(instance));
        }

        @Override
        public void postEvaluate(AnimGraphInstance instance) {
            guard(() -> update.postEvaluate(instance));
        }

        @Override
        public void linkedLayersInitialized(AnimGraphInstance instance) {
            guard(() -> update.linkedLayersInitialized(instance));
        }

        @Override
        public void retire(AnimGraphInstance instance) {
            guard(() -> update.retire(instance));
        }

        @Override
        public void reopen(AnimGraphInstance instance) {
            guard(() -> update.reopen(instance));
        }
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
