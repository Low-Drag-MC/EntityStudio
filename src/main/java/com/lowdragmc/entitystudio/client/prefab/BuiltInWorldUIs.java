package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * The interfaces EntityStudio ships in code — today, a health bar.
 *
 * <p>These exist to make the world-UI path usable before anyone has authored an asset, and to be
 * the worked example of {@link WorldUIProviders}: a bar over a mob's head reads that mob's health,
 * so it cannot be a serialised template and has to be built with the component in scope.
 */
@OnlyIn(Dist.CLIENT)
public final class BuiltInWorldUIs {

    /** A health bar reading the host entity's health — shown by {@code HealthBarPrefab}. */
    public static final ResourceLocation HEALTH_BAR =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "health_bar");
    /**
     * A disc with a rim, white — what a target actor's reticle lies on the ground, coloured by its tint (doc 41
     * §17.10): green where the aim can go, red where it cannot.
     */
    public static final ResourceLocation TARGET_CIRCLE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "target_circle");

    private static boolean registered;

    private BuiltInWorldUIs() {}

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        WorldUIProviders.register(HEALTH_BAR, BuiltInWorldUIs::healthBar);
        WorldUIProviders.register(TARGET_CIRCLE, BuiltInWorldUIs::targetCircle);
    }

    /** The whole canvas as a disc: faint inside, a bright rim. White, so the component's tint is its colour. */
    private static UI targetCircle(WorldUIComponent component) {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        float radius = Math.min(component.drawWidth(), component.drawHeight()) * 0.5f;
        root.style(style -> style.backgroundTexture(SDFRectTexture.of(0x50FFFFFF)
                .setBorderColor(0xFFFFFFFF)
                .setStroke(3f)
                .setRadius(radius)));
        return UI.of(root);
    }

    /**
     * A track, a fill, and the numbers — laid out against the component's own canvas.
     *
     * <h2>⚠️ Why the width is written from a listener rather than from a tick</h2>
     *
     * <p>Changing a layout property goes through the style pipeline and dirties the layout tree, so
     * writing the fill width <i>every</i> tick would re-solve the flex layout of every health bar
     * on screen twenty times a second to arrive at the same number. {@link SupplierDataSource}
     * fires only when the value it polls has actually changed, which for health means on the hits.
     * This is the same warning LDLib2 states on {@code GraphViewLod}, arrived at from the other end.
     *
     * <p>That is also the shape Unreal settled on. Its old per-frame property binding is discouraged
     * for exactly this cost; the current answer is the MVVM plugin, whose
     * {@code UE_MVVM_SET_PROPERTY_VALUE} sets and broadcasts <b>only when the value differs</b>.
     */
    private static UI healthBar(WorldUIComponent component) {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
            layout.flexDirection(FlexDirection.COLUMN);
            layout.gapAll(1);
        });

        Label numbers = new Label();
        numbers.setId("hp");
        numbers.layout(layout -> {
            layout.widthPercent(100);
            layout.flexGrow(1);
        });
        // The binding LDLib2 already ships: the label ticks the source, the source fires on change,
        // and the label is a consumer of it. No per-frame write anywhere in this file.
        numbers.bindDataSource(SupplierDataSource.of(() -> {
            LivingEntity living = livingHost(component);
            return living == null
                    ? Component.empty()
                    : Component.literal(format(living.getHealth()) + " / " + format(living.getMaxHealth()));
        }));

        UIElement track = new UIElement();
        track.setId("track");
        track.layout(layout -> {
            layout.widthPercent(100);
            layout.height(4);
        });
        track.style(style -> style.backgroundTexture(ColorPattern.BLACK.rectTexture()));

        UIElement fill = new UIElement();
        fill.setId("fill");
        fill.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        fill.style(style -> style.backgroundTexture(ColorPattern.RED.rectTexture()));
        track.addChild(fill);

        SupplierDataSource<Float> fraction = SupplierDataSource.of(() -> {
            LivingEntity living = livingHost(component);
            if (living == null || living.getMaxHealth() <= 0f) {
                return 0f;
            }
            return Math.max(0f, Math.min(1f, living.getHealth() / living.getMaxHealth()));
        });
        // Fires only when the value changed — SupplierDataSource.checkUpdate compares against what
        // it last handed out — so the layout is touched on the hits and on nothing else.
        fraction.registerListener(value -> fill.layout(layout -> layout.widthPercent(value * 100f)), true);
        // Nothing else ticks a bare data source — a bound element does it for its own, but this one
        // drives a layout property rather than an element's value.
        root.addEventListener(UIEvents.TICK, event -> fraction.tick());

        root.addChildren(numbers, track);
        return UI.of(root);
    }

    /**
     * Whose health the bar shows — the host, or the local player while previewing.
     *
     * <p>{@link VanillaDrawing#hostFor}, the rule the item and inventory renderers already follow, so
     * a prefab looks the same way in the editor whichever renderer is on it. Without it the preview
     * has no entity at all and the bar is an empty track, which reads as broken.
     */
    private static LivingEntity livingHost(WorldUIComponent component) {
        Entity host = VanillaDrawing.hostFor(component);
        return host instanceof LivingEntity living ? living : null;
    }

    /**
     * ⚠️ {@link Locale#ROOT}: the same prefab must read the same on every machine, and the default
     * locale would print a German player's villager at {@code 12,5 / 20}.
     */
    private static String format(float value) {
        return value == Math.floor(value) ? Integer.toString((int) value) : String.format(Locale.ROOT, "%.1f", value);
    }
}
