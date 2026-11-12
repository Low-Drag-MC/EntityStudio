package com.lowdragmc.entitystudio.runtime.ai.perception;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A level's perception</b> (doc 50 §6) — Unreal's {@code UAIPerceptionSystem} ({@code AIPerceptionSystem.cpp}): the
 * senses, made as the first listener or source needs each; the listeners ({@code ai_perception}); the sources each
 * sense looks at; and the stimuli waiting to be delivered. Server only, as Unreal's: a client has none, and asking one
 * for a level that is not a server's is asking for nothing.
 *
 * <h2>A tick, Unreal's order ({@code AIPerceptionSystem.cpp:160-241})</h2>
 *
 * <ol>
 *   <li>sources asked for since the last tick take effect — a source registered now is looked at next tick, as there;</li>
 *   <li>every {@link #AGING_RATE} seconds, every listener's stimuli age by that much and what expires is told;</li>
 *   <li>each sense's wait shortens by the tick; if any is due, every listener's eyes are taken and the due senses run;</li>
 *   <li>stimuli whose delivery time has passed — strictly — reach their listeners;</li>
 *   <li>each listener with stimuli waiting processes them: stores, tells, forgets.</li>
 * </ol>
 *
 * <p>No time budget here: sight keeps its own ({@code perception.sightTracesPerTick}, {@code sightBudgetMicros}).
 */
public final class PerceptionSystem {

    private static final Map<Level, PerceptionSystem> SYSTEMS = new ConcurrentHashMap<>();

    /** Seconds between agings — Unreal's {@code PerceptionAgingRate}, 0.3. */
    public static final float AGING_RATE = 0.3f;
    /** A server tick, seconds. */
    public static final float TICK_SECONDS = 0.05f;
    /** Ticks {@link #averageTickNanos} is over: the hundred the server keeps its own tick times for. */
    public static final int TIMED_TICKS = 100;

    private final ServerLevel level;
    private final Map<AIPerceptionComponent, PerceptionListener> listeners = new LinkedHashMap<>();
    private final Map<String, AISense> senses = new LinkedHashMap<>();
    /**
     * Which senses each body was made a source of — Unreal's {@code RegisteredStimuliSources}, but for the bodies a
     * sense does not take of itself: a pawn is a source of a sense that takes every pawn by being one
     * ({@link #isSource}), and is kept here only once taken out of it ({@link #withdrawn}). So this holds the few bodies
     * a {@code perception_stimuli_source} names, not every mob that ever came by (perception review M1, L5).
     */
    private final Map<Entity, Set<String>> sources = new HashMap<>();
    /** The pawns taken out of a sense that takes every pawn — Unreal's {@code UnregisterSource} of an auto-registered pawn. */
    private final Map<Entity, Set<String>> withdrawn = new HashMap<>();

    private final List<PendingSource> toRegister = new ArrayList<>();
    private final List<Delayed> delayed = new ArrayList<>();
    /** The pawns come in since the last tick, for the senses that want to know — see {@link #onNewPawn}. */
    private final List<Entity> newPawns = new ArrayList<>();
    /**
     * ⚠️ A double, as Unreal's {@code CurrentTime}: a float's step passes the tick's 0.05 s at 2^20 s, twelve days of a
     * level's uptime, and the clock stops — nothing delivered, nothing aged (perception review H1).
     */
    private double time;

    private double nextAging = AGING_RATE;
    private int nextListenerId;
    private final long[] tickNanos = new long[TIMED_TICKS];
    private int nextTimed;
    /** How many of {@link #tickNanos} hold a tick — all of them once it has run a hundred. */
    private int timedTicks;

    /** A body to make a source of a sense next tick; {@code fresh} for a pawn new to the level. */
    private record PendingSource(Entity source, String sense, boolean fresh) {}

    private record Delayed(double deliverAt, PerceptionListener listener, Entity source, AIStimulus stimulus) {}

    private PerceptionSystem(ServerLevel level) {
        this.level = level;
    }

    /** {@code level}'s perception, made the first time it is asked for. */
    public static PerceptionSystem of(ServerLevel level) {
        return SYSTEMS.computeIfAbsent(level, any -> new PerceptionSystem(level));
    }

    /** {@code level}'s perception if it has one; never on a client. */
    @Nullable
    public static PerceptionSystem existing(@Nullable Level level) {
        return level instanceof ServerLevel ? SYSTEMS.get(level) : null;
    }

    /** {@code level} went away, and its perception with it. */
    public static void unload(Level level) {
        SYSTEMS.remove(level);
    }

    public static void unloadAll() {
        SYSTEMS.clear();
    }

    public ServerLevel level() {
        return level;
    }

    // ---- senses ----

    /**
     * The level's instance of {@code id}, made the first time — Unreal's {@code RegisterSenseClass}. A sense that every
     * pawn is a source of has them all from the start ({@link #isSource}), and is told of each already in the level on
     * its first tick, as Unreal's {@code RegisterAllPawnsAsSourcesForSense} — a sense that keeps its own list of sources
     * needs them (perception re-review M1). Null when nothing declares {@code id}.
     */
    @Nullable
    public AISense sense(String id) {
        AISense sense = senses.get(id);
        if (sense != null) {
            return sense;
        }
        sense = AISenses.createSense(id);
        if (sense != null) {
            adopt(sense);
        }
        return sense;
    }

    /** Puts a sense just made in the level — bound, kept, and told of every pawn here when it takes every pawn. */
    private void adopt(AISense sense) {
        sense.bind(this);
        senses.put(sense.id(), sense);
        if (sense.autoRegistersAllPawnsAsSources()) {
            for (Entity entity : level.getAllEntities()) {
                if (isPawn(entity)) {
                    toRegister.add(new PendingSource(entity, sense.id(), true));
                }
            }
        }
    }

    /**
     * The level's sense {@code config} configures, made the first time — a declared one by its id; a sense asset
     * ({@link ScriptSenseConfig}) from the library of the tree that names it. Null when it names nothing there is.
     */
    @Nullable
    AISense sense(AISenseConfig config, AIPerceptionComponent named) {
        String id = config.senseId();
        if (id.isBlank() || AISenses.contains(id)) {
            return id.isBlank() ? null : sense(id);
        }
        AISense made = senses.get(id);
        if (made != null || !(config instanceof ScriptSenseConfig)) {
            return made;
        }
        ScriptSense asset = ScriptSense.of(id, named.library());
        if (asset == null) {
            return null;
        }
        adopt(asset);
        // ⚠️ every listener already here with it on is one of its listeners: the asset came after them — saved later,
        // or found first in another tree's library — and a sense told only of listeners still to come would never
        // know them (perception P2 review M1)
        for (PerceptionListener listener : List.copyOf(listeners.values())) {
            if (listener.hasSense(id)) {
                asset.onNewListener(listener);
            }
        }
        return asset;
    }

    /** The level's instance of {@code id} if one was made — an event for a sense nobody has is dropped, as Unreal's. */
    @Nullable
    public AISense existingSense(String id) {
        return senses.get(id);
    }

    @Nullable
    public <T extends AISense> T existingSense(String id, Class<T> type) {
        AISense sense = senses.get(id);
        return type.isInstance(sense) ? type.cast(sense) : null;
    }

    /**
     * The senses made, as they are now. ⚠️ A copy, as every loop over them here walks one: a sense written as a graph
     * runs its entries inside these loops, and one that names an asset not made yet makes it (P2 review L1).
     */
    public Collection<AISense> senses() {
        return List.copyOf(senses.values());
    }

    // ---- listeners ----

    /**
     * <b>Takes {@code component} as a listener, or takes its changes</b> — Unreal's {@code UpdateListener}: a new one is
     * numbered and its eyes taken, and the senses it has are told; one already here takes its senses on again, and every
     * sense is told — sight decides again whom it may see and who may see it.
     */
    void updateListener(AIPerceptionComponent component) {
        for (AISenseConfig config : component.senseConfigs()) {
            sense(config, component);
        }
        PerceptionListener listener = listeners.get(component);
        if (listener == null) {
            listener = new PerceptionListener(component, nextListenerId++);
            listeners.put(component, listener);
            listener.updateProperties();
            listener.cacheLocation();
            for (AISense sense : senses()) {
                if (listener.hasSense(sense.id())) {
                    sense.onNewListener(listener);
                }
            }
        } else {
            listener.updateProperties();
            for (AISense sense : senses()) {
                sense.onListenerUpdate(listener);
            }
        }
    }

    /** {@code component}'s config of {@code sense} changed — Unreal's {@code OnListenerConfigUpdated}. */
    void onListenerConfigUpdated(AIPerceptionComponent component, String senseId) {
        PerceptionListener listener = listeners.get(component);
        AISense sense = sense(senseId);
        if (listener != null && sense != null) {
            sense.onListenerConfigUpdated(listener);
        }
    }

    /** {@code component} listens no more — Unreal's {@code UnregisterListener}. */
    void unregisterListener(AIPerceptionComponent component) {
        PerceptionListener listener = listeners.remove(component);
        if (listener != null) {
            for (AISense sense : senses()) {
                sense.onListenerRemoved(listener);
            }
            delayed.removeIf(waiting -> waiting.listener() == listener);
        }
    }

    void onListenerForgetsActor(AIPerceptionComponent component, Entity target) {
        PerceptionListener listener = listeners.get(component);
        if (listener == null) {
            return;
        }
        for (AISense sense : senses()) {
            if (sense.needsForgettingNotification()) {
                sense.onListenerForgetsActor(listener, target);
            }
        }
    }

    void onListenerForgetsAll(AIPerceptionComponent component) {
        PerceptionListener listener = listeners.get(component);
        if (listener == null) {
            return;
        }
        for (AISense sense : senses()) {
            if (sense.needsForgettingNotification()) {
                sense.onListenerForgetsAll(listener);
            }
        }
    }

    @Nullable
    public PerceptionListener listener(AIPerceptionComponent component) {
        return listeners.get(component);
    }

    public Collection<PerceptionListener> listeners() {
        return listeners.values();
    }

    // ---- sources ----

    /**
     * <b>{@code source} is a source of {@code sense}</b> from the next tick, as Unreal's {@code RegisterSource} defers to
     * its {@code SourcesToRegister}.
     */
    public void registerSource(Entity source, String sense) {
        toRegister.add(new PendingSource(source, sense, false));
    }

    /**
     * {@code source} is a source of {@code sense} no more, at once: a pawn is taken out of a sense that takes every pawn
     * until it is registered for it again.
     */
    public void unregisterSource(Entity source, String sense) {
        toRegister.removeIf(
                pending -> pending.source() == source && pending.sense().equals(sense));
        boolean was = isSource(source, sense);
        remove(sources, source, sense);
        if (isPawn(source) && takesEveryPawn(sense)) {
            withdrawn.computeIfAbsent(source, any -> new HashSet<>()).add(sense);
        }
        AISense instance = senses.get(sense);
        if (was && instance != null) {
            instance.unregisterSource(source);
        }
    }

    /**
     * <b>{@code source} is gone from the level</b> — removed, not just untracked: nothing kept of it, and every sense that
     * had it told, as {@link #unregisterSource} does, so sight loses it where it was.
     */
    public void forgetSource(Entity source) {
        toRegister.removeIf(pending -> pending.source() == source);
        Set<String> made = sources.remove(source);
        withdrawn.remove(source);
        for (AISense sense : senses()) {
            if (made != null && made.contains(sense.id()) || isPawn(source) && sense.autoRegistersAllPawnsAsSources()) {
                sense.unregisterSource(source);
            }
        }
    }

    /** Whether {@code source} is a source of {@code sense} now. */
    public boolean isSource(Entity source, String sense) {
        if (isPawn(source) && takesEveryPawn(sense)) {
            Set<String> out = withdrawn.get(source);
            if (out == null || !out.contains(sense)) {
                return true;
            }
        }
        Set<String> of = sources.get(source);
        return of != null && of.contains(sense);
    }

    private boolean takesEveryPawn(String sense) {
        AISense instance = senses.get(sense);
        return instance != null && instance.autoRegistersAllPawnsAsSources();
    }

    /** Takes {@code sense} out of {@code source}'s set in {@code from}: whether it was there. */
    private static boolean remove(Map<Entity, Set<String>> from, Entity source, String sense) {
        Set<String> of = from.get(source);
        boolean removed = of != null && of.remove(sense);
        if (of != null && of.isEmpty()) {
            from.remove(source);
        }
        return removed;
    }

    private void performSourceRegistration() {
        if (toRegister.isEmpty()) {
            return;
        }
        List<PendingSource> pending = new ArrayList<>(toRegister);
        toRegister.clear();
        for (PendingSource each : pending) {
            Entity source = each.source();
            if (source.isRemoved() || source.level() != level) {
                continue;
            }
            AISense sense = sense(each.sense());
            if (sense == null) {
                continue;
            }
            // a pawn of a sense that takes every pawn is one already, unless taken out: the sense is told of it when it
            // is put back, and when it is new to the level, so it is paired at once
            boolean added = isPawn(source) && sense.autoRegistersAllPawnsAsSources()
                    ? remove(withdrawn, source, each.sense())
                    : sources.computeIfAbsent(source, any -> new HashSet<>()).add(each.sense());
            if (added || each.fresh()) {
                sense.registerSource(source);
            }
        }
    }

    /** Lets go of the bodies removed since — the order an unloading chunk ends its entities in has no event of its own. */
    private void pruneSources() {
        for (Entity source : new ArrayList<>(sources.keySet())) {
            if (source.isRemoved()) {
                forgetSource(source);
            }
        }
        withdrawn.keySet().removeIf(Entity::isRemoved);
    }

    /**
     * <b>A body came into the level</b> — Unreal's {@code OnNewPawn}: senses that want to know are told, and senses
     * every body is a source of take it — both at the next tick. A body is a living one, as Unreal's pawn: what a player
     * or a mob is; an armour stand is not one, and anything else is a source only where its
     * {@code perception_stimuli_source} says.
     *
     * <p>⚠️ Told a tick on, not here: this is the join event, before the body's chunk may be ready — NeoForge's own
     * warning is that touching the world here can deadlock chunk loading — and a sense written as a graph may do
     * anything with the world in its {@code On New Pawn} (P2 cleanup review B1). A body whose join was cancelled after
     * this, or that is gone by then, is not told of.
     */
    void onNewPawn(Entity body) {
        if (!isPawn(body)) {
            return;
        }
        newPawns.add(body);
        for (AISense sense : senses()) {
            if (sense.autoRegistersAllPawnsAsSources()) {
                toRegister.add(new PendingSource(body, sense.id(), true));
            }
        }
    }

    private void tellNewPawns() {
        if (newPawns.isEmpty()) {
            return;
        }
        List<Entity> came = new ArrayList<>(newPawns);
        newPawns.clear();
        for (Entity body : came) {
            if (body.isRemoved() || body.level() != level) {
                continue;
            }
            for (AISense sense : senses()) {
                if (sense.wantsNewPawnNotification()) {
                    sense.onNewPawn(body);
                }
            }
        }
    }

    /** Whether {@code entity} is what Unreal calls a pawn here: a living body that is not an armour stand. */
    public static boolean isPawn(Entity entity) {
        return entity instanceof LivingEntity && !(entity instanceof ArmorStand);
    }

    // ---- stimuli ----

    /** {@code stimulus} of {@code source} reaches {@code listener} now. */
    public void registerStimulus(PerceptionListener listener, Entity source, AIStimulus stimulus) {
        listener.component().registerStimulus(source, stimulus);
    }

    /**
     * {@code stimulus} of {@code source} reaches {@code listener} once {@code delay} seconds have passed — strictly, so a
     * delay of 0 arrives at the next tick's delivery, as Unreal's {@code DeliverDelayedStimuli} ({@code :511}).
     */
    public void registerDelayedStimulus(PerceptionListener listener, float delay, Entity source, AIStimulus stimulus) {
        delayed.add(new Delayed(time + delay, listener, source, stimulus));
    }

    private boolean deliverDelayedStimuli() {
        boolean delivered = false;
        // ⚠️ kept in place rather than removed one by one: a hundred noises a tick heard by fifty is hundreds here
        int kept = 0;
        for (int i = 0; i < delayed.size(); i++) {
            Delayed waiting = delayed.get(i);
            if (waiting.deliverAt() < time) {
                if (listeners.get(waiting.listener().component()) == waiting.listener()) {
                    registerStimulus(waiting.listener(), waiting.source(), waiting.stimulus());
                    delivered = true;
                }
            } else {
                delayed.set(kept++, waiting);
            }
        }
        delayed.subList(kept, delayed.size()).clear();
        return delivered;
    }

    // ---- the tick ----

    /** Runs a server tick of perception, timed. */
    public void tick() {
        long start = System.nanoTime();
        run();
        tickNanos[nextTimed] = System.nanoTime() - start;
        nextTimed = (nextTimed + 1) % TIMED_TICKS;
        timedTicks = Math.min(timedTicks + 1, TIMED_TICKS);
    }

    /**
     * What a tick of this perception took on the server thread, on average over the last {@link #TIMED_TICKS} — Unreal's
     * {@code STAT_AI_PerceptionSys}.
     */
    public long averageTickNanos() {
        long sum = 0;
        for (int i = 0; i < timedTicks; i++) {
            sum += tickNanos[i];
        }
        return timedTicks == 0 ? 0 : sum / timedTicks;
    }

    private void run() {
        time += TICK_SECONDS;
        performSourceRegistration();
        tellNewPawns();
        boolean expired = false;
        // ⚠️ with a hair to spare: six of the float tick add up to a hair under the float 0.3, and aging came every
        // seventh tick (perception re-review L2)
        if (nextAging <= time + 1.0E-6) {
            float rate = (float) (AGING_RATE + Math.max(0.0, time - nextAging));
            for (PerceptionListener listener : new ArrayList<>(listeners.values())) {
                expired |= listener.component().ageStimuli(rate);
            }
            nextAging = time + AGING_RATE;
            pruneSources();
        }
        boolean due = false;
        for (AISense sense : senses()) {
            sense.progressTime(TICK_SECONDS);
            due |= sense.wouldRun();
        }
        boolean ran = false;
        if (due) {
            for (PerceptionListener listener : new ArrayList<>(listeners.values())) {
                if (!listener.isValid(this)) {
                    unregisterListener(listener.component());
                } else {
                    listener.cacheLocation();
                }
            }
            for (AISense sense : senses()) {
                ran |= sense.tickIfDue();
            }
        }
        boolean delivered = deliverDelayedStimuli();
        if (ran || delivered || expired) {
            for (PerceptionListener listener : new ArrayList<>(listeners.values())) {
                if (listener.component().hasStimuliToProcess()) {
                    listener.component().processStimuli();
                }
            }
        }
    }
}
