package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.asset.SenseCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EsSenseGraph;
import com.lowdragmc.entitystudio.runtime.script.EsSenseNodes;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3fc;

/**
 * <b>A sense written as a graph</b> — Unreal's {@code UAISense_Blueprint} ({@code AISense_Blueprint.cpp}): an
 * {@code es_sense} asset, made into a level's sense the first time a listener's config names it
 * ({@link ScriptSenseConfig}). Its id is the asset's reference.
 *
 * <ul>
 *   <li>A listener coming, changing or going runs its graph's entry for it there and then — a listener coming asks for
 *       a turn at once, as Unreal's; a living body coming in runs {@code On New Pawn} at the next tick, when its
 *       settings ask ({@code PerceptionSystem.onNewPawn} says why not there and then).</li>
 *   <li>Its turn runs {@code On Update} with what was reported to it since ({@code Report Perception Event}); the
 *       {@code Return Node}'s seconds are the wait until the next, 0 — every tick — when none is reached. A graph with
 *       no {@code On Update} takes no turns.</li>
 *   <li>Its graph reaches it through its functions: its listeners, as Unreal's; and {@link #registerStimulus} — telling a
 *       listener it perceived something, which Unreal's Blueprint sense cannot do (doc 50 §6.3).</li>
 * </ul>
 *
 * <p>Edited while the level runs, it takes the new graph and settings at its next turn.
 */
@ScriptClass(category = "es_ai/es_perception")
public final class ScriptSense extends AISense {

    private final String id;
    private final ESAssets assets;
    private CompoundTag payload;
    private ScriptSenseSettings settings;

    @Nullable
    private EsScriptRunner runner;

    private final List<AIPerceptionComponent> listenerContainer = new ArrayList<>();
    private final List<SenseEvent> unprocessed = new ArrayList<>();
    private int lastEvents;
    /** How many turns it has had — what its debugger line says, so a {@code Return Node}'s wait can be seen working. */
    private long turns;

    private ScriptSense(String id, ESAssets assets, CompoundTag payload) {
        this.id = id;
        this.assets = assets;
        take(payload);
    }

    /** The sense asset {@code ref} in {@code assets}, made a sense — null when there is no such asset. */
    @Nullable
    static ScriptSense of(String ref, ESAssets assets) {
        CompoundTag payload = assets.get(ESAssetKinds.SENSE, ref);
        return payload == null ? null : new ScriptSense(ref, assets, payload);
    }

    private void take(CompoundTag payload) {
        this.payload = payload;
        this.settings = SenseCodec.settingsOf(payload);
        this.runner = EsScriptRunner.of(SenseCodec.graphOf(payload), EsSenseGraph::new);
        if (runner != null) {
            // ⚠️ a flow that throws stops there and is said once, as an ability's: retiring the runner would take the
            // sense away from every listener in the level for one odd body (perception P2 review M2)
            runner.keepFailuresInTheirFlow(id, payload, "server");
        }
    }

