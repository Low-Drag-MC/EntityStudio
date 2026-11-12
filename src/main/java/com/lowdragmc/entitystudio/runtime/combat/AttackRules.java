package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>What an attack may hit and how that is counted</b> (doc 41 §7.3) — the object types it may cut,
 * the three rules of the ledger, who is left out, and whether a wall stops it. One set for every way
 * an attack starts: an Attack Window, the {@code Attack Sweep} / {@code Attack Overlap} nodes, and
 * {@link Attacks} from Java.
 *
 * <p>Plain fields, edited in place — the window's {@code Targets} fold draws them — with a setter per
 * field for Java, each answering {@code this}.
 */
public final class AttackRules {

    /**
     * The only object types this attack may cut — empty for everything that answers the swung
     * volume's type (doc 41 §7.3). {@code [es:hurt]} is "authored bodies' parts only": plain
     * Minecraft entities, met as their own box ({@code es:body}), are then left alone.
     */
    @Configurable(name = "es.notify.attack.only_object_types", tips = "es.notify.attack.only_object_types.tips")
    public List<ChannelName> onlyObjectTypes = new ArrayList<>();

    @Configurable(name = "es.notify.attack.sweep", tips = "es.notify.attack.sweep.tips")
    public boolean sweep = true;

    /**
     * <b>A sweep between two ticks follows the pose</b> rather than the straight line between them: the volume's joint
     * chain is turned part of the way, as an animation does between two keys, and the sweep cut into pieces along the
     * arc it makes ({@link PoseFollow}). Off, each tick's sweep is the straight line from the last place to this one.
     *
     * <p>Ours: Unreal ships no melee window, and the one every project writes traces from last frame's socket to this
     * one's — which chords just the same at server rates (a dedicated server ticks at 30 Hz by default,
     * {@code BaseEngine.ini NetServerMaxTickRate}, and a remote player's notifies advance by each of its moves). A
     * Minecraft tick is fifty milliseconds, in which the snow sword's war art turns its blade a hundred and fifty
     * degrees, and the straight line passes inside the body. The in-between is an estimate — each joint turned evenly
     * between two ticks — not the animation re-evaluated. Exactly the casts a straight sweep of the same turn makes
     * ({@link AttackWindow#substeps}), only along the arc. Only a volume on an animated bone follows a pose; a volume on
     * the body itself goes straight either way.
     */
    @Configurable(name = "es.notify.attack.follow_pose", tips = "es.notify.attack.follow_pose.tips")
    public boolean followPose = true;

    @Configurable(name = "es.notify.attack.rehit_seconds", tips = "es.notify.attack.rehit_seconds.tips")
    @ConfigNumber(
            range = {0, 60},
            wheel = 0.05)
    public float reHitSeconds = 0f;

    @Configurable(name = "es.notify.attack.max_hits", tips = "es.notify.attack.max_hits.tips")
    @ConfigNumber(range = {0, 1000})
    public int maxHits = 0;

    @Configurable(name = "es.notify.attack.hit_self", tips = "es.notify.attack.hit_self.tips")
    public boolean hitSelf = false;

    @Configurable(name = "es.notify.attack.hit_vehicle", tips = "es.notify.attack.hit_vehicle.tips")
    public boolean hitVehicle = false;

    /** Off, so a swing does not cut down the player's own wolf or a teammate — see {@link AttackExclusion}. */
    @Configurable(name = "es.notify.attack.hit_allies", tips = "es.notify.attack.hit_allies.tips")
    public boolean hitAllies = false;

    /**
     * <b>A wall between the attacker's eyes and what it struck stops the hit</b> — Minecraft's own melee
     * rule (a player's swing is its crosshair's pick, a mob's {@code MeleeAttackGoal} asks
     * {@code hasLineOfSight}). Unreal's sweeps have no such rule; this is ours, on by default.
     *
     * <p>⚠️ It is what makes "a blade cannot cut through a wall" true: blocks are met along the
     * <b>centre</b> of a sweep only (doc 41 §16.1 #7), so the reach of a blade past its centre line —
     * a swing along a wall, its tip through it — would otherwise find the body on the other side.
     * Floors do not trip it: the point struck or the body's centre in view is enough.
     */
    @Configurable(name = "es.notify.attack.line_of_sight", tips = "es.notify.attack.line_of_sight.tips")
    public boolean lineOfSight = true;

