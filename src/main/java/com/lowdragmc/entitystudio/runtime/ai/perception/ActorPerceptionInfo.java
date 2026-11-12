package com.lowdragmc.entitystudio.runtime.ai.perception;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a listener knows of one body</b> — Unreal's {@code FActorPerceptionInfo}
 * ({@code AIPerceptionComponent.h:49-179}): the last stimulus of each sense, and whether the body was hostile or friendly
 * when it was first perceived (Unreal decides that once, on creating the entry, and so does this).
 *
 * <p>A sense that never perceived the body has no entry — Unreal's defaulted stimulus, which is never valid.
 */
public final class ActorPerceptionInfo {

    private final Entity target;
    final Map<String, AIStimulus> lastSensed = new LinkedHashMap<>();

    @Nullable
    String dominantSense;

    boolean hostile;
    boolean friendly;

    ActorPerceptionInfo(Entity target) {
        this.target = target;
    }

    /** The body, or null once it has gone from the world — Unreal's weak pointer. */
    @Nullable
    public Entity target() {
        return target.isRemoved() ? null : target;
    }

    Entity rawTarget() {
        return target;
    }

    public boolean hostile() {
        return hostile;
    }

    public boolean friendly() {
        return friendly;
    }

    @Nullable
    public AIStimulus stimulus(String sense) {
        return lastSensed.get(sense);
    }

    public List<AIStimulus> stimuli() {
        return List.copyOf(lastSensed.values());
    }

    /**
     * <b>Where it was last perceived</b> — Unreal's {@code GetLastStimulusLocation}: the youngest stimulus, a sensed one
     * before one that was not, the dominant sense's before all while it is sensed; null when none happened.
     */
    @Nullable
    public Vec3 lastStimulusLocation() {
        Vec3 location = null;
        float bestAge = Float.MAX_VALUE;
        boolean bestSensed = false;
        for (Map.Entry<String, AIStimulus> entry : lastSensed.entrySet()) {
            AIStimulus stimulus = entry.getValue();
            float age = stimulus.effectiveAge();
            boolean sensed = stimulus.successfullySensed();
            boolean dominant = entry.getKey().equals(dominantSense) && sensed;
            if (age >= 0 && (age < bestAge || !bestSensed && sensed || dominant)) {
                bestAge = age;
                location = stimulus.stimulusLocation();
                bestSensed = sensed;
                if (dominant) {
                    break;
                }
            }
        }
        return location;
    }

    /** Perceived now or remembered — Unreal's {@code HasAnyKnownStimulus}. */
    public boolean hasAnyKnownStimulus() {
        for (AIStimulus stimulus : lastSensed.values()) {
            if (stimulus.isValid() && (stimulus.successfullySensed() || !stimulus.expired())) {
                return true;
            }
        }
        return false;
    }

    /** Perceived now by some sense — Unreal's {@code HasAnyCurrentStimulus}. */
    public boolean hasAnyCurrentStimulus() {
        for (AIStimulus stimulus : lastSensed.values()) {
            if (stimulus.isValid() && stimulus.successfullySensed() && !stimulus.expired()) {
                return true;
            }
        }
        return false;
    }

    /** Perceived now or remembered by {@code sense} — Unreal's {@code HasKnownStimulusOfSense}. */
    public boolean hasKnownStimulusOfSense(String sense) {
        AIStimulus stimulus = lastSensed.get(sense);
        return stimulus != null && stimulus.isValid() && !stimulus.expired();
    }

    /** Perceived now by {@code sense} — Unreal's {@code IsSenseActive}. */
    public boolean isSenseActive(String sense) {
        AIStimulus stimulus = lastSensed.get(sense);
        return stimulus != null && stimulus.isActive();
    }

    /** What a script reads — Unreal's {@code FActorPerceptionBlueprintInfo}. */
    public ActorPerception snapshot() {
        return new ActorPerception(target(), stimuli(), hostile, friendly);
    }
}
