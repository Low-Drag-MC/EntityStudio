package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.minebox3d.physics.PhysicsWorld;

/**
 * <b>Where a pose source's bodies are simulated</b> (doc 56 §7.1, §17.13): a MineBox3D world stepped by its owner a
 * Minecraft tick at a time, everything simulated in it told before each tick (what follows the animation goes where the
 * animation is) and after it (joints that broke). What draws reads the bodies between the last two ticks, at
 * {@link #partialTick()}. The editor's preview has one of its own ({@link PreviewPhysicsScene}); the game's are the levels'
 * (doc 56 batch 3).
 */
public interface PhysicsScene {

    /** Something simulated in a scene: a pose source's bodies. */
    interface Participant {

        /** Before a tick's steps. */
        void beforeTick(float tickSeconds);

        /** After them. */
        void afterTick();

        /** The scene is going (its level unloaded): its bodies with it, and the scene forgotten. */
        default void sceneClosed() {
        }
    }

    /** The scene's world; used on its thread only. */
    PhysicsWorld world();

    /** How far the draw is between the last two ticks, 0 to 1. */
    float partialTick();

    void add(Participant participant);

    void remove(Participant participant);
}
