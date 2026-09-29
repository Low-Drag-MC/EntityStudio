package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorBorderTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.network.chat.Component;
import org.joml.Vector2f;

/**
 * One state (or the Entry pill) on the state machine canvas — a real UIElement so hover,
 * events, styling (LSS classes {@code es-sm-state} / {@code es-sm-entry}) and layout all go
 * through the normal UI pipeline. Absolute-positioned inside the canvas contentRoot from the
 * model position; the label binds to the model title.
 *
 * <p>Interaction zones are exactly the two boxes you can see: the drawn outer frame (this
 * element's padding band) starts a transition drag and lights up on hover, the inner body moves
 * the state. They used to be an invisible 8px band inside the body instead, which meant the
 * cursor changed behaviour in the middle of the lighter box for no visible reason.
 * Click selects (Inspector shows rename), double-click dives into the state's body.
 *
 * <p>While the blueprint's preview runs, a state that carries pose weight is outlined in green,
 * brightening with the weight — so the active state, and both sides of a crossfade, are visible
 * on the graph the way Unreal highlights the current state while debugging.
 */
public class StateBoxElement extends UIElement {
    public static final float STATE_W = 130, STATE_H = 40;
    public static final float ENTRY_W = 72, ENTRY_H = 30;

    /** Outer frame — the dark plate the body sits on (Unreal's state node has two nested boxes). */
    private static final int FRAME_FILL = 0xFF1E2024;
    /** Inner body — clearly lighter than the frame so the two rings read apart at a glance. */
    private static final int STATE_FILL = 0xFF464C57;
    private static final int ENTRY_FILL = 0xFF2E6B36;
    private static final int SELECTED_COLOR = 0xFFFF8800;
    /** Wide enough that the frame reads as its own band at working zoom, not as a 1px seam —
     *  it IS the grab area for dragging out a transition, so it has to be comfortably clickable. */
    public static final float FRAME_INSET = 7;
    private static final IGuiTexture HOVER_OVERLAY = new ColorRectTexture(0x22FFFFFF);
    /** The frame's own fill while the cursor is on it — "let go here and you pull a transition". */
    private static final IGuiTexture FRAME_ARMED = new ColorRectTexture(0xFF2E6B4A);

    private record MoveDrag(StateBoxElement box, float grabDx, float grabDy) {
    }

    private final StateMachineCanvas canvas;
    final AbstractNodeModel node;
    final boolean entry;
    private boolean ringHover;
    private float lastX = Float.NaN, lastY = Float.NaN;

    public StateBoxElement(StateMachineCanvas canvas, AbstractNodeModel node, boolean entry) {
        this.canvas = canvas;
        this.node = node;
        this.entry = entry;
        addClass(entry ? "es-sm-entry" : "es-sm-state");

        float width = entry ? ENTRY_W : STATE_W;
        float height = entry ? ENTRY_H : STATE_H;
        // outer frame: the drag/connect ring lives in this margin, so it has to be visibly its
        // own band rather than an invisible hit zone on a flat box
        Style.defaultPipeline(getLayout(), l -> l.width(width).height(height)
                .paddingAll(FRAME_INSET)
                .flexDirection(FlexDirection.ROW)
                .alignItems(AlignItems.CENTER));
        style(style -> {
            style.setPipelineState(StyleOrigin.DEFAULT);
            style.setPipelineState(StyleOrigin.IMPORTANT);
            // The FRAME is the transition-drag zone, so arming it recolours the frame itself
            // rather than washing an overlay over the whole box: the highlight then shows exactly
            // the region that responds.
            style.backgroundTexture(DynamicTexture.of(() ->
                    ringHover && isSelfOrChildHover() ? FRAME_ARMED : new ColorRectTexture(FRAME_FILL)));
            // four border states: selected, plain hover, live weight (preview running), idle
            style.overlayTexture(DynamicTexture.of(() -> {
                if (canvas.isSelected(node)) {
                    return new ColorBorderTexture(2, SELECTED_COLOR);
                }
                if (isSelfOrChildHover() && !ringHover) {
                    return HOVER_OVERLAY;
                }
                if (!entry) {
                    float weight = canvas.liveWeight(node);
                    if (weight > AnimGraphDebug.ACTIVE_EPS) {
                        return new ColorBorderTexture(2, activeColor(weight));
                    }
                }
                return ColorPattern.GRAY.borderTexture(1);
            }));
            style.setPipelineState(StyleOrigin.INLINE);
        });

        // inner body: icon + title, the part that reads as "the state"
        UIElement body = new UIElement();
        body.layout(l -> {
            l.flex(1);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(3);
            l.paddingHorizontal(4);
        });
        body.style(bodyStyle -> bodyStyle.backgroundTexture(
                new ColorRectTexture(entry ? ENTRY_FILL : STATE_FILL)));

        UIElement icon = new UIElement();
        icon.layout(l -> {
            l.width(9);
            l.height(9);
        });
        icon.style(iconStyle -> iconStyle.backgroundTexture(entry ? Icons.RIGHT_ARROW_NO_BAR_S : Icons.NODE));

        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(this::title));
        label.textStyle(textStyle -> textStyle
                .textAlignHorizontal(Horizontal.LEFT)
                .textAlignVertical(Vertical.CENTER));
        label.layout(l -> {
            l.flex(1);
            l.heightPercent(100);
        });
        body.addChildren(icon, label);
        addChild(body);
        syncPosition();

