package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentOverlays;
import com.lowdragmc.entitystudio.gui.editor.prefab.IComponentOverlay;
import com.lowdragmc.entitystudio.gui.editor.prefab.OverlayContext;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.DockManager;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.DockSlot;
import dev.vfyjxf.taffy.style.TaffyPosition;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;

/**
 * <b>The overlays a viewport shows over itself</b> — the host of {@code IComponentOverlay}: whatever
 * the selected object's components offer, plus whatever the author pinned.
 *
 * <p>Unity's Scene view overlay canvas, and Unreal's {@code SLevelViewport::PreviewSelectedCameraActors}:
 * the component supplies the content ({@code Overlay.CreatePanelContent} /
 * {@code GetEditorPreviewInfo}), the viewport decides when it is up, frames it, and places it.
 *
 * <h2>Where they go — Unity's</h2>
 *
 * <p>Each sits in a frame ({@link OverlayFrame}) with a title to drag it by. Let go in a corner of the
 * viewport it docks there, stacked with whatever else is docked in that corner — the corner lights up
 * while it would; let go anywhere else it floats where it was let go. It sizes from the edges its
 * place leaves free and folds down to its title. Unity's {@code Overlay.floating},
 * {@code floatingPosition}, {@code size} and {@code collapsed}, with the mechanics of LDLib2's own
 * docking panel ({@code GraphPanel} / {@code DockManager}).
 *
 * <p>⚠️ <b>Remembered per kind, not per overlay</b> ({@link EditorPrefs}): an overlay lives only as
 * long as its object is selected, and the next camera selected should come up where the author put
 * the last one — as a Unity overlay comes back where it was left. The pin is not: it is about the
 * object being watched now.
 *
 * <p>Reconciled on the UI tick, like the scene mirror: the selection, the components on the object,
 * their switches and the menu's all change under it, and asking every tick is the one way to follow
 * all of them without each having to announce itself.
 */
public final class ViewportOverlays {

    /** The layer the frames sit in, over the whole viewport. */
    public static final String DOCK_ID = "es_viewport_overlays";
    /** Each frame's pin, within the frame. */
    public static final String PIN_ID = "es_overlay_pin";
    /** Each frame's fold, within the frame. */
    public static final String FOLD_ID = "es_overlay_fold";
    /** Each frame's title bar, what it is dragged by. */
    public static final String TITLE_ID = "es_overlay_title";
    /** What lights up where a dragged frame would dock. */
    public static final String HIGHLIGHT_ID = "es_overlay_dock_highlight";

    /** Between a docked frame and the viewport's edge, and between two stacked in one corner. */
    static final float MARGIN = 4f;
    /** Where a kind's frame goes the first time it comes up: Unreal's previews sit bottom right. */
    private static final DockSlot FIRST_SLOT = DockSlot.BOTTOM_RIGHT;
    /** How far a frame is moved off one of its kind already floating where it would open. */
    private static final float CASCADE = 16f;
    /** DockManager's own highlight. */
    private static final int HIGHLIGHT = 0x554488FF;

    private static final String SLOT = "slot";
    private static final String LEFT = "left";
    private static final String TOP = "top";
    private static final String WIDTH = "width";
    private static final String HEIGHT = "height";
    private static final String COLLAPSED = "collapsed";

    private final OverlayContext context;
    private final UIElement layer = new UIElement();
    private final UIElement highlight = new UIElement();
    private final List<Shown> shown = new ArrayList<>();
    /** How far along each corner the frames docked in it reach, as the last arrangement left them. */
    private final EnumMap<DockSlot, Float> stacked = new EnumMap<>(DockSlot.class);

    /** One overlay on screen: what it is of, and its frame. */
    private record Shown(ComponentOverlays.Offer offer, ESObject owner, OverlayFrame frame) {

        boolean is(ComponentOverlays.Offer other) {
            return offer.component() == other.component() && offer.kindKey().equals(other.kindKey());
        }

        boolean is(ESComponent component, String kindKey) {
            return offer.component() == component && offer.kindKey().equals(kindKey);
        }
    }

