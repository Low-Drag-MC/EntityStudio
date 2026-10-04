package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.debug.DebugLine;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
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

import java.util.ArrayList;
import java.util.List;

/**
 * <b>{@code F3 + E}: the gameplay state of you and of whatever you are looking at.</b>
 *
 * <p>A card per body per side of the screen, and in it a block per component with a debugger: its name
 * and where it sits, then what each {@link ComponentDebugger} on its chain {@link ComponentDebugger#describe
 * says} — the same lines the window shows. Which side a component goes on is its base-most debugger's
 * ({@link ComponentDebugger#overlaySide()}): an ability system on the left, a mover — which says more —
 * on the right, the split vanilla's own F3 screen taught everybody to read. Where the cards go is
 * {@link DebugOverlayLayout}'s.
 *
 * <p>Two movers on one body are two blocks, each read off its own component: nothing here picks a
 * "main" one.
 *
 * <p>⚠️ The server's readings arrive over a subscription this overlay renews every frame it draws; stop
 * drawing and it stops asking. Read-only, like both of Unreal's.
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
        // ⚠️⚠️ Joined first. This runs inside GameRenderer.render, before the frame's own join, and the
        // workers that advance a blueprint's state machines may still be running — in first person
        // nothing draws your own body, so nothing has joined them. An animation blueprint's lines read
        // those machines; read mid-update they are torn, or an index out of bounds in a GUI handler.
        com.lowdragmc.entitystudio.client.runtime.ESAnimParallel.await();

        List<List<DebugLine>> left = new ArrayList<>();
        List<List<DebugLine>> right = new ArrayList<>();
        addCards("You", minecraft.player, left, right);
        Entity looked = lookedAt(minecraft);
        if (looked != null) {
            addCards("Looking at", looked, left, right);
        }

        GuiGraphics graphics = event.getGuiGraphics();
        Font font = minecraft.font;
        List<DebugOverlayLayout.Placed> placed = DebugOverlayLayout.layout(left, right,
                graphics.guiWidth(), graphics.guiHeight(), font::width);
        for (DebugOverlayLayout.Placed card : placed) {
            draw(graphics, font, card);
        }
        lastLayout = placed;
    }

    /**
     * One body's cards: everything it carries on the left in one, on the right in the other. Yours go
     * first — against the screen's edge — and then what you are looking at.
     */
    private static void addCards(String role, Entity entity, List<List<DebugLine>> left,
                                 List<List<DebugLine>> right) {
        List<DebugLine> leftCard = new ArrayList<>();
        List<DebugLine> rightCard = new ArrayList<>();
        for (ESComponent component : DebugHierarchyNode.debuggableComponents(entity)) {
            DebugContext<ESComponent> context = DebugContext.of(component);
            if (context == null) {
                continue;
            }
            // asked for before it is described: what it says may be nothing until the reading arrives
            context.want();
            List<ComponentDebuggers.Entry> chain = ComponentDebuggers.chain(component.getClass());
            List<DebugLine> lines = new ArrayList<>();
            describe(context, chain, lines);
            if (lines.isEmpty()) {
                // a debugger with a section and nothing to say in text — the window's, not this
                continue;
            }
            List<DebugLine> card = sideOf(chain) == ComponentDebugger.Side.RIGHT ? rightCard : leftCard;
            if (card.isEmpty()) {
                card.add(new DebugLine(role + ": " + entity.getName().getString(), DebugLine.HEADING));
            }
            card.add(new DebugLine(DebugNames.componentWithPath(component), DebugLine.CATEGORY));
            card.addAll(lines);
        }
        if (!leftCard.isEmpty()) {
            left.add(leftCard);
        }
        if (!rightCard.isEmpty()) {
            right.add(rightCard);
        }
    }

    /** The side of the most derived debugger that has an opinion; left when none has. */
    static ComponentDebugger.Side sideOf(List<ComponentDebuggers.Entry> chain) {
        for (int i = chain.size() - 1; i >= 0; i--) {
            ComponentDebugger.Side side = chain.get(i).debugger().overlaySide();
            if (side != null) {
                return side;
            }
        }
        return ComponentDebugger.Side.LEFT;
    }

    /**
     * Every debugger's lines for one component, after a line saying where the server's answer stands
     * when it has not given one — "waiting" and "nothing to show" are different answers, and one blank
     * for both is how a tool that works looks broken.
     */
    static void describe(DebugContext<ESComponent> context, List<ComponentDebuggers.Entry> chain,
                         List<DebugLine> into) {
        switch (context.serverState()) {
            case WAITING -> into.add(new DebugLine("  waiting for the server's reading…", DebugLine.DIM));
            case NOT_FOUND -> into.add(new DebugLine("  the server has no such component", DebugLine.BAD));
            case REFUSED -> into.add(new DebugLine("  the server will not say: debugging needs a singleplayer "
                    + "world or operator permission", DebugLine.BAD));
            default -> {
            }
        }
        for (ComponentDebuggers.Entry entry : chain) {
            ComponentDebuggers.describe(entry.debugger(), context, into);
        }
    }

    /**
     * ⚠️ The crosshair's pick, not a ray of our own. It is already computed every frame, it honours the
     * player's reach and what the server thinks is reachable, and a second trace here would disagree
     * with the one the game uses at the edges — which is exactly where somebody debugging an attack is
     * standing.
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
