package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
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
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * An element of the rig, named by a pin or a property: drawn as a reference to an object of a prefab is, the
 * element's picture and name. A left click opens {@link RigElementPicker} over the rig's tree, None first; a right
 * click clears it; a row dragged out of the rig's hierarchy can be dropped on it. Nothing is typed.
 *
 * <p>The name is red while the rig has no such element: a pin still says what it wants after the element is deleted
 * or renamed, and the compiler says the same of the node.
 */
public class RigElementRefConfigurator extends ValueConfigurator<RigElementKey> {

    /** Every row of the kind carries it, so a test picks one with {@code query("#es_rig_element_slot").nth(i)}. */
    public static final String SLOT_ID = "es_rig_element_slot";

    private final Supplier<@Nullable RigHierarchy> hierarchy;
    private Predicate<RigElement> accepts = element -> true;
    private final Label label = new Label();
    private boolean missing;

    public RigElementRefConfigurator(
            String name,
            Supplier<RigElementKey> supplier,
            Consumer<RigElementKey> onUpdate,
            Supplier<@Nullable RigHierarchy> hierarchy) {
        super(
                name,
                supplier,
                picked -> onUpdate.accept(picked == null ? RigElementKey.NONE : picked),
                RigElementKey.NONE,
                true);
        this.hierarchy = hierarchy;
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
                    // wide enough for a name on a node, where nothing else gives the row a width
                    layout.minWidth(60);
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
                    RigElementKey key = getValue();
                    return key == null || !key.isValid() ? IGuiTexture.EMPTY : RigElements.icon(key.type());
                })));
        label.bindDataSource(SupplierDataSource.of(() -> RigElements.describe(getValue())));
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
            // a text child's flex basis is its natural width: without this a long name widens the row
            layout.minWidth(0);
            layout.setPipelineState(StyleOrigin.INLINE);
        });
        slot.addChildren(icon, label);
        slot.addEventListener(UIEvents.MOUSE_DOWN, this::onSlotPressed);
        slot.setId(SLOT_ID);
        inlineContainer.addChild(slot);
    }

    /** Which elements the row takes; every one by default. */
    public RigElementRefConfigurator accepting(Predicate<RigElement> accepts) {
        this.accepts = accepts;
        return this;
    }

    @Override
    public void screenTick() {
        super.screenTick();
        boolean now = isMissing();
        if (now != missing) {
            missing = now;
            label.textStyle(style -> style.textColor(now ? ColorPattern.RED.color : ColorPattern.WHITE.color));
        }
    }

    /** Whether the row names an element the rig has not got. */
    public boolean isMissing() {
        RigElementKey key = getValue();
        RigHierarchy rig = hierarchy.get();
        return key != null && key.isValid() && rig != null && !rig.contains(key);
    }

    @Override
    protected boolean canDropObject(@Nullable Object object) {
        RigHierarchy rig = hierarchy.get();
        if (!(object instanceof RigElementKey key) || rig == null) {
            return false;
        }
        RigElement element = rig.find(key);
        return element != null && accepts.test(element);
    }

    @Override
    protected void onDropObject(@Nullable Object object) {
        if (object instanceof RigElementKey key) {
            // pushed into the row as well as written: see BoneNameConfigurator.onDropObject
            setValue(key, true);
        }
    }

    private void onSlotPressed(UIEvent event) {
        // not in a read-only panel: both gestures write the reference
        if (!isActiveInHierarchy()) {
            return;
        }
        if (event.button == 1) {
            updateValueActively(RigElementKey.NONE);
            event.stopPropagation();
            return;
        }
        RigHierarchy rig = hierarchy.get();
        if (event.button != 0 || rig == null) {
            return;
        }
        RigElementPicker.show(this, event.x, event.y, rig, accepts, getValue(), this::updateValueActively);
        event.stopPropagation();
    }
}
