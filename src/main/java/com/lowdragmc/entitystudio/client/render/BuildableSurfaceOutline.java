package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;

/**
 * The outline of the cell whose face the crosshair is on when that face is a buildable collider's (doc 83), as vanilla
 * outlines the block it is on. The face of it the crosshair is on is where the surface is met, and a block goes against
 * it as against a block's. In place of the outline of what is in the cell, a lever inside the model: a click is not on
 * that ({@link BuildableSurfaces#clicked}).
 *
 * <p>After whoever hides the outline (a free camera, a sequence's eye), which cancels the event.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class BuildableSurfaceOutline {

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
        LevelRenderer.renderVoxelShape(
                event.getPoseStack(),
                event.getMultiBufferSource().getBuffer(RenderType.lines()),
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
}
