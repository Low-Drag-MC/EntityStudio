package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;

/**
 * The built-in player's cape as cloth (doc 72 §9): the cloak's box, drawn, follows the sheet under it
 * ({@link PlayerModelAssets#CLOAK_DRAWN}, {@link PlayerModelAssets#CLOAK_SHEET}), its top row held to the back and the
 * rest free; and the boxes of the body it hangs against, so a crouch or a stride does not push it into the body.
 *
 * <p>Made here from the bundle's own mesh rather than baked, so they fit whatever mesh the bundle has, and each is one
 * place to read what the cape is.
 */
public final class PlayerCape {

    /** One pixel of the model, blocks: vanilla's 15/16 player, 32 pixels tall. */
    static final float PIXEL = PlayerPrefab.HEIGHT / 32f;

    /** How far the cape's free edge may swing from where it hangs at rest, blocks: past straight out behind. */
    static final float REACH = 1.1f;

    /**
     * Blocks: half the cape's depth, so the drawn box, a face half a pixel to either side of the sheet, stays out of
     * what the sheet is kept off.
     */
    static final float THICKNESS = 0.5f * PIXEL;

    /**
     * How hard the air holds the cape back, its drag and lift: ten and six times the cloth defaults, which in
     * Minecraft's gravity (three times the Earth's) barely lift a cape behind a running player. At these it streams out
     * about as far as vanilla swings its own: some 40 degrees walking, 48 to 51 sprinting.
     */
    static final float DRAG = 0.35f;

    static final float LIFT = 0.2f;

    /** The share of its speed the cape loses each sixtieth of a second: it settles in a moment once the body stops. */
    static final float DAMPING = 0.05f;

    /**
     * Blocks: the backstop's radius at the top row, nothing at the free edge. It keeps the cape from falling back past
     * where it rests, tipped out as vanilla's does, where it hangs from the shoulders, and leaves the rest to lie over
     * the body when the body leans into it (a crouch) rather than stand off it like a board.
     */
    static final float BACKSTOP = 0.5f;

    /**
     * Blocks a second along each of the cape's axes: the most of the body's speed the cape feels (three quarters of a
     * move is felt: a sprint about 4, a jump 6), the rest carried with the body. Another player's short teleport is
     * drawn slid over three ticks at up to 50 blocks a second, as is a launch; felt in full, that flings the cape back
     * through the body. A player put somewhere outright is carried regardless (the tree's frame says it teleported).
     */
    static final float MAX_FELT_SPEED = 6f;

    private PlayerCape() {}

    /** The cape's cloth on {@code cloak}, the bundle's cloak mesh, under {@code meshRef}. */
    static ClothAsset cloth(String meshRef, Mesh cloak, String collisionRef) {
        ClothAsset cape =
                ClothAsset.create(meshRef, cloak, PlayerModelAssets.CLOAK_DRAWN, PlayerModelAssets.CLOAK_SHEET);
        cape.physicsAsset = collisionRef;
        // held along the top, and the further down the further it may swing
        ClothMask reach = cape.enabledMask(ClothTarget.MAX_DISTANCE);
        reach.name = "Reach";
        float top = Float.NEGATIVE_INFINITY, bottom = Float.POSITIVE_INFINITY;
        float[] at = cape.particlePositions;
        for (int i = 1; i < at.length; i += 3) {
            top = Math.max(top, at[i]);
            bottom = Math.min(bottom, at[i]);
        }
        float[] held = new float[reach.values.length];
        for (int p = 0; p < reach.values.length; p++) {
            reach.values[p] = Math.clamp((top - at[3 * p + 1]) / (top - bottom), 0f, 1f);
            held[p] = 1 - reach.values[p];
        }
        cape.masks.add(new ClothMask("Held Back", ClothTarget.BACKSTOP_RADIUS, true, held));
        cape.config.maxDistance.set(0, REACH);
        cape.config.backstopRadius.set(0, BACKSTOP);
        cape.config.backstopDistance.set(0, 0);
        cape.config.collisionThickness = THICKNESS;
        cape.config.damping = DAMPING;
        cape.config.drag.set(DRAG, 1);
        cape.config.lift.set(LIFT, 1);
        cape.config.enableLinearVelocityClamping = true;
        cape.config.maxLinearVelocity.set(MAX_FELT_SPEED);
        return cape;
    }

    /**
     * What the cape meets: the torso's three parts and the thighs, each a box the size of the model's, on its bone. The
     * torso's bones share it over bands (doc 71 §26): each box is where its bone carries at least half, and half a pixel
     * into the next, so a bend opens no gap between two. A box and not a capsule: a block body has flat sides and square
     * corners, and a capsule the width of the back would stand proud of it at the middle or leave its corners bare.
     */
    static PhysicsAsset collision() {
        PhysicsAsset asset = new PhysicsAsset();
        // pixels: the bone's place in the model, then the box's corners, as spec.py has them
        box(asset, "chest", 0, 19, 0, -4, 18.5f, -2, 4, 24, 2);
        box(asset, "spine", 0, 15, 0, -4, 14.5f, -2, 4, 19.5f, 2);
        box(asset, "hips", 0, 12, 0, -4, 12, -2, 4, 15.5f, 2);
        box(asset, "upper_leg_l", 2, 12, 0, 0, 6, -2, 4, 12, 2);
        box(asset, "upper_leg_r", -2, 12, 0, -4, 6, -2, 0, 12, 2);
        return asset;
    }

    private static void box(
            PhysicsAsset asset,
            String bone,
            float boneX,
            float boneY,
            float boneZ,
            float x0,
            float y0,
            float z0,
            float x1,
            float y1,
            float z1) {
        PhysicsBody body = new PhysicsBody();
        body.bone = bone;
        PhysicsShape shape = PhysicsShape.box((x1 - x0) / 2 * PIXEL, (y1 - y0) / 2 * PIXEL, (z1 - z0) / 2 * PIXEL);
        shape.center.set(
                ((x0 + x1) / 2 - boneX) * PIXEL, ((y0 + y1) / 2 - boneY) * PIXEL, ((z0 + z1) / 2 - boneZ) * PIXEL);
        body.shapes.add(shape);
        asset.bodies.add(body);
    }
}