        addEventListener(UIEvents.MOUSE_MOVE, this::onMouseMove);
        addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown);
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::onDragUpdate);
        addEventListener(UIEvents.DOUBLE_CLICK, this::onDoubleClick);
        addEventListener(UIEvents.MOUSE_UP, this::onMouseUp);
    }

    /** Green, faint at a sliver of weight and solid at full — the crossfade is readable as it runs. */
    private static int activeColor(float weight) {
        int alpha = (int) (90 + 165 * Math.min(1f, weight));
        return (alpha << 24) | 0x0050C878;
    }

    private Component title() {
        if (entry) {
            return Component.translatable("es.node.entry");
        }
        return node.getTitle() == null ? Component.translatable("es.anim.state.default_title") : node.getTitle();
    }

    /** Pushes the model position into the layout (also called by the canvas tick for undo/redo). */
    public void syncPosition() {
        Vector2f position = node.getPosition();
        if (position.x == lastX && position.y == lastY) {
            return;
        }
        lastX = position.x;
        lastY = position.y;
        Style.importantPipeline(getLayout(), l -> l.positionType(TaffyPosition.ABSOLUTE)
                .left(position.x).top(position.y));
    }

    /** Whether the cursor is on the frame band (the transition-drag zone) — autotest harness. */
    public boolean isRingHover() {
        return ringHover && isSelfOrChildHover();
    }

    /** Outside the content box = on the drawn frame ({@link #FRAME_INSET} of padding) = pull a wire. */
    private boolean inRing(UIEvent event) {
        Vector2f local = getLocalMouse(event.x, event.y);
        return local.x < getContentX() || local.x > getContentX() + getContentWidth()
                || local.y < getContentY() || local.y > getContentY() + getContentHeight();
    }

    private void onMouseMove(UIEvent event) {
        ringHover = inRing(event);
    }

    private void onMouseDown(UIEvent event) {
        if (event.button != 0) {
            return;
        }
        canvas.selectState(entry ? null : node);
        if (inRing(event)) {
            canvas.beginTransitionDrag(node, event);
        } else {
            Vector2f world = canvas.mouseToWorld(event);
            Vector2f position = node.getPosition();
            startDrag(new MoveDrag(this, world.x - position.x, world.y - position.y), null);
        }
        event.stopPropagation(); // keep the canvas pan/selection handlers out of box clicks
    }

    private void onDragUpdate(UIEvent event) {
        if (!(event.dragHandler.getDraggingObject() instanceof MoveDrag drag) || drag.box != this) {
            return;
        }
        Vector2f world = canvas.mouseToWorld(event);
        node.setPosition(new Vector2f(world.x - drag.grabDx, world.y - drag.grabDy));
        syncPosition();
    }

    private void onDoubleClick(UIEvent event) {
        if (!entry && canvas.diveIntoState(node)) {
            event.stopPropagation();
        }
    }

    private void onMouseUp(UIEvent event) {
        if (event.button == 1 && !entry) {
            canvas.showStateMenu(node, event);
            event.stopPropagation();
        }
    }
}
