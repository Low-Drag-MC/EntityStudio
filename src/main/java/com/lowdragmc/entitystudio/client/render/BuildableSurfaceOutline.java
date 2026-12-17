package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CellOutline;
import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.TriangleTree;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.ref.WeakReference;
import net.minecraft.Util;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The outline where the crosshair is on a buildable collider's face (doc 83): the piece of that collider in the cell it
 * was met in ({@link CellOutline}), as vanilla outlines a block by its shape — a tuft its tuft, a turned crate's corner
 * that corner. The whole cell where none can be worked out: a mesh's tree still being built, more of a mesh in the cell
 * than is worth cutting. In place of the outline of what is in the cell, a lever inside the model: a click is not on
 * that ({@link BuildableSurfaces#clicked}).
 *
 * <p>After whoever hides the outline (a free camera, a sequence's eye), which cancels the event.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class BuildableSurfaceOutline {

    private static final float[] NONE = new float[0];
    /** How near two moves onto a grid line ({@link BuildableSurfaces#toLine}) cut the same piece, in blocks. */
    private static final double SAME_SHIFT = 1.0e-5;

    /**
     * The last piece worked out, for one shape and cell, as the crosshair stays on it frame after frame. The shape
     * weakly: the game keeps its last look after leaving the level.
     */
    private static WeakReference<EsShape> pieceOf = new WeakReference<>(null);

    private static long pieceIn;
    private static double pieceShiftX, pieceShiftY, pieceShiftZ;
    private static float[] piece = NONE;

    private BuildableSurfaceOutline() {}

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderHighlight(RenderHighlightEvent.Block event) {
        if (!BuildableSurfaces.anywhere()) {
            return;
        }
        BlockHitResult target = event.getTarget();
        BlockPos cell = target.getBlockPos();
        Level level = event.getCamera().getEntity().level();
        // a look landing on a cell with no outline is a surface's, as vanilla's own only lands on what has one; on one
        // with an outline, it is when the click would be
        if (!level.getBlockState(cell).getShape(level, cell).isEmpty()
                && !BuildableSurfaces.clicked(level, cell, target.getDirection(), target.getLocation())) {
            return;
        }
        event.setCanceled(true);
        Vec3 camera = event.getCamera().getPosition();
        VertexConsumer lines = event.getMultiBufferSource().getBuffer(RenderType.lines());
        if (target instanceof BuildableSurfaces.Aimed aimed) {
            BlockPos in = aimed.cellMet();
            float[] rows = piece(aimed);
            draw(
                    event.getPoseStack(),
                    lines,
                    rows != null && rows.length > 0 ? rows : CELL,
                    in.getX() - camera.x,
                    in.getY() - camera.y,
                    in.getZ() - camera.z);
            return;
        }
        LevelRenderer.renderVoxelShape(
                event.getPoseStack(),
                lines,
                Shapes.block(),
                cell.getX() - camera.x,
                cell.getY() - camera.y,
                cell.getZ() - camera.z,
                0f,
                0f,
                0f,
                0.4f,
                false);
    }

    /** The cell's own twelve edges, drawn where the piece cannot be: the cell the crosshair is in, all the same. */
    private static final float[] CELL = {
        0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 1, 0, 0, 0, 1, 1, 0, 1, 0, 1, 1, 1, 1, 1,
        0, 0, 0, 0, 1, 0, 1, 0, 0, 1, 1, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1, 1, 1, 1,
        0, 0, 0, 0, 0, 1, 1, 0, 0, 1, 0, 1, 0, 1, 0, 0, 1, 1, 1, 1, 0, 1, 1, 1
    };

    /**
     * The piece of the collider {@code aimed} met, in the cell it met it in ({@link BuildableSurfaces.Aimed#cellMet}),
     * as rows from the cell's least corner; moved onto the grid line it is taken to be on
     * ({@link BuildableSurfaces#toLine}). Empty where there is none to draw; null while a large mesh's tree is being
     * built, which is asked again the next frame, or when the surface is gone.
     */
    @Nullable
    public static float[] piece(BuildableSurfaces.Aimed aimed) {
        EsShape shape = aimed.shape();
        if (shape == null) {
            return null;
        }
        BlockPos in = aimed.cellMet();
        Direction.Axis axis = aimed.getDirection().getAxis();
        double shift = aimed.toLine();
        double shiftX = axis.choose(shift, 0, 0), shiftY = axis.choose(0, shift, 0), shiftZ = axis.choose(0, 0, shift);
        // one face of the shape in the cell on a grid line and another not are cut apart; the same face again, met a
        // hair elsewhere along the crosshair's float, is not
        if (pieceOf.get() == shape
                && pieceIn == in.asLong()
                && Math.abs(pieceShiftX - shiftX) <= SAME_SHIFT
                && Math.abs(pieceShiftY - shiftY) <= SAME_SHIFT
                && Math.abs(pieceShiftZ - shiftZ) <= SAME_SHIFT) {
            return piece;
        }
        TriangleTree tree = null;
        CollisionMesh mesh = shape.collisionMesh;
        if (shape.kind == EsShape.Kind.MESH && mesh != null && mesh.triangleCount() > CellOutline.MESH_SCAN) {
            tree = TriangleTree.ready(mesh, Util.backgroundExecutor());
            if (tree == null) {
                return null;
            }
        }
        float[] rows = CellOutline.of(
                shape,
                aimed.x() + shiftX - in.getX(),
                aimed.y() + shiftY - in.getY(),
                aimed.z() + shiftZ - in.getZ(),
                aimed.turn(),
                tree);
        pieceOf = new WeakReference<>(shape);
        pieceIn = in.asLong();
        pieceShiftX = shiftX;
        pieceShiftY = shiftY;
        pieceShiftZ = shiftZ;
        piece = rows == null ? NONE : rows;
        return piece;
    }

    /** As vanilla draws a block's outline ({@code LevelRenderer.renderShape}): black, faint, the line's way its normal. */
    private static void draw(PoseStack poses, VertexConsumer lines, float[] rows, double x, double y, double z) {
        PoseStack.Pose pose = poses.last();
        for (int i = 0; i + 5 < rows.length; i += 6) {
            float dx = rows[i + 3] - rows[i], dy = rows[i + 4] - rows[i + 1], dz = rows[i + 5] - rows[i + 2];
            float length = Mth.sqrt(dx * dx + dy * dy + dz * dz);
            if (length == 0f) {
                continue;
            }
            dx /= length;
            dy /= length;
            dz /= length;
            lines.addVertex(pose, (float) (rows[i] + x), (float) (rows[i + 1] + y), (float) (rows[i + 2] + z))
                    .setColor(0f, 0f, 0f, 0.4f)
                    .setNormal(pose, dx, dy, dz);
            lines.addVertex(pose, (float) (rows[i + 3] + x), (float) (rows[i + 4] + y), (float) (rows[i + 5] + z))
                    .setColor(0f, 0f, 0f, 0.4f)
                    .setNormal(pose, dx, dy, dz);
        }
    }
}
