package com.lowdragmc.entitystudio.runtime.riding;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * A player steering a body other than their own (doc 80 §4.1): what they steer and through which mover, and the
 * riding questions of a body made of a prefab, put to its {@link MountRules}.
 *
 * <p>Steering another body is riding it: the body's controlling passenger ({@code Entity.getControllingPassenger})
 * steers it. Vanilla's rule, so any entity that names a player there — a mod's own class, or a prefab body through its
 * rules — is driven by that player's client, and nothing is registered with EntityStudio for it.
 */
public final class ESRiding {

    private ESRiding() {}

    // ---- what a player steers

    /**
     * The mount {@code player} steers, or null: what they ride when it names them its controlling passenger — Unreal's
     * pawn a player controller possesses, when it is not the player's own.
     */
    @Nullable
    public static Entity controlledMount(Player player) {
        Entity mount = player.getVehicle();
        return mount != null && mount.getControllingPassenger() == player ? mount : null;
    }

    /**
     * The mover {@code player} steers from their client: the one moving the mount they steer, else, riding nothing,
     * their own. Null while they ride something they do not steer, or steer something no mover moves (a vanilla boat):
     * their own mover gives way to what they ride then (doc 80 §4.1.2).
     */
    @Nullable
    public static MovementComponent drivenMover(Player player) {
        if (!player.isPassenger()) {
            return ESEntityRuntime.drivingMover(player);
        }
        Entity mount = controlledMount(player);
        return mount == null ? null : DrivenEntities.drivingMover(mount);
    }

    /**
     * Whose look is {@code body}'s control rotation: the player steering it, else the body's own. Unreal keeps the
     * control rotation on the player controller, so a possessed pawn's is its player's.
     */
    public static Entity lookOf(Entity body) {
        return body.getControllingPassenger() instanceof Player driver ? driver : body;
    }

    // ---- a prefab body's riding questions, for StudioEntity and StudioLivingEntity

    /** The rules a body's prefabs ride by: the first running component implementing them, or null for vanilla's. */
    @Nullable
    public static MountRules rulesOf(Entity mount) {
        List<MountRules> found = ESEntityRuntime.findAll(mount, MountRules.class, new ArrayList<>(1));
        return found.isEmpty() ? null : found.getFirst();
    }

    /** {@link MountRules#canAddPassenger}; null for vanilla's. */
    @Nullable
    public static Boolean canAddPassenger(Entity mount, Entity passenger) {
        MountRules rules = rulesOf(mount);
        return rules == null ? null : rules.canAddPassenger(mount, passenger);
    }

    public static void passengerAdded(Entity mount, Entity passenger) {
        MountRules rules = rulesOf(mount);
        if (rules != null) {
            rules.passengerAdded(mount, passenger);
        }
    }

    public static void passengerRemoved(Entity mount, Entity passenger) {
        MountRules rules = rulesOf(mount);
        if (rules != null) {
            rules.passengerRemoved(mount, passenger);
        }
    }

    /**
     * {@link MountRules#controllingPassenger}. Vanilla asks it many times a tick, so a body nobody rides answers before
     * its prefabs are looked through.
     */
    @Nullable
    public static LivingEntity controllingPassenger(Entity mount) {
        if (mount.getPassengers().isEmpty()) {
            return null;
        }
        MountRules rules = rulesOf(mount);
        return rules == null ? null : rules.controllingPassenger(mount);
    }

    /** {@link MountRules#positionRider}; false for vanilla's. */
    public static boolean positionRider(Entity mount, Entity passenger, Entity.MoveFunction place) {
        MountRules rules = rulesOf(mount);
        return rules != null && rules.positionRider(mount, passenger, place);
    }

    /** {@link MountRules#riderRotation} of whatever {@code rider} rides; null for upright. */
    @Nullable
    public static Quaternionf riderRotation(Entity rider) {
        Entity mount = rider.getVehicle();
        MountRules rules = mount == null ? null : rulesOf(mount);
        return rules == null ? null : rules.riderRotation(mount, rider);
    }

    public static void passengerTurned(Entity mount, Entity passenger) {
        MountRules rules = rulesOf(mount);
        if (rules != null) {
            rules.passengerTurned(mount, passenger);
        }
    }

    /** {@link MountRules#dismountLocation}; null for vanilla's. */
    @Nullable
    public static Vec3 dismountLocation(Entity mount, LivingEntity passenger) {
        MountRules rules = rulesOf(mount);
        return rules == null ? null : rules.dismountLocation(mount, passenger);
    }

    /** {@link MountRules#interact}; null for vanilla's. */
    @Nullable
    public static InteractionResult interact(Entity mount, Player player, InteractionHand hand) {
        MountRules rules = rulesOf(mount);
        return rules == null ? null : rules.interact(mount, player, hand);
    }
}
