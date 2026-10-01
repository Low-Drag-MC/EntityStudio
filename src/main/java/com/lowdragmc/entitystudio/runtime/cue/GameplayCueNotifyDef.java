package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A cue notify asset</b> — {@code .es_gameplay_cue.nbt}: the tag it answers and the FX it plays, as Unreal's two
 * data-only notifies ({@link Style}). An effect names the tag ({@code EffectCue}); this is what the tag looks like.
 *
 * <p>⚠️ Immutable and shared, as an effect is: what one body is playing lives in that body's {@link Looping}.
 *
 * @param cueTag      the tag it answers — and every child of it no notify of its own answers
 * @param style       which events it plays
 * @param isOverride  see {@link GameplayCueNotify#isOverride()}
 * @param burst       {@link Style#BURST}: what each execution plays
 * @param application {@link Style#LOOPING}: what plays once as the cue goes on — Unreal's {@code ApplicationEffects}
 * @param looping     {@link Style#LOOPING}: what plays while it is on, stopped as it comes off — {@code LoopingEffects}
 * @param recurring   {@link Style#LOOPING}: what each execution plays while it is on — {@code RecurringEffects}
 * @param removal     {@link Style#LOOPING}: what plays once as it comes off — {@code RemovalEffects}
 */
public record GameplayCueNotifyDef(GameplayTag cueTag, Style style, boolean isOverride, List<CueParticle> burst,
                                   List<CueParticle> application, List<CueParticle> looping,
                                   List<CueParticle> recurring, List<CueParticle> removal)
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
        burst = kept(burst);
        application = kept(application);
        looping = kept(looping);
        recurring = kept(recurring);
        removal = kept(removal);
    }

    /** One-off FX on each execution. */
    public static GameplayCueNotifyDef burst(GameplayTag tag, List<CueParticle> burst) {
        return new GameplayCueNotifyDef(tag, Style.BURST, true, burst, null, null, null, null);
    }

    /** FX that play while the cue is on. */
    public static GameplayCueNotifyDef looping(GameplayTag tag, List<CueParticle> looping) {
        return new GameplayCueNotifyDef(tag, Style.LOOPING, true, null, null, looping, null, null);
    }

    private static List<CueParticle> kept(@Nullable List<CueParticle> particles) {
        List<CueParticle> out = new ArrayList<>();
        if (particles != null) {
            for (CueParticle particle : particles) {
                if (particle != null && !particle.isEmpty()) {
                    out.add(particle);
                }
            }
        }
        return List.copyOf(out);
    }

    /** {@link Style#BURST}'s whole job — Unreal's {@code UGameplayCueNotify_Burst::OnExecute}. */
    @Override
    public void handle(AbilitySystemComponent target, GameplayCueEvent event, GameplayCueParameters parameters) {
        if (style == Style.BURST && event == GameplayCueEvent.EXECUTED) {
            playEach(burst, target, parameters);
        }
    }

    @Nullable
    @Override
    public Instance instantiate(AbilitySystemComponent target) {
        return style == Style.LOOPING ? new Looping(target) : null;
    }

    private static void playEach(List<CueParticle> particles, AbilitySystemComponent target,
                                 GameplayCueParameters parameters) {
        for (CueParticle particle : particles) {
            particle.play(target, parameters);
        }
    }

    /**
     * One body's loop — Unreal's {@code AGameplayCueNotify_Looping} ({@code GameplayCueNotify_Looping.cpp:52-143}).
     *
     * <p>⚠️ A second {@link GameplayCueEvent#WHILE_ACTIVE} while the loop runs starts nothing. Unreal's starts the loop
     * again on top of the first ({@code StartEffects} appends), so every stack of a stacking effect, and every second
     * effect that plays the same cue, adds another trail that only the last removal stops.
     */
    private final class Looping implements Instance {
        private final AbilitySystemComponent target;
        private final List<FxHandle> running = new ArrayList<>();
        /** Whether the cue is on — what keeps this alive between events; an instant effect's execution never sets it. */
        private boolean active;

        private Looping(AbilitySystemComponent target) {
            this.target = target;
        }

        @Override
        public boolean handle(GameplayCueEvent event, GameplayCueParameters parameters) {
            switch (event) {
                case ON_ACTIVE -> {
                    active = true;
                    playEach(application, target, parameters);
                }
                case WHILE_ACTIVE -> {
                    active = true;
                    running.removeIf(handle -> !handle.isAlive());
                    if (running.isEmpty()) {
                        for (CueParticle particle : looping) {
                            FxHandle handle = particle.play(target, parameters);
                            if (handle != null) {
                                running.add(handle);
                            }
                        }
                    }
                }
                case EXECUTED -> {
                    playEach(recurring, target, parameters);
                    return !active;   // an execution of a cue that is not on leaves nothing to keep
                }
                case REMOVED -> {
                    // let what is in the air drain, as Unreal's Deactivate does (GameplayCueNotifyTypes.cpp:1095-1104)
                    stop(false);
                    playEach(removal, target, parameters);
                    return true;
                }
            }
            return false;
        }

        @Override
        public void end() {
            stop(true);
        }

        private void stop(boolean force) {
            for (FxHandle handle : running) {
                handle.stop(force);
            }
            running.clear();
        }
    }
}
