package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.minebox3d.mc.CollisionCategories;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.PhysicsWorld;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import com.lowdragmc.minebox3d.physics.WorldDef;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A physics scene of its own</b> — the editor preview's, as UE's preview scene has its own physics scene: a private
 * world with a floor that can be switched on and gravity that can be switched off, stepped as MineBox3D steps a level's
 * physics (a tick is {@link #STEPS_PER_TICK} steps of a sixtieth of a second, {@link #SUB_STEPS} sub-steps each, so what is
 * tuned here behaves so in the game) but on its owner's clock: {@link #advance} with the time a drawn frame took. Made, used
 * and closed on one thread.
 */
public final class PreviewPhysicsScene implements PhysicsScene, AutoCloseable {

    public static final float TICK = 1 / 20f;
    /** MineBox3D's {@code LevelPhysics.Settings} defaults */
    public static final int STEPS_PER_TICK = 3;

    public static final int SUB_STEPS = 4;
    /** A frame that stalled runs this much at most, not a burst of ticks to catch up */
    public static final float MAX_CATCH_UP = 0.25f;
    /** Half the floor's width: far past where a body falls */
    private static final float FLOOR_HALF = 64;

    private final PhysicsWorld world;
    private final List<Participant> participants = new ArrayList<>();

    @Nullable
    private Body floor;

    private float accumulated;

    public PreviewPhysicsScene() {
        world = PhysicsWorld.create(new WorldDef().gravity(0, LevelPhysics.GRAVITY, 0));
    }

    @Override
    public PhysicsWorld world() {
        return world;
    }

    /** Gravity straight down at {@code y} blocks/s² — a level's is {@link LevelPhysics#GRAVITY}, none is 0. */
    public void setGravity(float y) {
        world.setGravity(0, y, 0);
    }

    /**
     * A floor whose top is at {@code height}, or none — UE's Enable Floor Collisions. Terrain to the bodies: one that does not
     * collide with blocks falls through it.
     */
    public void setFloor(boolean on, float height) {
        if (floor != null) {
            floor.destroy();
            floor = null;
        }
        if (on) {
            floor = world.createBody(new BodyDef()
                    .type(BodyType.STATIC)
                    .position(0, height - 0.5, 0)
                    .name("floor"));
            floor.createShape(
                    new ShapeDef().filter(CollisionCategories.TERRAIN, ~0L, 0),
                    Geometry.Box.of(FLOOR_HALF, 0.5f, FLOOR_HALF));
        }
    }

    public boolean hasFloor() {
        return floor != null;
    }

    /** Runs the ticks {@code seconds} of the owner's time make up; what is left over is the next draw's partial tick. */
    public int advance(float seconds) {
        accumulated += Math.min(Math.max(seconds, 0), MAX_CATCH_UP);
        int ticks = 0;
        while (accumulated >= TICK) {
            accumulated -= TICK;
            tick();
            ticks++;
        }
        return ticks;
    }

    /** One tick: everything in the scene told, the steps, everything told again. */
    public void tick() {
        List<Participant> now = List.copyOf(participants);
        for (Participant participant : now) {
            participant.beforeTick(TICK);
        }
        world.beginInterpolationFrame();
        float step = TICK / STEPS_PER_TICK;
        for (int i = 0; i < STEPS_PER_TICK; i++) {
            world.step(step, SUB_STEPS);
        }
        for (Participant participant : now) {
            participant.afterTick();
        }
    }

    @Override
    public float partialTick() {
        return accumulated / TICK;
    }

    @Override
    public void add(Participant participant) {
        if (!participants.contains(participant)) {
            participants.add(participant);
        }
    }

    @Override
    public void remove(Participant participant) {
        participants.remove(participant);
    }

    @Override
    public void close() {
        participants.clear();
        world.close();
    }
}
