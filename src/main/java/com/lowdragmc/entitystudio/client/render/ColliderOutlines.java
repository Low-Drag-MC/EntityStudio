package com.lowdragmc.entitystudio.client.render;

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
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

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
 * <p>⚠️ <b>Enabled and disabled volumes are drawn differently.</b> A bone-mounted collider is out of
 * the world whenever its joint is not being posed, and "why did my arrow go through the sword" has
 * exactly that answer most of the time. A wireframe that looked the same either way would hide the
 * one thing somebody turning this on is trying to find out.
 *
 * <h2>Three colours, because there are three questions</h2>
 *
 * <ul>
 *   <li><b>green</b> — a volume that can be hit (faded when it is out of the world);</li>
 *   <li><b>amber</b> — a volume on the attack channel: something that can hurt, sitting there;</li>
 *   <li><b>red</b> — a volume an <b>open attack window</b> is swinging <i>this instant</i>, which is
 *       the only way to see a shape a notify carries on a bone: that volume is not a collider and
 *       exists for as long as the window does ({@code OpenAttackWindows}).</li>
 * </ul>
 */
public final class ColliderOutlines {

    private ColliderOutlines() {
    }

    private static final int IN_WORLD = 0xFF56C271;
    private static final int OUT_OF_WORLD = 0x60C25656;
    /**
     * A volume that can <b>hurt</b> somebody, in a colour that says so.
     *
     * <p>⚠️ Every volume used to be the same green, which made the one thing an author is usually
     * looking for — "where does my sword actually reach" — indistinguishable from the hit boxes it is
     * swinging through. The channel is the only thing that knows which is which.
     */
    private static final int ATTACK = 0xFFFFA53C;
    /** An attack window that is <b>open right now</b>: the volume being swept, this instant. */
    private static final int SWINGING = 0xFFFF3C3C;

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
        com.lowdragmc.entitystudio.client.runtime.ESAnimParallel.await();
        bufferSource.endBatch(RenderType.lines());
        drawOutlines(poseStack, bufferSource, camera, minecraft);
        bufferSource.endBatch(ESRenderTypes.xrayLines());
    }

    private static void drawOutlines(PoseStack poseStack, MultiBufferSource bufferSource, Vec3 camera,
                                     Minecraft minecraft) {
        VertexConsumer buffer = bufferSource.getBuffer(ESRenderTypes.xrayLines());
        List<ColliderComponent> colliders = new ArrayList<>();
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
                if (collider.isActive()) {
                    draw(poseStack, buffer, camera, collider);
                }
            }
        }
        drawOpenWindows(poseStack, buffer, camera, minecraft);
        // and the physics chains, on the same switch: they are the other thing about a body that is
        // invisible under its own skin, and the one that only misbehaves once something is carrying it
        AnimDynamicsOutlines.draw(poseStack, buffer, camera, minecraft, FrameTime.partialTicks());
        // and where a montage is being bent toward, for the same reason
        WarpTargetOutlines.draw(poseStack, buffer, camera, minecraft);
        // …and what the feet are doing, which is the other half of "the pose is not what I authored"
        // and the only place it can be seen on real ground (the editor's preview has a flat plane)
        FootPlacementOutlines.draw(poseStack, buffer, camera, minecraft,
                com.lowdragmc.entitystudio.runtime.prefab.FrameTime.partialTicks());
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
    private static void drawOpenWindows(PoseStack poseStack, VertexConsumer buffer, Vec3 camera,
                                        Minecraft minecraft) {
        List<AttackWindow> open = OpenAttackWindows.view();
        if (open.isEmpty()) {
            return;
        }
        Matrix4f pose = poseStack.last().pose();
        for (int i = 0; i < open.size(); i++) {
            AttackWindow window = open.get(i);
            Entity attacker = window.context().attacker();
            if (attacker == null || attacker.level() != minecraft.level) {
                continue;
            }
            window.eachVolume((shape, x, y, z, rotation) -> {
                Vector3f at = new Vector3f((float) (x - camera.x), (float) (y - camera.y),
                        (float) (z - camera.z));
                for (float[] line : ShapeOutline.edges(shape)) {
                    segment(buffer, pose,
                            place(line[0], line[1], line[2], rotation, at),
                            place(line[3], line[4], line[5], rotation, at), SWINGING);
                }
            });
        }
    }

    private static void draw(PoseStack poseStack, VertexConsumer buffer, Vec3 camera,
                             ColliderComponent collider) {
        boolean live = collider.isInWorld();
        // amber for a volume that hurts, green for one that can be hurt — and the faded red stays the
        // answer to "why did that go straight through", whichever it is
        int colour = live
                ? (CollisionChannels.ATTACK_ID.equals(collider.objectType()) ? ATTACK : IN_WORLD)
                : OUT_OF_WORLD;
        // ⚠️ Absolute minus camera, subtracted as doubles and narrowed once — the same rule the
        // collision world's origin follows, and for the same reason. Taking the relative position
        // and subtracting the camera would be mixing two different frames; taking the absolute one
        // as a float first would throw away the very bits that make it land on the model.
        Vec3 absolute = collider.worldPositionAbsolute();
        Vector3f at = new Vector3f((float) (absolute.x - camera.x), (float) (absolute.y - camera.y),
                (float) (absolute.z - camera.z));
        Quaternionf turn = new Quaternionf(collider.worldRotation());
        Matrix4f pose = poseStack.last().pose();
        // ⚠️ At the scale the VOLUME was built at, not at the authored numbers. A collider follows
        // its object's world scale (`ColliderComponent.worldScale`), so an outline drawn from the
        // authored radius is a picture of a volume nothing tests against the moment anything in the
        // chain is scaled — which is the failure this whole drawing exists to catch.
        for (float[] line : ShapeOutline.edges(scaled(collider))) {
            segment(buffer, pose,
                    place(line[0], line[1], line[2], turn, at),
                    place(line[3], line[4], line[5], turn, at), colour);
        }
    }

    /** The collider's shape at its object's world scale, or the shape itself when there is none. */
    private static EsShape scaled(ColliderComponent collider) {
        float scale = collider.worldScale();
        if (Math.abs(scale - 1f) < 1.0E-4f) {
            return collider.shape();
        }
        EsShape shape = collider.shape().copy();
        shape.radius *= scale;
        shape.halfHeight *= scale;
        shape.halfExtents.mul(scale);
        return shape;
    }

    private static Vector3f place(float x, float y, float z, Quaternionf turn, Vector3f at) {
        Vector3f point = new Vector3f(x, y, z);
        turn.transform(point);
        return point.add(at);
    }

    /** One line, with the normal {@code RenderType.lines()} insists on. Shared with the chain view. */
    static void segment(VertexConsumer buffer, Matrix4f pose, Vector3f a, Vector3f b,
                        int colour) {
        Vector3f direction = new Vector3f(b).sub(a);
        if (direction.lengthSquared() > 1.0E-9f) {
            direction.normalize();
        } else {
            direction.set(0f, 1f, 0f);
        }
        buffer.addVertex(pose, a.x, a.y, a.z).setColor(colour)
                .setNormal(direction.x, direction.y, direction.z);
        buffer.addVertex(pose, b.x, b.y, b.z).setColor(colour)
                .setNormal(direction.x, direction.y, direction.z);
    }

}
