package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavCell;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebugView;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>What {@code /es nav show} draws</b>: every cell the server sent, as a square on its floor coloured by
 * its ground (doc 50 G1).
 *
 * <ul>
 *   <li>a filled square for a cell with a floor — green ordinary ground, blue water, orange to red the
 *       kinds that hurt, purple a door or gate; darker when there are less than two blocks of room above
 *       it;</li>
 *   <li>a yellow outline with a post for a ladder or scaffolding cell with nothing under it, a cyan one for
 *       the surface of deep water.</li>
 * </ul>
 *
 * <p>Depth-tested, like Unreal's navmesh view: a floor behind a wall is behind the wall.
 */
public final class NavDebugRenderer {

    /** Cells farther than this from the camera are not drawn. */
    private static final double DRAW_DISTANCE = 64;
    private static final float LIFT = 0.02f;
    private static final float INSET = 0.08f;

    private NavDebugRenderer() {
    }

    public static void render(PoseStack poseStack, MultiBufferSource.BufferSource bufferSource, Camera camera) {
        if (NavDebugView.isEmpty()) {
            return;
        }
        Vec3 eye = camera.getPosition();
        Matrix4f pose = poseStack.last().pose();
        bufferSource.endBatch(RenderType.debugQuads());
        VertexConsumer quads = bufferSource.getBuffer(RenderType.debugQuads());
        for (Long2ObjectMap.Entry<long[]> section : NavDebugView.sections()) {
            long key = section.getLongKey();
            int bx = NavSection.keyX(key) << 4;
            int by = NavSection.keyY(key) << 4;
            int bz = NavSection.keyZ(key) << 4;
            if (!near(eye, bx + 8, by + 8, bz + 8, DRAW_DISTANCE + 14)) {
                continue;
            }
            for (long cell : section.getValue()) {
                if (NavCell.has(cell, NavCell.NO_FLOOR)) {
                    continue;
                }
                float x = (float) (bx + NavCell.x(cell) - eye.x);
                float y = (float) (by + NavCell.y(cell) + NavCell.floor(cell) / 16.0 + LIFT - eye.y);
                float z = (float) (bz + NavCell.z(cell) - eye.z);
                int argb = colour(cell);
                quads.addVertex(pose, x + INSET, y, z + INSET).setColor(argb);
                quads.addVertex(pose, x + INSET, y, z + 1 - INSET).setColor(argb);
                quads.addVertex(pose, x + 1 - INSET, y, z + 1 - INSET).setColor(argb);
                quads.addVertex(pose, x + 1 - INSET, y, z + INSET).setColor(argb);
            }
        }
        bufferSource.endBatch(RenderType.debugQuads());

        VertexConsumer lines = bufferSource.getBuffer(RenderType.lines());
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
                Vector3f a = new Vector3f(x + INSET, y, z + INSET);
                Vector3f b = new Vector3f(x + 1 - INSET, y, z + INSET);
                Vector3f c = new Vector3f(x + 1 - INSET, y, z + 1 - INSET);
                Vector3f d = new Vector3f(x + INSET, y, z + 1 - INSET);
                ColliderOutlines.segment(lines, pose, a, b, argb);
                ColliderOutlines.segment(lines, pose, b, c, argb);
                ColliderOutlines.segment(lines, pose, c, d, argb);
                ColliderOutlines.segment(lines, pose, d, a, argb);
                if (!NavCell.has(cell, NavCell.SWIM)) {
                    Vector3f post = new Vector3f(x + 0.5f, y, z + 0.5f);
                    ColliderOutlines.segment(lines, pose, post, new Vector3f(x + 0.5f, y + 0.9f, z + 0.5f), argb);
                }
            }
        }
        bufferSource.endBatch(RenderType.lines());
    }

    private static boolean near(Vec3 eye, double x, double y, double z, double distance) {
        double dx = x - eye.x;
        double dy = y - eye.y;
        double dz = z - eye.z;
        return dx * dx + dy * dy + dz * dz <= distance * distance;
    }

    /** The square's colour: what the ground is, a door over that, darker with little room above. */
    static int colour(long cell) {
        int rgb;
        if (NavCell.has(cell, NavCell.DOOR | NavCell.GATE)) {
            rgb = 0x9040FF;
        } else if (NavCell.has(cell, NavCell.CLIMB | NavCell.SCAFFOLD)) {
            rgb = 0xC0E040;
        } else {
            rgb = switch (NavCell.area(cell)) {
                case NavArea.WATER -> 0x3070FF;
                case NavArea.WATER_BORDER -> 0x60B0FF;
                case NavArea.LAVA -> 0xFF2000;
                case NavArea.DAMAGE_FIRE -> 0xFF5000;
                case NavArea.DANGER_FIRE -> 0xFFA000;
                case NavArea.DAMAGE_OTHER -> 0xC00000;
                case NavArea.DANGER_OTHER -> 0xFFE000;
                case NavArea.POWDER_SNOW -> 0xFFFFFF;
                case NavArea.STICKY_HONEY -> 0xD09000;
                case NavArea.COBWEB -> 0xA0A0A0;
                case NavArea.CAUTIOUS -> 0xFF40FF;
                case NavArea.RAIL -> 0x806040;
                case NavArea.TRAPDOOR -> 0x00C0A0;
                default -> 0x20D020;
            };
        }
        if (NavCell.headroom(cell) < 32) {
            rgb = (rgb >> 1) & 0x7F7F7F;
        }
        return 0x70000000 | rgb;
    }
}
