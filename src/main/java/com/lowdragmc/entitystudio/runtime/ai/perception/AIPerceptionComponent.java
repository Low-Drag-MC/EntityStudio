package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * What a body perceives (doc 50 §6) — Unreal's {@code UAIPerceptionComponent}: a list of senses, each with its own
 * dials ({@link AISenseConfig}), and what they have perceived of each body — the last stimulus of each sense
 * ({@link ActorPerceptionInfo}).
 *
 * <p>Its senses are its level's ({@link PerceptionSystem}), which runs them and hands this the stimuli; it has no tick
 * of its own, as Unreal's has none. Server only, as Unreal's: a client's copy perceives nothing.
 *
 * <p>Unreal's four notifications, as events and as Java delegates: {@link #ON_TARGET_PERCEPTION_UPDATED} for a body
 * whose perception changed — every stimulus of a sense that tells every one (hearing, damage), only gaining and losing
 * for one that tells of changes (sight, a sense asset set so); {@link #ON_TARGET_PERCEPTION_INFO_UPDATED} the same with
 * the body's number, told even for a body gone from the world; {@link #ON_PERCEPTION_UPDATED} once for all those of a
 * pass; {@link #ON_TARGET_PERCEPTION_FORGOTTEN} for a body forgotten ({@code perception.forgetStaleActors}, Forget
 * All).
 *
 * <p>Its body is the one its tree is on; its team is that body's ({@link Teams#teamOf} — the {@code ai_controller}
 * beside it, as Unreal's listener takes its owner's), asked each time it matters. The senses on are taken when it
 * starts listening — with a config at least, as Unreal's — and each time {@link #requestStimuliListenerUpdate} is
 * asked. Changing the {@code ai_controller}'s team asks it, so whatever decided affiliation decides it again; Unreal's
 * {@code AAIController::SetGenericTeamId} does not (a {@code @todo} there).
 */
@ScriptClass(category = "es_ai/es_perception")
public class AIPerceptionComponent extends ESComponent {

    public static final String TYPE = "ai_perception";

    /** A pass's perceived bodies — Unreal's {@code FPerceptionUpdatedDelegate}. */
    public record PerceptionUpdated(List<Entity> updatedActors) {}

    /** One body's perception changed — Unreal's {@code FActorPerceptionUpdatedDelegate}. */
    public record TargetPerceptionUpdated(Entity actor, AIStimulus stimulus) {}

    /** The same, numbered — Unreal's {@code FActorPerceptionInfoUpdatedDelegate}; the body may be gone. */
    public record TargetPerceptionInfoUpdated(int targetId, @Nullable Entity target, AIStimulus stimulus) {}

    /** A body forgotten — Unreal's {@code FActorPerceptionForgetUpdatedDelegate}. */
    public record TargetPerceptionForgotten(Entity actor) {}

    /** Perception Updated — Unreal's {@code OnPerceptionUpdated}: the bodies one pass of stimuli changed. */
    public static final ESEvent<AIPerceptionComponent, PerceptionUpdated> ON_PERCEPTION_UPDATED = ESEvent.builder(
                    "es:ai_perception/perception_updated",
                    "es.event.ai_perception.perception_updated",
                    AIPerceptionComponent.class,
                    PerceptionUpdated.class)
            .docs("es.event.ai_perception.perception_updated")
            .category("es.event.category.ai")
            .providedBy("es.event.provider.ai_perception")
            .side(ESEvent.Side.SERVER)
            .delegate(perception -> perception.perceptionUpdated)
            .locator(ESEventLocators.inTree(AIPerceptionComponent.class))
            .param(
                    "updatedActors",
                    KGTypeHandles.LIST,
                    "es.event.param.updated_actors",
                    PerceptionUpdated::updatedActors)
            .build();

