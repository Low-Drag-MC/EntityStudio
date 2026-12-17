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
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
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

    private static final float[] CELL = {
        0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 1, 0, 0, 0, 1, 1, 0, 1, 0, 1, 1, 1, 1, 1,
        0, 0, 0, 0, 1, 0, 1, 0, 0, 1, 1, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1, 1, 1, 1,
        0, 0, 0, 0, 0, 1, 1, 0, 0, 1, 0, 1, 0, 1, 0, 0, 1, 1, 1, 1, 0, 1, 1, 1
    };

    private static final float[] NONE = new float[0];

    /**
     * How near two moves onto a grid line ({@link BuildableSurfaces#toLine}) are one: the same face met a hair elsewhere
     * along the crosshair's float. Two faces of a shape in one cell, one on a grid line and one not, are not.
     */
    private static final double SAME_SHIFT = 1.0e-5;

    /**
     * The last two pieces worked out: the crosshair stays on one frame after frame, or goes back and forth between two
     * on a cell's edge. Kept past the level, so the shape is held weakly.
     */
    private static Piece last;

    private static Piece before;

    private BuildableSurfaceOutline() {}

    /** An outline: rows from the least corner of the cell {@code at}. */
    public record Outline(BlockPos at, float[] rows) {}

    private record Piece(
            WeakReference<EsShape> of, long in, double shiftX, double shiftY, double shiftZ, float[] rows) {
        boolean is(EsShape shape, long in, double x, double y, double z) {
            return of.get() == shape
                    && this.in == in
                    && Math.abs(shiftX - x) <= SAME_SHIFT
                    && Math.abs(shiftY - y) <= SAME_SHIFT
                    && Math.abs(shiftZ - z) <= SAME_SHIFT;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderHighlight(RenderHighlightEvent.Block event) {
        Outline outline = outlineOf(event.getCamera().getEntity().level(), event.getTarget());
        if (outline == null) {
            return;
        }
        event.setCanceled(true);
        Vec3 camera = event.getCamera().getPosition();
        BlockPos at = outline.at();
        draw(
                event.getPoseStack(),
                event.getMultiBufferSource().getBuffer(RenderType.lines()),
                outline.rows(),
                at.getX() - camera.x,
                at.getY() - camera.y,
                at.getZ() - camera.z);
    }

    /**
     * The outline for the crosshair on {@code target} where it is on a surface: the piece of the collider met, in the
     * cell it was met in; the whole cell where there is none to draw. Null where it is vanilla's to draw.
     */
    @Nullable
    public static Outline outlineOf(Level level, BlockHitResult target) {
        BlockPos cell = target.getBlockPos();
        if (!BuildableSurfaces.anywhere() || !level.getWorldBorder().isWithinBounds(cell)) {
            return null;
        }
        // a look landing on a cell with no outline is a surface's, as vanilla's own only lands on what has one; on one
        // with an outline, it is when the click would be
        if (!level.getBlockState(cell).getShape(level, cell).isEmpty()
                && !BuildableSurfaces.clicked(level, cell, target.getDirection(), target.getLocation())) {
            return null;
        }
        if (!(target instanceof BuildableSurfaces.Aimed aimed)) {
            return new Outline(cell, CELL);
        }
        float[] rows = piece(aimed);
        return new Outline(aimed.cellMet(), rows != null && rows.length > 0 ? rows : CELL);
    }

    /**
     * The piece of the collider {@code aimed} met, in the cell it met it in ({@link BuildableSurfaces.Aimed#cellMet}),
     * as rows from the cell's least corner; moved onto the grid line it is taken to be on
     * ({@link BuildableSurfaces#toLine}). Empty where there is none to draw; null while a large mesh's tree is being
     * built, which is asked again the next frame, or when the shape is gone.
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
        if (last != null && last.is(shape, in.asLong(), shiftX, shiftY, shiftZ)) {
            return last.rows();
        }
        if (before != null && before.is(shape, in.asLong(), shiftX, shiftY, shiftZ)) {
            Piece again = before;
            before = last;
            last = again;
            return again.rows();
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
        before = last;
        last = new Piece(new WeakReference<>(shape), in.asLong(), shiftX, shiftY, shiftZ, rows == null ? NONE : rows);
        return last.rows();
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
