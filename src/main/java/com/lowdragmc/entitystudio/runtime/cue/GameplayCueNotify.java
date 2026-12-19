package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What plays a cue tag — Unreal's GameplayCue notify ({@code UGameplayCueNotify_Static} /
 * {@code AGameplayCueNotify_Actor}). Found by tag ({@link GameplayCueManager}): an asset of the library
 * ({@link GameplayCueNotifyDef}), or one registered from Java ({@link GameplayCueManager#register}).
 *
 * <p>Two shapes, as Unreal's two: a static one plays each event and keeps nothing ({@link #handle}); an instanced one
 * ({@link #instantiate}) keeps one {@link Instance} per body it plays on, for as long as the cue is on that body —
 * what a looping trail needs to stop the right particles.
 *
 * <p>The target is the body (the root object of its tree, Unreal's actor), whether or not it has an ability system: a
 * montage's cue notify plays on any body. Or an entity with no ability system, which has its own overloads: an effect
 * landing on a vanilla mob plays its cues there too ({@code PlainBodyCues}). Only played where something is drawn: a
 * server's copy of a body sends what its clients cannot see for themselves and plays nothing.
 */
public interface GameplayCueNotify {

    /**
     * Whether a notify for a parent tag is left out — Unreal's {@code IsOverride}, true by default there and here: a
     * notify for {@code GameplayCue.Hit.Fire} plays instead of the one for {@code GameplayCue.Hit}, not as well.
     */
    default boolean isOverride() {
        return true;
    }

    /** A static notify's whole job — Unreal's {@code UGameplayCueNotify_Static::HandleGameplayCue}. */
    default void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters parameters) {}

    /**
     * An instanced notify's one-per-body state, made the first time the cue arrives on {@code target} — Unreal's
     * {@code GetInstancedCueActor}; null for a static notify.
     */
    @Nullable
    default Instance instantiate(ESObject target) {
        return null;
    }

    /**
     * {@link #handle(ESObject, GameplayCueEvent, GameplayCueParameters)} on an entity with no ability system — a
     * vanilla mob an effect landed on. By default, played on the prefab the entity is drawn as
     * ({@code ESEntityRuntime.bodyTree}), and nothing on one drawn as itself: a notify written for bodies has nothing of
     * its own to play on a bare mob. An asset plays its FX and sounds on the entity itself then.
     */
    default void handle(Entity target, GameplayCueEvent event, GameplayCueParameters parameters) {
        ESObject body = GameplayCueManager.wornBody(target);
        if (body != null) {
            handle(body, event, parameters);
        }
    }

    /**
     * {@link #instantiate(ESObject)} on an entity with no ability system: by default the body's, when it wears one;
     * null on a bare one. Kept by the entity either way, so one made before its prefab was built is the one stopped.
     */
    @Nullable
    default Instance instantiate(Entity target) {
        ESObject body = GameplayCueManager.wornBody(target);
        return body == null ? null : instantiate(body);
    }

    /** One instanced notify on one body — Unreal's spawned {@code AGameplayCueNotify_Actor}. */
    interface Instance {

        /**
         * Plays one event.
         *
         * @return whether it is finished — after {@link GameplayCueEvent#REMOVED}, and after an event that left nothing
         * running (an execution of a cue that is not on: an instant effect's); the next event on the body makes a new
         * one
         */
        boolean handle(GameplayCueEvent event, GameplayCueParameters parameters);

        /** The body is going: stop everything now — Unreal's {@code EndGameplayCuesFor}. */
        void end();
    }
}