    private ViewportOverlays(OverlayContext context) {
        this.context = context;
        layer.setId(DOCK_ID);
        layer.layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.left(0);
            l.top(0);
            l.widthPercent(100);
            l.heightPercent(100);
        });
        // the layer only holds frames: everywhere between them is still the scene's to click
        layer.setAllowHitTest(false);

        highlight.setId(HIGHLIGHT_ID);
        highlight.layout(l -> l.positionType(TaffyPosition.ABSOLUTE));
        highlight.style(s -> s.backgroundTexture(new ColorRectTexture(HIGHLIGHT)));
        highlight.setAllowHitTest(false);
        highlight.setDisplay(false);
        layer.addChild(highlight);

        layer.addEventListener(UIEvents.TICK, e -> {
            reconcile();
            arrange();
        });
    }

    /** Puts the overlays over a viewport showing {@code content}. */
    public static ViewportOverlays attachTo(SceneEditor viewport, PrefabSceneAdapter content) {
        ViewportOverlays overlays = new ViewportOverlays(new OverlayContext(viewport, content));
        viewport.scene.addChild(overlays.layer);
        return overlays;
    }

    // ---- what is up ----

    /** Brings the frames in line with the selection, the pins and the switches. */
    public void reconcile() {
        List<ComponentOverlays.Offer> offered = offeredNow();
        for (Iterator<Shown> it = shown.iterator(); it.hasNext(); ) {
            Shown entry = it.next();
            boolean keep = entry.frame.pinned ? stillThere(entry) : isOffered(offered, entry);
            if (!keep) {
                if (entry.frame.dragging) {
                    hideDock();
                }
                entry.frame.removeSelf();
                it.remove();
            }
        }
        ESObject selected = context.content().selected();
        for (ComponentOverlays.Offer offer : offered) {
            if (find(offer) == null && selected != null) {
                open(offer, selected);
            }
        }
        for (Shown entry : shown) {
            String name = entry.owner.name();
            if (!name.equals(entry.frame.title.getText().getString())) {
                entry.frame.title.setText(name, false);
            }
        }
    }

    /** What the selected object's components offer and the author has left switched on. */
    private List<ComponentOverlays.Offer> offeredNow() {
        ESObject selected = context.content().selected();
        if (selected == null || !context.content().shows(selected)) {
            return List.of();
        }
        List<ComponentOverlays.Offer> offered = new ArrayList<>();
        for (ESComponent component : selected.components()) {
            if (!component.isActive()) {
                continue;
            }
            for (ComponentOverlays.Offer offer : ComponentOverlays.offers(component)) {
                if (ComponentOverlays.shown(offer.kindKey())) {
                    offered.add(offer);
                }
            }
        }
        return offered;
    }

    private static boolean isOffered(List<ComponentOverlays.Offer> offered, Shown entry) {
        for (ComponentOverlays.Offer offer : offered) {
            if (entry.is(offer)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a pinned overlay still has something to show: its component still on its object, that
     * object still in the document, both switched on. The same rules that would have kept it from
     * coming up — a pin keeps an overlay past the selection, not past its component.
     */
    private boolean stillThere(Shown entry) {
        ESComponent component = entry.offer.component();
        return component.owner() == entry.owner && context.content().shows(entry.owner)
                && component.isActive() && ComponentOverlays.shown(entry.offer.kindKey());
    }

    @Nullable
    private Shown find(ComponentOverlays.Offer offer) {
        for (Shown entry : shown) {
            if (entry.is(offer)) {
                return entry;
            }
        }
        return null;
    }

    @Nullable
    private Shown entryOf(OverlayFrame frame) {
        for (Shown entry : shown) {
            if (entry.frame == frame) {
                return entry;
            }
        }
        return null;
    }

    private void open(ComponentOverlays.Offer offer, ESObject owner) {
        OverlayFrame frame = new OverlayFrame(this, offer.create(owner, context));
        frame.title.setText(owner.name(), false);
        restore(offer, frame);
        shown.add(new Shown(offer, owner, frame));
        layer.addChild(frame);
        arrange();
    }

    // ---- where they are ----

    /**
     * Puts every frame where it belongs: docked ones in their corners, stacked away from it in the
     * order they came up; floating ones where they were left, kept inside the viewport. Sizes are
     * what the author gave them, as far as the viewport has room. A frame the mouse is holding is
     * the mouse's.
     */
    void arrange() {
        float width = viewportWidth();
        float height = viewportHeight();
        stacked.clear();
        if (width <= 0f || height <= 0f) {
            return;
        }
        for (Shown entry : shown) {
            OverlayFrame frame = entry.frame;
            if (frame.dragging) {
                continue;   // lifted out of its corner until it is let go
            }
            float w = fit(frame.width, frame.minSize.x, frame.maxSize.x, width);
            float h = frame.collapsed ? OverlayFrame.foldedHeight()
                    : fit(frame.height, frame.minSize.y, frame.maxSize.y, height);
            float x;
            float y;
            if (frame.slot.isCorner()) {
                float along = stacked.getOrDefault(frame.slot, MARGIN);
                stacked.put(frame.slot, along + h + MARGIN);
                x = isLeft(frame.slot) ? MARGIN : width - MARGIN - w;
                y = isTop(frame.slot) ? along : height - along - h;
            } else {
                x = Math.max(0f, Math.min(frame.left, width - w));
                y = Math.max(0f, Math.min(frame.top, height - h));
            }
            if (!frame.resizing) {
                frame.place(x, y, w, h);
            }
        }
    }

    /** As big as asked, as far as the overlay allows and the viewport has room — never under its least. */
    private static float fit(float asked, float least, float most, float room) {
        return Math.max(least, Math.min(Math.min(asked, most), room - MARGIN * 2));
    }

    private static boolean isLeft(DockSlot slot) {
        return slot == DockSlot.TOP_LEFT || slot == DockSlot.BOTTOM_LEFT;
    }

    private static boolean isTop(DockSlot slot) {
        return slot == DockSlot.TOP_LEFT || slot == DockSlot.TOP_RIGHT;
    }

    float viewportWidth() {
        return layer.getSizeWidth();
    }

    float viewportHeight() {
        return layer.getSizeHeight();
    }

    /** The most a frame may be sized to: what its overlay allows, and what the viewport has room for. */
    Vector2f maxSizeOf(OverlayFrame frame) {
        return new Vector2f(
                Math.max(frame.minSize.x, Math.min(frame.maxSize.x, viewportWidth() - MARGIN * 2)),
                Math.max(frame.minSize.y, Math.min(frame.maxSize.y, viewportHeight() - MARGIN * 2)));
    }

    /**
     * The corner a point is in, or {@link DockSlot#CENTER} — {@code DockManager.detectSlot}, over the
     * viewport rather than a graph's canvas, with its hit zone.
     */
    DockSlot slotAt(float worldX, float worldY) {
        float x = layer.getPositionX();
        float y = layer.getPositionY();
        float w = layer.getSizeWidth();
        float h = layer.getSizeHeight();
        float zone = DockManager.CORNER_HIT_SIZE;
        boolean left = worldX >= x && worldX <= x + zone;
        boolean right = worldX >= x + w - zone && worldX <= x + w;
        boolean top = worldY >= y && worldY <= y + zone;
        boolean bottom = worldY >= y + h - zone && worldY <= y + h;
        if (left && top) {
            return DockSlot.TOP_LEFT;
        }
        if (right && top) {
            return DockSlot.TOP_RIGHT;
        }
        if (left && bottom) {
            return DockSlot.BOTTOM_LEFT;
        }
        if (right && bottom) {
            return DockSlot.BOTTOM_RIGHT;
        }
        return DockSlot.CENTER;
    }

    /** Lights up where {@code frame} would land in {@code slot}: after whatever is docked there already. */
    void showDock(DockSlot slot, OverlayFrame frame) {
        if (!slot.isCorner()) {
            hideDock();
            return;
        }
        float w = frame.getSizeWidth();
        float h = frame.getSizeHeight();
        float along = stacked.getOrDefault(slot, MARGIN);
        float x = isLeft(slot) ? MARGIN : viewportWidth() - MARGIN - w;
        float y = isTop(slot) ? along : viewportHeight() - along - h;
        highlight.layout(l -> {
            l.left(x);
            l.top(y);
            l.width(w);
            l.height(h);
        });
        highlight.setDisplay(true);
    }

    void hideDock() {
        highlight.setDisplay(false);
    }

    /** A frame let go: docked in {@code slot}, at the end of what is there, or floating where it is. */
    void dropped(OverlayFrame frame, DockSlot slot) {
        hideDock();
        frame.setSlot(slot);
        Shown entry = entryOf(frame);
        if (entry != null) {
            // last in the list is last in its corner's stack, which is where the highlight said
            shown.remove(entry);
            shown.add(entry);
        }
        changed(frame);
    }

    /** A frame moved, sized or folded by the author: remembered for its kind, and everything re-placed. */
    void changed(OverlayFrame frame) {
        Shown entry = entryOf(frame);
        if (entry != null) {
            remember(entry.offer.kindKey(), frame);
        }
        arrange();
    }

    // ---- what is remembered ----

    private static String key(String kindKey, String field) {
        return "overlay." + kindKey + "." + field;
    }

    private static void remember(String kindKey, OverlayFrame frame) {
        EditorPrefs.setNumber(key(kindKey, SLOT), frame.slot.ordinal());
        EditorPrefs.setNumber(key(kindKey, LEFT), frame.left);
        EditorPrefs.setNumber(key(kindKey, TOP), frame.top);
        EditorPrefs.setNumber(key(kindKey, WIDTH), frame.width);
        EditorPrefs.setNumber(key(kindKey, HEIGHT), frame.height);
        EditorPrefs.setFlag(key(kindKey, COLLAPSED), frame.collapsed);
    }

    /**
     * A new frame where its kind was left — or, the first time, where the overlay asks to be and as
     * big as it asks ({@link IComponentOverlay#defaultSize}).
     */
    private void restore(ComponentOverlays.Offer offer, OverlayFrame frame) {
        String kind = offer.kindKey();
        IComponentOverlay<?> overlay = offer.overlay();
        Vector2f least = overlay.minSize();
        Vector2f most = overlay.maxSize();
        frame.minSize.set(least.x + OverlayFrame.chromeWidth(), least.y + OverlayFrame.chromeHeight());
        frame.maxSize.set(most.x + OverlayFrame.chromeWidth(), most.y + OverlayFrame.chromeHeight());
        Vector2f first = overlay.defaultSize(context);
        frame.width = EditorPrefs.number(key(kind, WIDTH), first.x + OverlayFrame.chromeWidth());
        frame.height = EditorPrefs.number(key(kind, HEIGHT), first.y + OverlayFrame.chromeHeight());
        DockSlot[] slots = DockSlot.values();
        int slot = Math.round(EditorPrefs.number(key(kind, SLOT), FIRST_SLOT.ordinal()));
        frame.setSlot(slot >= 0 && slot < slots.length ? slots[slot] : FIRST_SLOT);
        frame.left = EditorPrefs.number(key(kind, LEFT), MARGIN);
        frame.top = EditorPrefs.number(key(kind, TOP), MARGIN);
        frame.setCollapsed(EditorPrefs.flag(key(kind, COLLAPSED), false));
        // ⚠️ Two of a kind — one pinned, one selected — would otherwise float exactly on each other
        while (frame.slot == DockSlot.CENTER && floatingAt(frame.left, frame.top)) {
            frame.left += CASCADE;
            frame.top += CASCADE;
        }
    }

    private boolean floatingAt(float left, float top) {
        for (Shown entry : shown) {
            OverlayFrame other = entry.frame;
            if (other.slot == DockSlot.CENTER && Math.abs(other.left - left) < 1f
                    && Math.abs(other.top - top) < 1f) {
                return true;
            }
        }
        return false;
    }

    /** Forgets where a kind was left, so its next frame comes up where it asks to. */
    public static void forget(String kindKey) {
        for (String field : new String[]{SLOT, LEFT, TOP, WIDTH, HEIGHT, COLLAPSED}) {
            EditorPrefs.remove(key(kindKey, field));
        }
    }

    // ---- what a test asks ----

    /** How many overlays are up. */
    public int count() {
        return shown.size();
    }

    @Nullable
    private OverlayFrame frame(ESComponent component, String kindKey) {
        for (Shown entry : shown) {
            if (entry.is(component, kindKey)) {
                return entry.frame;
            }
        }
        return null;
    }

    /** The frame showing {@code kindKey} for {@code component}, or null when it is not up. */
    @Nullable
    public UIElement frameOf(ESComponent component, String kindKey) {
        return frame(component, kindKey);
    }

    /** Whether that frame is pinned. */
    public boolean isPinned(ESComponent component, String kindKey) {
        OverlayFrame frame = frame(component, kindKey);
        return frame != null && frame.pinned;
    }

    /** Whether that frame is folded down to its title. */
    public boolean isCollapsed(ESComponent component, String kindKey) {
        OverlayFrame frame = frame(component, kindKey);
        return frame != null && frame.collapsed;
    }

    /** Where that frame is docked — {@link DockSlot#CENTER} when floating — or null when it is not up. */
    @Nullable
    public DockSlot slotOf(ESComponent component, String kindKey) {
        OverlayFrame frame = frame(component, kindKey);
        return frame == null ? null : frame.slot;
    }

    /** The layer the frames sit in — the viewport's area, for a test measuring against it. */
    public UIElement layer() {
        return layer;
    }
}
