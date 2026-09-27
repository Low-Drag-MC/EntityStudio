package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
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
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.DockSlot;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector2f;
import org.joml.Vector4f;

import java.util.EnumSet;
import java.util.Set;

/**
 * <b>The frame an overlay sits in</b> — Unity's overlay panel: a title bar to drag it by, a toggle
 * that folds it down to that bar, a pin, and edges to size it from.
 *
 * <p>The mechanics are LDLib2's own docking panel's ({@code nodegraphtookit.gui.GraphPanel}), over the
 * same {@link WindowDragHelper}: dragged by its title it follows the mouse; let go in a corner of the
 * viewport it docks there, and anywhere else it floats where it was let go. Docked, only the edges
 * away from its corner size it ({@link DockSlot#allowedResizeHandles}); floating, all of them do.
 *
 * <p>This is the mouse. Where a frame goes, how the frames in one corner stack, and what is remembered
 * for next time are the host's ({@link ViewportOverlays}).
 */
final class OverlayFrame extends UIElement {

    /** How tall the title bar is. */
    static final float TITLE = 12f;
    /** The frame's padding — also the band along its edges that sizes it, as in GraphPanel. */
    static final float BORDER = 2f;
    /** Between the title bar and the content. */
    private static final float GAP = 1f;

    private static final int BACKGROUND = 0xE0181818;
    private static final int TITLE_COLOR = 0xFFE6E6E6;

    final UIElement titleBar = new UIElement();
    final Toggle fold = new Toggle();
    final Label title = new Label();
    final Button pin = new Button();
    final UIElement body = new UIElement();

    private final ViewportOverlays host;

    DockSlot slot = DockSlot.BOTTOM_RIGHT;
    boolean pinned;
    boolean collapsed;
    /** Where it floats, when {@link #slot} is {@link DockSlot#CENTER}. Docked, the host places it. */
    float left;
    float top;
    /** How big it is unfolded — what the author sized it to, before the viewport has its say. */
    float width;
    float height;
    final Vector2f minSize = new Vector2f();
    final Vector2f maxSize = new Vector2f(Float.MAX_VALUE, Float.MAX_VALUE);

    /** Its title is being dragged: the mouse places it, not the host. */
    boolean dragging;
    /** …and has gone somewhere: a press and a release on the spot is a click, not a move. */
    private boolean carried;
    /** An edge is being dragged. */
    boolean resizing;
    private final Set<ResizeHandle> handles = EnumSet.noneOf(ResizeHandle.class);

    /** What a title drag carries: which frame, and where it was when the drag began. */
    record DragFrame(OverlayFrame frame, float startLeft, float startTop) {
    }

