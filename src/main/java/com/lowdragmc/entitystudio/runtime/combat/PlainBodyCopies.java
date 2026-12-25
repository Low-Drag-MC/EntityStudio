package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyPayload.CueStep;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyPayload.Step;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * A client's copies of the bodies with no ability system: the tags each holds, and its effects' cues, played here. What
 * {@link PlainBodySync} tells; read through {@link BodyTags}.
 *
 * <p>A cue plays on an object of a tree. An entity drawn as a prefab has one; for any other, a tree of a single empty
 * object is made on the entity when its first cue comes, and let go of once nothing plays on it ({@link Stage}).
 *
 * <p>The client thread's alone. A copy goes when there is nothing left on it, with its entity ({@link #tick}) or with the
 * level ({@link #unload}).
 */
public final class PlainBodyCopies {

    private static final Map<Entity, Placed> COPIES = new IdentityHashMap<>();

    private PlainBodyCopies() {}

    private static final class Placed {
        final Copy copy;
        final Stage stage;
        /** The entity's {@code tickCount} as its tags last changed. */
        int toldAt;

        Placed(Copy copy, Stage stage) {
            this.copy = copy;
            this.stage = stage;
        }
    }

    /** Takes what the server told of a body in {@code level}. One not here is not listened to: seen again, it is told anew. */
    static void receive(PlainBodyPayload.Packet packet, @Nullable Level level) {
        PlainBodyPayload payload = packet.read();
        Entity entity = level == null || !level.isClientSide() ? null : level.getEntity(payload.entityId());
        if (entity == null) {
            return;
        }
        Placed placed = COPIES.computeIfAbsent(entity, body -> {
            Stage stage = new Stage(body);
            return new Placed(new Copy(stage), stage);
        });
        if (payload.tags() != null) {
            placed.toldAt = entity.tickCount;
        }
        placed.copy.take(payload, level);
    }

    /** The {@code tickCount} of {@code entity} its tags last changed at: now, for one nothing was told of. */
    static int toldAt(Entity entity) {
        Placed placed = COPIES.get(entity);
        return placed == null ? entity.tickCount : placed.toldAt;
    }

    /** The tags {@code entity} was told to hold, its cues' among them; empty for one nothing was told of. */
    static GameplayTagContainer tags(Entity entity) {
        Placed placed = COPIES.get(entity);
        return placed == null ? GameplayTagContainer.EMPTY : placed.copy.tags();
    }

    /** How many bodies on {@code level} have a copy here — how one nobody let go of would be noticed. */
    public static int count(@Nullable Level level) {
        int count = 0;
        for (Entity entity : COPIES.keySet()) {
            if (entity.level() == level) {
                count++;
            }
        }
        return count;
    }

    @Nullable
    public static ESObject stageOf(Entity entity) {
        Placed placed = COPIES.get(entity);
        return placed == null ? null : placed.stage.current();
    }

    /** Moves the cues whose entity is drawn as something else now, and lets go of what is finished with. */
    public static void tick(@Nullable Level level) {
        if (COPIES.isEmpty() || level == null || !level.isClientSide()) {
            return;
        }
        for (Iterator<Map.Entry<Entity, Placed>> it = COPIES.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Entity, Placed> each = it.next();
            Entity entity = each.getKey();
            Placed placed = each.getValue();
            if (entity.level() != level) {
                continue;
            }
            if (entity.isRemoved()) {
                it.remove();
                placed.stage.close();
                continue;
            }
            placed.copy.follow();
            placed.stage.tick(placed.copy.playsAny());
            if (placed.copy.isEmpty() && !placed.stage.isOpen()) {
                it.remove();
            }
        }
    }

    /** A server's level unloads on the server's thread, which has no business here. */
    public static void unload(Level level) {
        if (!level.isClientSide()) {
            return;
        }
        for (Entity entity : List.copyOf(COPIES.keySet())) {
            if (entity.level() == level) {
                COPIES.remove(entity).stage.close();
            }
        }
    }

    /**
     * What one body was told to hold, and the playing of it.
     *
     * <p>Apart from where it plays: on whatever {@code stage} answers, asked anew each time, as an entity can come to be
     * drawn as another prefab, or as itself again, while its cues are on.
     */
    public static final class Copy {

        private record Held(GameplayTagContainer tags, GameplayCueParameters parameters) {}

        private final Supplier<ESObject> stage;
        private final Map<Integer, Held> held = new LinkedHashMap<>();
        private GameplayTagContainer own = GameplayTagContainer.EMPTY;
        /** {@link #own} and the held cues'. */
        private GameplayTagContainer all = GameplayTagContainer.EMPTY;

        @Nullable
        private ESObject playedOn;

        public Copy(Supplier<ESObject> stage) {
            this.stage = stage;
        }

        public GameplayTagContainer tags() {
            return all;
        }

        public boolean playsAny() {
            return !held.isEmpty();
        }

        boolean isEmpty() {
            return held.isEmpty() && own.isEmpty();
        }

        public void take(PlainBodyPayload payload, @Nullable Level level) {
            if (payload.tags() != null) {
                own = payload.tags();
                gather();
            }
            if (payload.cues().isEmpty()) {
                return;
            }
            follow();
            for (CueStep step : payload.cues()) {
                take(step, level);
            }
        }

        private void take(CueStep step, @Nullable Level level) {
            Held known = step.step().isHeld() ? held.get(step.id()) : null;
            switch (step.step()) {
                case EXECUTED -> {
                    ESObject body = stage.get();
                    play(body, step.step(), step.tags(), GameplayCueParameters.read(step.parameters(), level, body));
                }
                case AGAIN -> {
                    if (known != null) {
                        play(
                                playedOn,
                                step.step(),
                                known.tags,
                                GameplayCueParameters.read(step.parameters(), level, playedOn));
                    }
                }
                case WENT_ON, IS_ON -> {
                    if (known != null) {
                        return; // told of already, as the player came to see the body
                    }
                    ESObject body = stage.get();
                    Held on = new Held(step.tags(), GameplayCueParameters.read(step.parameters(), level, body));
                    held.put(step.id(), on);
                    playedOn = body;
                    gather();
                    GameplayCueManager.hold(body, on.tags);
                    play(body, step.step(), on.tags, on.parameters);
                }
                case RESTATED -> {
                    if (known != null) {
                        held.put(
                                step.id(),
                                new Held(
                                        known.tags, GameplayCueParameters.read(step.parameters(), level, stage.get())));
                    }
                }
                case CAME_OFF -> {
                    if (known != null) {
                        held.remove(step.id());
                        gather();
                        // where it was put on: follow() moved it there, before the first step
                        GameplayCueManager.letGo(playedOn, known.tags);
                        play(playedOn, step.step(), known.tags, known.parameters);
                    }
                }
            }
        }

        /**
         * Goes on where the body is drawn now: what plays the held cues ended with the tree it was on, or is ended here,
         * and starts again on the new one as for a player who has just come to see it.
         */
        void follow() {
            if (held.isEmpty()) {
                return;
            }
            ESObject body = stage.get();
            if (body == playedOn) {
                return;
            }
            ESObject before = playedOn;
            playedOn = body;
            List<Held> moving = List.copyOf(held.values());
            // all of them before any is played: one cue two of them play is not held there by the other
            for (Held on : moving) {
                GameplayCueManager.letGo(before, on.tags);
                GameplayCueManager.hold(body, on.tags);
            }
            for (Held on : moving) {
                guarded(on.tags, () -> GameplayCueManager.endCues(before, on.tags));
            }
            for (Held on : moving) {
                play(body, Step.IS_ON, on.tags, on.parameters);
            }
        }

        private static void play(
                ESObject body, Step step, GameplayTagContainer tags, GameplayCueParameters parameters) {
            guarded(tags, () -> GameplayCueManager.handle(body, tags, step.events, parameters));
        }

        /** A mod's notify that throws costs its own cue: the steps after it, a loop's end among them, are not sent again. */
        private static void guarded(GameplayTagContainer tags, Runnable cue) {
            try {
                cue.run();
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] a gameplay cue threw: {}", tags, e);
            }
        }

        private void gather() {
            if (held.isEmpty()) {
                all = own;
                return;
            }
            GameplayTagContainer gathered = own.copy();
            for (Held on : held.values()) {
                gathered.addAll(on.tags);
            }
            all = gathered.frozenCopy();
        }
    }

    /** What an entity's cues play on: the tree it is drawn as, or one of its own made for them. */
    private static final class Stage implements Supplier<ESObject> {
        /** How long a tree made here outlives the last cue, so that a mob hit again and again keeps one. */
        private static final int REST_TICKS = 100;

        private final Entity entity;

        @Nullable
        private PrefabInstance made;

        private int rested;

        Stage(Entity entity) {
            this.entity = entity;
        }

        @Override
        public ESObject get() {
            PrefabInstance drawn = ESEntityRuntime.bodyTree(entity);
            if (drawn != null) {
                return drawn.root();
            }
            rested = 0;
            if (made == null) {
                made = PrefabInstance.forEntity(entity, () -> false).adopt(new ESObject());
            }
            return made.root();
        }

        /** Where a cue would play, nothing made for the asking. */
        @Nullable
        ESObject current() {
            PrefabInstance drawn = ESEntityRuntime.bodyTree(entity);
            return drawn != null ? drawn.root() : made == null ? null : made.root();
        }

        boolean isOpen() {
            return made != null;
        }

        /**
         * What was made goes once it has had no cue on for a while, and what still plays on it has played out.
         *
         * @param cueOn whether the entity has one on, wherever that plays
         */
        void tick(boolean cueOn) {
            if (made == null || (cueOn && ESEntityRuntime.bodyTree(entity) == null) || ++rested < REST_TICKS) {
                return;
            }
            FxPlayback playback = FxPlaybacks.current();
            if (playback == null || !playback.isPlaying(made)) {
                close();
            }
        }

        void close() {
            if (made != null) {
                PrefabInstance gone = made;
                made = null;
                gone.destroy();
            }
        }
    }
}
