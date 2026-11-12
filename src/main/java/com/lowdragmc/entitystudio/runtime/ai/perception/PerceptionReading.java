package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.core.debug.PerceptionDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSenseConfig;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What the server reads off an AI perception</b> (doc 50 §6): its eyes, its senses' dials, and what it knows of each
 * body — the newest first, {@link PerceptionDebugSnapshot#MAX_KNOWN} at most. Perception is the server's alone; a client
 * shows it only through this.
 */
public final class PerceptionReading implements ComponentReading<AIPerceptionComponent, PerceptionDebugSnapshot> {

    public static final PerceptionReading INSTANCE = new PerceptionReading();

    private PerceptionReading() {}

    @Override
    public String id() {
        return "es:ai_perception";
    }

    @Override
    public Class<AIPerceptionComponent> target() {
        return AIPerceptionComponent.class;
    }

    @Override
    public StreamCodec<? super RegistryFriendlyByteBuf, PerceptionDebugSnapshot> codec() {
        return PerceptionDebugSnapshot.STREAM_CODEC;
    }

    @Nullable
    @Override
    public PerceptionDebugSnapshot read(AIPerceptionComponent perception) {
        Entity body = perception.hostEntity();
        if (body == null) {
            return null;
        }
        Vec3 eyes = body.getEyePosition();
        Vec3 look = body.getViewVector(1f);
        List<PerceptionDebugSnapshot.Sense> senses = new ArrayList<>();
        Map<String, Integer> colors = new HashMap<>();
        for (AISenseConfig config : perception.senseConfigs()) {
            colors.put(config.senseId(), config.debugColor());
            float radius = 0f;
            float lose = 0f;
            float angle = 0f;
            if (config instanceof SightSenseConfig sight) {
                radius = sight.sightRadius;
                lose = sight.loseSightRadius;
                angle = sight.peripheralVisionAngleDegrees;
            } else if (config instanceof HearingSenseConfig hearing) {
                radius = hearing.hearingRange;
            }
            senses.add(new PerceptionDebugSnapshot.Sense(
                    config.senseId(),
                    perception.isSenseEnabled(config.senseId()),
                    radius,
                    lose,
                    angle,
                    config.debugColor()));
        }
        List<ActorPerceptionInfo> infos =
                new ArrayList<>(perception.perceptualData().values());
        infos.sort((a, b) -> Float.compare(youngest(a), youngest(b)));
        List<PerceptionDebugSnapshot.Known> known = new ArrayList<>();
        for (ActorPerceptionInfo info : infos) {
            Entity target = info.target();
            if (target == null) {
                continue;
            }
            List<PerceptionDebugSnapshot.Stimulus> stimuli = new ArrayList<>();
            for (AIStimulus stimulus : info.stimuli()) {
                Vec3 at = stimulus.stimulusLocation();
                stimuli.add(new PerceptionDebugSnapshot.Stimulus(
                        stimulus.sense(),
                        stimulus.successfullySensed(),
                        stimulus.expired(),
                        stimulus.age(),
                        stimulus.strength(),
                        at.x,
                        at.y,
                        at.z,
                        colors.getOrDefault(stimulus.sense(), 0xFFFFFFFF)));
            }
            known.add(new PerceptionDebugSnapshot.Known(
                    target.getId(), target.getName().getString(), info.hostile(), info.friendly(), stimuli));
            if (known.size() == PerceptionDebugSnapshot.MAX_KNOWN) {
                break;
            }
        }
        PerceptionSystem system = PerceptionSystem.existing(body.level());
        List<String> levelSenses = new ArrayList<>();
        if (system != null) {
            for (AISense sense : system.senses()) {
                if (levelSenses.size() < PerceptionDebugSnapshot.MAX_LEVEL_SENSES) {
                    levelSenses.add(sense.describe());
                }
            }
        }
        return new PerceptionDebugSnapshot(
                eyes.x,
                eyes.y,
                eyes.z,
                (float) look.x,
                (float) look.y,
                (float) look.z,
                senses,
                known,
                system == null ? 0 : system.listeners().size(),
                system == null ? 0 : system.averageTickNanos(),
                levelSenses);
    }

    private static float youngest(ActorPerceptionInfo info) {
        float age = AIStimulus.NEVER_HAPPENED;
        for (AIStimulus stimulus : info.stimuli()) {
            age = Math.min(age, stimulus.age());
        }
        return age;
    }
}