    /** Takes the asset again when it was saved since — a library hands back the same tag until then. */
    private void refresh() {
        CompoundTag current = assets.get(ESAssetKinds.SENSE, id);
        if (current != null && current != payload) {
            take(current);
        }
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public NotifyType notifyType() {
        return settings.notifyType();
    }

    @Override
    public boolean autoRegistersAllPawnsAsSources() {
        return settings.autoRegistersAllPawnsAsSources();
    }

    @Override
    public boolean wantsNewPawnNotification() {
        return settings.wantsNewPawnNotification();
    }

    // ---- what the level tells it ----

    @Override
    public void onNewListener(PerceptionListener listener) {
        if (!listenerContainer.contains(listener.component())) {
            listenerContainer.add(listener.component());
        }
        run(EsSenseNodes.OnListenerRegistered.class, List.of(), listener.component(), listener.body());
        requestImmediateUpdate();
    }

    @Override
    public void onListenerUpdate(PerceptionListener listener) {
        if (listener.hasSense(id) || listenerContainer.contains(listener.component())) {
            run(EsSenseNodes.OnListenerUpdated.class, List.of(), listener.component(), listener.body());
        }
    }

    @Override
    public void onListenerRemoved(PerceptionListener listener) {
        if (listenerContainer.remove(listener.component())) {
            run(EsSenseNodes.OnListenerUnregistered.class, List.of(), listener.component(), listener.body());
        }
    }

    @Override
    public void onNewPawn(Entity body) {
        run(EsSenseNodes.OnNewPawn.class, List.of(), null, body);
    }

    /** Something reported to it, for its next {@code On Update} — Unreal's {@code RegisterWrappedEvent}: a turn at once. */
    public void registerEvent(SenseEvent event) {
        unprocessed.add(event);
        requestImmediateUpdate();
    }

    @Override
    protected float update() {
        refresh();
        List<SenseEvent> events = List.copyOf(unprocessed);
        unprocessed.clear();
        lastEvents = events.size();
        turns++;
        EsSenseNodes.Run run = run(EsSenseNodes.OnUpdate.class, events, null, null);
        if (run == null) {
            // no On Update to run, or no graph at all: no turns until something asks — not a turn every tick for
            // nothing, as Unreal's unimplemented OnUpdate answers 0 (doc 50 §6.11 #4)
            return SUSPEND;
        }
        Float answer = run.answer();
        return answer == null ? 0f : Math.max(0f, answer);
    }

    @Nullable
    private EsSenseNodes.Run run(
            Class<?> entry, List<SenseEvent> events, @Nullable AIPerceptionComponent listener, @Nullable Entity body) {
        EsScriptRunner active = runner;
        if (active == null) {
            WarnOnce.warn(
                    "script-sense-unreadable-" + id,
                    "[es] the sense '%s' has no graph that can be read — it" + " perceives nothing",
                    id);
            return null;
        }
        List<NodeModel> entries = active.graph().entriesOf(entry);
        if (entries.isEmpty()) {
            return null;
        }
        EsSenseNodes.Run run = new EsSenseNodes.Run(this, events, listener, body);
        // ⚠️ in the level: a run with no world has every trace, overlap and report do nothing (P2 review H1)
        active.executeNow(ScriptContext.inLevel(system.level(), run), entries);
        return run;
    }

    // ---- what its graph does ----

    /**
     * <b>The bodies of its listeners</b> — Unreal's {@code GetAllListenerActors}: every body with a perception that has
     * this sense in its configs.
     */
    @ScriptCallable(pure = true)
    public List<Entity> getAllListenerActors() {
        List<Entity> bodies = new ArrayList<>(listenerContainer.size());
        for (AIPerceptionComponent listener : listenerContainer) {
            Entity body = listener.hostEntity();
            if (body != null) {
                bodies.add(body);
            }
        }
        return bodies;
    }

    /** <b>Its listeners</b> — Unreal's {@code GetAllListenerComponents}. */
    @ScriptCallable(pure = true)
    public List<AIPerceptionComponent> getAllListenerComponents() {
        return List.copyOf(listenerContainer);
    }

    /**
     * <b>Tells {@code listener} it perceived {@code source}</b> with this sense — or lost it — as a built-in sense tells
     * one; Unreal's Blueprint sense has no way to, which leaves it nothing to sense with (doc 50 §6.3). Only a listener
     * with this sense on hears it.
     *
     * @param listener           the perception told
     * @param source             what it perceived
     * @param strength           how strongly
     * @param stimulusLocation   where the thing perceived was
     * @param receiverLocation   where the listener was; the zero vector for its eyes
     * @param tag                what kind, for whoever is told to tell apart
     * @param successfullySensed perceived; off, lost
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void registerStimulus(
            @Nullable AIPerceptionComponent listener,
            @Nullable Entity source,
            @ScriptPin(defaultValue = "1") float strength,
            Vector3fc stimulusLocation,
            Vector3fc receiverLocation,
            String tag,
            @ScriptPin(defaultValue = "true") boolean successfullySensed) {
        PerceptionListener listening = listener == null || system == null ? null : system.listener(listener);
        if (listening == null || source == null || !listening.hasSense(id)) {
            return;
        }
        Vec3 at = new Vec3(stimulusLocation.x(), stimulusLocation.y(), stimulusLocation.z());
        Vec3 from = receiverLocation.lengthSquared() == 0f
                ? listening.location()
                : new Vec3(receiverLocation.x(), receiverLocation.y(), receiverLocation.z());
        system.registerStimulus(
                listening,
                source,
                successfullySensed
                        ? AIStimulus.sensed(this, strength, at, from, tag)
                        : AIStimulus.failed(this, at, from, tag));
    }

    @Override
    public String describe() {
        return id + ": " + listenerContainer.size() + " listeners, " + turns + " turns, " + lastEvents
                + " events at the last";
    }
}