    /**
     * <b>The server decides this window's hits even for a body a player steers</b> — Unreal's
     * {@code AGameplayAbilityTargetActor::ShouldProduceTargetDataOnServer}, off by default as Unreal's is
     * ({@code GameplayAbilityTargetActor.cpp:21}).
     *
     * <p>Off, a window on a montage the steering player's client plays too — <b>predicted</b>, or mirrored from a
     * server-initiated run — also lands what that player sees (doc 32 §10): their client sweeps it and, while it is
     * drawing the body, reports what it met, and the server lands each report it can bear out ({@link #reportTolerance})
     * beside what its own copy sweeps — a copy whose blade runs a tick or more ahead of a body the client's moves
     * carry, and missed what the player watched it cut (doc 32 §9.3, §10.1). On, only the server's own sweep counts. A
     * body no player steers is decided on the server either way, as is a window on a play only the server runs, on a
     * clip, or opened by a script or by Java.
     */
    @Configurable(name = "es.notify.attack.produce_on_server", tips = "es.notify.attack.produce_on_server.tips")
    public boolean produceHitsOnServer = false;

    /**
     * <b>How far the server lets a reported hit be from what it sees</b>, blocks (doc 32 §10.4): the struck body's
     * surface from the point the client reported, and — added to the blade's own reach and to five ticks of the
     * attacker's speed, which cover a body the server runs behind — that point from where the server has the
     * attacker. Covers a target the client drew a little behind where it is. A report whose body is not there is
     * dropped; one out of reach is asked again every tick of the grace, as the body catches up.
     */
    @Configurable(name = "es.notify.attack.report_tolerance", tips = "es.notify.attack.report_tolerance.tips")
    @ConfigNumber(
            range = {0, 8},
            wheel = 0.1)
    public float reportTolerance = 1f;

    /** {@link #onlyObjectTypes} as ids. */
    public List<String> onlyObjectTypeIds() {
        List<String> ids = new ArrayList<>(onlyObjectTypes.size());
        for (ChannelName name : onlyObjectTypes) {
            if (!name.id().isEmpty()) {
                ids.add(name.id());
            }
        }
        return ids;
    }

    public AttackRules onlyObjectTypes(String... objectTypes) {
        onlyObjectTypes = new ArrayList<>(objectTypes.length);
        for (String type : objectTypes) {
            onlyObjectTypes.add(ChannelName.of(type));
        }
        return this;
    }

    public AttackRules sweep(boolean sweep) {
        this.sweep = sweep;
        return this;
    }

    public AttackRules followPose(boolean followPose) {
        this.followPose = followPose;
        return this;
    }

    public AttackRules reHitSeconds(float seconds) {
        this.reHitSeconds = Math.max(0f, seconds);
        return this;
    }

    public AttackRules maxHits(int maxHits) {
        this.maxHits = Math.max(0, maxHits);
        return this;
    }

    public AttackRules hitSelf(boolean hitSelf) {
        this.hitSelf = hitSelf;
        return this;
    }

    public AttackRules hitVehicle(boolean hitVehicle) {
        this.hitVehicle = hitVehicle;
        return this;
    }

    public AttackRules hitAllies(boolean hitAllies) {
        this.hitAllies = hitAllies;
        return this;
    }

    public AttackRules lineOfSight(boolean lineOfSight) {
        this.lineOfSight = lineOfSight;
        return this;
    }

    public AttackRules produceHitsOnServer(boolean produceHitsOnServer) {
        this.produceHitsOnServer = produceHitsOnServer;
        return this;
    }

    public AttackRules reportTolerance(float blocks) {
        this.reportTolerance = Math.max(0f, blocks);
        return this;
    }
}
