package com.lowdragmc.entitystudio.client.bars;

import com.lowdragmc.entitystudio.client.prefab.UIProviders;
import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.runtime.combat.BarTrack;
import com.lowdragmc.entitystudio.runtime.combat.StatBarElement;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

/**
 * The client's half of {@link StatBarElement}: a bar shows the body its interface belongs to — the wearer of a HUD,
 * the body a World UI is on — or, in an interface no component owns, the player it was opened for. One opened for
 * nobody is the UI editor's.
 */
@OnlyIn(Dist.CLIENT)
public final class StatBarClient implements StatBarElement.Host {

    public static final StatBarClient INSTANCE = new StatBarClient();

    private StatBarClient() {}

    @Nullable
    @Override
    public Entity bodyOf(@Nullable ModularUI ui) {
        ESComponent owner = UIProviders.ownerOf(ui);
        if (owner != null) {
            return VanillaDrawing.hostFor(owner);
        }
        return ui == null ? null : ui.player;
    }

    @Override
    public boolean isPreview(@Nullable ModularUI ui) {
        return ui != null && ui.player == null && UIProviders.ownerOf(ui) == null;
    }

    /** A HUD of the body the screen looks through, in a game mode vanilla draws no hearts in: creative, spectator. */
    @Override
    public boolean hidesBarsOf(@Nullable ModularUI ui, Entity body) {
        Minecraft minecraft = Minecraft.getInstance();
        return UIProviders.ownerOf(ui) instanceof HUDComponent
                && body == minecraft.getCameraEntity()
                && minecraft.gameMode != null
                && !minecraft.gameMode.canHurtPlayer();
    }

    /**
     * Draws the look, and in a HUD counts a bar in one of vanilla's columns as one of its rows: what vanilla draws there
     * next, {@code guiHeight - leftHeight} from the top (the armour over the hearts, the air over the food), stands a
     * pixel above it. Only a HUD drawn under vanilla's own comes before it; elsewhere — over a head, in a screen — the
     * bar is not in vanilla's columns whatever it says.
     */
    @Override
    public void paint(StatBarElement element, GUIContext context, BarTrack track) {
        BarPainters.paint(element, context, track);
        StatBarElement.VanillaColumn column = element.vanillaColumn();
        if (column == StatBarElement.VanillaColumn.NONE
                || !(UIProviders.ownerOf(element.getModularUI()) instanceof HUDComponent)) {
            return;
        }
        Gui gui = context.mc.gui;
        int rows = context.graphics.guiHeight() - (int) Math.floor(element.getPositionY()) + 10;
        if (column != StatBarElement.VanillaColumn.RIGHT) {
            gui.leftHeight = Math.max(gui.leftHeight, rows);
        }
        if (column != StatBarElement.VanillaColumn.LEFT) {
            gui.rightHeight = Math.max(gui.rightHeight, rows);
        }
    }
}
