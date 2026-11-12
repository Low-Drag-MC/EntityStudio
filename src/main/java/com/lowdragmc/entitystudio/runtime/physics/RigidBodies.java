package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/** What the rigid bodies on an entity's trees say about the entity. */
public final class RigidBodies {

    private RigidBodies() {}

    /**
     * Whether a root rigid body moves {@code entity} now (doc 56 §21.7 #6): simulating — on a client, simulating on the
     * server — so vanilla's replicated position is not what it is drawn at. Never a living one: vanilla moves those.
     */
    public static boolean drivesEntity(Entity entity) {
        if (entity instanceof LivingEntity) {
            return false;
        }
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return false;
        }
        for (PrefabInstance tree : runtime.all()) {
            RigidBodyComponent body = tree.root().getComponent(RigidBodyComponent.class);
            if (body != null && body.isActive() && body.movesEntityNow()) {
                return true;
            }
        }
        return false;
    }

    /** What a radial push did: whether it reached any body, and whether the entity's root body moves it. */
    public record Pushed(boolean any, boolean drivesEntity) {}

    /**
     * A radial push on every simulating rigid body {@code entity}'s trees carry — a change of velocity of {@code change}
     * at the middle, each from where its centre is, none nearer than {@code innerRadius} or past {@code radius}.
     */
    public static Pushed pushRadially(
            Entity entity,
            double x,
            double y,
            double z,
            float radius,
            float innerRadius,
            float change,
            RadialForceComponent.Falloff falloff) {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return new Pushed(false, false);
        }
        List<RigidBodyComponent> found = new ArrayList<>();
        for (PrefabInstance tree : runtime.all()) {
            tree.root().getComponentsInChildren(RigidBodyComponent.class, found);
        }
        boolean any = false;
        for (RigidBodyComponent body : found) {
            if (body.isActive() && body.isSimulatingPhysics()) {
                any |= body.addRadialImpulseAt(x, y, z, radius, innerRadius, change, falloff, true);
            }
        }
        return new Pushed(any, drivesEntity(entity));
    }
}
