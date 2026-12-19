package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.List;
import java.util.function.Function;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * A cue notify asset, {@code .es_gameplay_cue.nbt}: the tag it answers and what it plays, as Unreal's two data-only
 * notifies ({@link Style}). An effect names the tag ({@code EffectCue}); this is what the tag looks and sounds like.
 *
 * <p>Immutable and shared, as an effect is: what one body is playing lives in that body's {@link Looping}.
 *
 * @param cueTag      the tag it answers — and every child of it no notify of its own answers
 * @param style       which events it plays
 * @param isOverride  see {@link GameplayCueNotify#isOverride()}
 * @param burst       {@link Style#BURST}: what each execution plays — Unreal's {@code BurstEffects}
 * @param application {@link Style#LOOPING}: what plays once as the cue goes on — {@code ApplicationEffects}
 * @param looping     {@link Style#LOOPING}: what plays while it is on, stopped as it comes off — {@code LoopingEffects}
 * @param recurring   {@link Style#LOOPING}: what each execution plays while it is on — {@code RecurringEffects}
 * @param removal     {@link Style#LOOPING}: what plays once as it comes off — {@code RemovalEffects}
 */
public record GameplayCueNotifyDef(
        GameplayTag cueTag,
        Style style,
        boolean isOverride,
        CueEffects burst,
        CueEffects application,
        CueEffects looping,
        CueEffects recurring,
        CueEffects removal)
        implements GameplayCueNotify {

    /** Unreal's two data-only notifies. */
    public enum Style {
        /**
         * One-off — Unreal's {@code UGameplayCueNotify_Burst}: plays on each execution (a hit, a heal, a poison's
         * tick) and keeps nothing. Static.
         */
        BURST,
        /**
         * For as long as the effect lasts — Unreal's {@code AGameplayCueNotify_Looping}: one per body, playing its
         * loop from going on to coming off. Instanced.
         */
        LOOPING
    }

    public GameplayCueNotifyDef {
        cueTag = cueTag == null ? GameplayTag.NONE : cueTag;
        style = style == null ? Style.BURST : style;
        burst = CueEffects.orNone(burst);
        application = CueEffects.orNone(application);
        looping = CueEffects.orNone(looping);
        recurring = CueEffects.orNone(recurring);
        removal = CueEffects.orNone(removal);
    }

    /** One-off FX on each execution. */
    public static GameplayCueNotifyDef burst(GameplayTag tag, List<CueParticle> burst) {
        return new GameplayCueNotifyDef(tag, Style.BURST, true, CueEffects.of(burst), null, null, null, null);
    }

    /** FX that play while the cue is on. */
    public static GameplayCueNotifyDef looping(GameplayTag tag, List<CueParticle> looping) {
        return new GameplayCueNotifyDef(tag, Style.LOOPING, true, null, null, CueEffects.of(looping), null, null);
    }

    /** {@link Style#BURST}'s whole job — Unreal's {@code UGameplayCueNotify_Burst::OnExecute}. */
    @Override
    public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters parameters) {
        if (style == Style.BURST && event == GameplayCueEvent.EXECUTED) {
            burst.burst(target, parameters);
        }
    }

    @Nullable
    @Override
    public Instance instantiate(ESObject target) {
        return style == Style.LOOPING ? new Looping(parameters -> CueSpawnContext.of(target, parameters)) : null;
    }

    /**
     * The same on an entity with no ability system: its FX and sounds on the prefab the entity is drawn as, else on the
     * entity itself.
     */
    @Override
    public void handle(Entity target, GameplayCueEvent event, GameplayCueParameters parameters) {
        if (style == Style.BURST && event == GameplayCueEvent.EXECUTED) {
            burst.burst(target, parameters);
        }
    }

    @Nullable
    @Override
    public Instance instantiate(Entity target) {
        return style == Style.LOOPING ? new Looping(parameters -> CueSpawnContext.of(target, parameters)) : null;
    }

    /**
     * One body's loop — Unreal's {@code AGameplayCueNotify_Looping}.
     *
     * <p>A second {@link GameplayCueEvent#WHILE_ACTIVE} while the loop runs starts nothing. Unreal's starts the loop
     * again on top of the first ({@code StartEffects} appends), so every stack of a stacking effect, and every second
     * effect that plays the same cue, adds another trail that only the last removal stops.
     */
    private final class Looping implements Instance {
        /** Where each event plays: on the body, or on an entity with no ability system — asked at each event. */
        private final Function<GameplayCueParameters, CueSpawnContext> on;

        private CueEffects.Running running = CueEffects.Running.NONE;
        /** Whether the cue is on — what keeps this alive between events; an instant effect's execution never sets it. */
        private boolean active;

        private Looping(Function<GameplayCueParameters, CueSpawnContext> on) {
            this.on = on;
        }

        @Override
        public boolean handle(GameplayCueEvent event, GameplayCueParameters parameters) {
            CueSpawnContext spawn = on.apply(parameters);
            switch (event) {
                case ON_ACTIVE -> {
                    active = true;
                    application.burst(spawn);
                }
                case WHILE_ACTIVE -> {
                    active = true;
                    if (!running.isAlive()) {
                        running = looping.start(spawn);
                    }
                }
                case EXECUTED -> {
                    recurring.burst(spawn);
                    return !active; // an execution of a cue that is not on leaves nothing to keep
                }
                case REMOVED -> {
                    // FX let drain, as Unreal's StopEffects deactivates them; sounds faded
                    running.stop(false);
                    running = CueEffects.Running.NONE;
                    removal.burst(spawn);
                    return true;
                }
            }
            return false;
        }

        @Override
        public void end() {
            running.stop(true);
            running = CueEffects.Running.NONE;
        }
    }
}
