package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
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
 * A reference to another object of the same prefab: shows the referenced object's name, accepts a
 * row dragged out of the Hierarchy, and clears on right-click.
 *
 * <p>The Hierarchy hands out the {@link ESObject} itself as its drag payload, so pointing a
 * renderer at a rig is the same gesture as reparenting one — which is the whole reason this exists
 * rather than a text field holding a name for something to look up later.
 */
public class ObjectRefConfigurator extends ValueConfigurator<ESObject> {

    public ObjectRefConfigurator(String name, Supplier<@Nullable ESObject> supplier,
                                 Consumer<@Nullable ESObject> onUpdate, String emptyLabel) {
        super(name, supplier, onUpdate, null, true);
        setCanDropPredicate(object -> object instanceof ESObject);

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
            ESObject value = getValue();
            return Component.literal(value == null ? emptyLabel : value.name());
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
            // a text child's flex basis is its natural width; without this a long bone name pushes
            // the row wider than the inspector
            layout.minWidth(0);
            layout.setPipelineState(StyleOrigin.INLINE);
        });
        slot.addChild(label);
        slot.addEventListener(UIEvents.MOUSE_DOWN, this::onRightClickClear);
        inlineContainer.addChildren(slot);
    }

    /** Right-click clears — the only way back to "unset" once something has been dropped in. */
    private void onRightClickClear(UIEvent event) {
        if (event.button == 1) {
            updateValueActively(null);
            event.stopPropagation();
        }
    }
}
