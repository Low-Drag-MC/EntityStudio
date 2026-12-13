package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;

/**
 * The outline of the cell whose face the crosshair is on when that face is a buildable collider's (doc 83), as vanilla
 * outlines the block it is on: the cell is empty, and vanilla outlines nothing there. The face of it the crosshair is on
 * is where the surface is met, and a block goes against it as against a block's.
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
        BlockPos cell = event.getTarget().getBlockPos();
        Level level = event.getCamera().getEntity().level();
        // a block look landing on an empty cell is a surface's: vanilla's look only lands on what has an outline
        if (!level.getBlockState(cell).getShape(level, cell).isEmpty()) {
            return;
        }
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
