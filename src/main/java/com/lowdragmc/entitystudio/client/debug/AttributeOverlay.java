package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.debug.AbilityDebugReceiver;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>{@code F3 + E}: the gameplay state of you and of whatever you are looking at.</b>
 *
 * <p>Two columns of text over the game, the shape Unreal's {@code showdebug abilitysystem} has —
 * attributes with what is acting on them, the effects on the body, the tags it holds, and the
 * abilities it has been granted. What they say is {@link AbilityDebugLines}; this decides where they
 * go.
 *
 * <h2>⚠️⚠️ Everything here came off the server</h2>
 *
 * <p>Not out of the client's own components, and it cannot be: a client is told an
 * {@code AbilitySystemComponent}'s tags and its attributes' <b>base</b> values, and nothing else —
 * no effects, no granted abilities, and above all none of the aggregator, so "why is this number
 * 17" has no client-side answer at all. See {@link AbilityDebugSnapshot}. The readings arrive over a
 * subscription this overlay renews every frame it draws; stop drawing and it stops asking.
 *
 * <p>⚠️ <b>Read-only, like both of Unreal's.</b> Changing a value from here would need a permission
 * model and an argument with prediction, for a tool whose question is "why".
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class AttributeOverlay {

    private static final int MARGIN = 4;
    private static final int LINE = 10;
    private static final int COLUMN = 210;

    private static boolean enabled;

    private AttributeOverlay() {
    }

    /** Called by {@code KeyboardHandlerMixin} — {@code F3 + E}. */
    public static void toggle() {
        enabled = !enabled;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /** For a scenario, which cannot press F3. */
    public static void setEnabled(boolean on) {
        enabled = on;
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!enabled) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui) {
            return;
        }
        // ⚠️ Not while the F3 screen is up: they would draw over each other, and F3+E is reached
        // through F3 so the two are always one keystroke apart.
        if (minecraft.getDebugOverlay().showDebugScreen()) {
            return;
        }

        Entity self = minecraft.player;
        Entity looked = lookedAt(minecraft);
        AbilityDebugReceiver.want(self.getId());
        if (looked != null) {
            AbilityDebugReceiver.want(looked.getId());
        }

        GuiGraphics graphics = event.getGuiGraphics();
        Font font = minecraft.font;
        draw(graphics, font, MARGIN, MARGIN, "You", self);
        if (looked != null) {
            draw(graphics, font, MARGIN + COLUMN, MARGIN, "Looking at", looked);
        }
    }

    /**
     * ⚠️ The crosshair's pick, not a ray of our own. It is already computed every frame, it honours
     * the player's reach and what the server thinks is reachable, and a second trace here would
     * disagree with the one the game uses at the edges — which is exactly where somebody debugging
     * an attack is standing.
     */
    @Nullable
    public static Entity lookedAt(Minecraft minecraft) {
        HitResult hit = minecraft.hitResult;
        if (hit instanceof EntityHitResult entityHit && entityHit.getEntity() != minecraft.player) {
            return entityHit.getEntity();
        }
        return minecraft.crosshairPickEntity;
    }

    private static void draw(GuiGraphics graphics, Font font, int x, int y, String role, Entity entity) {
        List<AbilityDebugLines.Line> lines = AbilityDebugLines.describe(role,
                AbilityDebugReceiver.latest(entity.getId()), entity.getName().getString());

        int width = 0;
        for (AbilityDebugLines.Line line : lines) {
            width = Math.max(width, font.width(line.text()));
        }
        graphics.fill(x - 2, y - 2, x + width + 2, y + lines.size() * LINE, 0xA0101010);
        int at = y;
        for (AbilityDebugLines.Line line : lines) {
            graphics.drawString(font, line.text(), x, at, line.colour(), false);
            at += LINE;
        }
    }
}
