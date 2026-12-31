package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What a playing leaves to the one taking its place ({@link SequencePlayer#giveWay}): an editor's preview changed is
 * played anew, several times a second while something is dragged, and what both playings have must not be gone from the
 * picture in between.
 *
 * <p>The bodies the old one made stand until the new one has taken those it would make alike. Whatever else can only go
 * once the new one has begun (a view, which the new one's camera may take over) waits here for {@link #close}.
 */
final class SequenceHandover {

    /** What a playing made for one of its bindings: a spawned body, or a tree of its own. */
    record Made(SequenceBinding binding, SequenceTarget target, int prefabs) {

        static Made of(SequenceBinding binding, SequenceTarget target) {
            return new Made(binding, target, PrefabLoader.generation());
        }

        /** Whether it is what {@code wanted} would be made as now, and can be put back to how it was made. */
        private boolean serves(SequenceBinding wanted) {
            boolean alike = binding.kind() == wanted.kind()
                    && binding.isLocal() == wanted.isLocal()
                    && binding.prefab().equals(wanted.prefab())
                    && binding.settings().equals(wanted.settings())
                    && (binding.kind().isBuiltIn() || prefabs == PrefabLoader.generation());
            if (!alike) {
                return false;
            }
            PrefabInstance local = target.local();
            Entity body = target.entity();
            // a passenger is where what it rides is, wherever it is put
            if (local != null ? local.isDestroyed() : body == null || !body.isAlive() || body.isPassenger()) {
                return false;
            }
            // one the physics moves keeps its turn and its motion wherever it is put
            return target.find(RigidBodyComponent.class, each -> each.isRoot() && each.isSimulatingPhysics()) == null;
        }

        private void standAt(SequenceOrigin origin) {
            PrefabInstance local = target.local();
            Entity body = target.entity();
            if (local != null) {
                local.place(origin.position(), origin.treeRotation());
            } else if (body != null) {
                Simulations.moveTo(body, origin.position(), origin.yaw(), 0f);
            }
        }

        void takeAway() {
            LocalPrefabs.destroy(target.local());
            Entity body = target.entity();
            if (body != null) {
                body.discard();
            }
        }
    }

    private final int id;
    private final int seed;
    private final List<UUID> told;
    private final Map<UUID, Made> made;
    private final List<Runnable> after = new ArrayList<>();

    SequenceHandover(SequencePlayer from, Map<UUID, Made> made) {
        this.id = from.id();
        this.seed = from.seed();
        this.told = from.told();
        this.made = new HashMap<>(made);
    }

    /** The playing that gave way, as both sides number it. */
    int id() {
        return id;
    }

    int seed() {
        return seed;
    }

    /** The clients that still play the one that gave way. */
    List<UUID> told() {
        return told;
    }

    /** What the old playing made for {@code binding}, standing at {@code origin} and the taker's now; null for none. */
    @Nullable
    Made take(SequenceBinding binding, SequenceOrigin origin) {
        Made left = made.get(binding.id());
        if (left == null || !left.serves(binding)) {
            return null;
        }
        made.remove(binding.id());
        left.standAt(origin);
        return new Made(binding, left.target(), left.prefabs());
    }

    /** Whether {@code body} is one the old playing made, not taken yet. */
    boolean made(Entity body) {
        return made.values().stream().anyMatch(each -> each.target().entity() == body);
    }

    void afterwards(Runnable step) {
        after.add(step);
    }

    void takeAwayMade() {
        List<Made> left = List.copyOf(made.values());
        made.clear();
        left.forEach(each -> guarded(each::takeAway));
    }

    /** The new playing has begun, or could not: what it did not take goes. */
    void close() {
        takeAwayMade();
        List<Runnable> steps = List.copyOf(after);
        after.clear();
        steps.forEach(SequenceHandover::guarded);
    }

    private static void guarded(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.error("[es] a playing of a sequence threw giving way to the next", e);
        }
    }
}
