package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Where a player is looking from, and which way</b> — Unreal's {@code APlayerController::GetPlayerViewPoint}.
 *
 * <p>On the server it is the body's eyes along its look, which is what Unreal's server answers for a remote
 * controller. On the player's own client it is the same line <b>at the frame being drawn</b> — the eyes and
 * the look interpolated to it — so a circle following the aim does not trail the view by a tick.
 *
 * <p>⚠️ Not the camera's position, which is what Unreal's client answers, and the same line nonetheless: the
 * third-person camera sits behind the head <b>on</b> the look line (moved closer, never off it, when a wall is in
 * the way), so a ray from it along the look is the ray from the eyes, begun further back. Only the front view is
 * off that line, and nobody aims in it.
 */
public final class PlayerViewPoints {

    /** A view point: where from, and the unit direction. */
    public record ViewPoint(Vec3 origin, Vec3 direction) {
    }

    private PlayerViewPoints() {
    }

    /** The player's view point: at the frame being drawn for this client's own player, at the tick otherwise. */
    public static ViewPoint of(Player player) {
        if (player.level().isClientSide() && player.isLocalPlayer()) {
            float partialTicks = FrameTime.partialTicks();
            return new ViewPoint(player.getEyePosition(partialTicks), player.getViewVector(partialTicks));
        }
        return new ViewPoint(player.getEyePosition(), player.getLookAngle());
    }
}
