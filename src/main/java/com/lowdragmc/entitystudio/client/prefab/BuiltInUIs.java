package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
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
import org.jetbrains.annotations.Nullable;

/**
 * The interfaces EntityStudio ships in code — a health bar and a target circle.
 *
 * <p>They make the world-UI path usable before anyone has authored an asset, and are the worked example of
 * {@link UIProviders}: a bar over a mob's head reads that mob's health, so it cannot be a serialised template and
 * has to be built with the component in scope.
 */
@OnlyIn(Dist.CLIENT)
public final class BuiltInUIs {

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

    private BuiltInUIs() {}

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        UIProviders.register(HEALTH_BAR, BuiltInUIs::healthBar);
        UIProviders.register(TARGET_CIRCLE, BuiltInUIs::targetCircle);
    }

    /**
     * The whole canvas as a disc: faint inside, a bright rim. White, so the component's tint is its colour. Only a
     * World UI knows its canvas when the interface is built; anywhere else it is a rimmed panel.
     */
    private static UI targetCircle(ESComponent component) {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        float radius = component instanceof WorldUIComponent world
                ? Math.min(world.drawWidth(), world.drawHeight()) * 0.5f
                : 0f;
        root.style(style -> style.backgroundTexture(SDFRectTexture.of(0x50FFFFFF)
                .setBorderColor(0xFFFFFFFF)
                .setStroke(3f)
                .setRadius(radius)));
        return UI.of(root);
    }

    /**
     * A track, a fill, and the numbers — laid out against the component's own canvas.
     *
     * <p>The fill width is written from a listener, not every tick: changing a layout property dirties the layout
     * tree (the same warning LDLib2 states on {@code GraphViewLod}), so a per-tick write would re-solve the flex layout of every health bar on screen twenty times a second to
     * arrive at the same number. {@link SupplierDataSource} fires only when the polled value changed, which for health
     * means on the hits. Unreal settled on the same shape: its per-frame property binding is discouraged for this
     * cost, and the MVVM plugin's {@code UE_MVVM_SET_PROPERTY_VALUE} broadcasts only when the value differs.
     */
    private static UI healthBar(ESComponent component) {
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
        // LDLib2's binding: the label ticks the source, the source fires on change, the label consumes it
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
        // fires only when the value changed (SupplierDataSource.checkUpdate compares against what it last handed out)
        fraction.registerListener(value -> fill.layout(layout -> layout.widthPercent(value * 100f)), true);
        // nothing else ticks a bare data source: a bound element ticks its own, but this one drives a layout property
        root.addEventListener(UIEvents.TICK, event -> fraction.tick());

        root.addChildren(numbers, track);
        return UI.of(root);
    }

    /**
     * Whose health the bar shows — the host, or the local player while previewing ({@link VanillaDrawing#hostFor},
     * the item and inventory renderers' rule). Without it the preview has no entity and the bar is an empty track,
     * which reads as broken. No component, over the head of a body that asked for no bars: nobody's.
     */
    @Nullable
    private static LivingEntity livingHost(@Nullable ESComponent component) {
        Entity host = component == null ? null : VanillaDrawing.hostFor(component);
        return host instanceof LivingEntity living ? living : null;
    }

    /**
     * {@link Locale#ROOT}: the same prefab must read the same on every machine, and the default locale would print a
     * German player's villager at {@code 12,5 / 20}.
     */
    private static String format(float value) {
        return value == Math.floor(value) ? Integer.toString((int) value) : String.format(Locale.ROOT, "%.1f", value);
    }
}
