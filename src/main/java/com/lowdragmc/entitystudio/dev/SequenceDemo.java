package com.lowdragmc.entitystudio.dev;

import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A finisher built entirely in Java for {@code /es sequence demo}, and the shortest thing that uses every kind of
 * track: two bodies face to face, one lunging; a sequence camera blended in from the player's, held on the victim
 * between black bars and shaken at the blow; a {@code kill} event at the blow that the caller uses to kill the victim.
 *
 * <p>Development only, as everything in this package: the jar leaves it out ({@link DevCommands}).
 */
public final class SequenceDemo {

    private SequenceDemo() {}

    public static final String ATTACKER = "attacker";
    public static final String VICTIM = "victim";
    public static final String CAMERA = "camera";
    public static final String KILL = "kill";

    /** Seconds; when the blow lands. */
    public static final float KILL_TIME = 1.5f;

    public static final float DURATION = 3f;

    /**
     * Laid out from the attacker: +Z is the way it faces, and the victim stands two blocks along it, facing back.
     *
     * @param attackerAnimation a clip the attacker plays through the lunge, or empty for none
     * @param victimAnimation   one the victim plays from the blow, or empty for none
     */
    public static Sequence build(String attackerAnimation, String victimAnimation) {
        return build(attackerAnimation, victimAnimation, "", "");
    }

    /** The same, with a stand-in prefab for each role in an editor's preview (empty for none). */
    public static Sequence build(
            String attackerAnimation, String victimAnimation, String attackerStandIn, String victimStandIn) {
        return builder(attackerAnimation, victimAnimation, attackerStandIn, victimStandIn)
                .build();
    }

    /** The same, not built yet: for an example that adds to it. */
    public static Sequence.Builder builder(
            String attackerAnimation, String victimAnimation, String attackerStandIn, String victimStandIn) {
        return Sequence.builder()
                .duration(DURATION)
                .role(ATTACKER, attackerStandIn, attacker -> {
                    attacker.transform(keys -> keys.at(0f, 0f, 0f, 0f)
                            .at(1.2f, 0f, 0f, 0f)
                            .at(KILL_TIME, 0f, 0f, 1.1f)
                            .at(2.1f, 0f, 0f, 1.1f)
                            .at(2.6f, 0f, 0f, 0f)
                            .facing(0f, 0f, 0f));
                    if (!attackerAnimation.isEmpty()) {
                        attacker.animation(
                                "",
                                sections ->
                                        sections.section(AnimationTrack.Section.clip(attackerAnimation, 1.0f, 1.2f)));
                    }
                })
                .role(VICTIM, victimStandIn, victim -> {
                    victim.transform(keys -> keys.at(0f, 0f, 0f, 2f).facing(0f, 180f, 0f));
                    victim.event(KILL_TIME, KILL);
                    // a section, not a burst: an effect that loops would never end as a burst
                    victim.fx(FxTrack.Section.of(KILL_TIME, 0.8f, HIT_EFFECT).offset(0f, 1f, 0f));
                    if (!victimAnimation.isEmpty()) {
                        victim.animation(
                                "",
                                sections -> sections.section(
                                        AnimationTrack.Section.clip(victimAnimation, KILL_TIME, 1.2f)));
                    }
                })
                // position only: the look-at aims it
                .camera(CAMERA, camera -> camera.transform(keys -> keys.at(0f, 3.5f, 1.8f, -1.5f)
                                .at(1.2f, 2.6f, 1.6f, 1f)
                                .at(KILL_TIME, 1.6f, 1.5f, 1.4f)
                                .at(DURATION, -2.4f, 2.2f, 3.2f)
                                .smooth())
                        .lookAt(VICTIM, "", -0.3f)
                        .property("camera", "fieldOfView", keys -> keys.key(0f, 70f)
                                .key(1.2f, 60f)
                                .key(KILL_TIME, 38f)
                                .key(2.2f, 55f)
                                .key(DURATION, 70f))
                        .property("camera", "sensorWidth", keys -> keys.key(0f, FILM_WIDTH))
                        .property("camera", "constrainAspectRatio", keys -> keys.key(0f, 1f))
                        // wide open and focused on the victim: everything else goes soft
                        .property("camera", "aperture", keys -> keys.key(0f, APERTURE))
                        .focusOn(VICTIM)
                        .shake(shakes -> shakes.shake(KILL_TIME, CameraShake.IMPACT)))
                .light(LIGHT, light -> light.transform(keys -> keys.at(0f, 1.2f, 2.6f, 1f))
                        .property("light", "range", keys -> keys.key(0f, 9f))
                        .property("light", "intensity", keys -> keys.key(0f, 0f)
                                .key(0.6f, 6f)
                                .key(KILL_TIME, 6f)
                                .key(KILL_TIME + 0.1f, 22f)
                                .key(2.4f, 6f)
                                .key(DURATION, 0f))
                        .color("light", "color", keys -> keys.key(0f, 0xFFD9A0)
                                .key(KILL_TIME, 0xFFD9A0)
                                .key(KILL_TIME + 0.1f, 0xFF3020)
                                .key(2.4f, 0xFFD9A0)))
                .postEffect("vignette", keys -> keys.weight(0f, 0f)
                        .weight(BLEND_IN, 1f)
                        .weight(DURATION - BLEND_OUT, 1f)
                        .weight(DURATION, 0f)
                        .param("Darkness", 1.3f))
                .sound(KILL_TIME, "minecraft:entity.player.attack.crit")
                .cameraCut(shots ->
                        shots.shot(CAMERA, 0f, DURATION).blendIn(BLEND_IN).blendOut(BLEND_OUT));
    }

