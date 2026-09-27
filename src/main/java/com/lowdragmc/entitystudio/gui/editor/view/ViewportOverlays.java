package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentOverlays;
import com.lowdragmc.entitystudio.gui.editor.prefab.OverlayContext;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * <b>The overlays a viewport shows over itself</b> — the host of {@code IComponentOverlay}: whatever
 * the selected object's components offer, plus whatever the author pinned, in a row along the bottom
 * right of the scene.
 *
 * <p>Unreal's {@code SLevelViewport::PreviewSelectedCameraActors} and Unity's Scene view overlay
 * canvas do the same job: the component supplies the content ({@code GetEditorPreviewInfo} /
 * {@code Overlay.CreatePanelContent}), the viewport decides when it is up and frames it. The frame is
 * Unreal's: the object's name across the top and a pin that keeps it up after the selection moves on
 * ({@code SActorPreview}'s pin button), so a camera can be watched while the thing it looks at is
 * being dragged.
 *
 * <p>Reconciled on the UI tick, like the scene mirror: the selection, the components on the object,
 * their switches and the menu's all change under it, and asking every tick is the one way to follow
 * all of them without each having to announce itself.
 *
 * <p>⚠️ Per viewport and not saved: what is pinned is how an author is working right now.
 */
public final class ViewportOverlays {

    /** The row the frames sit in. */
    public static final String DOCK_ID = "es_viewport_overlays";
    /** Each frame's pin, within the frame. */
    public static final String PIN_ID = "es_overlay_pin";

    private static final int FRAME_BACKGROUND = 0xE0181818;
    private static final int TITLE_COLOR = 0xFFE6E6E6;
    private static final int HEADER = 10;

    private final OverlayContext context;
    private final UIElement dock = new UIElement();
    private final List<Shown> shown = new ArrayList<>();

    /** One overlay on screen: what it is of, its frame, and whether it outlives the selection. */
    private static final class Shown {
        final ComponentOverlays.Offer offer;
        final ESObject owner;
        final UIElement frame;
        final Label title;
        boolean pinned;

        Shown(ComponentOverlays.Offer offer, ESObject owner, UIElement frame, Label title) {
            this.offer = offer;
            this.owner = owner;
            this.frame = frame;
            this.title = title;
        }

        boolean is(ComponentOverlays.Offer other) {
            return offer.component() == other.component() && offer.kindKey().equals(other.kindKey());
        }
    }

    private ViewportOverlays(OverlayContext context) {
        this.context = context;
        dock.setId(DOCK_ID);
        dock.layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.right(4);
            l.bottom(4);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.FLEX_END);
            l.gapAll(4);
        });
        // the row only holds frames: the gaps between them are still the scene's to click
        dock.setAllowHitTest(false);
        dock.addEventListener(UIEvents.TICK, e -> reconcile());
    }

    /** Puts the overlays over a viewport showing {@code content}. */
    public static ViewportOverlays attachTo(SceneEditor viewport, PrefabSceneAdapter content) {
        ViewportOverlays overlays = new ViewportOverlays(new OverlayContext(viewport, content));
        viewport.scene.addChild(overlays.dock);
        return overlays;
    }

    /** Brings the row in line with the selection, the pins and the switches. */
    public void reconcile() {
        List<ComponentOverlays.Offer> offered = offeredNow();
        for (Iterator<Shown> it = shown.iterator(); it.hasNext(); ) {
            Shown entry = it.next();
            boolean keep = entry.pinned ? stillThere(entry) : isOffered(offered, entry);
            if (!keep) {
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
            if (!name.equals(entry.title.getText().getString())) {
                entry.title.setText(name, false);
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

    private void open(ComponentOverlays.Offer offer, ESObject owner) {
        UIElement content = offer.create(owner, context);
        UIElement frame = new UIElement();
        frame.addClass("es-viewport-overlay");
        frame.layout(l -> {
            l.flexDirection(FlexDirection.COLUMN);
            l.paddingAll(2);
            l.gapAll(1);
        });
        frame.style(style -> style.backgroundTexture(new ColorRectTexture(FRAME_BACKGROUND)));

        UIElement header = new UIElement();
        header.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.height(HEADER);
            l.gapAll(2);
        });
        Label title = new Label();
        title.setText(owner.name(), false);
        title.textStyle(style -> style.textColor(TITLE_COLOR).textShadow(true)
                .textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER));
        title.layout(l -> {
            l.flex(1);
            l.height(HEADER);
        });
        Shown entry = new Shown(offer, owner, frame, title);
        Button pin = new Button();
        pin.noText().addPreIcon(ESIcons.OVERLAY_PIN).setOnClick(e -> entry.pinned = !entry.pinned)
                .layout(l -> {
                    l.width(HEADER);
                    l.height(HEADER);
                    l.paddingAll(1);
                });
        pin.addClass("__white_icon__");
        pin.setId(PIN_ID);
        // lit while pinned, the way the transport's loop button shows it is latched
        pin.style(style -> style.tooltips(Component.translatable("es.overlay.pin.tips"))
                .overlayTexture(DynamicTexture.of(() -> entry.pinned
                        ? ColorPattern.T_GREEN.rectTexture() : IGuiTexture.EMPTY)));
        header.addChildren(title, pin);
        frame.addChildren(header, content);
        dock.addChild(frame);
        shown.add(entry);
    }

    // ---- what a test asks ----

    /** How many overlays are up. */
    public int count() {
        return shown.size();
    }

    /** The frame showing {@code kindKey} for {@code component}, or null when it is not up. */
    @Nullable
    public UIElement frameOf(ESComponent component, String kindKey) {
        for (Shown entry : shown) {
            if (entry.offer.component() == component && entry.offer.kindKey().equals(kindKey)) {
                return entry.frame;
            }
        }
        return null;
    }

    /** Whether that frame is pinned. */
    public boolean isPinned(ESComponent component, String kindKey) {
        for (Shown entry : shown) {
            if (entry.offer.component() == component && entry.offer.kindKey().equals(kindKey)) {
                return entry.pinned;
            }
        }
        return false;
    }
}
