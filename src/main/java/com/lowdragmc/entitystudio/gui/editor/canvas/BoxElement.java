package com.lowdragmc.entitystudio.gui.editor.canvas;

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
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * One box (or the Entry pill) on a {@link BoxGraphCanvas} — a real UIElement so hover, events, styling (LSS classes
 * {@code es-sm-state} / {@code es-sm-entry}) and layout all go through the normal UI pipeline. Absolute-positioned inside
 * the canvas contentRoot from the model position; the label reads the title as it is.
 *
 * <p>Interaction zones are exactly the two boxes you can see: the drawn outer frame (this element's padding band) starts
 * an arrow drag and lights up on hover, the inner body moves the box. The rejected alternative, an invisible band inside
 * the body, made the cursor change behaviour in the middle of the lighter box for no visible reason. Click selects, double-click is the canvas's
 * ({@link BoxGraphCanvas#openNode}), right-click opens its menu.
 */
public class BoxElement<N> extends UIElement {
    public static final float STATE_W = 130, STATE_H = 40;
    public static final float ENTRY_W = 72, ENTRY_H = 30;

    /** Outer frame — the dark plate the body sits on (Unreal's state node has two nested boxes). */
    private static final int FRAME_FILL = 0xFF1E2024;
    /** Inner body — clearly lighter than the frame so the two rings read apart at a glance. */
    private static final int STATE_FILL = 0xFF464C57;

    private static final int ENTRY_FILL = 0xFF2E6B36;
    private static final int SELECTED_COLOR = 0xFFFF8800;
    /**
     * Wide enough that the frame reads as its own band at working zoom, not as a 1px seam: it is the grab area for
     * dragging out an arrow, so it has to be comfortably clickable.
     */
    public static final float FRAME_INSET = 7;

    private static final IGuiTexture HOVER_OVERLAY = new ColorRectTexture(0x22FFFFFF);
    /** The frame's own fill while the cursor is on it — "let go here and you pull an arrow". */
    private static final IGuiTexture FRAME_ARMED = new ColorRectTexture(0xFF2E6B4A);

    private record MoveDrag(BoxElement<?> box, float grabDx, float grabDy) {}

    protected final BoxGraphCanvas<N, ?> canvas;
    protected final N node;
    protected final boolean entry;
    private boolean ringHover;
    private float lastX = Float.NaN, lastY = Float.NaN;

    /**
     * @param title what the body says, read as it is drawn
     * @param icon  the body's icon
     */
    public BoxElement(BoxGraphCanvas<N, ?> canvas, N node, boolean entry, Supplier<Component> title, IGuiTexture icon) {
        this.canvas = canvas;
        this.node = node;
        this.entry = entry;
        addClass(entry ? "es-sm-entry" : "es-sm-state");

        float width = entry ? ENTRY_W : STATE_W;
        float height = entry ? ENTRY_H : STATE_H;
        // outer frame: the drag/connect ring lives in this margin, so it has to be visibly its own band rather than an
        // invisible hit zone on a flat box
        Style.defaultPipeline(getLayout(), l -> l.width(width)
                .height(height)
                .paddingAll(FRAME_INSET)
                .flexDirection(FlexDirection.ROW)
                .alignItems(AlignItems.CENTER));
        style(style -> {
            style.setPipelineState(StyleOrigin.DEFAULT);
            style.setPipelineState(StyleOrigin.IMPORTANT);
            // the frame is the arrow-drag zone, so arming it recolours the frame itself rather than washing an overlay
            // over the whole box: the highlight shows exactly the region that responds
            style.backgroundTexture(DynamicTexture.of(
                    () -> ringHover && isSelfOrChildHover() ? FRAME_ARMED : new ColorRectTexture(FRAME_FILL)));
            // four border states: selected, plain hover, the subclass's own (a live weight), idle
            style.overlayTexture(DynamicTexture.of(() -> {
                if (canvas.isSelected(node)) {
                    return new ColorBorderTexture(2, SELECTED_COLOR);
                }
                if (isSelfOrChildHover() && !ringHover) {
                    return HOVER_OVERLAY;
                }
                IGuiTexture own = border();
                return own != null ? own : ColorPattern.GRAY.borderTexture(1);
            }));
            style.setPipelineState(StyleOrigin.INLINE);
        });

        // inner body: icon + title, the part that reads as "the box"
        UIElement body = new UIElement();
        body.layout(l -> {
            l.flex(1);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(3);
            l.paddingHorizontal(4);
        });
        ColorRectTexture bodyFill = new ColorRectTexture(entry ? ENTRY_FILL : STATE_FILL);
        body.style(bodyStyle -> bodyStyle.backgroundTexture(DynamicTexture.of(() -> {
            bodyFill.color = bodyFill();
            return bodyFill;
        })));

        UIElement iconElement = new UIElement();
        iconElement.layout(l -> {
            l.width(9);
            l.height(9);
        });
        iconElement.style(iconStyle -> iconStyle.backgroundTexture(entry ? Icons.RIGHT_ARROW_NO_BAR_S : icon));

        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(title));
        label.textStyle(
                textStyle -> textStyle.textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER));
        label.layout(l -> {
            l.flex(1);
            l.heightPercent(100);
        });
        body.addChildren(iconElement, label);
        addChild(body);
        syncPosition();

        addEventListener(UIEvents.MOUSE_MOVE, this::onMouseMove);
        addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown);
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::onDragUpdate);
        addEventListener(UIEvents.DRAG_END, this::onDragEnd);
        addEventListener(UIEvents.DOUBLE_CLICK, this::onDoubleClick);
        addEventListener(UIEvents.MOUSE_UP, this::onMouseUp);
    }

    /** The border drawn when the box is neither selected nor hovered, or null for the idle grey. */
    @Nullable
    protected IGuiTexture border() {
        return null;
    }

    /** The inner body's colour, read every frame. */
    protected int bodyFill() {
        return entry ? ENTRY_FILL : STATE_FILL;
    }

    public N node() {
        return node;
    }

    /** Pushes the model position into the layout (also called by the canvas tick, for an undo). */
    public void syncPosition() {
        Vector2f position = canvas.positionOf(node);
        if (position.x == lastX && position.y == lastY) {
            return;
        }
        lastX = position.x;
        lastY = position.y;
        Style.importantPipeline(
                getLayout(),
                l -> l.positionType(TaffyPosition.ABSOLUTE).left(position.x).top(position.y));
    }

    /** Whether the cursor is on the frame band (the arrow-drag zone) — what a test asks. */
    public boolean isRingHover() {
        return ringHover && isSelfOrChildHover();
    }

    /** Outside the content box = on the drawn frame ({@link #FRAME_INSET} of padding) = pull an arrow. */
    private boolean inRing(UIEvent event) {
        Vector2f local = getLocalMouse(event.x, event.y);
        return local.x < getContentX()
                || local.x > getContentX() + getContentWidth()
                || local.y < getContentY()
                || local.y > getContentY() + getContentHeight();
    }

    private void onMouseMove(UIEvent event) {
        ringHover = inRing(event);
    }

    private void onMouseDown(UIEvent event) {
        if (event.button != 0) {
            return;
        }
        canvas.selectNode(node);
        // selecting is reading; moving a box and pulling an arrow are not
        if (canvas.isReadOnly()) {
            event.stopPropagation(); // and the canvas behind would clear the selection just made
            return;
        }
        if (inRing(event)) {
            canvas.beginLinkDrag(node, event);
        } else {
            Vector2f world = canvas.mouseToWorld(event);
            Vector2f position = canvas.positionOf(node);
            startDrag(new MoveDrag(this, world.x - position.x, world.y - position.y), null);
        }
        event.stopPropagation(); // keep the canvas pan/selection handlers out of box clicks
    }

    private void onDragUpdate(UIEvent event) {
        if (!(event.dragHandler.getDraggingObject() instanceof MoveDrag drag)
                || drag.box != this
                || canvas.isReadOnly()) {
            return;
        }
        Vector2f world = canvas.mouseToWorld(event);
        canvas.setPositionOf(node, new Vector2f(world.x - drag.grabDx, world.y - drag.grabDy));
        syncPosition();
    }

    private void onDragEnd(UIEvent event) {
        if (event.dragHandler.getDraggingObject() instanceof MoveDrag drag
                && drag.box == this
                && !canvas.isReadOnly()) {
            canvas.positionCommitted(node);
        }
    }

    private void onDoubleClick(UIEvent event) {
        if (!entry && canvas.openNode(node)) {
            event.stopPropagation();
        }
    }

    private void onMouseUp(UIEvent event) {
        if (event.button == 1 && !entry) {
            canvas.showNodeMenu(node, event);
            event.stopPropagation();
        }
    }
}
