package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The "drag a component here" row — the companion of {@link ObjectRefConfigurator} for an
 * {@link ESComponentRef}. Takes a component dragged off its bar in the Inspector; shows
 * {@code object.type[index]}; a right click clears it.
 */
public class ComponentRefConfigurator extends ValueConfigurator<ESComponent> {

    public ComponentRefConfigurator(String name, Supplier<@Nullable ESComponent> supplier,
                                    Consumer<@Nullable ESComponent> onUpdate, String emptyLabel) {
        super(name, supplier, onUpdate, null, true);
        setCanDropPredicate(object -> object instanceof ESComponent);
        var slot = new UIElement();
        slot.layout(layout -> {
            layout.setPipelineState(StyleOrigin.DEFAULT);
            layout.height(14);
            layout.paddingAll(2);
            layout.flexDirection(FlexDirection.ROW);
            layout.gapAll(2);
            layout.setPipelineState(StyleOrigin.INLINE);
        }).style(style -> {
            style.setPipelineState(StyleOrigin.DEFAULT);
            style.backgroundTexture(Sprites.RECT_RD_SOLID);
            style.setPipelineState(StyleOrigin.IMPORTANT);
            style.overlayTexture(DynamicTexture.of(() -> slot.isSelfOrChildHover()
                    ? Sprites.RECT_RD_T_SOLID : IGuiTexture.EMPTY));
            style.setPipelineState(StyleOrigin.INLINE);
        }).addClass("configurator_preview_bg");
        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(() -> {
            ESComponent value = getValue();
            if (value == null) {
                return Component.literal(emptyLabel);
            }
            String owner = value.owner() == null ? "?" : value.owner().name();
            return Component.literal(owner + "." + new ESComponentRef(value).describe());
        }));
        label.setOverflowVisible(false);
        label.textStyle(textStyle -> {
            textStyle.setPipelineState(StyleOrigin.DEFAULT);
            textStyle.textWrap(TextWrap.HOVER_ROLL);
            textStyle.textColor(ColorPattern.WHITE.color);
            textStyle.setPipelineState(StyleOrigin.INLINE);
        });
        label.layout(layout -> {
            layout.setPipelineState(StyleOrigin.DEFAULT);
            layout.heightPercent(100);
            layout.flex(1);
            layout.minWidth(0);
            layout.setPipelineState(StyleOrigin.INLINE);
        });
        slot.addChild(label);
        slot.addEventListener(UIEvents.MOUSE_DOWN, this::onRightClickClear);
        inlineContainer.addChildren(slot);
    }

    /** The dragged component's icon, for the row and for the drag ghost — see {@code ESObjectInspector}. */
    public static IGuiTexture iconOf(ESComponent component) {
        return ComponentIcons.of(component.componentType());
    }

    private void onRightClickClear(UIEvent event) {
        if (event.button == 1) {
            updateValueActively(null);
            event.stopPropagation();
        }
    }
}