    /** Millimetres: 2.39 × the default 14 mm film height, so most windows get bars above and below. */
    public static final float FILM_WIDTH = 33.46f;

    public static final String LIGHT = "light";

    /** The project's {@code photon/fx/test.fx}; plays nothing where there is none. */
    public static final String HIT_EFFECT = "photon:test";

    /** The camera's f-number. */
    public static final float APERTURE = 1.4f;

    /** Seconds two bodies handed in take to step onto their marks. */
    public static final float APPROACH = 0.35f;

    public static final float BLEND_IN = 0.6f;
    public static final float BLEND_OUT = 0.7f;

    public static final float CLIP_DURATION = 0.9f;

    /**
     * An additive camera move (a lurch with a lean and a wider lens) laid over whatever the viewer looks through, as a
     * dash or a heavy landing would play on the player's own camera.
     */
    public static Sequence clip() {
        return Sequence.builder()
                .duration(CLIP_DURATION)
                .camera(CAMERA, camera -> camera.transform(keys -> keys.at(0f, 0f, 0f, 0f)
                                .at(0.15f, 0f, -0.18f, 0.4f)
                                .at(CLIP_DURATION, 0f, 0f, 0f)
                                .facing(0f, 0f, 0f)
                                .facing(0.15f, 0f, 5f)
                                .facing(CLIP_DURATION, 0f, 0f)
                                .roll(0f, 0f)
                                .roll(0.15f, 7f)
                                .roll(CLIP_DURATION, 0f)
                                .smooth())
                        .property("camera", "fieldOfView", keys -> keys.key(0f, 88f)))
                .cameraCut(shots ->
                        shots.additive(CAMERA, 0f, CLIP_DURATION).blendIn(0.1f).blendOut(0.5f))
                .build();
    }

    @Nullable
    public static SequencePlayer playClip(ServerPlayer viewer) {
        return Sequences.play(viewer.serverLevel(), clip())
                .origin(viewer)
                .viewers(viewer)
                .start();
    }

    /**
     * Plays on {@code bodies} when two are given (the first attacks the second), else on a wandering trader and a
     * villager spawned in front of {@code viewer}.
     */
    @Nullable
    public static SequencePlayer play(
            ServerPlayer viewer, List<? extends Entity> bodies, String attackerAnimation, String victimAnimation) {
        ServerLevel level = viewer.serverLevel();
        Entity attacker;
        Entity victim;
        boolean ours = bodies.size() < 2;
        if (ours) {
            Vec3 ahead = viewer.position()
                    .add(Vec3.directionFromRotation(0f, viewer.getYRot()).scale(4));
            // neither is a monster: a peaceful world takes those away the tick they arrive
            attacker = stand(level, EntityType.WANDERING_TRADER, ahead);
            victim = stand(level, EntityType.VILLAGER, ahead);
            if (attacker == null || victim == null) {
                return null;
            }
            attacker.setYRot(viewer.getYRot() + 90f);
        } else {
            attacker = bodies.get(0);
            victim = bodies.get(1);
        }
        // bodies handed in walk onto their marks; our own are put straight on theirs
        return Sequences.playPaired(
                        level, build(attackerAnimation, victimAnimation), ATTACKER, attacker, VICTIM, victim)
                .approach(ours ? 0f : APPROACH)
                .viewers(viewer)
                .onEvent(KILL, event -> {
                    if (event.entity() instanceof LivingEntity living) {
                        living.hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
                    }
                })
                .onFinished(completed -> {
                    if (ours) {
                        attacker.discard();
                        if (!completed) {
                            victim.discard();
                        }
                    }
                })
                .start();
    }

    @Nullable
    private static Entity stand(ServerLevel level, EntityType<? extends Mob> type, Vec3 at) {
        Mob body = type.create(level);
        if (body == null) {
            return null;
        }
        body.moveTo(at.x, at.y, at.z, 0f, 0f);
        body.setNoAi(true);
        body.setSilent(true);
        body.setPersistenceRequired();
        level.addFreshEntity(body);
        return body;
    }
}
