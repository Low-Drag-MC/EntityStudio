package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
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
 * A finisher written entirely in Java, for {@code /es sequence demo}: two bodies put face to face, one lunging at
 * the other, a camera of the sequence's own — blended to from the player's, held on the victim, swinging round the
 * pair and pushing in between black bars, shaken at the blow, and blended back — and a {@code kill} said at the blow,
 * which whoever plays it hears, and here kills the victim.
 *
 * <p>Nothing of it is on disk. It is what "can a sequence be made and played from Java alone" looks like, and the
 * shortest thing that uses every kind of track there is.
 */
public final class SequenceDemo {

    private SequenceDemo() {}

    public static final String ATTACKER = "attacker";
    public static final String VICTIM = "victim";
    public static final String CAMERA = "camera";
    public static final String KILL = "kill";

    /** When the blow lands. */
    public static final float KILL_TIME = 1.5f;

    public static final float DURATION = 3f;

    /**
     * The finisher. Laid out from where the attacker stands: +Z is the way it faces, and the victim is put two blocks
     * along it, turned to face back.
     *
     * @param attackerAnimation a clip or a montage the attacker plays through the lunge, or empty for none
     * @param victimAnimation   one the victim plays from the blow, or empty for none
     */
    public static Sequence build(String attackerAnimation, String victimAnimation) {
        return build(attackerAnimation, victimAnimation, "", "");
    }

    /**
     * The finisher, with a prefab to stand in for each of the two in an editor's preview.
     *
     * @param attackerStandIn the prefab the attacker is previewed with, or empty for none
     * @param victimStandIn   the prefab the victim is previewed with, or empty for none
     */
    public static Sequence build(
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
                                sections -> sections.section(AnimationTrack.Section.of(attackerAnimation, 1.0f, 1.2f)));
                    }
                })
                .role(VICTIM, victimStandIn, victim -> {
                    victim.transform(keys -> keys.at(0f, 0f, 0f, 2f).facing(0f, 180f, 0f));
                    victim.event(KILL_TIME, KILL);
                    // on the victim from the blow, for a stretch: an effect that loops would never end as a burst
                    victim.fx(FxTrack.Section.of(KILL_TIME, 0.8f, HIT_EFFECT).offset(0f, 1f, 0f));
                    if (!victimAnimation.isEmpty()) {
                        victim.animation(
                                "",
                                sections ->
                                        sections.section(AnimationTrack.Section.of(victimAnimation, KILL_TIME, 1.2f)));
                    }
                })
                // only where it is: the look-at keeps the victim in the middle of the picture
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
                        // a 2.39:1 film on the default 14 mm of height: bars above and below on most windows
                        .property("camera", "sensorWidth", keys -> keys.key(0f, FILM_WIDTH))
                        .property("camera", "constrainAspectRatio", keys -> keys.key(0f, 1f))
                        // a wide-open lens kept on the victim: the attacker and the ground behind go soft
                        .property("camera", "aperture", keys -> keys.key(0f, APERTURE))
                        .focusOn(VICTIM)
                        // the camera's own: shaken at the blow, for whoever looks through it
                        .shake(shakes -> shakes.shake(KILL_TIME, CameraShake.IMPACT)))
                // a warm light over the pair that flares red at the blow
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
                // the edges of the picture closing in for as long as the shot has it
                .postEffect("vignette", keys -> keys.weight(0f, 0f)
                        .weight(BLEND_IN, 1f)
                        .weight(DURATION - BLEND_OUT, 1f)
                        .weight(DURATION, 0f)
                        .param("Darkness", 1.3f))
                .sound(KILL_TIME, "minecraft:entity.player.attack.crit")
                // in from the player's own camera, and back out to it
                .cameraCut(shots ->
                        shots.shot(CAMERA, 0f, DURATION).blendIn(BLEND_IN).blendOut(BLEND_OUT))
                .build();
    }

    /** The film's width, in millimetres, for a picture 2.39 times as wide as the default film is high. */
    public static final float FILM_WIDTH = 33.46f;

    public static final String LIGHT = "light";

    /** The Photon effect on the victim at the blow: the project's {@code photon/fx/test.fx}; nothing where there is none. */
    public static final String HIT_EFFECT = "photon:test";

    /** The camera's f-number. */
    public static final float APERTURE = 1.4f;

    /** Seconds two bodies handed in take to step onto their marks. */
    public static final float APPROACH = 0.35f;

    public static final float BLEND_IN = 0.6f;
    public static final float BLEND_OUT = 0.7f;

    public static final float CLIP_DURATION = 0.9f;

    /**
     * A camera move with no shot of its own: a lurch forward and down with a lean and a wider lens, laid over whatever
     * the viewer is looking through and gone again. What a dash or a heavy landing plays on the player's own camera.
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

    /** Plays {@link #clip} over {@code viewer}'s own camera. */
    @Nullable
    public static SequencePlayer playClip(ServerPlayer viewer) {
        return Sequences.play(viewer.serverLevel(), clip())
                .origin(viewer)
                .viewers(viewer)
                .start();
    }

    /**
     * Plays it in front of {@code viewer}: on {@code bodies} when two were given (the first attacks the second), else
     * on a wandering trader and a villager put up for it.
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
        // laid out from the attacker towards the victim; bodies handed in walk onto their marks, the stand-ins are
        // put on theirs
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