    /**
     * Target Perception Updated — Unreal's {@code OnTargetPerceptionUpdated}: a body, and the stimulus its sense
     * keeps of it now. Successfully Sensed says whether it is perceived or lost.
     */
    public static final ESEvent<AIPerceptionComponent, TargetPerceptionUpdated> ON_TARGET_PERCEPTION_UPDATED =
            ESEvent.builder(
                            "es:ai_perception/target_perception_updated",
                            "es.event.ai_perception.target_perception_updated",
                            AIPerceptionComponent.class,
                            TargetPerceptionUpdated.class)
                    .docs("es.event.ai_perception.target_perception_updated")
                    .category("es.event.category.ai")
                    .providedBy("es.event.provider.ai_perception")
                    .side(ESEvent.Side.SERVER)
                    .delegate(perception -> perception.targetPerceptionUpdated)
                    .locator(ESEventLocators.inTree(AIPerceptionComponent.class))
                    .param("actor", Entity.class, "es.event.param.actor", TargetPerceptionUpdated::actor)
                    .param("stimulus", AIStimulus.class, "es.event.param.stimulus", TargetPerceptionUpdated::stimulus)
                    .build();

    /** Target Perception Info Updated — Unreal's {@code OnTargetPerceptionInfoUpdated}: told for a gone body too. */
    public static final ESEvent<AIPerceptionComponent, TargetPerceptionInfoUpdated> ON_TARGET_PERCEPTION_INFO_UPDATED =
            ESEvent.builder(
                            "es:ai_perception/target_perception_info_updated",
                            "es.event.ai_perception.target_perception_info_updated",
                            AIPerceptionComponent.class,
                            TargetPerceptionInfoUpdated.class)
                    .docs("es.event.ai_perception.target_perception_info_updated")
                    .category("es.event.category.ai")
                    .providedBy("es.event.provider.ai_perception")
                    .side(ESEvent.Side.SERVER)
                    .delegate(perception -> perception.targetPerceptionInfoUpdated)
                    .locator(ESEventLocators.inTree(AIPerceptionComponent.class))
                    .param("targetId", Integer.class, "es.event.param.target_id", TargetPerceptionInfoUpdated::targetId)
                    .param("target", Entity.class, "es.event.param.target", TargetPerceptionInfoUpdated::target)
                    .param(
                            "stimulus",
                            AIStimulus.class,
                            "es.event.param.stimulus",
                            TargetPerceptionInfoUpdated::stimulus)
                    .build();

    /** Target Perception Forgotten — Unreal's {@code OnTargetPerceptionForgotten}. */
    public static final ESEvent<AIPerceptionComponent, TargetPerceptionForgotten> ON_TARGET_PERCEPTION_FORGOTTEN =
            ESEvent.builder(
                            "es:ai_perception/target_perception_forgotten",
                            "es.event.ai_perception.target_perception_forgotten",
                            AIPerceptionComponent.class,
                            TargetPerceptionForgotten.class)
                    .docs("es.event.ai_perception.target_perception_forgotten")
                    .category("es.event.category.ai")
                    .providedBy("es.event.provider.ai_perception")
                    .side(ESEvent.Side.SERVER)
                    .delegate(perception -> perception.targetPerceptionForgotten)
                    .locator(ESEventLocators.inTree(AIPerceptionComponent.class))
                    .param("actor", Entity.class, "es.event.param.actor", TargetPerceptionForgotten::actor)
                    .build();

    /** Its senses and their dials — Unreal's {@code SensesConfig}. One of each kind; a second is the first replaced. */
    @Configurable(name = "es.ai_perception.senses", tips = "es.ai_perception.senses.tips")
    @ConfigList(configuratorMethod = "senseRow", addDefaultMethod = "newSense")
    private final List<AISenseConfig> senses = new ArrayList<>();

    /**
     * The sense whose last place of a body is taken over the others' while it perceives the body — Unreal's
     * {@code DominantSense}; none, the youngest stimulus. Read by {@link #getPerceivedActorLocation}.
     */
    @Configurable(name = "es.ai_perception.dominant_sense", tips = "es.ai_perception.dominant_sense.tips")
    private SenseName dominantSense = SenseName.NONE;

