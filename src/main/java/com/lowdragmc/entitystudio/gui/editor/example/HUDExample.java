package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.entitystudio.runtime.prefab.HUDLayer;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorBorderTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import dev.vfyjxf.taffy.style.AlignContent;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/**
 * {@code /es example hud}: one prefab worn on the player and two HUDs on it, each showing some of the HUD component's
 * settings (doc 68) —
 *
 * <ul>
 *   <li>a crosshair of its own, a template in the library, first person only, with vanilla's crosshair hidden;
 *   <li>a dark frame round the screen, a template, under vanilla's HUD — the hotbar is drawn over it.
 * </ul>
 *
 * <p>The two templates are written into the library so they can be opened in the UI designer, which shows them as HUDs
 * (at the screen's size, over the game), and changed; the prefab
 * is mounted {@code additive} under the name {@code hud}, so it sits beside whatever else the player wears.
 */
public final class HUDExample {

    /** The mount the instructions put it on: its own name, so it neither replaces the body nor is replaced by one. */
    public static final String MOUNT = "hud";

    /** What was built: the prefab, and the two templates by reference. */
    public record Built(ResourceLocation prefab, String crosshair, String frame) {}

    private HUDExample() {}

    public static Built install(String name) {
        String crosshair = CharacterExample.writeAsset(UIResource.INSTANCE, name + "Crosshair", crosshair());
        String frame = CharacterExample.writeAsset(UIResource.INSTANCE, name + "Frame", frame());
        ESObject root = new ESObject(name);
        root.addChild(hud(
                "Crosshair",
                crosshair,
                10,
                HUDLayer.ABOVE_VANILLA,
                PerspectiveFilter.FIRST_PERSON,
                List.of("minecraft:crosshair")));
        root.addChild(hud("Frame", frame, 0, HUDLayer.BELOW_VANILLA, PerspectiveFilter.ANY, List.of()));
        return new Built(CharacterExample.writePrefab(name, root), crosshair, frame);
    }

    private static ESObject hud(
            String name, String ui, int zOrder, HUDLayer layer, PerspectiveFilter perspective, List<String> hides) {
        HUDComponent hud = new HUDComponent();
        hud.setTemplate(AssetRef.of(ui));
        hud.setZOrder(zOrder);
        hud.setLayer(layer);
        hud.setPerspective(perspective);
        hud.setHiddenGuiLayers(hides);
        ESObject object = new ESObject(name);
        object.addComponent(hud);
        return object;
    }

    /**
     * A small cross in the middle of the screen: two bars over a dark outline, so it reads on snow and on stone. The
     * root centres it; a HUD's root is the whole screen.
     */
    private static UITemplate crosshair() {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
            layout.justifyContent(AlignContent.CENTER);
            layout.alignItems(AlignItems.CENTER);
        });
        UIElement cross = new UIElement();
        cross.setId("cross");
        cross.layout(layout -> {
            layout.width(11);
            layout.height(11);
        });
        cross.addChildren(
                bar(0, 4, 11, 3, 0xA0000000),
                bar(4, 0, 3, 11, 0xA0000000),
                bar(1, 5, 9, 1, 0xFFFFFFFF),
                bar(5, 1, 1, 9, 0xFFFFFFFF));
        root.addChild(cross);
        return asHud(UITemplate.of(root));
    }

    private static UIElement bar(float left, float top, float width, float height, int color) {
        UIElement bar = new UIElement();
        bar.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.left(left);
            layout.top(top);
            layout.width(width);
            layout.height(height);
        });
        bar.style(style -> style.backgroundTexture(new ColorRectTexture(color)));
        return bar;
    }

    /** A dark band round the edge of the screen. Under vanilla's HUD, so the hotbar is drawn over its bottom edge. */
    private static UITemplate frame() {
        UIElement root = new UIElement();
        root.setId("frame");
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        // negative: LDLib2 draws a positive border outside the element, which for the whole screen is off it
        root.style(style -> style.backgroundTexture(new ColorBorderTexture(-8, 0x80000000)));
        return asHud(UITemplate.of(root));
    }

    /** Opened in the UI designer as a HUD: at the screen's size, over the game. */
    private static UITemplate asHud(UITemplate template) {
        template.setHud(true);
        return template;
    }
}