    OverlayFrame(ViewportOverlays host, UIElement content) {
        this.host = host;
        addClass("es-viewport-overlay");
        layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.flexDirection(FlexDirection.COLUMN);
            l.paddingAll(BORDER);
            l.gapAll(GAP);
        });
        style(s -> s.backgroundTexture(new ColorRectTexture(BACKGROUND)));

        // the node graph's panel's own fold, so the two kinds of panel in this editor fold alike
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
            l.width(TITLE - 2);
            l.height(TITLE - 2);
        });
        fold.setId(ViewportOverlays.FOLD_ID);
        fold.style(s -> s.tooltips(Component.translatable("es.overlay.fold.tips")));

        title.textStyle(s -> s.textColor(TITLE_COLOR).textShadow(true)
                .textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER));
        title.layout(l -> {
            l.flex(1);
            l.height(TITLE);
        });

        pin.noText().addPreIcon(ESIcons.OVERLAY_PIN).setOnClick(e -> pinned = !pinned)
                .layout(l -> {
                    l.width(TITLE - 2);
                    l.height(TITLE - 2);
                    l.paddingAll(1);
                });
        pin.addClass("__white_icon__");
        pin.setId(ViewportOverlays.PIN_ID);
        // lit while pinned, the way the transport's loop button shows it is latched
        pin.style(s -> s.tooltips(Component.translatable("es.overlay.pin.tips"))
                .overlayTexture(DynamicTexture.of(() -> pinned
                        ? ColorPattern.T_GREEN.rectTexture() : IGuiTexture.EMPTY)));

        titleBar.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.height(TITLE);
            l.gapAll(2);
        });
        titleBar.addChildren(fold, title, pin);
        titleBar.setId(ViewportOverlays.TITLE_ID);

        body.layout(l -> {
            l.flex(1);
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
        addEventListener(UIEvents.MOUSE_DOWN, this::onEdgeDown);
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::onEdgeDrag);
        addEventListener(UIEvents.DRAG_END, this::onEdgeDrop);
        setSlot(slot);
    }

    /** How much wider than its content a frame is. */
    static float chromeWidth() {
        return BORDER * 2;
    }

    /** And how much taller: the title bar and the padding. */
    static float chromeHeight() {
        return TITLE + GAP + BORDER * 2;
    }

    /** How tall it is folded: its title bar. */
    static float foldedHeight() {
        return TITLE + BORDER * 2;
    }

    // ---- where it is ----

    /** Docks or floats it, and opens the edges that may size it there. */
    void setSlot(DockSlot slot) {
        this.slot = slot;
        handles.clear();
        handles.addAll(slot.allowedResizeHandles());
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
        if (Math.abs(getLayoutX() - x) > 0.25f || Math.abs(getLayoutY() - y) > 0.25f
                || Math.abs(getSizeWidth() - w) > 0.25f || Math.abs(getSizeHeight() - h) > 0.25f) {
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
        titleBar.startDrag(new DragFrame(this, getLayoutX(), getLayoutY()), Icons.MOVE)
                .setDragTexture(-6f, -6f, 12f, 12f);
        dragging = true;
        carried = false;
        e.stopPropagation();
    }

    private void onTitleDrag(UIEvent e) {
        if (!(e.dragHandler.draggingObject instanceof DragFrame drag) || drag.frame() != this) {
            return;
        }
        // it follows the mouse wherever it is going to land, and the host says where that is
        var moved = titleBar.getLocalMouseNormal(e.x - e.dragStartX, e.y - e.dragStartY);
        carried |= Math.abs(moved.x) > 1f || Math.abs(moved.y) > 1f;
        left = drag.startLeft() + moved.x;
        top = drag.startTop() + moved.y;
        place(left, top, getSizeWidth(), getSizeHeight());
        host.showDock(host.slotAt(e.x, e.y), this);
    }

    private void onTitleDrop(UIEvent e) {
        if (!(e.dragHandler.draggingObject instanceof DragFrame drag) || drag.frame() != this) {
            return;
        }
        dragging = false;
        // ⚠️ LDLib2 ends a drag on every release, moved or not, and a docked frame's title is nowhere
        // near its corner: taken as a drop, a click would float it wherever it last floated
        if (carried) {
            host.dropped(this, host.slotAt(e.x, e.y));
        } else {
            host.hideDock();
            host.arrange();
        }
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
        startDrag(new WindowDragHelper.DragResize(getLayoutX(), getLayoutY(), getSizeWidth(), getSizeHeight(),
                handle), handle.icon)
                .setDragTexture(-handle.icon.spriteSize.width / 2f, -handle.icon.spriteSize.height / 2f,
                        handle.icon.spriteSize.width, handle.icon.spriteSize.height);
        resizing = true;
        e.stopPropagation();
    }

    private void onEdgeDrag(UIEvent e) {
        if (!resizing || !(e.dragHandler.draggingObject instanceof WindowDragHelper.DragResize resize)) {
            return;
        }
        var moved = getLocalMouseNormal(e.x - e.dragStartX, e.y - e.dragStartY);
        Vector4f rect = WindowDragHelper.computeResizeRect(resize, moved.x, moved.y, minSize, host.maxSizeOf(this));
        left = rect.x;
        top = rect.y;
        width = rect.z;
        height = rect.w;
        place(left, top, width, height);
    }

    private void onEdgeDrop(UIEvent e) {
        if (!resizing) {
            return;
        }
        resizing = false;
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
