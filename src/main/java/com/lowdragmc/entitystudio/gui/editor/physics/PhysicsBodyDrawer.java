package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.client.render.ESShaders;
import com.lowdragmc.entitystudio.client.render.ModelPass;
import com.lowdragmc.entitystudio.core.physics.CollisionGroup;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A physics asset's bodies in the editor viewport: see-through solids lit so their shape reads, each body in a colour of
 * its own (doc 56 §17.6), the selection and the shape under the cursor standing out.
 *
 * <ul>
 *   <li>Shaded here rather than by the scene's lights — facing the eye is bright, the silhouette more opaque and a touch
 *       lighter, like glass — so a body looks the same in every preview, whatever its light.</li>
 *   <li>Far to near, back faces culled: every shape is convex, so that is one layer a shape blended in order.</li>
 *   <li>What the mesh hides is drawn again, faintly, behind it ({@link PhysicsViewOptions#xray}): the bodies are inside the
 *       model, and an editor for them that showed only what pokes out would have to hide the model to be used.</li>
 * </ul>
 */
final class PhysicsBodyDrawer {

    /** UE's selection orange, a little warmer */
    static final int SELECTION = 0xFFB040;

    private static final int HOVER_EDGE = 0xFFFFFF;
    /** A selected constraint's two bodies, UE's: the child orange, the parent teal */
    static final int CONSTRAINT_CHILD = 0xFFA600;

    static final int CONSTRAINT_PARENT = 0x009696;
    /** Ours: with symmetry on, the bodies across from the selected — what an edit changes too */
    static final int FOLLOWING = 0x6FE0FF;

    private Supplier<Set<String>> following = Set::of;
    /** With a body selected, every other body: UE's colliding-with-selected orange, or its no-collision grey */
    static final int COLLIDES = 0xFF8C00;

    static final int NO_COLLISION = 0x808080;

    private static final float FILL_ALPHA = 0.36f;
    private static final float HOVER_ALPHA = 0.48f;
    private static final float BODY_SELECTED_ALPHA = 0.46f;
    private static final float SHAPE_SELECTED_ALPHA = 0.6f;
    /**
     * What is behind the mesh, as a share of what is in front of it. Not faint: a fitted body is almost all inside its mesh,
     * and at a third of the strength the first editor showed a model with nothing on it.
     */
    private static final float BEHIND = 0.65f;
    /** Every body's outline, drawn over everything at this strength: a shape's edge is what tells two bodies apart */
    private static final float OUTLINE_ALPHA = 0.45f;

    private final PhysicsAssetEditorState state;
    /**
     * Per shape object, with a copy of what it was built from: a drag changes a shape in place and the version only on
     * release, so a mesh kept by version alone stayed where the drag began. Emptied on a version change, which drops shapes
     * that are gone.
     */
    private final Map<PhysicsShape, Cached> meshes = new IdentityHashMap<>();

    private int meshesVersion = -1;

    /** A shape's triangles and outline, and the same on the GPU once drawn there — in its bone's space, white */
    private static final class Cached {
        final PhysicsShape builtFrom;
        final ShapeTessellation mesh;
        @Nullable
        private VertexBuffer solid, outline;
        private boolean solidBuilt, outlineBuilt;

        Cached(PhysicsShape builtFrom, ShapeTessellation mesh) {
            this.builtFrom = builtFrom;
            this.mesh = mesh;
        }

        @Nullable
        VertexBuffer solid() {
            if (!solidBuilt) {
                solidBuilt = true;
                float[] positions = mesh.positions, normals = mesh.normals;
                solid = ModelPass.upload(
                        VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR_NORMAL, out -> {
                            for (int i = 0; i < positions.length; i += 3) {
                                out.addVertex(positions[i], positions[i + 1], positions[i + 2])
                                        .setColor(-1)
                                        .setNormal(normals[i], normals[i + 1], normals[i + 2]);
                            }
                        });
            }
            return solid;
        }

        @Nullable
        VertexBuffer outline() {
            if (!outlineBuilt) {
                outlineBuilt = true;
                outline = ModelPass.upload(ESRenderTypes.gizmoLines(), out -> edges(out, mesh, IDENTITY, 0xFFFFFFFF));
            }
            return outline;
        }

        void release() {
            if (solid != null) {
                solid.close();
                solid = null;
            }
            if (outline != null) {
                outline.close();
                outline = null;
            }
            solidBuilt = false;
            outlineBuilt = false;
        }
    }

    private static final Matrix4f IDENTITY = new Matrix4f();

    void setFollowing(Supplier<Set<String>> following) {
        this.following = following;
    }

    private Cached mesh(PhysicsShape shape) {
        Cached cached = meshes.get(shape);
        if (cached == null || !cached.builtFrom.equals(shape)) {
            if (cached != null) {
                cached.release();
            }
            cached = new Cached(shape.copy(), ShapeTessellation.of(shape));
            meshes.put(shape, cached);
        }
        return cached;
    }

    /** The meshes kept on the GPU, given back: the editor is closing. */
    void release() {
        meshes.values().forEach(Cached::release);
        meshes.clear();
        meshesVersion = -1;
    }

    PhysicsBodyDrawer(PhysicsAssetEditorState state) {
        this.state = state;
    }

    /** @param role a selected constraint's end this body is — its colour — or -1 */
    private record Piece(
            PhysicsBody body,
            int index,
            Cached shape,
            Matrix4f world,
            Matrix3f normals,
            float distance,
            int rgb,
            float alpha,
            boolean selected,
            boolean bodySelected,
            boolean hovered,
            int role) {}

    /**
     * @param boneWorld a bone's matrix in the scene, or null where the previewed model has no such bone
     * @param hidden    bodies not to draw, by bone
     */
    void draw(MultiBufferSource buffers, Function<String, Matrix4f> boneWorld, Vector3f eye, Set<String> hidden) {
        PhysicsViewOptions.Bodies mode = PhysicsViewOptions.bodies(state.isSimulating());
        if (mode == PhysicsViewOptions.Bodies.HIDDEN) {
            return;
        }
        List<Piece> pieces = pieces(boneWorld, eye, hidden);
        if (pieces.isEmpty()) {
            return;
        }
        boolean xray = PhysicsViewOptions.xray();
        if (mode.solid()) {
            ShaderInstance shader = ESShaders.physicsBody();
            if (shader != null && buffers instanceof MultiBufferSource.BufferSource batched) {
                // drawn now, not batched: what was asked for before goes first, as it would have
                batched.endBatch();
                if (xray) {
                    fillOnGpu(shader, pieces, eye, false, BEHIND);
                }
                fillOnGpu(shader, pieces, eye, true, 1);
            } else {
                if (xray) {
                    fill(buffers.getBuffer(ESRenderTypes.physicsFill(false)), pieces, eye, BEHIND);
                }
                fill(buffers.getBuffer(ESRenderTypes.physicsFill(true)), pieces, eye, 1);
            }
        }
        // outlines through the mesh too, unless the author turned that off; the selection last, heavier, over
        // everything: it is what the author is working on
        outlines(
                buffers,
                ESRenderTypes.thinLines(!xray),
                pieces,
                piece -> piece.selected ? 0 : outlineColor(piece, mode));
        outlines(buffers, ESRenderTypes.gizmoLines(), pieces, piece -> piece.selected ? outlineColor(piece, mode) : 0);
    }

    /** A shape's outline colour, {@code 0xAARRGGBB}. */
    private static int outlineColor(Piece piece, PhysicsViewOptions.Bodies mode) {
        if (piece.selected) {
            return argb(SELECTION, 1);
        }
        if (piece.hovered) {
            return argb(HOVER_EDGE, 0.9f);
        }
        if (piece.role >= 0) {
            return argb(piece.role, 0.9f);
        }
        if (piece.bodySelected) {
            return argb(SELECTION, 0.7f);
        }
        return argb(mix(piece.rgb, 0xFFFFFF, 0.25f), mode.wire() ? 0.9f : OUTLINE_ALPHA);
    }

    private static int argb(int rgb, float alpha) {
        return channel(alpha) << 24 | rgb & 0xFFFFFF;
    }

    /**
     * Each shape's outline in the colour {@code color} gives it ({@code 0xAARRGGBB}; 0 = not drawn): from its mesh kept on the
     * GPU where the buffers can be drawn around, written out otherwise.
     */
    private static void outlines(
            MultiBufferSource buffers, RenderType type, List<Piece> pieces, ToIntFunction<Piece> color) {
        if (buffers instanceof MultiBufferSource.BufferSource batched) {
            batched.endBatch();
            ModelPass pass = ModelPass.begin(type);
            if (pass != null) {
                for (Piece piece : pieces) {
                    int argb = color.applyAsInt(piece);
                    VertexBuffer outline = argb == 0 ? null : piece.shape.outline();
                    if (outline != null) {
                        pass.draw(outline, piece.world, argb);
                    }
                }
                pass.end();
                return;
            }
        }
        VertexConsumer out = buffers.getBuffer(type);
        for (Piece piece : pieces) {
            int argb = color.applyAsInt(piece);
            if (argb != 0) {
                edges(out, piece.shape.mesh, piece.world, argb);
            }
        }
    }

    /** One body's outline over everything, whatever the view shows of bodies: what the hand would take. */
    void drawTarget(
            MultiBufferSource buffers, Function<String, Matrix4f> boneWorld, Vector3f eye, String bone, int rgb) {
        outlines(
                buffers,
                ESRenderTypes.gizmoLines(),
                pieces(boneWorld, eye, Set.of()),
                piece -> piece.body().bone.equals(bone) ? argb(rgb, 1) : 0);
    }

    /** Every body's outline, faint and in one colour, where {@code boneWorld} puts it — the animation's target while simulating. */
    void drawGhost(
            MultiBufferSource buffers,
            Function<String, Matrix4f> boneWorld,
            Vector3f eye,
            Set<String> hidden,
            int rgb) {
        int argb = argb(rgb, 0.55f);
        outlines(buffers, ESRenderTypes.thinLines(false), pieces(boneWorld, eye, hidden), piece -> argb);
    }

    private List<Piece> pieces(Function<String, Matrix4f> boneWorld, Vector3f eye, Set<String> hidden) {
        PhysicsAsset asset = state.asset();
        if (meshesVersion != state.document.version()) {
            release();
            meshesVersion = state.document.version();
        }
        Set<String> selectedBodies = state.selectedBodies();
        Set<String> following = this.following.get();
        PhysicsSelection.Shape hovered = state.hovered();
        PhysicsViewOptions.ColorBy colorBy = PhysicsViewOptions.colorBy();
        float heaviest = colorBy == PhysicsViewOptions.ColorBy.MASS ? heaviest(asset) : 0;
        Map<String, Integer> roles = new HashMap<>();
        for (String name : state.selectedConstraints()) {
            PhysicsConstraint constraint = asset.constraint(name);
            if (constraint != null) {
                roles.put(constraint.parentBone, CONSTRAINT_PARENT);
                roles.put(constraint.childBone, CONSTRAINT_CHILD);
            }
        }
        PhysicsBody against = primaryBody(asset);
        BiPredicate<String, String> collide = against == null ? null : asset.collisionsUnder(state::shownProfile);
        List<Piece> pieces = new ArrayList<>();
        Vector3f center = new Vector3f();
        for (PhysicsBody body : asset.bodies) {
            if (hidden.contains(body.bone)) {
                continue;
            }
            Matrix4f world = boneWorld.apply(body.bone);
            if (world == null) {
                continue;
            }
            Matrix3f normals = world.normal(new Matrix3f());
            boolean bodySelected = selectedBodies.contains(body.bone);
            int role = roles.getOrDefault(body.bone, -1);
            int rgb = color(asset, body, colorBy, heaviest);
            if (!bodySelected && role < 0 && following.contains(body.bone)) {
                role = FOLLOWING;
            }
            if (collide != null && !bodySelected && role < 0) {
                // UE's UpdateNoCollisionBodies: a body with collision off collides with nothing
                boolean collides =
                        against.collisionEnabled && body.collisionEnabled && collide.test(against.bone, body.bone);
                rgb = mix(rgb, collides ? COLLIDES : NO_COLLISION, 0.7f);
            }
            for (int i = 0; i < body.shapes.size(); i++) {
                PhysicsShape shape = body.shapes.get(i);
                Cached mesh = mesh(shape);
                PhysicsSelection.Shape key = new PhysicsSelection.Shape(body.bone, i);
                boolean selected = state.isSelected(key);
                boolean isHovered = key.equals(hovered);
                float alpha = selected
                        ? SHAPE_SELECTED_ALPHA
                        : bodySelected || role >= 0 ? BODY_SELECTED_ALPHA : isHovered ? HOVER_ALPHA : FILL_ALPHA;
                int tint = selected
                        ? mix(rgb, SELECTION, 0.55f)
                        : bodySelected ? mix(rgb, SELECTION, 0.25f) : role >= 0 ? mix(rgb, role, 0.6f) : rgb;
                world.transformPosition(shape.center, center);
                pieces.add(new Piece(
                        body,
                        i,
                        mesh,
                        world,
                        normals,
                        center.distanceSquared(eye),
                        tint,
                        alpha,
                        selected,
                        bodySelected,
                        isHovered,
                        role));
            }
        }
        pieces.sort(Comparator.comparingDouble(Piece::distance).reversed());
        return pieces;
    }

    /** The body the others are coloured against: the last selected, itself or through a shape (UE's selected body) */
    @Nullable
    private PhysicsBody primaryBody(PhysicsAsset asset) {
        return switch (state.primary()) {
            case PhysicsSelection.Body body -> asset.body(body.bone());
            case PhysicsSelection.Shape shape -> asset.body(shape.bone());
            case null, default -> null;
        };
    }

    /** {@link #fill} on the GPU: each shape's mesh kept there, lit by {@code es_physics_body} as {@link #fill} lights it. */
    private static void fillOnGpu(
            ShaderInstance shader, List<Piece> pieces, Vector3f eye, boolean inFront, float alphaScale) {
        RenderType type = ESRenderTypes.physicsFill(inFront);
        type.setupRenderState();
        shader.setDefaultUniforms(
                type.mode(),
                RenderSystem.getModelViewMatrix(),
                RenderSystem.getProjectionMatrix(),
                Minecraft.getInstance().getWindow());
        shader.safeGetUniform("EyePos").set(eye);
        // ESShaders gives out the shader only with all three
        Uniform bodyMat = shader.getUniform("BodyMat"),
                normalMat = shader.getUniform("NormalMat"),
                bodyColor = shader.getUniform("BodyColor");
        shader.apply();
        for (Piece piece : pieces) {
            VertexBuffer solid = piece.shape.solid();
            if (solid == null) {
                continue;
            }
            bodyMat.set(piece.world);
            bodyMat.upload();
            normalMat.set(piece.normals);
            normalMat.upload();
            bodyColor.set(
                    (piece.rgb >> 16 & 0xFF) / 255f,
                    (piece.rgb >> 8 & 0xFF) / 255f,
                    (piece.rgb & 0xFF) / 255f,
                    piece.alpha * alphaScale);
            bodyColor.upload();
            solid.bind();
            solid.draw();
        }
        VertexBuffer.unbind();
        shader.clear();
        type.clearRenderState();
    }

    private static void fill(VertexConsumer out, List<Piece> pieces, Vector3f eye, float alphaScale) {
        Vector3f p = new Vector3f(), n = new Vector3f(), view = new Vector3f();
        for (Piece piece : pieces) {
            float[] positions = piece.shape.mesh.positions, normals = piece.shape.mesh.normals;
            float r = (piece.rgb >> 16 & 0xFF) / 255f,
                    g = (piece.rgb >> 8 & 0xFF) / 255f,
                    b = (piece.rgb & 0xFF) / 255f;
            for (int i = 0; i < positions.length; i += 3) {
                piece.world.transformPosition(positions[i], positions[i + 1], positions[i + 2], p);
                piece.normals
                        .transform(normals[i], normals[i + 1], normals[i + 2], n)
                        .normalize();
                view.set(eye).sub(p).normalize();
                float facing = Math.max(0, n.dot(view));
                float light = 0.45f + 0.45f * facing + 0.12f * Math.max(0, n.y);
                float rim = (1 - facing) * (1 - facing);
                float alpha = piece.alpha * alphaScale * (0.6f + 0.4f * rim);
                out.addVertex(p.x, p.y, p.z)
                        .setColor(
                                channel(r * light + 0.2f * rim),
                                channel(g * light + 0.2f * rim),
                                channel(b * light + 0.2f * rim),
                                channel(alpha));
            }
        }
    }

    /** The mesh's outline, its faint edges fainter ({@link ShapeTessellation#faintFrom}). */
    private static void edges(VertexConsumer out, ShapeTessellation mesh, Matrix4f world, int argb) {
        float[] edges = mesh.edges;
        Vector3f a = new Vector3f(), b = new Vector3f(), dir = new Vector3f();
        for (int i = 0; i + 5 < edges.length; i += 6) {
            world.transformPosition(edges[i], edges[i + 1], edges[i + 2], a);
            world.transformPosition(edges[i + 3], edges[i + 4], edges[i + 5], b);
            b.sub(a, dir);
            if (dir.lengthSquared() < 1e-12f) {
                continue;
            }
            dir.normalize();
            int color = mesh.edgeColor(i, argb);
            out.addVertex(a.x, a.y, a.z).setColor(color).setNormal(dir.x, dir.y, dir.z);
            out.addVertex(b.x, b.y, b.z).setColor(color).setNormal(dir.x, dir.y, dir.z);
        }
    }

    // ------------------------------------------------------------------ colours

    /** A body's colour under the chosen scheme, {@code 0xRRGGBB}. */
    static int color(PhysicsAsset asset, PhysicsBody body, PhysicsViewOptions.ColorBy colorBy, float heaviest) {
        return switch (colorBy) {
            case BODY -> bodyColor(body.bone);
            case PHYSICS_TYPE ->
                switch (body.physicsType) {
                    case DEFAULT -> 0x9FB4D0;
                    case KINEMATIC -> 0x4FA8FF;
                    case SIMULATED -> 0xFF9F43;
                };
            case COLLISION_GROUP -> {
                CollisionGroup group = asset.groupOf(body.bone);
                yield group == null ? 0xA0A0A0 : group.color & 0xFFFFFF;
            }
            case MASS -> {
                // log scale: a 2 kg hand and a 30 kg torso are both readable, not one pale and one red
                float t = heaviest <= 0 ? 0 : (float) (Math.log1p(PhysicsMasses.of(body)) / Math.log1p(heaviest));
                yield mix(0x5AC8FA, 0xFF453A, Math.max(0, Math.min(1, t)));
            }
        };
    }

    /**
     * A soft colour of the bone's own, from its name: the same body keeps its colour however the asset is edited, and
     * neighbours rarely share one. Hue spread by the golden ratio; light and not too saturated, to sit over a model.
     */
    static int bodyColor(String bone) {
        int hash = bone.hashCode() * 0x9E3779B9;
        float hue = ((hash >>> 8) & 0xFFFF) / 65536f;
        return hsv(hue, 0.5f, 1f);
    }

    private static float heaviest(PhysicsAsset asset) {
        float heaviest = 0;
        for (PhysicsBody body : asset.bodies) {
            heaviest = Math.max(heaviest, PhysicsMasses.of(body));
        }
        return heaviest;
    }

    static int hsv(float hue, float saturation, float value) {
        float h = (hue - (float) Math.floor(hue)) * 6;
        int sector = (int) h;
        float f = h - sector;
        float p = value * (1 - saturation), q = value * (1 - saturation * f), t = value * (1 - saturation * (1 - f));
        float r, g, b;
        switch (sector) {
            case 0 -> {
                r = value;
                g = t;
                b = p;
            }
            case 1 -> {
                r = q;
                g = value;
                b = p;
            }
            case 2 -> {
                r = p;
                g = value;
                b = t;
            }
            case 3 -> {
                r = p;
                g = q;
                b = value;
            }
            case 4 -> {
                r = t;
                g = p;
                b = value;
            }
            default -> {
                r = value;
                g = p;
                b = q;
            }
        }
        return channel(r) << 16 | channel(g) << 8 | channel(b);
    }

    static int mix(int from, int to, float t) {
        int r = Math.round((from >> 16 & 0xFF) + ((to >> 16 & 0xFF) - (from >> 16 & 0xFF)) * t);
        int g = Math.round((from >> 8 & 0xFF) + ((to >> 8 & 0xFF) - (from >> 8 & 0xFF)) * t);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
        return r << 16 | g << 8 | b;
    }

    private static int channel(float value) {
        return Math.round(Math.max(0, Math.min(1, value)) * 255);
    }

    /** The shape a ray from the eye meets first, or null — what a click or the cursor is on. */
    @Nullable
    PhysicsSelection.Shape pick(
            Function<String, Matrix4f> boneWorld, Vector3f origin, Vector3f direction, Set<String> hidden) {
        if (PhysicsViewOptions.bodies(state.isSimulating()) == PhysicsViewOptions.Bodies.HIDDEN) {
            return null;
        }
        Hit hit = hit(boneWorld, origin, direction, hidden);
        return hit == null ? null : hit.shape();
    }

    /** A shape a ray met, {@code t} along the ray in the units of its direction */
    record Hit(PhysicsSelection.Shape shape, float t) {}

    /** The shape a ray meets first however the bodies are drawn — what the hand's tools trace, as UE's trace the physics. */
    @Nullable
    Hit hit(Function<String, Matrix4f> boneWorld, Vector3f origin, Vector3f direction, Set<String> hidden) {
        PhysicsSelection.Shape best = null;
        float nearest = Float.POSITIVE_INFINITY;
        for (PhysicsBody body : state.asset().bodies) {
            if (hidden.contains(body.bone)) {
                continue;
            }
            Matrix4f world = boneWorld.apply(body.bone);
            if (world == null) {
                continue;
            }
            for (int i = 0; i < body.shapes.size(); i++) {
                float t = ShapeRay.hit(body.shapes.get(i), world, origin, direction);
                if (!Float.isNaN(t) && t < nearest) {
                    nearest = t;
                    best = new PhysicsSelection.Shape(body.bone, i);
                }
            }
        }
        return best == null ? null : new Hit(best, nearest);
    }
}
