package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.PrefabSession;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A reference to something in the same prefab, drawn as the asset reference row is: the target's icon and name;
 * a left click opens {@link RefPicker} over the prefab's tree, None first; a right click clears it; and beside it a button
 * that selects the target in the Hierarchy, shown while there is one the open editor can show.
 */
abstract class PrefabRefConfigurator<T> extends ValueConfigurator<T> {

    protected final Supplier<@Nullable ESObject> root;
    private final Button reveal;

    PrefabRefConfigurator(
            String name,
            Supplier<@Nullable T> supplier,
            Consumer<@Nullable T> onUpdate,
            Supplier<@Nullable ESObject> root) {
        super(name, supplier, onUpdate, null, true);
        this.root = root;
        inlineContainer.layout(layout -> {
            layout.setPipelineState(StyleOrigin.DEFAULT);
            layout.flexDirection(FlexDirection.ROW);
            layout.gapAll(2);
            layout.setPipelineState(StyleOrigin.INLINE);
        });
        var slot = new UIElement();
        slot.layout(layout -> {
                    layout.setPipelineState(StyleOrigin.DEFAULT);
                    layout.flex(1);
                    layout.height(14);
                    layout.paddingAll(2);
                    layout.flexDirection(FlexDirection.ROW);
                    layout.gapAll(2);
                    layout.setPipelineState(StyleOrigin.INLINE);
                })
                .style(style -> {
                    style.setPipelineState(StyleOrigin.DEFAULT);
                    style.backgroundTexture(Sprites.RECT_RD_SOLID);
                    style.setPipelineState(StyleOrigin.IMPORTANT);
                    style.overlayTexture(DynamicTexture.of(
                            () -> slot.isSelfOrChildHover() ? Sprites.RECT_RD_T_SOLID : IGuiTexture.EMPTY));
                    style.setPipelineState(StyleOrigin.INLINE);
                })
                .addClass("configurator_preview_bg");
        var icon = new UIElement()
                .layout(layout -> {
                    layout.setPipelineState(StyleOrigin.DEFAULT);
                    layout.heightPercent(100);
                    layout.setAspectRatio(1f);
                    layout.setPipelineState(StyleOrigin.INLINE);
                })
                .style(style -> style.backgroundTexture(DynamicTexture.of(() -> {
                    T value = getValue();
                    return value == null ? IGuiTexture.EMPTY : iconOf(value);
                })));
        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(() -> {
            T value = getValue();
            return value == null ? Component.translatable("es.ref_picker.none") : describe(value);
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
            // a text child's flex basis is its natural width; without this a long name pushes the row wider than the
            // inspector
            layout.minWidth(0);
            layout.setPipelineState(StyleOrigin.INLINE);
        });
        slot.addChildren(icon, label);
        slot.addEventListener(UIEvents.MOUSE_DOWN, this::onSlotPressed);
        // repeated once per reference row, so a test picks one with query("#es_ref_slot").nth(i)
        slot.setId("es_ref_slot");

        reveal = new Button();
        reveal.noText().buttonStyle(style -> {
            style.baseTexture(Icons.CURSOR);
            style.hoverTexture(Icons.CURSOR.copy().setColor(ColorPattern.LIGHT_GRAY.color));
            style.pressedTexture(Icons.CURSOR.copy().setColor(ColorPattern.LIGHT_GRAY.color));
        });
        reveal.layout(layout -> {
            layout.setPipelineState(StyleOrigin.DEFAULT);
            layout.width(14);
            layout.height(14);
            layout.setPipelineState(StyleOrigin.INLINE);
        });
        reveal.style(style -> style.tooltips(Component.translatable("es.ref.reveal")));
        reveal.setOnClick(e -> {
            T value = getValue();
            ESObject object = value == null ? null : objectOf(value);
            PrefabSession session = session();
            if (object != null && session != null) {
                session.reveal(object, componentOf(value));
            }
        });
        reveal.setId("es_ref_reveal");
        reveal.setDisplay(false);
        inlineContainer.addChildren(slot, reveal);
    }

    protected abstract IGuiTexture iconOf(T value);

    protected abstract Component describe(T value);

    @Nullable
    protected abstract ESObject objectOf(T value);

    @Nullable
    protected abstract ESComponent componentOf(T value);

    /** What the picker offers: null for objects, else the classes of component this row takes. */
    @Nullable
    protected abstract List<Class<? extends ESComponent>> picks();

    @Override
    public void screenTick() {
        super.screenTick();
        T value = getValue();
        ESObject object = value == null ? null : objectOf(value);
        PrefabSession session = object == null ? null : session();
        reveal.setDisplay(session != null && object.root() == session.root());
    }

    /** Whether {@code object} is of this row's prefab — a reference names nothing outside it. */
    protected boolean inPrefab(ESObject object) {
        ESObject tree = root.get();
        return tree != null && object.root() == tree;
    }

    private void onSlotPressed(UIEvent event) {
        // not in a read-only panel (an inactive one, as the debugger's Details are): both write the reference
        if (!isActiveInHierarchy()) {
            return;
        }
        if (event.button == 1) {
            updateValueActively(null);
            event.stopPropagation();
            return;
        }
        ESObject tree = root.get();
        if (event.button != 0 || tree == null) {
            return;
        }
        RefPicker.show(this, event.x, event.y, tree, picks(), getValue(), picked -> {
            @SuppressWarnings("unchecked")
            T value = (T) picked;
            updateValueActively(value);
        });
        event.stopPropagation();
    }

    /** The open prefab of the editor the row is in, found through its view; null in any other window. */
    @Nullable
    protected PrefabSession session() {
        for (UIElement element = getParent(); element != null; element = element.getParent()) {
            if (element instanceof View view) {
                return view.getEditor() instanceof ESEditor editor ? editor.prefabSession() : null;
            }
        }
        return null;
    }
}