    private final transient MulticastDelegate<PerceptionUpdated> perceptionUpdated = new MulticastDelegate<>();
    private final transient MulticastDelegate<TargetPerceptionUpdated> targetPerceptionUpdated =
            new MulticastDelegate<>();
    private final transient MulticastDelegate<TargetPerceptionInfoUpdated> targetPerceptionInfoUpdated =
            new MulticastDelegate<>();
    private final transient MulticastDelegate<TargetPerceptionForgotten> targetPerceptionForgotten =
            new MulticastDelegate<>();

    /** By body — Unreal's {@code PerceptualData}. Identity: a body is itself. */
    private final transient Map<Entity, ActorPerceptionInfo> perceptualData = new IdentityHashMap<>();

    private final transient List<Sourced> stimuliToProcess = new ArrayList<>();
    /** The senses it has on — Unreal's {@code PerceptionFilter}. */
    private final transient Set<String> enabled = new HashSet<>();

    @Nullable
    private transient PerceptionSystem system;

    private record Sourced(Entity source, AIStimulus stimulus) {}

    @Override
    public String type() {
        return TYPE;
    }

    /** Not as it is switched on: a listener costs its level every tick, one whose body does not tick yet too. */
    @Override
    public void onBeginPlay() {
        startListening(false);
    }

    @Override
    public void onDisable() {
        cleanUp();
    }

    @Override
    public void onDestroy() {
        cleanUp();
    }

    // ---- who it is ----

    /** Its body's team ({@link Teams#teamOf}). */
    public GameplayTag team() {
        return Teams.teamOf(hostEntity());
    }

    /** The library its tree resolves assets in — where a sense asset its configs name is found. */
    ESAssets library() {
        return assets();
    }

    /** Its configs, as the Inspector holds them. */
    public List<AISenseConfig> senseConfigs() {
        return senses;
    }

    /** Its config of {@code sense}, or null. */
    @Nullable
    public AISenseConfig senseConfig(String sense) {
        for (AISenseConfig config : senses) {
            if (config.senseId().equals(sense)) {
                return config;
            }
        }
        return null;
    }

    /** The senses it has on. */
    public Set<String> enabledSenses() {
        return Set.copyOf(enabled);
    }

