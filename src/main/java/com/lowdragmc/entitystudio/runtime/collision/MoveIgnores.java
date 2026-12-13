package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.physics.Body;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Whose bodies each entity's own moves pass through in one level ({@link
 * com.lowdragmc.entitystudio.runtime.collision.Body#ignoreWhenMoving}), and MineBox3D kept told (doc 80 §11.20).
 *
 * <p>MineBox3D keeps the list on the body passed through, not on the entity moving ({@link LevelBodies#ignoreEntity}):
 * every body of the level's physics that is part of the actor — {@link LevelBodies#setIgnoredEntity}, how a body's
 * entity is marked — lets the mover through, both ways: its moves, its proxy, and the body pushing it. A body the actor
 * gets later (a rigid body made again, a client's copy sent again) is told at the end of the level tick, so for the
 * rest of the tick it was made in it still stops the mover: telling it where it is made would mean every place that
 * owns bodies kept in step, for one tick of a body remade on the way. Each side keeps its
 * own: a client's copies, and the body a client predicts as its own, are told by the client's list as well as by the
 * server's body (MineBox3D sends what it lets through).
 *
 * <p>A pair lasts while both are in this level: one removed, or gone to another level, is taken back.
 */
public final class MoveIgnores {

    private final Level level;
    /** mover → the actors it passes through, in the order given; never an empty list */
    private final Map<Entity, List<Entity>> ignored = new IdentityHashMap<>();

    public MoveIgnores(Level level) {
        this.level = level;
    }

    @Nullable
    private static MoveIgnores existing(Level level) {
        ESLevelRuntime runtime = ESLevelRuntime.existing(level);
        return runtime == null ? null : runtime.existingMoveIgnores();
    }

    static void ignore(Entity mover, Entity actor, boolean shouldIgnore) {
        if (mover == actor) {
            return;
        }
        MoveIgnores ignores = shouldIgnore ? ESLevelRuntime.of(mover.level()).moveIgnores() : existing(mover.level());
        if (ignores == null) {
            return;
        }
        List<Entity> actors = ignores.ignored.get(mover);
        if (shouldIgnore) {
            if (actors == null) {
                ignores.ignored.put(mover, actors = new ArrayList<>(1));
            }
            if (!actors.contains(actor)) {
                actors.add(actor);
            }
            ignores.tell(mover, actor, true);
        } else if (actors != null && actors.remove(actor)) {
            if (actors.isEmpty()) {
                ignores.ignored.remove(mover);
            }
            ignores.tell(mover, actor, false);
        }
    }

    static List<Entity> of(Entity mover) {
        MoveIgnores ignores = existing(mover.level());
        List<Entity> actors = ignores == null ? null : ignores.ignored.get(mover);
        return actors == null ? List.of() : List.copyOf(actors);
    }

    static void clear(Entity mover) {
        MoveIgnores ignores = existing(mover.level());
        List<Entity> actors = ignores == null ? null : ignores.ignored.remove(mover);
        if (actors != null) {
            for (Entity actor : actors) {
                ignores.tell(mover, actor, false);
            }
        }
    }

    /** Once per level tick, on either side: tells the bodies made since, and takes back what has gone. */
    public static void tick(Level level) {
        MoveIgnores ignores = existing(level);
        if (ignores == null || ignores.ignored.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<Entity, List<Entity>>> movers =
                ignores.ignored.entrySet().iterator();
        while (movers.hasNext()) {
            Map.Entry<Entity, List<Entity>> entry = movers.next();
            Entity mover = entry.getKey();
            boolean moverHere = here(mover, level);
            Iterator<Entity> actors = entry.getValue().iterator();
            while (actors.hasNext()) {
                Entity actor = actors.next();
                boolean keep = moverHere && here(actor, level);
                ignores.tell(mover, actor, keep);
                if (!keep) {
                    actors.remove();
                }
            }
            if (entry.getValue().isEmpty()) {
                movers.remove();
            }
        }
    }

    /** Whether an entity is still one of this level's: removed for any reason, or now in another level, is gone. */
    private static boolean here(Entity entity, Level level) {
        return !entity.isRemoved() && entity.level() == level;
    }

    /**
     * Tells every body of the actor in the level's physics to let the mover through, or to stop. By the mover's tag, so
     * a mover gone from the level is still taken off.
     */
    private void tell(Entity mover, Entity actor, boolean ignore) {
        LevelPhysics physics = LevelPhysics.existing(level);
        if (physics == null) {
            return;
        }
        long owner = EntityShapes.tagOf(actor);
        long moving = EntityShapes.tagOf(mover);
        for (Body body : physics.world().bodies()) {
            if (body.isValid() && body.ignoredTag() == owner && body.ignores(moving) != ignore) {
                body.ignoreTag(moving, ignore);
            }
        }
    }
}
