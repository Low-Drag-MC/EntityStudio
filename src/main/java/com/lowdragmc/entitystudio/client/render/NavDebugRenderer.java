package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavCell;
import com.lowdragmc.entitystudio.core.navigation.NavPath;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebug;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebugPayloads;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebugView;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * <b>What the navigation debug view draws</b> (doc 50 G1, §5.6):
 *
 * <ul>
 *   <li><b>the cells</b> ({@code /es nav show}, F3+R's second setting) — a filled square on each floor, coloured by its
 *       ground: green ordinary ground, blue water, orange to red the kinds that hurt, purple a door or gate; darker
 *       with less than two blocks of room above it. A yellow outline with a post for a ladder or scaffolding cell with
 *       nothing under it, a cyan one for the surface of deep water. F3+R's third setting ({@code show … regions})
 *       colours every cell by its region instead (doc 50 §5.12) — a colour a region, none of them ground's green;</li>
 *   <li><b>the search of the body looked at</b> — a small square on every node it reached, blue for the cheapest to red
 *       for the dearest: filled when it was expanded, an outline when it was still waiting in the open list;</li>
 *   <li><b>the paths being followed</b> — a line through each path's points, coloured by how the body gets to each
 *       (white walk, yellow jump, orange drop, cyan climb, blue swim, purple door); where it is steered — the point
 *       walked to as it is really aimed for — large and green, with a green line from the body to it; a ring at the
 *       goal as wide as the body has to be near it, a red cross where a partial path stops short; the old path a body
 *       carries on along while its own is found, dim; and over each body what it is doing and how its last move
 *       ended. The search's own path, magenta, only when the body is not on it.</li>
 * </ul>
 *
 * <p>Depth-tested, like Unreal's navmesh view: a floor behind a wall is behind the wall.
 */
public final class NavDebugRenderer {

    /**
     * Cells and nodes farther than this from the camera are not drawn: as far as the farthest cells are sent. What is
     * sent is bounded already — the cells by the radius asked for, the paths by the viewer's reach — and a camera
     * high over a maze is farther from it than either.
     */
    private static final double DRAW_DISTANCE = NavDebug.MAX_RADIUS + 16;

    private static final float LIFT = 0.02f;
    private static final float INSET = 0.08f;
    /** A search's nodes sit just over the cells, and a path over both. */
    private static final float NODE_LIFT = 0.05f;

    private static final float NODE_HALF = 0.18f;
    private static final float PATH_LIFT = 0.1f;
    private static final float POINT_HALF = 0.12f;
    private static final float TARGET_HALF = 0.3f;
    private static final int RING_SEGMENTS = 24;
    /** A name tag's size, and how far over the head the lowest line sits. */
    private static final float LABEL_SCALE = 0.025f;

    private static final double LABEL_LIFT = 0.3;

    private static final int TARGET = 0xFF40FF40;
    private static final int RING = 0xFF90FF90;
    private static final int SHORT = 0xFFFF4040;
    private static final int SEARCH_PATH = 0xFFFF60FF;

    private NavDebugRenderer() {}

    public static void render(PoseStack poseStack, MultiBufferSource.BufferSource bufferSource, Camera camera) {
        if (NavDebugView.isEmpty()) {
            releaseAll();
            return;
        }
        Vec3 eye = camera.getPosition();
        float partialTick = camera.getPartialTickTime();
        Matrix4f pose = poseStack.last().pose();
        NavDebugPayloads.Trace trace = NavDebugView.trace();
        keepCells(eye);
        PLACED.set(pose).translate((float) (keptAt.x - eye.x), (float) (keptAt.y - eye.y), (float) (keptAt.z - eye.z));
        bufferSource.endBatch(RenderType.debugQuads());
        drawKept(squares, ESRenderTypes.keptDebugQuads());
        VertexConsumer quads = bufferSource.getBuffer(RenderType.debugQuads());
        if (trace != null) {
            nodes(quads, null, pose, eye, trace, true);
        }
        bufferSource.endBatch(RenderType.debugQuads());

        bufferSource.endBatch(RenderType.lines());
        drawKept(outlines, RenderType.lines());
        VertexConsumer lines = bufferSource.getBuffer(RenderType.lines());
        if (trace != null) {
            nodes(null, lines, pose, eye, trace, false);
            searchPath(lines, pose, eye, trace);
        }
        ClientLevel level = Minecraft.getInstance().level;
        for (NavDebugView.Body body : NavDebugView.bodies()) {
            path(
                    lines,
                    pose,
                    eye,
                    body.path(),
                    level == null ? null : level.getEntity(body.path().entityId()),
                    partialTick);
        }
        bufferSource.endBatch(RenderType.lines());

        if (level != null) {
            long now = level.getGameTime();
            for (NavDebugView.Body body : NavDebugView.bodies()) {
                Entity entity = level.getEntity(body.path().entityId());
                if (entity != null) {
                    label(
                            poseStack,
                            bufferSource,
                            camera,
                            body,
                            entity,
                            partialTick,
                            now,
                            trace != null && trace.entityId() == body.path().entityId());
                }
            }
            bufferSource.endLastBatch();
        }
    }

    // ---- the cells ----

    /**
     * The cells' squares and outlines, kept on the GPU about {@link #keptAt}: a wide view is tens of thousands of cells,
     * and they change only when the server sends new ones. Made again then, or when the eye has gone far enough that the
     * far cut-off ({@link #DRAW_DISTANCE}) would leave out different sections.
     */
    @Nullable
    private static VertexBuffer squares, outlines;

    private static boolean kept;
    private static int keptVersion;
    private static long keptWhen;
    private static Vec3 keptAt = Vec3.ZERO;
    private static final double MOVED_TOO_FAR = 16;
    private static final Matrix4f PLACED = new Matrix4f();
    private static final Matrix4f IDENTITY = new Matrix4f();

    private static void keepCells(Vec3 eye) {
        boolean near = keptAt.distanceToSqr(eye) < MOVED_TOO_FAR * MOVED_TOO_FAR;
        // a wide view arrives over many packets: made again at most a few times a second while they come
        if (kept
                && near
                && (keptVersion == NavDebugView.cellsVersion() || System.currentTimeMillis() - keptWhen < 250)) {
            return;
        }
        keptWhen = System.currentTimeMillis();
        releaseAll();
        Vec3 at = new Vec3(Math.floor(eye.x), Math.floor(eye.y), Math.floor(eye.z));
        squares = ModelPass.upload(ESRenderTypes.keptDebugQuads(), out -> cellSquares(out, IDENTITY, at));
        outlines = ModelPass.upload(RenderType.lines(), out -> cellOutlines(out, IDENTITY, at));
        keptAt = at;
        keptVersion = NavDebugView.cellsVersion();
        kept = true;
    }

    private static void drawKept(@Nullable VertexBuffer mesh, RenderType type) {
        if (mesh != null) {
            ModelPass pass = ModelPass.begin(type);
            if (pass != null) {
                pass.draw(mesh, PLACED, -1);
                pass.end();
            }
        }
    }

    public static void releaseAll() {
        if (squares != null) {
            squares.close();
            squares = null;
        }
        if (outlines != null) {
            outlines.close();
            outlines = null;
        }
        kept = false;
    }

    private static void cellSquares(VertexConsumer quads, Matrix4f pose, Vec3 eye) {
        int level = NavDebugView.showingRegions();
        for (Long2ObjectMap.Entry<long[]> section : NavDebugView.sections()) {
            long key = section.getLongKey();
            int bx = NavSection.keyX(key) << 4;
            int by = NavSection.keyY(key) << 4;
            int bz = NavSection.keyZ(key) << 4;
            if (!near(eye, bx + 8, by + 8, bz + 8, DRAW_DISTANCE + 14)) {
                continue;
            }
            // by region: every cell a square, a rung and the surface of deep water too — each is in a region
            char[] regions = level > 0 ? NavDebugView.regions(key) : null;
            // a coarser level's group is its cell's: coloured by that cell and the group, the same over every section
            int shift = Math.max(0, level - 1);
            long unit = NavSection.key(
                    NavSection.keyX(key) >> shift, NavSection.keyY(key) >> shift, NavSection.keyZ(key) >> shift);
            long[] cells = section.getValue();
            for (int i = 0; i < cells.length; i++) {
                long cell = cells[i];
                if (regions == null && NavCell.has(cell, NavCell.NO_FLOOR)) {
                    continue;
                }
                float x = (float) (bx + NavCell.x(cell) - eye.x);
                float y = (float) (by + NavCell.y(cell) + NavCell.floor(cell) / 16.0 + LIFT - eye.y);
                float z = (float) (bz + NavCell.z(cell) - eye.z);
                int argb = regions != null ? regionColour(unit, regions[i]) : colour(cell);
                quads.addVertex(pose, x + INSET, y, z + INSET).setColor(argb);
                quads.addVertex(pose, x + INSET, y, z + 1 - INSET).setColor(argb);
                quads.addVertex(pose, x + 1 - INSET, y, z + 1 - INSET).setColor(argb);
                quads.addVertex(pose, x + 1 - INSET, y, z + INSET).setColor(argb);
            }
        }
    }

    private static void cellOutlines(VertexConsumer lines, Matrix4f pose, Vec3 eye) {
        for (Long2ObjectMap.Entry<long[]> section : NavDebugView.sections()) {
            long key = section.getLongKey();
            int bx = NavSection.keyX(key) << 4;
            int by = NavSection.keyY(key) << 4;
            int bz = NavSection.keyZ(key) << 4;
            if (!near(eye, bx + 8, by + 8, bz + 8, DRAW_DISTANCE + 14)) {
                continue;
            }
            for (long cell : section.getValue()) {
                if (!NavCell.has(cell, NavCell.NO_FLOOR)) {
                    continue;
                }
                float x = (float) (bx + NavCell.x(cell) - eye.x);
                float y = (float) (by + NavCell.y(cell) + LIFT - eye.y);
                float z = (float) (bz + NavCell.z(cell) - eye.z);
                int argb = NavCell.has(cell, NavCell.SWIM) ? 0xFF40E0FF : 0xFFFFE040;
                square(lines, pose, x + 0.5f, y, z + 0.5f, 0.5f - INSET, argb);
                if (!NavCell.has(cell, NavCell.SWIM)) {
                    line(lines, pose, x + 0.5f, y, z + 0.5f, x + 0.5f, y + 0.9f, z + 0.5f, 0, 1, 0, argb);
                }
            }
        }
    }

    // ---- the search ----

    /** The search's nodes: the expanded ones filled, into {@code quads}; or the open ones outlined, into {@code lines}. */
    private static void nodes(
            @Nullable VertexConsumer quads,
            @Nullable VertexConsumer lines,
            Matrix4f pose,
            Vec3 eye,
            NavDebugPayloads.Trace trace,
            boolean closed) {
        float max = NavDebugView.traceMaxCost();
        int[] xs = trace.x();
        int[] zs = trace.z();
        int[] stands = trace.stand16();
        float[] costs = trace.cost();
        // a node is the corner column of the square a body stands over: its middle is half the square in
        double half = trace.footprint() / 2.0;
        for (int i = 0; i < xs.length; i++) {
            if (trace.closed().get(i) != closed) {
                continue;
            }
            double wx = xs[i] + half;
            double wy = stands[i] / 16.0 + NODE_LIFT;
            double wz = zs[i] + half;
            if (!near(eye, wx, wy, wz, DRAW_DISTANCE)) {
                continue;
            }
            float x = (float) (wx - eye.x);
            float y = (float) (wy - eye.y);
            float z = (float) (wz - eye.z);
            int rgb = costColour(max > 0f ? costs[i] / max : 0f);
            if (quads != null) {
                int argb = 0xA0000000 | rgb;
                quads.addVertex(pose, x - NODE_HALF, y, z - NODE_HALF).setColor(argb);
                quads.addVertex(pose, x - NODE_HALF, y, z + NODE_HALF).setColor(argb);
                quads.addVertex(pose, x + NODE_HALF, y, z + NODE_HALF).setColor(argb);
                quads.addVertex(pose, x + NODE_HALF, y, z - NODE_HALF).setColor(argb);
            } else if (lines != null) {
                square(lines, pose, x, y, z, NODE_HALF, 0xFF000000 | rgb);
            }
        }
    }

    /**
     * The path the search gave, and where it was asked from and to — only when the body is not following that very
     * path, which the path layer draws already: the move done or given up, or a newer path it was given otherwise.
     */
    private static void searchPath(VertexConsumer lines, Matrix4f pose, Vec3 eye, NavDebugPayloads.Trace trace) {
        NavDebugView.Body body = NavDebugView.body(trace.entityId());
        if (body != null && body.path().onSearchedPath() && body.path().points().length > 0) {
            return;
        }
        double[] points = trace.path();
        for (int i = 3; i + 2 < points.length; i += 3) {
            segment(
                    lines,
                    pose,
                    (float) (points[i - 3] - eye.x),
                    (float) (points[i - 2] + PATH_LIFT - eye.y),
                    (float) (points[i - 1] - eye.z),
                    (float) (points[i] - eye.x),
                    (float) (points[i + 1] + PATH_LIFT - eye.y),
                    (float) (points[i + 2] - eye.z),
                    SEARCH_PATH);
        }
        double[] ends = trace.ends();
        if (ends.length == 6) {
            post(lines, pose, eye, ends[0], ends[1], ends[2], 0xFFFFFFFF);
            post(lines, pose, eye, ends[3], ends[4], ends[5], SHORT);
        }
    }

    /** Blue for the cheapest node to red for the dearest. */
    static int costColour(float t) {
        return Mth.hsvToRgb((1f - Mth.clamp(t, 0f, 1f)) * (2f / 3f), 0.85f, 1f) & 0xFFFFFF;
    }

    // ---- the paths ----

    private static void path(
            VertexConsumer lines,
            Matrix4f pose,
            Vec3 eye,
            NavDebugPayloads.BodyPath body,
            @Nullable Entity entity,
            float partialTick) {
        double[] points = body.points();
        int size = points.length / 3;
        boolean dim = !body.ownPath();
        for (int i = 1; i < size; i++) {
            int argb = kindColour(i < body.kinds().length ? body.kinds()[i] : NavPath.WALK);
            segment(
                    lines,
                    pose,
                    (float) (points[i * 3 - 3] - eye.x),
                    (float) (points[i * 3 - 2] + PATH_LIFT - eye.y),
                    (float) (points[i * 3 - 1] - eye.z),
                    (float) (points[i * 3] - eye.x),
                    (float) (points[i * 3 + 1] + PATH_LIFT - eye.y),
                    (float) (points[i * 3 + 2] - eye.z),
                    dim ? dim(argb) : argb);
        }
        for (int i = 0; i < size; i++) {
            int argb = kindColour(i < body.kinds().length ? body.kinds()[i] : NavPath.WALK);
            cross(
                    lines,
                    pose,
                    (float) (points[i * 3] - eye.x),
                    (float) (points[i * 3 + 1] + PATH_LIFT - eye.y),
                    (float) (points[i * 3 + 2] - eye.z),
                    POINT_HALF,
                    dim ? dim(argb) : argb);
        }
        // where it is steered: the point walked to as it is really aimed for — a doorway's or a ladder's clear middle,
        // the goal itself on the last stretch — with a line from the body to it
        double[] aim = body.aim();
        if (aim.length == 3) {
            float x = (float) (aim[0] - eye.x);
            float y = (float) (aim[1] + PATH_LIFT - eye.y);
            float z = (float) (aim[2] - eye.z);
            cross(lines, pose, x, y, z, TARGET_HALF, TARGET);
            if (entity != null) {
                Vec3 at = entity.getPosition(partialTick);
                segment(
                        lines,
                        pose,
                        (float) (at.x - eye.x),
                        (float) (at.y + PATH_LIFT - eye.y),
                        (float) (at.z - eye.z),
                        x,
                        y,
                        z,
                        TARGET);
            }
        }
        if (body.partial() && size > 0) {
            int last = (size - 1) * 3;
            float x = (float) (points[last] - eye.x);
            float y = (float) (points[last + 1] + PATH_LIFT - eye.y);
            float z = (float) (points[last + 2] - eye.z);
            segment(lines, pose, x - TARGET_HALF, y, z - TARGET_HALF, x + TARGET_HALF, y, z + TARGET_HALF, SHORT);
            segment(lines, pose, x - TARGET_HALF, y, z + TARGET_HALF, x + TARGET_HALF, y, z - TARGET_HALF, SHORT);
        }
        double[] goal = body.goal();
        if (goal.length == 3) {
            float x = (float) (goal[0] - eye.x);
            float y = (float) (goal[1] + PATH_LIFT - eye.y);
            float z = (float) (goal[2] - eye.z);
            float radius = Math.max(body.reach(), 0.05f);
            for (int k = 0; k < RING_SEGMENTS; k++) {
                float a0 = Mth.TWO_PI * k / RING_SEGMENTS;
                float a1 = Mth.TWO_PI * (k + 1) / RING_SEGMENTS;
                segment(
                        lines,
                        pose,
                        x + radius * Mth.cos(a0),
                        y,
                        z + radius * Mth.sin(a0),
                        x + radius * Mth.cos(a1),
                        y,
                        z + radius * Mth.sin(a1),
                        RING);
            }
        }
    }

    /**
     * How a body gets to a point: white walk, yellow jump, orange drop, cyan climb, blue swim, purple door, pink fly,
     * deep blue dive.
     */
    static int kindColour(byte kind) {
        return switch (kind) {
            case NavPath.JUMP -> 0xFFFFE040;
            case NavPath.DROP -> 0xFFFF9020;
            case NavPath.CLIMB -> 0xFF40E0FF;
            case NavPath.SWIM -> 0xFF4080FF;
            case NavPath.DOOR -> 0xFFB060FF;
            case NavPath.FLY -> 0xFFFF70C0;
            case NavPath.DIVE -> 0xFF2040C0;
            default -> 0xFFFFFFFF;
        };
    }

    private static int dim(int argb) {
        return argb & 0xFF000000 | argb >> 1 & 0x7F7F7F;
    }

    /**
     * Over the body: what it is doing, how its last move ended, and — the one looked at — its search; one line over
     * another on the screen, whichever way the body is looked at. ⚠️ Not vanilla's floating text a line at a time: that
     * stacks them in the world, and from above they fall on top of each other.
     */
    private static void label(
            PoseStack poseStack,
            MultiBufferSource.BufferSource bufferSource,
            Camera camera,
            NavDebugView.Body body,
            Entity entity,
            float partialTick,
            long now,
            boolean lookedAt) {
        boolean success = body.path().lastCode() == PathFollowingResult.Code.SUCCESS.ordinal();
        String[] lines = {body.status(), body.last(now), lookedAt ? NavDebugView.traceSummary() : ""};
        int[] colours = {0xFFFFFFFF, success ? 0xFF80FF80 : 0xFFFF8060, 0xFFFFE060};
        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        Vec3 eye = camera.getPosition();
        Vec3 at = entity.getPosition(partialTick);
        poseStack.pushPose();
        poseStack.translate((float) (at.x - eye.x), (float) (at.y + entity.getBbHeight() + LABEL_LIFT - eye.y), (float)
                (at.z - eye.z));
        poseStack.mulPose(camera.rotation());
        poseStack.scale(LABEL_SCALE, -LABEL_SCALE, LABEL_SCALE);
        Matrix4f pose = poseStack.last().pose();
        // as a name tag is drawn: its backing, and the words faintly, through everything; then the words where they
        // can be seen. ⚠️ Not the backing and the words in one depth-tested pass — the two are a hair apart, and from
        // above half of every line lost to the backing in front of it.
        int backing = (int) (minecraft.options.getBackgroundOpacity(0.25f) * 255f) << 24;
        for (int pass = 0; pass < 2; pass++) {
            float bottom = 0f;
            for (int i = lines.length - 1; i >= 0; i--) {
                if (lines[i].isEmpty()) {
                    continue;
                }
                bottom -= font.lineHeight + 1;
                float left = -font.width(lines[i]) / 2f;
                if (pass == 0) {
                    font.drawInBatch(
                            lines[i],
                            left,
                            bottom,
                            0x20000000 | colours[i] & 0xFFFFFF,
                            false,
                            pose,
                            bufferSource,
                            Font.DisplayMode.SEE_THROUGH,
                            backing,
                            LightTexture.FULL_BRIGHT);
                } else {
                    font.drawInBatch(
                            lines[i],
                            left,
                            bottom,
                            colours[i],
                            false,
                            pose,
                            bufferSource,
                            Font.DisplayMode.NORMAL,
                            0,
                            LightTexture.FULL_BRIGHT);
                }
            }
        }
        poseStack.popPose();
    }

    // ---- shapes ----

    /** A cross lying on the ground, with a post. */
    private static void cross(VertexConsumer lines, Matrix4f pose, float x, float y, float z, float half, int argb) {
        line(lines, pose, x - half, y, z, x + half, y, z, 1, 0, 0, argb);
        line(lines, pose, x, y, z - half, x, y, z + half, 0, 0, 1, argb);
        line(lines, pose, x, y, z, x, y + half * 2f, z, 0, 1, 0, argb);
    }

    /** A square outline lying on the ground. */
    private static void square(VertexConsumer lines, Matrix4f pose, float x, float y, float z, float half, int argb) {
        float x0 = x - half;
        float x1 = x + half;
        float z0 = z - half;
        float z1 = z + half;
        line(lines, pose, x0, y, z0, x1, y, z0, 1, 0, 0, argb);
        line(lines, pose, x1, y, z0, x1, y, z1, 0, 0, 1, argb);
        line(lines, pose, x1, y, z1, x0, y, z1, -1, 0, 0, argb);
        line(lines, pose, x0, y, z1, x0, y, z0, 0, 0, -1, argb);
    }

    /** A post a block high at a place in the world. */
    private static void post(VertexConsumer lines, Matrix4f pose, Vec3 eye, double x, double y, double z, int argb) {
        float px = (float) (x - eye.x);
        float py = (float) (y - eye.y);
        float pz = (float) (z - eye.z);
        line(lines, pose, px, py, pz, px, py + 1f, pz, 0, 1, 0, argb);
        cross(lines, pose, px, py + PATH_LIFT, pz, POINT_HALF, argb);
    }

    /** One line in any direction — its normal worked out, nothing allocated. */
    private static void segment(
            VertexConsumer buffer,
            Matrix4f pose,
            float x0,
            float y0,
            float z0,
            float x1,
            float y1,
            float z1,
            int argb) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dz = z1 - z0;
        float length = Mth.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1.0E-6f) {
            line(buffer, pose, x0, y0, z0, x1, y1, z1, 0, 1, 0, argb);
        } else {
            line(buffer, pose, x0, y0, z0, x1, y1, z1, dx / length, dy / length, dz / length, argb);
        }
    }

    /** One axis-aligned line, its normal given — every frame, for every cell: nothing allocated. */
    private static void line(
            VertexConsumer buffer,
            Matrix4f pose,
            float x0,
            float y0,
            float z0,
            float x1,
            float y1,
            float z1,
            float nx,
            float ny,
            float nz,
            int argb) {
        buffer.addVertex(pose, x0, y0, z0).setColor(argb).setNormal(nx, ny, nz);
        buffer.addVertex(pose, x1, y1, z1).setColor(argb).setNormal(nx, ny, nz);
    }

    private static boolean near(Vec3 eye, double x, double y, double z, double distance) {
        double dx = x - eye.x;
        double dy = y - eye.y;
        double dz = z - eye.z;
        return dx * dx + dy * dy + dz * dz <= distance * distance;
    }

    /**
     * Regions' colours: told apart from each other, none of them ordinary ground's green — a square in region view is
     * never mistaken for one in ground view — and none near white, which a path's lines are.
     */
    private static final int[] REGION_COLOURS = {
        0xE04040, 0xE08030, 0xE0D040, 0x40C0E0, 0x4060E0, 0x9050E0, 0xE040C0, 0xF0A0A0, 0xA0A0F0, 0xC08050, 0xB06030,
        0x60A0A0
    };

    /**
     * Region or group {@code region} of the unit {@code key} — a section, or a coarser level's cell — 's colour: the same
     * every frame, most likely not its neighbours'.
     */
    static int regionColour(long key, int region) {
        long mixed = (key * 0x9E3779B97F4A7C15L) ^ (region * 0xC2B2AE3D27D4EB4FL);
        mixed ^= mixed >>> 31;
        mixed *= 0xBF58476D1CE4E5B9L;
        mixed ^= mixed >>> 29;
        return 0x90000000 | REGION_COLOURS[(int) Math.floorMod(mixed, (long) REGION_COLOURS.length)];
    }

    /** The square's colour: what the ground is, a door over that, darker with little room above. */
    static int colour(long cell) {
        int rgb;
        if (NavCell.has(cell, NavCell.DOOR | NavCell.GATE)) {
            rgb = 0x9040FF;
        } else if (NavCell.has(cell, NavCell.CLIMB | NavCell.SCAFFOLD)) {
            rgb = 0xC0E040;
        } else {
            // the area's own colour, Unreal's DrawColor — an add-on's area draws in what it registered
            rgb = NavAreas.byIndex(NavCell.area(cell)).color();
        }
        if (NavCell.headroom(cell) < 32) {
            rgb = (rgb >> 1) & 0x7F7F7F;
        }
        return 0x70000000 | rgb;
    }
}
