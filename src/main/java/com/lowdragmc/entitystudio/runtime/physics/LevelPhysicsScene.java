package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.PhysicsWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * A level's physics as the scene of the pose sources in it (doc 56 §20): the level's own MineBox3D world — its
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
    /** The ragdolls down, by the tick each fell: what "the oldest" is told by */
    private final Map<Participant, Long> fallen = new HashMap<>();
    /** The ragdolls this holds now, in the order it held them: the last held is let go first */
    private final Set<Participant> held = new LinkedHashSet<>();

    private long ticks;
    /** At most this many ragdolls move at once; -1 for the side's config, 0 for no limit */
    private int movingRagdollLimit = -1;

    private final List<Participant> overLimit = new ArrayList<>();
    private final Map<Participant, Float> speeds = new HashMap<>();
    /**
     * A ragdoll down for less than this is held only when every older one is: it falls from the pose at rest, the slowest
     * of all, and held then it would stand frozen where it was struck.
     */
    private static final int NEW_FALL_TICKS = 20;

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

    /**
     * The scene the bodies of {@code component} are in: its level's. None for what only stands for a body seen from
     * afar: over ground this client does not have they would stay behind, and meet the body's own when that comes.
     */
    @Nullable
    public static LevelPhysicsScene of(ESComponent component) {
        Level level = component.level();
        Entity host = component.hostEntity();
        return level == null || host != null && ESLevelRuntime.isStandIn(host) ? null : of(level);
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
        fallen.remove(participant);
        held.remove(participant);
    }

    /**
     * At most {@code limit} ragdolls of this level move at once (doc 56 §20.13): past it, the ones that fell first are held
     * where they lie. -1 goes back to the side's config ({@code maxMovingRagdolls}), 0 is no limit.
     */
    public void setMovingRagdollLimit(int limit) {
        movingRagdollLimit = Math.max(-1, limit);
    }

    /** How many ragdolls may move at once here; 0 for no limit. */
    public int movingRagdollLimit() {
        return movingRagdollLimit >= 0
                ? movingRagdollLimit
                : level.isClientSide() ? ESClientConfig.maxMovingRagdolls() : ESServerConfig.maxMovingRagdolls();
    }

    @Override
    public void beforeSteps(LevelPhysics physics) {
        limitRagdolls();
        tell(true);
    }

    /**
     * Ours: UE has no such limit, a game makes its own. Counted before each tick's steps; the ragdolls that move past
     * the limit are held, the slowest first (nearly at rest, its stopping is the least seen, where the oldest may be in
     * mid-air), and those down under a second only after all the rest, oldest first. With room again the last held is
     * let go first, or one held in mid-air when a crowd fell at once would hang there after the rest had come to rest.
     * Asleep ones are free, so are not counted; a live body with an arm simulating is not a ragdoll — held, the arm
     * would hang in the air while the body walked on.
     */
    private void limitRagdolls() {
        ticks++;
        int moving = 0;
        overLimit.clear();
        for (int i = 0; i < participants.size(); i++) {
            Participant participant = participants.get(i);
            Ragdoll state;
            try {
                state = participant.ragdoll();
            } catch (RuntimeException e) {
                takeOut(participant, e);
                i--;
                continue;
            }
            if (state == Ragdoll.NONE) {
                fallen.remove(participant);
                // let go too: one held that stopped being a ragdoll by a path that did not let go first
                // (Update Joints From Animation) would stay static for good, the limit never looking at it again
                if (held.remove(participant)) {
                    participant.releaseRagdoll();
                }
                continue;
            }
            if (state == Ragdoll.MOVING && held.remove(participant)) {
                // let go — by something asked of it (a kick, a wake) or by room again: down again, the newest, or
                // a corpse kicked while the limit is full would be held again before it moved
                fallen.put(participant, ticks);
            } else {
                fallen.putIfAbsent(participant, ticks);
            }
            if (state == Ragdoll.MOVING) {
                moving++;
                overLimit.add(participant);
            }
        }
        int limit = movingRagdollLimit();
        if (moving > limit && limit > 0) {
            speeds.clear();
            for (int i = 0; i < overLimit.size(); i++) {
                Participant participant = overLimit.get(i);
                try {
                    speeds.put(participant, participant.ragdollSpeed());
                } catch (RuntimeException e) {
                    takeOut(participant, e);
                    overLimit.remove(i--);
                    moving--;
                }
            }
            // stable: two alike go in the order they were added
            overLimit.sort(this::holdFirst);
            speeds.clear();
            int toHold = moving - limit;
            for (int i = 0; i < overLimit.size() && toHold > 0; i++) {
                Participant participant = overLimit.get(i);
                try {
                    // it may say no — a push asked for this tick would let it go again in its own beforeTick, and
                    // holding and letting go every tick costs more than the moving it saves; the next oldest instead
                    if (participant.holdRagdoll()) {
                        held.add(participant);
                        toHold--;
                    }
                } catch (RuntimeException e) {
                    takeOut(participant, e);
                }
            }
        } else if (!held.isEmpty() && (limit <= 0 || moving < limit)) {
            List<Participant> holding = new ArrayList<>(held);
            for (int i = holding.size() - 1, room = limit <= 0 ? holding.size() : limit - moving;
                    i >= 0 && room > 0;
                    i--) {
                Participant participant = holding.get(i);
                try {
                    participant.releaseRagdoll();
                    room--;
                } catch (RuntimeException e) {
                    takeOut(participant, e);
                }
            }
        }
        overLimit.clear();
    }

    /** Which of two moving ragdolls the limit holds first. */
    private int holdFirst(Participant a, Participant b) {
        long aDown = fallen.get(a);
        long bDown = fallen.get(b);
        boolean aNew = ticks - aDown < NEW_FALL_TICKS;
        boolean bNew = ticks - bDown < NEW_FALL_TICKS;
        if (aNew != bNew) {
            return aNew ? 1 : -1;
        }
        int bySpeed = aNew ? 0 : Float.compare(speeds.get(a), speeds.get(b));
        return bySpeed != 0 ? bySpeed : Long.compare(aDown, bDown);
    }

    /** A participant that threw, out of the scene alone, said once. */
    private void takeOut(Participant participant, RuntimeException e) {
        participants.remove(participant);
        fallen.remove(participant);
        held.remove(participant);
        EntityStudio.LOGGER.error("[es] a pose source's physics failed in the level's physics and was taken out", e);
        participant.sceneClosed();
    }

    @Override
    public void afterSteps(LevelPhysics physics) {
        tell(false);
    }

    /**
     * One participant that throws is closed out alone, said once: thrown on to the level's physics, it would take this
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
                takeOut(participant, e);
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
        fallen.clear();
        held.clear();
    }
}
