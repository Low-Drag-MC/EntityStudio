package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.WindowDragHelper;
import com.lowdragmc.lowdraglib2.gui.util.WindowDragHelper.ResizeHandle;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.EnumSet;
import java.util.Set;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector2f;
import org.joml.Vector4f;

/**
 * <b>The frame an overlay sits in</b> — Photon's scene panel ({@code FloatView}): a title bar to drag
 * it by, which folds it on a double click, a pin, and edges to size it from.
 *
 * <p>Dragged, it follows the mouse and nothing else; let go, it keeps to the corner of the viewport it
 * is nearest, at the same share of the viewport's size away from it, so a resized viewport carries it
 * along. The title and the body are the stylesheet's {@code preview_bg} and {@code panel_bg}, as
 * Photon's are, so the frame wears the editor's theme.
 *
 * <p>This is the mouse. Where a frame is put and what is remembered for next time are the host's
 * ({@link ViewportOverlays}).
 */
final class OverlayFrame extends UIElement {

    /** How tall the title bar is. */
    static final float TITLE = 20f;
    /** The fold and the pin. */
    private static final float ICON = 10f;
    /** The band along the frame's edges that sizes it, as in GraphPanel. */
    static final float BORDER = 2f;

    final UIElement titleBar = new UIElement();
    final Toggle fold = new Toggle();
    final Label title = new Label();
    final Button pin = new Button();
    final UIElement body = new UIElement();

    private final ViewportOverlays host;

    boolean pinned;
    boolean collapsed;
    /** Which corner it keeps to, and how far from it as a share of the viewport — Photon's anchor. */
    boolean anchorLeft;

    boolean anchorTop;
    float fracX;
    float fracY;
    /** How big it is unfolded — what the author sized it to, before the viewport has its say. */
    float width;

    float height;
    final Vector2f minSize = new Vector2f();
    final Vector2f maxSize = new Vector2f(Float.MAX_VALUE, Float.MAX_VALUE);

    /** Its title is being dragged: the mouse places it, not the host. */
    boolean dragging;
    /** An edge is being dragged. */
    boolean resizing;

    private final Set<ResizeHandle> handles = EnumSet.allOf(ResizeHandle.class);

    /** What a title drag carries: which frame, and where it was when the drag began. */
    record DragFrame(OverlayFrame frame, float startLeft, float startTop) {}

