package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.runtime.ai.perception.AISense;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionListener;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAttitude;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipBlockStateContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Hearing</b> (doc 50 §6) — Unreal's {@code UAISense_Hearing} ({@code AISense_Hearing.cpp:123-187}): a noise reported
 * ({@code PerceptionLibrary.reportNoiseEvent}, Make Noise) — and, unless the server turns it off, every vanilla game
 * event with a body behind it ({@code PerceptionEvents}) — is heard by each listener with hearing that it reaches.
 *
 * <p>A noise reaches a listener whose eyes are within its hearing range times the loudness, and — when the noise has a
 * max range — within that times the loudness ({@code :143-155}); whose switches take the noise's maker; and, for one of
 * vanilla's, that wool does not muffle ({@link #muffled}, vanilla's {@code VibrationSystem.Listener.isOccluded}). It is
 * heard after the distance over the speed of sound, 0 by default — at the next tick, as Unreal's delivers strictly after
 * its time.
 *
 * <p>⚠️ Ours, not Unreal's: whether a listener takes the maker is asked of the listener's body about the maker
 * ({@link Teams#attitude}), as sight asks — Unreal's hearing compares the two team numbers, so two bodies on no team are
 * friendly to each other's ears and neutral to each other's eyes. One answer for both senses here.
 */
public final class HearingSense extends AISense {

    public static final String ID = "es:hearing";

    private final List<NoiseEvent> events = new ArrayList<>();
    /** Blocks a second; 0 is heard at once — Unreal's {@code SpeedOfSoundSq}, kept as the speed. */
    private float speedOfSound;

    private int lastHeard;

    @Override
    public String id() {
        return ID;
    }

    /** How fast a noise travels, blocks a second — 0, the default, for at once. */
    public void setSpeedOfSound(float blocksPerSecond) {
        this.speedOfSound = Math.max(0f, blocksPerSecond);
    }

    /** A noise to hear at the next tick — Unreal's {@code RegisterEvent}. Dropped when nobody made it. */
    public void registerEvent(NoiseEvent event) {
        if (event.instigator() == null) {
            return;
        }
        events.add(event);
        requestImmediateUpdate();
    }

    /** Whether any listener in the level has hearing on — so a level that cannot hear wastes nothing on the game events. */
    public boolean hasListeners() {
        for (PerceptionListener listener : system.listeners()) {
            if (listener.hasSense(ID)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected float update() {
        List<NoiseEvent> heard = new ArrayList<>(events);
        events.clear();
        int count = 0;
        for (PerceptionListener listener : system.listeners()) {
            if (!listener.hasSense(ID)) {
                continue;
            }
            HearingSenseConfig config = listener.config(ID, HearingSenseConfig.class);
            if (config == null) {
                continue;
            }
            for (NoiseEvent noise : heard) {
                // ⚠️ a vibration is not heard by its own maker: every step of its own would otherwise be news to it
                // (perception review A4)
                if (noise.instigator().isRemoved() || noise.vibration() && noise.instigator() == listener.body()) {
                    continue;
                }
                float loudness = Math.max(0f, noise.loudness());
                double distanceSq = noise.location().distanceToSqr(listener.location());
                if (distanceSq > Mth.square((double) (config.hearingRange * loudness))
                        || noise.maxRange() > 0f && distanceSq > Mth.square((double) (noise.maxRange() * loudness))) {
                    continue;
                }
                TeamAttitude attitude = Teams.attitude(listener.body(), noise.instigator());
                if (!Teams.detects(attitude, config.detectEnemies, config.detectNeutrals, config.detectFriendlies)) {
                    continue;
                }
                if (noise.vibration() && muffled(system.level(), noise.location(), listener.location())) {
                    continue;
                }
                float delay = speedOfSound > 0f ? (float) (Math.sqrt(distanceSq) / speedOfSound) : 0f;
                system.registerDelayedStimulus(
                        listener,
                        delay,
                        noise.instigator(),
                        AIStimulus.sensed(this, loudness, noise.location(), listener.location(), noise.tag()));
                count++;
            }
        }
        lastHeard = count;
        return SUSPEND;
    }

    /**
     * <b>Whether wool muffles a noise</b> — vanilla's {@code VibrationSystem.Listener.isOccluded}, its rule exactly: from
     * the middle of the noise's block, nudged a hair to each of six sides, to the middle of the listener's; muffled when
     * every one of the six meets a block that occludes vibrations.
     */
    public static boolean muffled(Level level, Vec3 noise, Vec3 listener) {
        Vec3 from = new Vec3(Mth.floor(noise.x) + 0.5, Mth.floor(noise.y) + 0.5, Mth.floor(noise.z) + 0.5);
        Vec3 to = new Vec3(Mth.floor(listener.x) + 0.5, Mth.floor(listener.y) + 0.5, Mth.floor(listener.z) + 0.5);
        for (Direction direction : Direction.values()) {
            Vec3 start = from.relative(direction, 1.0E-5F);
            if (level.isBlockInLine(new ClipBlockStateContext(
                                    start, to, state -> state.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS)))
                            .getType()
                    != HitResult.Type.BLOCK) {
                return false;
            }
        }
        return true;
    }

    @Override
    public String describe() {
        return ID + ": " + lastHeard + " heard at the last noise";
    }
}
