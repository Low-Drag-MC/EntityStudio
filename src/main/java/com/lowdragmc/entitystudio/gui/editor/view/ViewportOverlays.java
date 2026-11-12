package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentOverlays;
import com.lowdragmc.entitystudio.gui.editor.prefab.IComponentOverlay;
import com.lowdragmc.entitystudio.gui.editor.prefab.OverlayContext;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>The overlays a viewport shows over itself</b> — the host of {@code IComponentOverlay}: whatever
 * the selected object's components offer, plus whatever the author pinned.
 *
 * <p>Unity's Scene view overlay canvas, and Unreal's {@code SLevelViewport::PreviewSelectedCameraActors}:
 * the component supplies the content ({@code Overlay.CreatePanelContent} /
 * {@code GetEditorPreviewInfo}), the viewport decides when it is up, frames it, and places it.
 *
 * <h2>Where they go — Photon's</h2>
 *
 * <p>Each sits in a frame ({@link OverlayFrame}) with a title to drag it by, as Photon's scene panels
 * do: it goes where it is dropped, and from then on keeps to the viewport's corner nearest it, at the
 * same share of the viewport's width and height away from that corner — so it stays put in a viewport
 * that is resized, and is never pushed out of it.
 *
 * <p>⚠️ <b>Remembered per kind, not per overlay</b> ({@link EditorPrefs}): an overlay lives only as
 * long as its object is selected, and the next camera selected should come up where the author put
 * the last one. The pin is not: it is about the object being watched now.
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

    /** Between a frame and the viewport's edge it keeps to. */
    static final float MARGIN = 4f;
    /** How far a frame is moved off one already where it would open. */
    private static final float CASCADE = 16f;

    private static final String LEFT = "anchor_left";
    private static final String TOP = "anchor_top";
    private static final String FRAC_X = "frac_x";
    private static final String FRAC_Y = "frac_y";
    private static final String WIDTH = "width";
    private static final String HEIGHT = "height";
    private static final String COLLAPSED = "collapsed";

    private final OverlayContext context;
    private final UIElement layer = new UIElement();
    private final List<Shown> shown = new ArrayList<>();

    /** One overlay on screen: what it is of, and its frame. */
    private record Shown(ComponentOverlays.Offer offer, ESObject owner, OverlayFrame frame) {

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
    private void reconcile() {
        List<ComponentOverlays.Offer> offered = offeredNow();
        for (Iterator<Shown> it = shown.iterator(); it.hasNext(); ) {
            Shown entry = it.next();
            boolean keep = entry.frame.pinned ? stillThere(entry) : isOffered(offered, entry);
            if (!keep) {
                entry.frame.removeSelf();
                it.remove();
            }
        }
        ESObject selected = context.content().selected();
        for (ComponentOverlays.Offer offer : offered) {
            if (find(offer.component(), offer.kindKey()) == null && selected != null) {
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
            if (entry.is(offer.component(), offer.kindKey())) {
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
        return component.owner() == entry.owner
                && context.content().shows(entry.owner)
                && component.isActive()
                && ComponentOverlays.shown(entry.offer.kindKey());
    }

    @Nullable
    private Shown find(ESComponent component, String kindKey) {
        for (Shown entry : shown) {
            if (entry.is(component, kindKey)) {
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
     * Puts every frame at its anchor, sized as the author left it as far as the viewport has room. A
     * frame the mouse is holding is the mouse's.
     */
    void arrange() {
        float width = viewportWidth();
        float height = viewportHeight();
        if (width <= 0f || height <= 0f) {
            return;
        }
        for (Shown entry : shown) {
            OverlayFrame frame = entry.frame;
            if (frame.dragging || frame.resizing) {
                continue;
            }
            float w = fit(frame.width, frame.minSize.x, frame.maxSize.x, width);
            float h = frame.collapsed
                    ? OverlayFrame.foldedHeight()
                    : fit(frame.height, frame.minSize.y, frame.maxSize.y, height);
            float x = frame.anchorLeft ? MARGIN + frame.fracX * width : width - MARGIN - frame.fracX * width - w;
            float y = frame.anchorTop ? MARGIN + frame.fracY * height : height - MARGIN - frame.fracY * height - h;
            frame.place(clamp(x, width - w), clamp(y, height - h), w, h);
        }
    }

    private static float clamp(float at, float most) {
        return Math.max(0f, Math.min(at, Math.max(0f, most)));
    }

    /** As big as asked, as far as the overlay allows and the viewport has room — never under its least. */
    private static float fit(float asked, float least, float most, float room) {
        return Math.max(least, Math.min(Math.min(asked, most), room - MARGIN * 2));
    }

    /**
     * Anchors a frame where it is now: to the corner its middle is nearest, at the share of the
     * viewport it is away from it — Photon's {@code FloatView.captureAnchor}.
     */
    void anchor(OverlayFrame frame) {
        float width = viewportWidth();
        float height = viewportHeight();
        if (width <= 0f || height <= 0f) {
            return;
        }
        float x = frame.getLayoutX();
        float y = frame.getLayoutY();
        float w = frame.getSizeWidth();
        float h = frame.getSizeHeight();
        frame.anchorLeft = x + w / 2f < width / 2f;
        frame.anchorTop = y + h / 2f < height / 2f;
        frame.fracX = Math.max(0f, (frame.anchorLeft ? x - MARGIN : width - MARGIN - (x + w)) / width);
        frame.fracY = Math.max(0f, (frame.anchorTop ? y - MARGIN : height - MARGIN - (y + h)) / height);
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
        EditorPrefs.setFlag(key(kindKey, LEFT), frame.anchorLeft);
        EditorPrefs.setFlag(key(kindKey, TOP), frame.anchorTop);
        EditorPrefs.setNumber(key(kindKey, FRAC_X), frame.fracX);
        EditorPrefs.setNumber(key(kindKey, FRAC_Y), frame.fracY);
        EditorPrefs.setNumber(key(kindKey, WIDTH), frame.width);
        EditorPrefs.setNumber(key(kindKey, HEIGHT), frame.height);
        EditorPrefs.setFlag(key(kindKey, COLLAPSED), frame.collapsed);
    }

    /**
     * A new frame where its kind was left — or, the first time, in the bottom-right corner (where
     * Unreal's previews sit) and as big as the overlay asks ({@link IComponentOverlay#defaultSize}).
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
        frame.anchorLeft = EditorPrefs.flag(key(kind, LEFT), false);
        frame.anchorTop = EditorPrefs.flag(key(kind, TOP), false);
        frame.fracX = EditorPrefs.number(key(kind, FRAC_X), 0f);
        frame.fracY = EditorPrefs.number(key(kind, FRAC_Y), 0f);
        frame.setCollapsed(EditorPrefs.flag(key(kind, COLLAPSED), false));
        // ⚠️ Two of a kind — one pinned, one selected — would otherwise sit exactly on each other
        float width = viewportWidth();
        float height = viewportHeight();
        while (width > 0f && height > 0f && anchoredAt(frame)) {
            frame.fracX += CASCADE / width;
            frame.fracY += CASCADE / height;
        }
    }

    private boolean anchoredAt(OverlayFrame frame) {
        for (Shown entry : shown) {
            OverlayFrame other = entry.frame;
            if (other.anchorLeft == frame.anchorLeft
                    && other.anchorTop == frame.anchorTop
                    && Math.abs(other.fracX - frame.fracX) < 1e-3f
                    && Math.abs(other.fracY - frame.fracY) < 1e-3f) {
                return true;
            }
        }
        return false;
    }

    /** Forgets where a kind was left, so its next frame comes up where it asks to. */
    public static void forget(String kindKey) {
        for (String field : new String[] {LEFT, TOP, FRAC_X, FRAC_Y, WIDTH, HEIGHT, COLLAPSED}) {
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
        Shown entry = find(component, kindKey);
        return entry == null ? null : entry.frame;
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

    /** The layer the frames sit in — the viewport's area, for a test measuring against it. */
    public UIElement layer() {
        return layer;
    }
}
