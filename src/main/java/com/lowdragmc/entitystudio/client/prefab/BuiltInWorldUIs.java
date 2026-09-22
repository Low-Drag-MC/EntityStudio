package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.apache.commons.lang3.mutable.MutableDouble;

/**
 * The interfaces EntityStudio ships in code — today, a health bar.
 *
 * <p>These exist to make the world-UI path usable before anyone has authored an asset, and to be
 * the worked example of {@link WorldUIProviders}: a bar over a mob's head reads that mob's health,
 * so it cannot be a serialised template and has to be built with the component in scope.
 */
@OnlyIn(Dist.CLIENT)
public final class BuiltInWorldUIs {

    /** A health bar over the host entity. Mountable on anything — see {@code HealthBarPrefab}. */
    public static final ResourceLocation HEALTH_BAR =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "health_bar");

    private static boolean registered;

    private BuiltInWorldUIs() {
    }

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        WorldUIProviders.register(HEALTH_BAR, BuiltInWorldUIs::healthBar);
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
            layout.flexDirection(dev.vfyjxf.taffy.style.FlexDirection.COLUMN);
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

        // ⚠️ Held so the value survives between polls: the source compares against what it last
        // handed out, and a fresh lambda each tick would have nothing to compare with.
        MutableDouble lastFraction = new MutableDouble(-1);
        SupplierDataSource<Float> fraction = SupplierDataSource.of(() -> {
            LivingEntity living = livingHost(component);
            if (living == null || living.getMaxHealth() <= 0f) {
                return 0f;
            }
            return Math.max(0f, Math.min(1f, living.getHealth() / living.getMaxHealth()));
        });
        fraction.registerListener(value -> {
            if (value != null && value.doubleValue() != lastFraction.doubleValue()) {
                lastFraction.setValue(value.doubleValue());
                fill.layout(layout -> layout.widthPercent(value * 100f));
            }
        }, true);
        // Nothing else ticks a bare data source — a bound element does it for its own, but this one
        // drives a layout property rather than an element's value.
        root.addEventListener(UIEvents.TICK, event -> fraction.tick());

        root.addChildren(numbers, track);
        return UI.of(root);
    }

    private static LivingEntity livingHost(WorldUIComponent component) {
        Entity host = component.hostEntity();
        return host instanceof LivingEntity living ? living : null;
    }

    private static String format(float value) {
        return value == Math.floor(value)
                ? Integer.toString((int) value)
                : String.format("%.1f", value);
    }
}
