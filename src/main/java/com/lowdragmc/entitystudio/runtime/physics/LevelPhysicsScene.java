package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.PhysicsWorld;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>A level's physics as the scene of the pose sources in it</b> (doc 56 §20): the level's own MineBox3D world — its
 * crates', ES's collision volumes' — where a ragdoll meets the blocks, the level's rigid bodies and the other ragdolls. Its
 * participants are told on either side of the level physics' steps, as Unreal's skeletal mesh ticks before physics and
 * blends after it; what draws reads the bodies between the last two ticks. One a level a side, on the level's thread, gone
 * with the level ({@link #unload}).
 */
public final class LevelPhysicsScene implements PhysicsScene, LevelPhysics.TickListener {

    private static final Map<Level, LevelPhysicsScene> SCENES = new ConcurrentHashMap<>();
    private static final float TICK_SECONDS = 1 / 20f;

    private final Level level;
    private final LevelPhysics physics;
    private final List<Participant> participants = new ArrayList<>();
    /** The level's: the scene is made from its tick or its calls, and its world is that thread's */
    private final Thread thread = Thread.currentThread();
    private boolean closed;

    private LevelPhysicsScene(Level level, LevelPhysics physics) {
        this.level = level;
        this.physics = physics;
        physics.addTickListener(this);
    }

    /** Whether the caller is on the level's thread, the one its bodies may be read on. */
    public boolean onItsThread() {
        return Thread.currentThread() == thread;
    }

    /**
     * The level's scene, made with its physics on first use; null where there is no physics — no natives for this
     * platform, or asked off the level's thread.
     */
    @Nullable
    public static LevelPhysicsScene of(Level level) {
        LevelPhysicsScene found = SCENES.get(level);
        if (found != null && !found.closed && LevelPhysics.existing(level) == found.physics) {
            return found;
        }
        LevelPhysics physics;
        try {
            physics = LevelPhysics.of(level);
        } catch (WrongThreadException wrong) {
            return null;
        }
        if (physics == null) {
            return null;
        }
        // the level's physics was made again (the old one closed): a scene on the new one, the old one's bodies gone
        if (found != null) {
            found.close();
        }
        LevelPhysicsScene made = new LevelPhysicsScene(level, physics);
        SCENES.put(level, made);
        return made;
    }

    /** The level's scene if anything made one. */
    @Nullable
    public static LevelPhysicsScene existing(Level level) {
        return SCENES.get(level);
    }

    /** A level that unloaded takes its scene with it, and every body in it. */
    public static void unload(Level level) {
        LevelPhysicsScene found = SCENES.remove(level);
        if (found != null) {
            found.close();
        }
    }

    public Level level() {
        return level;
    }

    /** Whether anything is simulated in it. */
    public boolean isEmpty() {
        return participants.isEmpty();
    }

    @Override
    public PhysicsWorld world() {
        return physics.world();
    }

    /** A client draws between ticks; a server has only the tick. */
    @Override
    public float partialTick() {
        return level.isClientSide() ? FrameTime.partialTicks() : 1f;
    }

    @Override
    public void add(Participant participant) {
        if (!closed && !participants.contains(participant)) {
            participants.add(participant);
        }
    }

    @Override
    public void remove(Participant participant) {
        participants.remove(participant);
    }

    @Override
    public void beforeSteps(LevelPhysics physics) {
        tell(true);
    }

    @Override
    public void afterSteps(LevelPhysics physics) {
        tell(false);
    }

    /**
     * ⚠️ One participant that throws is closed out alone, said once: thrown on to the level's physics, it would take this
     * scene off its listeners and every ragdoll in the level with it.
     */
    private void tell(boolean before) {
        for (Participant participant : List.copyOf(participants)) {
            try {
                if (before) {
                    participant.beforeTick(TICK_SECONDS);
                } else {
                    participant.afterTick();
                }
            } catch (RuntimeException e) {
                participants.remove(participant);
                EntityStudio.LOGGER.error("[es] a pose source's physics failed in the level's physics and was taken out", e);
                participant.sceneClosed();
            }
        }
    }

    private void close() {
        if (closed) {
            return;
        }
        closed = true;
        physics.removeTickListener(this);
        for (Participant participant : List.copyOf(participants)) {
            participant.sceneClosed();
        }
        participants.clear();
    }
}
