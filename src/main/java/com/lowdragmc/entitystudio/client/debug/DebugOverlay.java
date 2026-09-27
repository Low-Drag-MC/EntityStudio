package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.debug.DebugCategories;
import com.lowdragmc.entitystudio.runtime.debug.DebugCategory;
import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import com.lowdragmc.entitystudio.runtime.debug.DebugReading;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>{@code F3 + E}: the gameplay state of you and of whatever you are looking at.</b>
 *
 * <p>A card per body per side of the screen. The {@link DebugCategory.Side#LEFT left} categories —
 * the ability system — go down the left edge; the {@link DebugCategory.Side#RIGHT right} ones — the
 * mover — down the right, because a mover says more than fits under an ability card, and two sides is
 * the split vanilla's own F3 screen already taught everybody to read. What each card says is its
 * categories' ({@link DebugCategory#describe}); where the cards go is {@link DebugOverlayLayout}'s.
 *
 * <h2>⚠️⚠️ Everything here came off the server</h2>
 *
 * <p>Not out of the client's own components, and it cannot be: see {@link DebugCategory} for why the
 * reading is the server's. The readings arrive over a subscription this overlay renews every frame
 * it draws; stop drawing and it stops asking.
 *
 * <p>⚠️ <b>Read-only, like both of Unreal's.</b> Changing a value from here would need a permission
 * model and an argument with prediction, for a tool whose question is "why".
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class DebugOverlay {

    private static final int BACKGROUND = 0xA0101010;

    private static boolean enabled;
    /** What the last frame drew, and where — so a scenario can check the layout it cannot read. */
    private static List<DebugOverlayLayout.Placed> lastLayout = List.of();

    private DebugOverlay() {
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
        if (!on) {
            lastLayout = List.of();
        }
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
        DebugReceiver.want(self.getId());
        if (looked != null) {
            DebugReceiver.want(looked.getId());
        }

        List<List<DebugLine>> left = new ArrayList<>();
        List<List<DebugLine>> right = new ArrayList<>();
        addCards(DebugCategory.Side.LEFT, self, looked, left);
        addCards(DebugCategory.Side.RIGHT, self, looked, right);

        GuiGraphics graphics = event.getGuiGraphics();
        Font font = minecraft.font;
        List<DebugOverlayLayout.Placed> placed = DebugOverlayLayout.layout(left, right,
                graphics.guiWidth(), graphics.guiHeight(), font::width);
        for (DebugOverlayLayout.Placed card : placed) {
            draw(graphics, font, card);
        }
        lastLayout = placed;
    }

    /** Yours first — it goes against the screen's edge — and then what you are looking at. */
    private static void addCards(DebugCategory.Side side, Entity self, @Nullable Entity looked,
                                 List<List<DebugLine>> into) {
        List<DebugCategory<?>> categories = DebugCategories.on(side);
        if (categories.isEmpty()) {
            return;
        }
        into.add(card("You", self, categories));
        if (looked != null) {
            into.add(card("Looking at", looked, categories));
        }
    }

    /** One body's card on one side: its name, then each category under its title. */
    private static List<DebugLine> card(String role, Entity entity, List<DebugCategory<?>> categories) {
        List<DebugLine> lines = new ArrayList<>();
        lines.add(new DebugLine(role + ": " + entity.getName().getString(), DebugLine.HEADING));
        DebugReading reading = DebugReceiver.latest(entity.getId());
        if (reading == null) {
            // ⚠️ "Waiting" and "nothing to show" are different answers, and one blank for both is
            // how a tool that is working looks broken. The first frame after switching on is always
            // this one.
            lines.add(new DebugLine("  waiting for the server's reading…", DebugLine.DIM));
            return lines;
        }
        for (DebugCategory<?> category : categories) {
            lines.add(new DebugLine(title(category), DebugLine.CATEGORY));
            DebugCategories.describe(category, reading, entity, lines);
        }
        return lines;
    }

    /** What a category is called, in this client's language. */
    public static String title(DebugCategory<?> category) {
        return I18n.get(category.titleKey());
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

    private static void draw(GuiGraphics graphics, Font font, DebugOverlayLayout.Placed card) {
        graphics.fill(card.boxLeft(), card.boxTop(), card.boxRight(), card.boxBottom(), BACKGROUND);
        int y = card.y();
        for (DebugLine line : card.lines()) {
            graphics.drawString(font, line.text(), card.x(), y, line.colour(), false);
            y += DebugOverlayLayout.LINE;
        }
    }

    /** Where the last frame put each card; empty while the overlay is off. */
    public static List<DebugOverlayLayout.Placed> lastLayoutForTests() {
        return lastLayout;
    }
}
