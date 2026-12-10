package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import java.util.List;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Who rides what, on any entity (doc 80 §11.5): the body an actor sits on, the bodies sitting on it, and which of them
 * steers it. So a graph finds what its own body rides — an animation reaching for a steering wheel, a script reading
 * the horse under it — and what rides it.
 *
 * <p>Minecraft keeps who rides what on every entity and tells every client that sees it, so each side answers the
 * same.
 *
 * @implNote Unreal's {@code AActor::GetAttachParentActor} and {@code GetAttachedActors}: a character in a vehicle is
 *           attached to it there, and an animation blueprint finds the vehicle through its owner's attach parent.
 */
@ScriptClass(category = "es_riding")
public final class RidingLibrary {

    private RidingLibrary() {}

    /**
     * What the actor sits on; nothing when it rides nothing. Only the body right under it: on a horse that rides a
     * boat, the horse.
     *
     * @param actor who; unwired, this script's own body
     */
    @Nullable
    @ScriptCallable(
            pure = true,
            keywords = {"ride", "riding", "seat", "car", "horse", "attach parent"})
    public static Entity getVehicle(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return actor == null ? null : actor.getVehicle();
    }

    /**
     * The lowest body under the actor, the one the rest ride on; nothing when it rides nothing. On a horse that rides a
     * boat, the boat.
     *
     * @param actor who; unwired, this script's own body
     */
    @Nullable
    @ScriptCallable(
            pure = true,
            keywords = {"ride", "riding", "bottom", "outermost"})
    public static Entity getRootVehicle(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return actor == null || !actor.isPassenger() ? null : actor.getRootVehicle();
    }

    /**
     * Whether the actor sits on anything.
     *
     * @param actor who; unwired, this script's own body
     */
    @ScriptCallable(
            pure = true,
            keywords = {"ride", "riding", "seated", "in vehicle"})
    public static boolean isPassenger(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return actor != null && actor.isPassenger();
    }

    /**
     * Who sits on the actor, only those right on it, in the order the body keeps them: a player getting on goes ahead
     * of mobs already there. Empty when nobody does.
     *
     * @param actor on whom; unwired, this script's own body
     */
    @ScriptCallable(
            pure = true,
            keywords = {"riders", "seated", "attached actors"})
    public static List<Entity> getPassengers(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return actor == null ? List.of() : List.copyOf(actor.getPassengers());
    }

    /**
     * Who steers the actor: the passenger it lets drive, as the body itself decides — a boat its first passenger, a
     * saddled horse its rider, a prefab body its {@link Rideable}. Nothing when nobody steers it, even with passengers
     * on it.
     *
     * @param actor whose; unwired, this script's own body
     */
    @Nullable
    @ScriptCallable(
            pure = true,
            keywords = {"driver", "rider", "steer", "pilot"})
    public static Entity getControllingPassenger(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return actor == null ? null : actor.getControllingPassenger();
    }
}