    OverlayFrame(ViewportOverlays host, UIElement content) {
        this.host = host;
        addClass("es-viewport-overlay");
        layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.flexDirection(FlexDirection.COLUMN);
            // the band the edges are grabbed by: the frame's own, so the title's drag does not take it
            l.paddingAll(BORDER);
        });

        fold.noText().setOnToggleChanged(folded -> {
            setCollapsed(folded);
            host.changed(this);
        });
        fold.toggleStyle(toggleStyle -> toggleStyle
                .baseTexture(IGuiTexture.EMPTY)
                .hoverTexture(IGuiTexture.EMPTY)
                .markTexture(Icons.RIGHT_ARROW_NO_BAR_S_WHITE)
                .unmarkTexture(Icons.DOWN_ARROW_NO_BAR_S_WHITE));
        fold.layout(l -> {
            l.width(ICON);
            l.height(ICON);
        });
        fold.setId(ViewportOverlays.FOLD_ID);
        fold.style(s -> s.tooltips(Component.translatable("es.overlay.fold.tips")));

        title.textStyle(s -> s.textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER));
        title.layout(l -> {
            l.flex(1);
            l.heightPercent(100);
        });

        pin.noText()
                .addPreIcon(ESIcons.OVERLAY_PIN)
                .setOnClick(e -> pinned = !pinned)
                .layout(l -> {
                    l.width(ICON);
                    l.height(ICON);
                    l.paddingAll(1);
                });
        pin.addClass("__white_icon__");
        pin.setId(ViewportOverlays.PIN_ID);
        // lit while pinned, the way the transport's loop button shows it is latched
        pin.style(s -> s.tooltips(Component.translatable("es.overlay.pin.tips"))
                .overlayTexture(
                        DynamicTexture.of(() -> pinned ? ColorPattern.T_GREEN.rectTexture() : IGuiTexture.EMPTY)));

        titleBar.addClass("preview_bg");
        titleBar.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.height(TITLE);
        });
        titleBar.addChildren(fold, title, pin);
        titleBar.setId(ViewportOverlays.TITLE_ID);

        body.addClass("panel_bg");
        body.layout(l -> {
            l.flex(1);
            l.paddingAll(2);
            // the frame's size is the author's: what is in it fits, it does not push
            l.minWidth(0);
            l.minHeight(0);
        });
        body.style(s -> s.overflowVisible(false));
        content.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        body.addChild(content);
        addChildren(titleBar, body);

        titleBar.addEventListener(UIEvents.MOUSE_DOWN, this::onTitleDown);
        titleBar.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::onTitleDrag);
        titleBar.addEventListener(UIEvents.DRAG_END, this::onTitleDrop);
        titleBar.addEventListener(UIEvents.DOUBLE_CLICK, e -> {
            if (!fold.isSelfOrChildHover() && !pin.isSelfOrChildHover()) {
                setCollapsed(!collapsed);
                host.changed(this);
            }
        });
        addEventListener(UIEvents.MOUSE_DOWN, this::onEdgeDown);
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::onEdgeDrag);
        addEventListener(UIEvents.DRAG_END, this::onEdgeDrop);
    }

    /** How much wider than its content a frame is. */
    static float chromeWidth() {
        return BORDER * 2 + 4;
    }

    /** And how much taller: the title bar and the padding. */
    static float chromeHeight() {
        return TITLE + BORDER * 2 + 4;
    }

    /** How tall it is folded: its title bar. */
    static float foldedHeight() {
        return TITLE + BORDER * 2;
    }

    /** Folds it down to its title bar, or opens it again. */
    void setCollapsed(boolean collapsed) {
        this.collapsed = collapsed;
        if (fold.getValue() != collapsed) {
            fold.setValue(collapsed, false);
        }
        body.setDisplay(!collapsed);
    }

    /** Puts it at a place and a size, touching the layout only when something moved. */
    void place(float x, float y, float w, float h) {
        if (Math.abs(getLayoutX() - x) > 0.25f
                || Math.abs(getLayoutY() - y) > 0.25f
                || Math.abs(getSizeWidth() - w) > 0.25f
                || Math.abs(getSizeHeight() - h) > 0.25f) {
            layout(l -> {
                l.left(x);
                l.top(y);
                l.width(w);
                l.height(h);
            });
        }
    }

    // ---- dragged by its title ----

    private void onTitleDown(UIEvent e) {
        if (e.button != 0 || fold.isSelfOrChildHover() || pin.isSelfOrChildHover()) {
            return;
        }
        titleBar.startDrag(new DragFrame(this, getLayoutX(), getLayoutY()), null);
        dragging = true;
        e.stopPropagation();
    }

    private void onTitleDrag(UIEvent e) {
        if (!(e.dragHandler.draggingObject instanceof DragFrame drag) || drag.frame() != this) {
            return;
        }
        var moved = titleBar.getLocalMouseNormal(e.x - e.dragStartX, e.y - e.dragStartY);
        place(drag.startLeft() + moved.x, drag.startTop() + moved.y, getSizeWidth(), getSizeHeight());
    }

    private void onTitleDrop(UIEvent e) {
        if (!(e.dragHandler.draggingObject instanceof DragFrame drag) || drag.frame() != this) {
            return;
        }
        dragging = false;
        host.anchor(this);
        host.changed(this);
    }

    // ---- sized by its edges ----

    private void onEdgeDown(UIEvent e) {
        if (e.button != 0 || collapsed) {
            return;
        }
        ResizeHandle handle = WindowDragHelper.detectResizeHandle(this, e.x, e.y, BORDER, handles);
        if (handle == null) {
            return;
        }
        startDrag(
                        new WindowDragHelper.DragResize(
                                getLayoutX(), getLayoutY(), getSizeWidth(), getSizeHeight(), handle),
                        handle.icon)
                .setDragTexture(
                        -handle.icon.spriteSize.width / 2f,
                        -handle.icon.spriteSize.height / 2f,
                        handle.icon.spriteSize.width,
                        handle.icon.spriteSize.height);
        resizing = true;
        e.stopPropagation();
    }

    private void onEdgeDrag(UIEvent e) {
        if (!resizing || !(e.dragHandler.draggingObject instanceof WindowDragHelper.DragResize resize)) {
            return;
        }
        var moved = getLocalMouseNormal(e.x - e.dragStartX, e.y - e.dragStartY);
        Vector4f rect = WindowDragHelper.computeResizeRect(resize, moved.x, moved.y, minSize, host.maxSizeOf(this));
        width = rect.z;
        height = rect.w;
        place(rect.x, rect.y, width, height);
    }

    private void onEdgeDrop(UIEvent e) {
        if (!resizing) {
            return;
        }
        resizing = false;
        host.anchor(this);
        host.changed(this);
    }

    @Override
    public void drawBackgroundAdditional(@NotNull GUIContext guiContext) {
        super.drawBackgroundAdditional(guiContext);
        if (!collapsed && !resizing && !dragging && isSelfOrChildHover()) {
            WindowDragHelper.drawResizeIcon(guiContext, this, BORDER, handles);
        }
    }
}
