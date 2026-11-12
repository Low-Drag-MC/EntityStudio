package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.ShapeOutline;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.combat.AttackWindow;
import com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>Colliders drawn in the world, under F3+B</b> — beside the box vanilla already draws.
 *
 * <p>The same switch, deliberately: {@code F3+B} is the gesture a Minecraft player already knows for
 * "show me the shapes", and a collider is a shape. Giving it a switch of its own would be a second
 * thing to find out about, and one nobody would find.
 *
 * <p>⚠️ This is not the editor's gizmo ({@code gui/editor/prefab/ColliderGizmo}) and cannot be. That
 * one draws in the <b>object's</b> space, from the authored offset, inside the editor's viewport;
 * this draws in <b>level</b> space, from where the volume actually is this frame, in a running game
 * — which is exactly the difference worth seeing. A volume drawn here at the wrong place is the bug
 * the editor's outline could never show, because in the editor there is no pose evaluation to be
 * behind and no server deciding not to have one.
 *
 * <p>⚠️ <b>A volume switched off is not drawn</b>, as Unreal's Show Collision draws a shape only while
 * its collision is enabled ({@code SphereComponent.cpp:177}) — so a blade an attack window borrows is
 * there for its swing and gone after it. One switched on but <b>out of the world</b> is drawn faded
 * where it is (its body switched off, a machine with no collision backend) — or not at all, when
 * there is nowhere honest to put it: a bone-mounted collider whose joint is not being posed has no
 * place this frame either.
 *
 * <p>⚠️⚠️ <b>Drawn where it is this frame, or not at all.</b> A volume out of the world keeps the place
 * its last placement gave it, and drawing that froze every blade's outline in the air where its swing
 * ended — until the next swing moved it or the prefab was changed ({@code ColliderComponent#hasDrawnPlace}).
 *
 * <h2>The colours answer three questions (doc 41 §13.3)</h2>
 *
 * <ul>
 *   <li><b>What is it</b> — one colour per object type: green for {@code es:hurt}, amber for
 *       {@code es:attack}, blue for {@code es:trigger}, and a colour of its own for every other type a
 *       project registers. <b>Faded</b>: switched on, but out of the world.</li>
 *   <li><b>Is a window swinging it</b> — <b>red</b>, drawn from the window this instant, which is the
 *       only way to see a shape a notify carries on a bone: that volume is not a collider and exists for
 *       as long as the window does ({@code OpenAttackWindows}).</li>
 *   <li><b>Did something just come in</b> — <b>white</b> for a moment after the volume begins an overlap.</li>
 * </ul>
 */
public final class ColliderOutlines {

    private ColliderOutlines() {}

    private static final int HURT = 0x56C271;
    /**
     * A volume that can <b>hurt</b> somebody, in a colour that says so.
     *
     * <p>⚠️ Every volume used to be the same green, which made the one thing an author is usually
     * looking for — "where does my sword actually reach" — indistinguishable from the hit boxes it is
     * swinging through. The object type is the only thing that knows which is which.
     */
    private static final int ATTACK = 0xFFA53C;

    private static final int TRIGGER = 0x4FA3FF;
    private static final int BODY = 0xE0E0E0;
    private static final int WORLD = 0xA0784B;
    private static final int LIT = 0xFF000000;
    private static final int FADED = 0x60000000;
    /** An attack window that is <b>open right now</b>: the volume being swept, this instant. */
    private static final int SWINGING = 0xFFFF3C3C;

    private static final int JUST_BEGAN = 0xFFFFFFFF;
    /** How long a begun overlap stays white: one tick is three frames at sixty, too short to notice. */
    private static final long FLASH_TICKS = 4;

    /**
     * Draws every collider in the level, in level space, with the camera already offset out.
     *
     * <p><b>The pass, not just the geometry</b>: this owns its own flush and depth state, because it
     * owns the switch. Doing it at the call site meant paying two buffer flushes and a depth toggle on
     * every frame of a game with the debug view off, and asking two places to agree about when to.
     *
     * <p>⚠️ <b>Vanilla's pending lines go out first, with the depth test still on.</b> Its own hit boxes
     * and the red eye-line are queued into this very buffer during the entity pass and are still
     * pending here; flushing them alongside ours would draw Minecraft's boxes through terrain too.
     * Suppressing one thing and taking a neighbouring one with it is the mistake this project has made
     * four times ({@code entitystudio-suppression-cost}).
     *
     * <p>⚠️⚠️ Ours are drawn with <b>no depth test</b>, so the outlines show THROUGH the body. A volume is
     * inside the body it wraps by definition, so lines that lost to the model's depth buffer were
     * invisible in exactly the case somebody turns this on for — which is what "I cannot tell what
     * shape it is" was about. The editor's viewport has had the same rule since it was written
     * ({@code PrefabSceneAdapter.drawGizmos}), and a debug overlay that shows two different pictures
     * of one volume is worse than either.
     *
     * <p>⚠️⚠️⚠️ With a render type that has no depth test ({@link ESRenderTypes#xrayLines}), not by
     * switching the test off around a flush of {@code lines()}: that type's own depth shard switches it
     * back on as it draws. This method did exactly that for a long time, the outlines were hidden inside
     * every body, and the comment here said they were not — until a fox stood in front of
     * {@code es_collider_outline}'s capsule and cut its circles in half.
     */
    public static void render(PoseStack poseStack, MultiBufferSource.BufferSource bufferSource, Vec3 camera) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !minecraft.getEntityRenderDispatcher().shouldRenderHitBoxes()) {
            return;
        }
        // ⚠️⚠️ Joined before anything here reads a pose. This pass runs at AFTER_ENTITIES, which is
        // BEFORE the RenderFrameEvent.Post backstop, so on a frame where nothing with a mount was drawn
        // the workers can still be inside their evaluation — and everything below reads their output: a
        // bone-mounted collider's world position, and every body of a physics chain. A half-written pose
        // is the mild case; {@code AnimDynamicsChain.build} publishes its new bodyCount before the array
        // that goes with it, so a chain that grows while this is on can hand out an index past the end.
        ESAnimParallel.await();
        bufferSource.endBatch(RenderType.lines());
        drawOutlines(poseStack, bufferSource, camera, minecraft);
        bufferSource.endBatch(ESRenderTypes.xrayLines());
    }

    /** This frame's outlines kept on the GPU — volumes and assets' bodies */
    private static final ModelPass.Queue KEPT = new ModelPass.Queue();

    private static final Matrix4f PLACED = new Matrix4f();

    /** A volume's outline by what it is drawn from: the kind and the numbers that kind reads */
    private record OutlineKey(EsShape.Kind kind, float radius, float halfHeight, float hx, float hy, float hz) {
        static OutlineKey of(EsShape shape) {
            return switch (shape.kind) {
                case BOX ->
                    new OutlineKey(shape.kind, 0, 0, shape.halfExtents.x, shape.halfExtents.y, shape.halfExtents.z);
                case SPHERE -> new OutlineKey(shape.kind, shape.radius, 0, 0, 0, 0);
                case CAPSULE -> new OutlineKey(shape.kind, shape.radius, shape.halfHeight, 0, 0, 0);
            };
        }
    }

    /** Volumes' outlines on the GPU, white, in their own space; a growing body makes new ones, so it is bounded */
    private static final Map<OutlineKey, VertexBuffer> OUTLINES = new HashMap<>();

    private static final int OUTLINES_AT_MOST = 512;

    @Nullable
    private static VertexBuffer outline(EsShape shape) {
        OutlineKey key = OutlineKey.of(shape);
        VertexBuffer mesh = OUTLINES.get(key);
        if (mesh == null && !OUTLINES.containsKey(key)) {
            if (OUTLINES.size() >= OUTLINES_AT_MOST) {
                // ⚠️ closed after this frame: draws of them may be queued already
                List<VertexBuffer> dropped = new ArrayList<>(OUTLINES.values());
                OUTLINES.clear();
                RenderSystem.recordRenderCall(() -> dropped.forEach(ColliderOutlines::close));
            }
            List<float[]> lines = ShapeOutline.edges(shape);
            mesh = ModelPass.upload(ESRenderTypes.xrayLines(), out -> {
                Vector3f a = new Vector3f(), b = new Vector3f();
                for (float[] line : lines) {
                    segment(out, IDENTITY, a.set(line[0], line[1], line[2]), b.set(line[3], line[4], line[5]), -1);
                }
            });
            OUTLINES.put(key, mesh);
        }
        return mesh;
    }

    private static final Matrix4f IDENTITY = new Matrix4f();

    private static void close(@Nullable VertexBuffer mesh) {
        if (mesh != null) {
            mesh.close();
        }
    }

    /** The outlines kept on the GPU, given back (render thread, between frames). */
    public static void releaseAll() {
        OUTLINES.values().forEach(ColliderOutlines::close);
        OUTLINES.clear();
        KEPT.clear();
    }

    private static void drawOutlines(
            PoseStack poseStack, MultiBufferSource.BufferSource bufferSource, Vec3 camera, Minecraft minecraft) {
        VertexConsumer buffer = bufferSource.getBuffer(ESRenderTypes.xrayLines());
        OutlineView view = OutlineView.current();
        if (view.colliders()) {
            List<ColliderComponent> colliders = new ArrayList<>();
            long now = minecraft.level.getGameTime();
            for (ESEntityRuntime runtime : ESLevelRuntime.tracked(minecraft.level)) {
                Entity host = runtime.entity();
                if (host == null || !host.isAlive()) {
                    continue;
                }
                colliders.clear();
                for (PrefabInstance tree : runtime.all()) {
                    tree.root().getComponentsInChildren(ColliderComponent.class, colliders);
                }
                for (ColliderComponent collider : colliders) {
                    if (shows(collider)) {
                        draw(poseStack, camera, collider, now);
                    }
                }
            }
            drawOpenWindows(poseStack, camera, minecraft);
        }
        if (view.physics()) {
            // the physics on a body, on the same switch: the other thing about it that is invisible under its own
            // skin, and the one that only misbehaves once something is carrying it
            AnimDynamicsOutlines.draw(poseStack, buffer, camera, minecraft, FrameTime.partialTicks());
            PhysicsBodyOutlines.draw(poseStack, buffer, KEPT, camera, minecraft, FrameTime.partialTicks());
        }
        // in the order they were always drawn: what is written so far, the outlines kept on the GPU over it, then the
        // physics' joints and the rest over those
        bufferSource.endBatch(ESRenderTypes.xrayLines());
        KEPT.flush(ESRenderTypes.xrayLines());
        buffer = bufferSource.getBuffer(ESRenderTypes.xrayLines());
        PhysicsBodyOutlines.drawHeldBack(buffer, poseStack.last().pose());
        if (view.animation()) {
            // where a montage is being bent toward, and what the feet are doing — the other half of "the pose is not
            // what I authored", and the only place it can be seen on real ground (the editor's preview has a flat
            // plane)
            WarpTargetOutlines.draw(poseStack, buffer, camera, minecraft);
            FootPlacementOutlines.draw(poseStack, buffer, camera, minecraft, FrameTime.partialTicks());
        }
    }

    /**
     * <b>Whether F3+B draws this volume</b>: switched on — Unreal's Show Collision draws a shape only
     * while its collision is enabled ({@code SphereComponent.cpp:177}, {@code BoxComponent.cpp:216},
     * {@code CapsuleComponent.cpp:80}), so an attack volume is there during its swing and gone after —
     * and somewhere honest to draw it ({@link ColliderComponent#hasDrawnPlace}).
     */
    public static boolean shows(ColliderComponent collider) {
        return collider.isActive() && collider.isCollisionEnabled() && collider.hasDrawnPlace();
    }

    /**
     * <b>The volumes an attack window is swinging right now.</b>
     *
     * <p>Drawn from the window rather than from the tree, because a window's volume need not be a
     * collider at all: an {@code Attack Window} in Shape mode carries its own shape on a bone, and
     * that shape is on nothing an outline could otherwise find. It is also the only drawing that says
     * <i>when</i> — an author asking "is my blade live during the swing" is asking about the window,
     * not about the collider.
     *
     * <p>⚠️ Filtered by level: both sides open windows on the same body in single player, and this
     * client only draws its own — otherwise every swing would be two outlines a tick apart, and a
     * server-side one would be drawn over an entity the client is not even tracking.
     */
    private static void drawOpenWindows(PoseStack poseStack, Vec3 camera, Minecraft minecraft) {
        List<AttackWindow> open = OpenAttackWindows.view();
        if (open.isEmpty()) {
            return;
        }
        Matrix4f pose = poseStack.last().pose();
        // the iterator, not size()/get(i): it walks a snapshot, and an integrated server closing a window
        // between the two calls threw on the render thread
        for (AttackWindow window : open) {
            Entity attacker = window.info().attacker();
            if (attacker == null || attacker.level() != minecraft.level) {
                continue;
            }
            window.eachVolume((shape, x, y, z, rotation) -> {
                VertexBuffer mesh = outline(shape);
                if (mesh != null) {
                    KEPT.add(
                            mesh,
                            PLACED.set(pose)
                                    .translate((float) (x - camera.x), (float) (y - camera.y), (float) (z - camera.z))
                                    .rotate(rotation),
                            SWINGING);
                }
            });
        }
    }

    private static void draw(PoseStack poseStack, Vec3 camera, ColliderComponent collider, long now) {
        // faded is the answer to "why did that go straight through" for a volume that is switched on.
        // ⚠️ Compared this way round: `now - began` overflows for a volume that never began one
        // (Long.MIN_VALUE), and every outline was white.
        int colour = collider.overlapBeganAt() > now - FLASH_TICKS
                ? JUST_BEGAN
                : typeColour(collider.objectType()) | (collider.isInWorld() ? LIT : FADED);
        // ⚠️ Absolute minus camera, subtracted as doubles and narrowed once — the same rule the
        // collision world's origin follows, and for the same reason. Taking the relative position
        // and subtracting the camera would be mixing two different frames; taking the absolute one
        // as a float first would throw away the very bits that make it land on the model.
        Vec3 absolute = collider.drawnPositionAbsolute();
        // ⚠️ At the scale the VOLUME was built at, not at the authored numbers. A collider follows
        // its object's world scale (`ColliderComponent.worldScale`), so an outline drawn from the
        // authored radius is a picture of a volume nothing tests against the moment anything in the
        // chain is scaled — which is the failure this whole drawing exists to catch.
        VertexBuffer mesh = outline(scaled(collider));
        if (mesh != null) {
            KEPT.add(
                    mesh,
                    PLACED.set(poseStack.last().pose())
                            .translate((float) (absolute.x - camera.x), (float) (absolute.y - camera.y), (float)
                                    (absolute.z - camera.z))
                            .rotate(collider.drawnRotation()),
                    colour);
        }
    }

    /** The colour of an object type, without alpha: the shipped ones by name, any other by its id. */
    private static int typeColour(String objectType) {
        return switch (objectType) {
            case CollisionChannels.HURT_ID -> HURT;
            case CollisionChannels.ATTACK_ID -> ATTACK;
            case CollisionChannels.TRIGGER_ID -> TRIGGER;
            case CollisionChannels.BODY_ID -> BODY;
            case CollisionChannels.WORLD_ID -> WORLD;
            default -> Mth.hsvToRgb((objectType.hashCode() & 0xFF) / 255f, 0.55f, 0.95f) & 0xFFFFFF;
        };
    }

    /**
     * The collider's shape at its object's world scale — per axis, as the volume is built
     * ({@code ColliderComponent.worldScale}): a box stretched along its object's longer axis is drawn
     * stretched, not as a cube of the largest.
     */
    private static EsShape scaled(ColliderComponent collider) {
        return collider.worldShape(new EsShape());
    }

    /** One line, with the normal {@code RenderType.lines()} insists on. Shared with the chain view. */
    static void segment(VertexConsumer buffer, Matrix4f pose, Vector3f a, Vector3f b, int colour) {
        Vector3f direction = new Vector3f(b).sub(a);
        if (direction.lengthSquared() > 1.0E-9f) {
            direction.normalize();
        } else {
            direction.set(0f, 1f, 0f);
        }
        buffer.addVertex(pose, a.x, a.y, a.z).setColor(colour).setNormal(direction.x, direction.y, direction.z);
        buffer.addVertex(pose, b.x, b.y, b.z).setColor(colour).setNormal(direction.x, direction.y, direction.z);
    }
}
