package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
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
 * the other, a camera of the sequence's own swinging round them and pushing in, and a {@code kill} said at the blow —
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
        return Sequence.builder()
                .duration(DURATION)
                .role(ATTACKER, attacker -> {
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
                .role(VICTIM, victim -> {
                    victim.transform(keys -> keys.at(0f, 0f, 0f, 2f).facing(0f, 180f, 0f));
                    victim.event(KILL_TIME, KILL);
                    if (!victimAnimation.isEmpty()) {
                        victim.animation(
                                "",
                                sections ->
                                        sections.section(AnimationTrack.Section.of(victimAnimation, KILL_TIME, 1.2f)));
                    }
                })
                .camera(CAMERA, camera -> camera.transform(keys -> keys.key(0f, 3.5f, 1.8f, -1.5f, 60f, 12f)
                                .key(1.2f, 2.6f, 1.6f, 1f, 90f, 8f)
                                .key(KILL_TIME, 1.6f, 1.5f, 1.4f, 96f, 4f)
                                .key(DURATION, -2.4f, 2.2f, 3.2f, 232f, 18f)
                                .smooth())
                        .property("camera", "fieldOfView", keys -> keys.key(0f, 70f)
                                .key(1.2f, 60f)
                                .key(KILL_TIME, 38f)
                                .key(2.2f, 55f)
                                .key(DURATION, 70f)))
                .cameraCut(shots -> shots.shot(CAMERA, 0f, DURATION))
                .build();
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
        return Sequences.play(level, build(attackerAnimation, victimAnimation))
                .bind(ATTACKER, attacker)
                .bind(VICTIM, victim)
                .origin(attacker)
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