    /**
     * Gives it {@code config} — Unreal's {@code ConfigureSense}: the config of that sense it had is replaced, or
     * this one added; listening, the sense is made, turned on as the config says, and told.
     */
    public void configureSense(AISenseConfig config) {
        boolean replaced = false;
        for (int i = 0; i < senses.size(); i++) {
            if (senses.get(i).senseId().equals(config.senseId())) {
                senses.set(i, config);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            senses.add(config);
        }
        if (system != null) {
            if (!replaced && config.startsEnabled) {
                enabled.add(config.senseId());
            }
            system.updateListener(this);
            system.onListenerConfigUpdated(this, config.senseId());
        }
    }

    // ---- listening ----

    /**
     * Starts listening in its body's level — Unreal's {@code OnRegister}: the senses its configs name, on as they say;
     * with no config, not at all, as there, unless {@code anyway} — a listener with no senses is one nobody's team
     * change reaches.
     */
    private void startListening(boolean anyway) {
        Entity body = hostEntity();
        if (system != null
                || body == null
                || !(body.level() instanceof ServerLevel server)
                || senses.isEmpty() && !anyway) {
            return;
        }
        enabled.clear();
        for (AISenseConfig config : senses) {
            // a declared sense, or a sense asset named — not a config of a sense nothing declares any more
            if (config.startsEnabled
                    && !(config instanceof AISenseConfigs.Unknown)
                    && !config.senseId().isBlank()) {
                enabled.add(config.senseId());
            }
        }
        system = PerceptionSystem.of(server);
        system.updateListener(this);
    }

    /** Stops listening — Unreal's {@code CleanUp}: everything forgotten, and the level told. */
    private void cleanUp() {
        if (system == null) {
            return;
        }
        forgetAll();
        system.unregisterListener(this);
        system = null;
        stimuliToProcess.clear();
    }

    // ---- stimuli (the level's perception calls these) ----

    /** A stimulus of {@code source} — Unreal's {@code RegisterStimulus}: it expires at its sense's max age here. */
    void registerStimulus(Entity source, AIStimulus stimulus) {
        AISenseConfig config = senseConfig(stimulus.sense());
        float expiration = config == null ? AIStimulus.NEVER_HAPPENED : config.expirationAge();
        stimuliToProcess.add(new Sourced(source, stimulus.withExpirationAge(expiration)));
    }

    boolean hasStimuliToProcess() {
        return !stimuliToProcess.isEmpty();
    }

    /**
     * Stores the stimuli waiting, and tells — Unreal's {@code ProcessStimuli}, step for step: a lost stimulus of a body
     * it does not know is nothing; a body it first perceives gets an entry, hostile or friendly as it is then; a sensed
     * stimulus replaces the stored one if it is younger or stronger; a lost one marks the stored one no longer sensed,
     * age 0; one that expired is let be — and with forgetting on, a body no sense perceives any more is forgotten. A
     * body whose perception changed is told, every stimulus for an event sense, gaining and losing only for sight.
     */
    void processStimuli() {
        if (stimuliToProcess.isEmpty()) {
            return;
        }
        List<Sourced> processing = new ArrayList<>(stimuliToProcess);
        stimuliToProcess.clear();
        List<Entity> updated = new ArrayList<>();
        List<Entity> toForget = new ArrayList<>();
        List<Entity> toRemove = new ArrayList<>();
        boolean forgetStale = ESServerConfig.perceptionForgetStaleActors();
        for (Sourced sourced : processing) {
            Entity source = sourced.source();
            AIStimulus incoming = sourced.stimulus();
            ActorPerceptionInfo info = perceptualData.get(source);
            if (info == null) {
                if (!incoming.successfullySensed() || source.isRemoved()) {
                    continue;
                }
                info = new ActorPerceptionInfo(source);
                info.dominantSense = dominantSense.isBlank() ? null : dominantSense.id();
                Entity body = hostEntity();
                TeamAttitude attitude = Teams.attitude(body, source);
                info.hostile = attitude == TeamAttitude.HOSTILE;
                info.friendly = !info.hostile && attitude == TeamAttitude.FRIENDLY;
                perceptualData.put(source, info);
            }
            AIStimulus store = info.lastSensed.get(incoming.sense());
            boolean storeSensed = store != null && store.successfullySensed();
            boolean changed = !incoming.onlyOnChange() || incoming.successfullySensed() != storeSensed;
            if (incoming.successfullySensed()) {
                if (store == null
                        || incoming.effectiveAge() <= store.effectiveAge()
                        || store.strength() < incoming.strength()) {
                    store = incoming;
                }
            } else if (store != null && !store.expired()) {
                if (changed) {
                    store = store.noLongerSensed().withAge(0f);
                }
            } else if (store != null) {
                if (forgetStale && !info.hasAnyCurrentStimulus()) {
                    toForget.add(source);
                }
            }
            if (store != null) {
                info.lastSensed.put(incoming.sense(), store);
            }
            if (changed && store != null) {
                if (source.isRemoved()) {
                    toRemove.add(source);
                } else {
                    if (!updated.contains(source)) {
                        updated.add(source);
                    }
                    targetPerceptionUpdated.broadcast(new TargetPerceptionUpdated(source, store));
                }
                targetPerceptionInfoUpdated.broadcast(
                        new TargetPerceptionInfoUpdated(source.getId(), info.target(), store));
            }
        }
        if (!updated.isEmpty()) {
            AIControllerComponent controller =
                    owner() == null ? null : owner().getComponentInParent(AIControllerComponent.class);
            if (controller != null) {
                controller.actorsPerceptionUpdated(List.copyOf(updated));
            }
            perceptionUpdated.broadcast(new PerceptionUpdated(List.copyOf(updated)));
        }
        for (Entity forget : toForget) {
            forgetActor(forget);
        }
        for (Entity remove : toRemove) {
            perceptualData.remove(remove);
        }
    }

    /**
     * Ages every stimulus by {@code seconds} — Unreal's {@code AgeStimuli}: one that has just passed its
     * expiration age, and was perceived — or is of a sense that tells only of changes — is marked expired where it is
     * kept, and queued again so that an event sense tells it as no longer sensed. A body gone from the world is let go of
     * first — Unreal's {@code RemoveDeadData}. Whether any expired.
     */
    boolean ageStimuli(float seconds) {
        boolean expired = false;
        for (Iterator<ActorPerceptionInfo> it = perceptualData.values().iterator(); it.hasNext(); ) {
            ActorPerceptionInfo info = it.next();
            if (info.target() == null) {
                // gone from the world: let go of, saying nothing — Unreal's RemoveDeadData, which its getters ask for
                it.remove();
                continue;
            }
            for (Map.Entry<String, AIStimulus> entry : info.lastSensed.entrySet()) {
                AIStimulus aged = entry.getValue().aged(seconds);
                if (!aged.beforeExpiry() && (aged.isActive() || aged.onlyOnChange()) && !aged.expired()) {
                    aged = aged.markedExpired();
                    registerStimulus(info.rawTarget(), aged);
                    expired = true;
                }
                entry.setValue(aged);
            }
        }
        return expired;
    }

    /** Forgets {@code actor} — Unreal's {@code ForgetActor}: the senses that want to know are told, and so is a script. */
    public void forgetActor(Entity actor) {
        if (perceptualData.isEmpty()) {
            return;
        }
        if (system != null) {
            system.onListenerForgetsActor(this, actor);
        }
        if (perceptualData.remove(actor) != null) {
            targetPerceptionForgotten.broadcast(new TargetPerceptionForgotten(actor));
        }
    }

    /** What it knows of {@code actor}, or null — Unreal's {@code GetActorInfo}. */
    @Nullable
    public ActorPerceptionInfo actorInfo(Entity actor) {
        return perceptualData.get(actor);
    }

    /** Everything it knows, by body — for a debugger; read, do not keep. */
    public Map<Entity, ActorPerceptionInfo> perceptualData() {
        return Collections.unmodifiableMap(perceptualData);
    }

    // ---- delegates ----

    public MulticastDelegate<PerceptionUpdated> onPerceptionUpdated() {
        return perceptionUpdated;
    }

    public MulticastDelegate<TargetPerceptionUpdated> onTargetPerceptionUpdated() {
        return targetPerceptionUpdated;
    }

    public MulticastDelegate<TargetPerceptionInfoUpdated> onTargetPerceptionInfoUpdated() {
        return targetPerceptionInfoUpdated;
    }

    public MulticastDelegate<TargetPerceptionForgotten> onTargetPerceptionForgotten() {
        return targetPerceptionForgotten;
    }

    // ---- Unreal's Blueprint face ----

    /**
     * Takes its senses on again, and has its affiliation decided again: what sight checks whom against is decided when
     * the two first meet, and this is how a changed team reaches it — and whoever has met it. Not listening — it had no
     * config when it started — it starts now.
     *
     * @implNote Unreal's {@code RequestStimuliListenerUpdate}; one not listening starts as Unreal's
     *           {@code UpdateListener} takes a new listener on.
     */
    @ScriptCallable(name = "requestStimuliListenerUpdate", side = ScriptSide.AUTHORITY_ONLY)
    public void requestStimuliListenerUpdate() {
        if (system != null) {
            system.updateListener(this);
        } else if (hasBegunPlay()) {
            // not listening — no senses when it was switched on: Unreal's UpdateListener takes it on now
            startListening(true);
        }
    }

    /**
     * Forgets every body, each told as forgotten.
     *
     * @implNote Unreal's {@code ForgetAll}.
     */
    @ScriptCallable(name = "forgetAll", side = ScriptSide.AUTHORITY_ONLY)
    public void forgetAll() {
        if (perceptualData.isEmpty()) {
            return;
        }
        if (system != null) {
            system.onListenerForgetsAll(this);
        }
        List<Entity> forgotten = new ArrayList<>();
        for (ActorPerceptionInfo info : perceptualData.values()) {
            if (info.target() != null) {
                forgotten.add(info.target());
            }
        }
        perceptualData.clear();
        for (Entity actor : forgotten) {
            targetPerceptionForgotten.broadcast(new TargetPerceptionForgotten(actor));
        }
    }

    /**
     * The hostile bodies it perceives or remembers.
     *
     * @implNote Unreal's {@code GetPerceivedHostileActors}.
     */
    @ScriptCallable(name = "getPerceivedHostileActors", pure = true)
    public List<Entity> getPerceivedHostileActors() {
        return filtered(info -> info.hostile && info.hasAnyKnownStimulus());
    }

    /**
     * The hostile bodies one sense perceives or remembers.
     *
     * @param sense the sense that perceives or remembers them
     * @implNote Unreal's {@code GetPerceivedHostileActorsBySense}.
     */
    @ScriptCallable(name = "getPerceivedHostileActorsBySense", pure = true)
    public List<Entity> getPerceivedHostileActorsBySense(@ScriptPin(kind = "ai_sense") String sense) {
        return filtered(info -> info.hostile && info.hasKnownStimulusOfSense(sense));
    }

    /**
     * The bodies it perceives now: by {@code sense}, or by any when it is blank.
     *
     * @param sense the sense that perceives them; blank for any
     * @implNote Unreal's {@code GetCurrentlyPerceivedActors}.
     */
    @ScriptCallable(name = "getCurrentlyPerceivedActors", pure = true)
    public List<Entity> getCurrentlyPerceivedActors(@ScriptPin(kind = "ai_sense") String sense) {
        boolean any = sense == null || sense.isBlank();
        return filtered(info -> any ? info.hasAnyCurrentStimulus() : info.isSenseActive(sense));
    }

    /**
     * The bodies it perceives now or remembers: by {@code sense}, or by any when it is blank.
     *
     * @param sense the sense that perceives or remembers them; blank for any
     * @implNote Unreal's {@code GetKnownPerceivedActors}.
     */
    @ScriptCallable(name = "getKnownPerceivedActors", pure = true)
    public List<Entity> getKnownPerceivedActors(@ScriptPin(kind = "ai_sense") String sense) {
        boolean any = sense == null || sense.isBlank();
        return filtered(info -> any ? info.hasAnyKnownStimulus() : info.hasKnownStimulusOfSense(sense));
    }

    /**
     * What it knows of {@code actor}: the last stimulus of each sense that perceived it, and whether it was hostile or
     * friendly; a body it knows nothing of has no target and no stimuli.
     *
     * @param actor the body asked about
     * @implNote Unreal's {@code GetActorsPerception}, which answers false for a body it knows nothing of.
     */
    @ScriptCallable(name = "getActorsPerception", pure = true)
    public ActorPerception getActorsPerception(@Nullable Entity actor) {
        ActorPerceptionInfo info = actor == null || actor.isRemoved() ? null : perceptualData.get(actor);
        return info == null ? new ActorPerception(null, List.of(), false, false) : info.snapshot();
    }

    /**
     * Where a body was last perceived, and whether it ever was.
     *
     * @param location where; zero when it never was
     * @param known    whether it was
     */
    @ScriptStruct
    public record PerceivedLocation(@ScriptProperty Vector3d location, @ScriptProperty boolean known) {}

    /**
     * Where {@code actor} was last perceived: the youngest stimulus, a sensed one before one that was not, and the
     * dominant sense's before all while it senses the body.
     *
     * @param actor the body asked about
     * @implNote Unreal's {@code GetActorLocation} of its perception, C++ only there.
     */
    @ScriptCallable(
            name = "getPerceivedActorLocation",
            pure = true,
            keywords = {"last known", "where", "dominant"})
    @ScriptPin(split = true)
    public PerceivedLocation getPerceivedActorLocation(@Nullable Entity actor) {
        ActorPerceptionInfo info = actor == null || actor.isRemoved() ? null : perceptualData.get(actor);
        Vec3 at = info == null ? null : info.lastStimulusLocation();
        return at == null
                ? new PerceivedLocation(new Vector3d(), false)
                : new PerceivedLocation(new Vector3d(at.x, at.y, at.z), true);
    }

    /**
     * Turns {@code sense} on or off: only a sense it has a config of.
     *
     * @param sense  the sense
     * @param enable on, or off
     * @implNote Unreal's {@code SetSenseEnabled}.
     */
    @ScriptCallable(name = "setSenseEnabled", side = ScriptSide.AUTHORITY_ONLY)
    public void setSenseEnabled(@ScriptPin(kind = "ai_sense") String sense, boolean enable) {
        if (senseConfig(sense) == null || enabled.contains(sense) == enable) {
            return;
        }
        if (enable) {
            enabled.add(sense);
        } else {
            enabled.remove(sense);
        }
        requestStimuliListenerUpdate();
    }

    /**
     * Whether it has {@code sense} on: false for a sense it has no config of.
     *
     * @param sense the sense
     * @implNote Unreal's {@code IsSenseEnabled}.
     */
    @ScriptCallable(name = "isSenseEnabled", pure = true)
    public boolean isSenseEnabled(@ScriptPin(kind = "ai_sense") String sense) {
        return senseConfig(sense) != null && enabled.contains(sense);
    }

    /**
     * The dominant sense, blank for none.
     *
     * @implNote Unreal's {@code GetDominantSense}, C++ only there.
     */
    @ScriptCallable(name = "getDominantSense", pure = true)
    public String getDominantSense() {
        return dominantSense.id();
    }

    /**
     * Sets the dominant sense: everything it knows takes it at once.
     *
     * @param sense the sense whose last place of a body is taken over the others'; blank for none
     * @implNote Unreal's {@code SetDominantSense}.
     */
    @ScriptCallable(name = "setDominantSense", side = ScriptSide.AUTHORITY_ONLY)
    public void setDominantSense(@ScriptPin(kind = "ai_sense") String sense) {
        dominantSense = SenseName.of(sense);
        for (ActorPerceptionInfo info : perceptualData.values()) {
            info.dominantSense = dominantSense.isBlank() ? null : dominantSense.id();
        }
    }

    private List<Entity> filtered(Predicate<ActorPerceptionInfo> wanted) {
        List<Entity> found = new ArrayList<>();
        for (ActorPerceptionInfo info : new ArrayList<>(perceptualData.values())) {
            Entity target = info.target();
            if (target != null && wanted.test(info)) {
                found.add(target);
            }
        }
        return found;
    }

    // ---- the Inspector's list ----

    private Configurator senseRow(Supplier<AISenseConfig> getter, Consumer<AISenseConfig> setter) {
        return SenseConfigRows.row(getter, setter);
    }

    private AISenseConfig newSense() {
        Set<String> had = new HashSet<>();
        for (AISenseConfig config : senses) {
            had.add(config.configType());
        }
        for (String id : AISenses.configTypes()) {
            if (!had.contains(id)) {
                return AISenses.createConfig(id);
            }
        }
        return AISenses.createConfig(AISenses.SIGHT);
    }

    /** A body's perception, or null — the first running {@code ai_perception} in its trees. */
    @Nullable
    public static AIPerceptionComponent of(@Nullable Entity body) {
        return body == null ? null : ESEntityRuntime.find(body, AIPerceptionComponent.class);
    }
}
