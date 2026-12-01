package com.lowdragmc.entitystudio.gui.editor.canvas;

import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.elements.GraphView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * Boxes joined by arrows, Unreal's state machine graph — the canvas the animation blueprint's state machines and the
 * combo graphs are both drawn on, built on the low-level {@link GraphView} transform canvas: pan, wheel zoom, grid and
 * scissor clipping come from the base. Boxes are real {@link BoxElement}s (styled, absolute-positioned in the
 * contentRoot); only the arrows are custom-drawn here, in {@code drawBackgroundAdditional}, which runs before children
 * render, so they sit under the boxes.
 *
 * <p>Every pair of boxes shares one line, however many arrows run between them, and each arrow is a small round marker
 * beside that line, pointing the way it travels, the two directions on opposite sides (as Unreal's state machine graph
 * does). The markers are the handles: click selects, double-click is the subclass's, right-click opens its menu. One
 * line per arrow became unreadable as soon as a pair had more than one.
 *
 * <p>What a box and an arrow stand for, what selecting one shows and what an edit does are the subclass's: a state
 * machine's states and wires, a combo graph's moves and links.
 *
 * @param <N> what a box stands for — compared with {@code equals}
 * @param <L> what an arrow stands for
 */
public abstract class BoxGraphCanvas<N, L> extends GraphView {

    private static final float ARROW_HIT = 5;
    private static final float PLAIN_ARROW_OFFSET = 6;
    private static final int ARROW_COLOR = 0xFFB8B8B8;
    /** A crossfade running along the line — the boxes' live green, so the two read as one thing. */
    private static final int ACTIVE_COLOR = 0xFF50C878;

    private static final int PLAIN_ARROW_COLOR = 0xFF8A8A8A;
    protected static final int SELECTED_COLOR = 0xFFFF8800;
    /** An arrow that is switched off: dimmer than the plain arrow, which is already quiet. */
    private static final int DISABLED_COLOR = 0xFF5A5A5A;
    /** Public because the screenshot test counts pixels of exactly this fill. */
    public static final int DISABLED_FILL = 0xFF6E6E6E;
    /** Marker: radius, distance from the shared line, spacing between siblings. */
    private static final float MARKER_RADIUS = 7;

    private static final float MARKER_OFFSET = 11;
    private static final float MARKER_SPACING = 19;
    private static final int MARKER_FILL = 0xFFDCDCDC;
    private static final int MARKER_BORDER = 0xFF2A2A2A;
    private static final int MARKER_GLYPH = 0xFF202020;
    private static final int LABEL_COLOR = 0xFFEDEDED;
    /** A label's text, in world units per font pixel — the boxes' titles' size, so it reads at the same zoom. */
    private static final float LABEL_SCALE = 1f;
    /** Stroke width of the lines and arrowheads, in world units. */
    private static final float LINE_THICKNESS = 1.8f;

    private static final float GLYPH_THICKNESS = 1.6f;
    /** Padding around the content when framing the graph on open, in world units. */
    private static final float FIT_PADDING = 24;
    /** Never frame above 1:1 — Unreal's Zoom to Fit stops there too ({@link #frameAll}). */
    private static final float FIT_MAX_SCALE = 1f;

    private record LinkDrag(Object from) {}

    /**
     * One marker: the arrow it stands for, where it sits, which way it travels and which side of its line it is on — where
     * its label goes.
     */
    protected record Marker<L>(L link, Vector2f position, Vector2f direction, Vector2f outward) {}

    /** One box's place, in world units. */
    protected record BoxHit<N>(N node, float x, float y, float w, float h, boolean entry) {
        boolean contains(float px, float py) {
            return px >= x && px <= x + w && py >= y && py <= y + h;
        }

        Vector2f center() {
            return new Vector2f(x + w / 2, y + h / 2);
        }
    }

    private final SDFRectTexture markerTexture = new SDFRectTexture();
    private final Map<UUID, BoxElement<N>> boxes = new HashMap<>();
    private String topologySignature = "";

    @Nullable
    private UUID selectedLink;

    @Nullable
    private N selectedNode;

    @Nullable
    private LinkDrag activeLink;

    private float ghostWorldX, ghostWorldY;
    /** Frame the graph once, on the first tick after load where the boxes actually have a size. */
    private boolean pendingFit;

    protected BoxGraphCanvas() {
        Style.defaultPipeline(getLayout(), l -> l.widthPercent(100).heightPercent(100));
        addEventListener(UIEvents.MOUSE_DOWN, this::onCanvasMouseDown);
        addEventListener(UIEvents.DOUBLE_CLICK, this::onCanvasDoubleClick);
        addEventListener(UIEvents.MOUSE_UP, this::onCanvasMouseUp);
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::onLinkDragUpdate);
        addEventListener(UIEvents.DRAG_END, this::onLinkDragEnd);
        addEventListener(UIEvents.DRAG_PERFORM, this::onCanvasDragPerform);
        addEventListener(UIEvents.TICK, e -> sync());
    }

    // ---- what the subclass supplies ----

    /** Whether there is a graph to draw. */
    protected abstract boolean hasGraph();

    /** Every box, the entry's included, in draw order. */
    protected abstract List<N> nodes();

    protected abstract boolean isEntry(N node);

    /** What a box is kept by across rebuilds. */
    protected abstract UUID idOf(N node);

    protected abstract Vector2f positionOf(N node);

    /** Puts a box where it is dragged to — as it moves. */
    protected abstract void setPositionOf(N node, Vector2f position);

    /** A box let go of after a move — one step of an undo history, for a subclass that keeps one. */
    protected void positionCommitted(N node) {}

    protected abstract BoxElement<N> createBox(N node);

    /** Every arrow to draw — each joining two boxes that are there. */
    protected abstract List<L> links();

    protected abstract UUID idOfLink(L link);

    protected abstract N fromOf(L link);

    protected abstract N toOf(L link);

    /** Whether the arrow is drawn as a plain one with no marker — a state machine's entry wire. */
    protected boolean isPlainArrow(L link) {
        return false;
    }

    /** Whether the arrow is switched off, and drawn greyed out. */
    public boolean isLinkDisabled(L link) {
        return false;
    }

    /** Text drawn beside the arrow's marker, or null for none. */
    @Nullable
    protected String linkLabel(L link) {
        return null;
    }

    /** Called once a frame before the arrows are drawn — what {@link #linkProgress} reads may be gathered here. */
    protected void beginDrawingLinks() {}

    /** How far a crossfade along the arrow has got, or {@code -1} when none runs. */
    protected float linkProgress(L link) {
        return -1f;
    }

    /** A box was selected — the subclass shows it. */
    protected abstract void showNode(N node);

    /** An arrow was selected — the subclass shows it. */
    protected abstract void showLink(L link);

    /** The selection was cleared. */
    protected abstract void showNothing();

    /** Whether the graph may not be changed from here — every gesture that would edit asks. */
    public abstract boolean isReadOnly();

    /** An arrow dragged from one box to another. */
    protected abstract void createLink(N from, N to);

    /** A double-click on an arrow's marker. */
    protected void openLink(L link) {}

    /** A double-click on a box; true when it was taken. */
    protected boolean openNode(N node) {
        return false;
    }

    /** What an arrow's right-click menu offers. */
    protected void fillLinkMenu(TreeBuilder.Menu menu, L link) {}

    /** What the empty canvas's right-click menu offers, at {@code world}. */
    protected void fillCanvasMenu(TreeBuilder.Menu menu, Vector2f world) {}

    /** What a box's right-click menu offers. */
    protected void fillNodeMenu(TreeBuilder.Menu menu, N node) {}

    /** Something dropped on the canvas at {@code world}; true when it was taken. */
    protected boolean drop(Object payload, Vector2f world) {
        return false;
    }

    // ---- loading ----

    /** A new graph was put in: everything rebuilt, the selection gone, the graph framed again. */
    protected void reloaded() {
        selectedLink = null;
        selectedNode = null;
        activeLink = null;
        topologySignature = "";
        pendingFit = true;
        sync();
    }

    // ---- coordinates: world (model space) ↔ canvas-local, via the base offset/scale ----

    public Vector2f mouseToWorld(UIEvent event) {
        Vector2f local = getLocalMouse(event.x, event.y);
        return new Vector2f(
                getOffsetX() + (local.x - getContentX()) / getScale(),
                getOffsetY() + (local.y - getContentY()) / getScale());
    }

    protected float viewX(float worldX) {
        return getContentX() + (worldX - getOffsetX()) * getScale();
    }

    protected float viewY(float worldY) {
        return getContentY() + (worldY - getOffsetY()) * getScale();
    }

    // ---- model → element sync (boxes are rebuilt on topology change; positions follow per tick) ----

    protected void sync() {
        if (!hasGraph()) {
            return;
        }
        StringBuilder signature = new StringBuilder();
        for (N node : nodes()) {
            signature.append(idOf(node)).append(';');
        }
        if (!signature.toString().equals(topologySignature)) {
            topologySignature = signature.toString();
            rebuildBoxes();
        }
        for (BoxElement<N> box : boxes.values()) {
            box.syncPosition();
        }
        // the entry may sit off screen to the left of offset (0,0): frame the content once, but only after layout has
        // given the canvas and the boxes a real size, otherwise the fit collapses onto a zero-sized rect
        if (pendingFit && !boxes.isEmpty() && boxes.values().stream().anyMatch(box -> box.getSizeWidth() > 0)) {
            pendingFit = false;
            frameAll();
        }
    }

    /**
     * Frames every box — Unreal's Zoom to Fit, which never zooms in past 1:1 ({@code SNodePanel::ZoomToLocation}
     * looks only at the zoom levels up to the default one): a graph of only its Entry pill is not blown up to fill the
     * canvas. Out, it goes as far as the whole graph needs, down to the canvas's own smallest zoom, as Unreal goes
     * down to its lowest zoom level: with a floor above that, a big machine is cut off at the sides.
     * Read off the model, in world units, so it holds however the canvas is panned.
     */
    protected void frameAll() {
        List<BoxHit<N>> hits = boxHits();
        if (hits.isEmpty()) {
            return;
        }
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (BoxHit<N> box : hits) {
            minX = Math.min(minX, box.x());
            minY = Math.min(minY, box.y());
            maxX = Math.max(maxX, box.x() + box.w());
            maxY = Math.max(maxY, box.y() + box.h());
        }
        minX -= FIT_PADDING;
        minY -= FIT_PADDING;
        maxX += FIT_PADDING;
        maxY += FIT_PADDING;
        // grown, around its middle, to at least what the canvas shows at 1:1 — so the fit lands at 1:1 or further out
        float growX = Math.max(0f, getContentWidth() / FIT_MAX_SCALE - (maxX - minX)) / 2f;
        float growY = Math.max(0f, getContentHeight() / FIT_MAX_SCALE - (maxY - minY)) / 2f;
        // a bound of 0 leaves the style's min-scale as the floor
        fit(minX - growX, minY - growY, maxX + growX, maxY + growY, 0f);
    }

    private void rebuildBoxes() {
        clearAllContentChildren();
        boxes.clear();
        for (N node : nodes()) {
            BoxElement<N> box = createBox(node);
            boxes.put(idOf(node), box);
            addContentChild(box);
        }
    }

    // ---- selection ----

    public boolean isSelected(N node) {
        return node.equals(selectedNode);
    }

    /** Whether a box or an arrow is selected — what a test asks. */
    public boolean hasSelection() {
        return selectedNode != null || selectedLink != null;
    }

    @Nullable
    protected N selectedNode() {
        return selectedNode;
    }

    @Nullable
    protected UUID selectedLink() {
        return selectedLink;
    }

    /** Selects a box — none, or the entry's, clears the selection. */
    public void selectNode(@Nullable N node) {
        if (node == null || isEntry(node)) {
            clearSelection();
            return;
        }
        showNode(node);
        // set after showing: a subclass handing an inspector a new configurable may run the previous one's close,
        // which drops the old selection (dropSelection)
        selectedNode = node;
        selectedLink = null;
    }

    public void selectLink(L link) {
        showLink(link);
        selectedLink = idOfLink(link);
        selectedNode = null;
    }

    public void clearSelection() {
        selectedNode = null;
        selectedLink = null;
        showNothing();
    }

    /** The selection forgotten without showing anything — what something else taking the shown selection over does. */
    protected void dropSelection() {
        selectedNode = null;
        selectedLink = null;
    }

    // ---- interaction: drags, drops, menus ----

    public void beginLinkDrag(N from, UIEvent event) {
        if (isReadOnly()) {
            return; // the ghost line would promise an arrow the edit will never make
        }
        activeLink = new LinkDrag(from);
        Vector2f world = mouseToWorld(event);
        ghostWorldX = world.x;
        ghostWorldY = world.y;
        startDrag(activeLink, null);
    }

    private void onLinkDragUpdate(UIEvent event) {
        if (activeLink == null || event.dragHandler.getDraggingObject() != activeLink) {
            return;
        }
        Vector2f world = mouseToWorld(event);
        ghostWorldX = world.x;
        ghostWorldY = world.y;
    }

    @SuppressWarnings("unchecked")
    private void onLinkDragEnd(UIEvent event) {
        LinkDrag drag = activeLink;
        activeLink = null;
        if (drag == null || event.dragHandler.getDraggingObject() != drag) {
            return;
        }
        Vector2f world = mouseToWorld(event);
        BoxHit<N> target = boxAt(world.x, world.y);
        if (target == null || target.entry() || target.node().equals(drag.from())) {
            return;
        }
        createLink((N) drag.from(), target.node());
    }

    private void onCanvasDragPerform(UIEvent event) {
        if (!hasGraph() || event.dragHandler == null || isReadOnly()) {
            return;
        }
        if (drop(event.dragHandler.getDraggingObject(), mouseToWorld(event))) {
            event.stopPropagation();
        }
    }

    private void onCanvasMouseDown(UIEvent event) {
        if (!hasGraph() || event.button != 0) {
            return;
        }
        // box clicks never reach here (BoxElement stops propagation) — markers or empty space
        Vector2f world = mouseToWorld(event);
        Marker<L> marker = markerAt(world.x, world.y);
        if (marker != null) {
            selectLink(marker.link());
            event.stopPropagation(); // no pan while selecting an arrow
        } else {
            clearSelection();
            // base class handles the pan drag
        }
    }

    private void onCanvasDoubleClick(UIEvent event) {
        if (!hasGraph()) {
            return;
        }
        Vector2f world = mouseToWorld(event);
        Marker<L> marker = markerAt(world.x, world.y);
        if (marker != null) {
            openLink(marker.link());
            event.stopPropagation();
        }
    }

    private void onCanvasMouseUp(UIEvent event) {
        if (!hasGraph() || event.button != 1) {
            return;
        }
        var mui = getModularUI();
        if (mui == null
                || new Vector2f(event.x, event.y)
                                .sub(mui.getLastMouseDownX(), mui.getLastMouseDownY())
                                .lengthSquared()
                        >= 1f) {
            return;
        }
        Vector2f world = mouseToWorld(event);
        Marker<L> marker = markerAt(world.x, world.y);
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        if (marker != null) {
            fillLinkMenu(menu, marker.link());
        } else if (boxAt(world.x, world.y) == null) {
            fillCanvasMenu(menu, world);
        }
        if (!menu.isEmpty()) {
            showMenu(menu, event);
            event.stopPropagation();
        }
    }

    /** A box's right-click menu, if it offers anything. */
    public void showNodeMenu(N node, UIEvent event) {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        fillNodeMenu(menu, node);
        if (!menu.isEmpty()) {
            showMenu(menu, event);
        }
    }

    protected void showMenu(TreeBuilder.Menu menu, UIEvent event) {
        var mui = getModularUI();
        if (mui == null) {
            return;
        }
        var layoutOffset = mui.ui.rootElement.worldToLocalLayoutOffset(new Vector2f(event.x, event.y));
        var contextMenu = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle);
        contextMenu.addClass("__node-graph-view_context-menu__");
        Style.importantPipeline(
                contextMenu.getLayout(), l -> l.left(layoutOffset.x).top(layoutOffset.y));
        mui.ui.rootElement.addChild(contextMenu);
    }

    // ---- geometry (from the model + box sizes; boxes and arrows share it) ----

    protected float boxWidth(N node) {
        return isEntry(node) ? BoxElement.ENTRY_W : BoxElement.STATE_W;
    }

    protected float boxHeight(N node) {
        return isEntry(node) ? BoxElement.ENTRY_H : BoxElement.STATE_H;
    }

    protected List<BoxHit<N>> boxHits() {
        List<BoxHit<N>> out = new ArrayList<>();
        if (!hasGraph()) {
            return out;
        }
        for (N node : nodes()) {
            Vector2f pos = positionOf(node);
            out.add(new BoxHit<>(node, pos.x, pos.y, boxWidth(node), boxHeight(node), isEntry(node)));
        }
        return out;
    }

    @Nullable
    protected BoxHit<N> boxAt(float worldX, float worldY) {
        List<BoxHit<N>> all = boxHits();
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).contains(worldX, worldY)) {
                return all.get(i);
            }
        }
        return null;
    }

    @Nullable
    private BoxHit<N> boxOf(N node) {
        for (BoxHit<N> box : boxHits()) {
            if (box.node().equals(node)) {
                return box;
            }
        }
        return null;
    }

    /**
     * Arrows with markers grouped by the unordered pair of boxes they join, keyed so both directions land in the same
     * bucket: one line per pair, a marker per arrow.
     */
    protected Map<String, List<L>> linkPairs() {
        Map<String, List<L>> pairs = new LinkedHashMap<>();
        if (!hasGraph()) {
            return pairs;
        }
        for (L link : links()) {
            if (!isPlainArrow(link)) {
                pairs.computeIfAbsent(pairKey(link), key -> new ArrayList<>()).add(link);
            }
        }
        return pairs;
    }

    private String pairKey(L link) {
        UUID from = idOf(fromOf(link));
        UUID to = idOf(toOf(link));
        return from.compareTo(to) <= 0 ? from + "|" + to : to + "|" + from;
    }

    /** The shared border-to-border line of a pair, or null when a box is missing. */
    @Nullable
    private Vector2f[] pairLine(L anyLinkOfPair) {
        BoxHit<N> from = boxOf(fromOf(anyLinkOfPair));
        BoxHit<N> to = boxOf(toOf(anyLinkOfPair));
        if (from == null || to == null) {
            return null;
        }
        Vector2f a = from.center();
        Vector2f b = to.center();
        Vector2f dir = new Vector2f(b).sub(a);
        if (dir.lengthSquared() < 1e-4f) {
            dir.set(1, 0);
        }
        dir.normalize();
        return new Vector2f[] {rectEdgePoint(from, dir), rectEdgePoint(to, new Vector2f(dir).negate())};
    }

    /** Marker placements for one pair: direction decides the side of the line, so opposing arrows never overlap. */
    protected List<Marker<L>> markersOf(List<L> pair) {
        List<Marker<L>> markers = new ArrayList<>();
        if (pair.isEmpty()) {
            return markers;
        }
        Vector2f[] line = pairLine(pair.getFirst());
        if (line == null) {
            return markers;
        }
        // reference direction = the first arrow's; the opposite direction mirrors across the line
        N referenceFrom = fromOf(pair.getFirst());
        Vector2f dir = new Vector2f(line[1]).sub(line[0]);
        if (dir.lengthSquared() < 1e-4f) {
            dir.set(1, 0);
        }
        dir.normalize();
        Vector2f perp = new Vector2f(-dir.y, dir.x);
        Vector2f mid = new Vector2f(line[0]).add(line[1]).mul(0.5f);
        List<L> forward = new ArrayList<>();
        List<L> backward = new ArrayList<>();
        for (L link : pair) {
            (fromOf(link).equals(referenceFrom) ? forward : backward).add(link);
        }
        addDirection(markers, forward, mid, dir, perp, 1f);
        addDirection(markers, backward, mid, dir, perp, -1f);
        return markers;
    }

    private static <L> void addDirection(
            List<Marker<L>> out, List<L> links, Vector2f mid, Vector2f dir, Vector2f perp, float side) {
        for (int i = 0; i < links.size(); i++) {
            float along = (i - (links.size() - 1) / 2f) * MARKER_SPACING;
            Vector2f position = new Vector2f(mid)
                    .add(dir.x * along, dir.y * along)
                    .add(perp.x * MARKER_OFFSET * side, perp.y * MARKER_OFFSET * side);
            Vector2f travel = side > 0 ? new Vector2f(dir) : new Vector2f(dir).negate();
            out.add(new Marker<>(links.get(i), position, travel, new Vector2f(perp).mul(side)));
        }
    }

    private static Vector2f rectEdgePoint(BoxHit<?> box, Vector2f dir) {
        Vector2f center = box.center();
        float hw = box.w() / 2, hh = box.h() / 2;
        float tx = Math.abs(dir.x) < 1e-5f ? Float.MAX_VALUE : hw / Math.abs(dir.x);
        float ty = Math.abs(dir.y) < 1e-5f ? Float.MAX_VALUE : hh / Math.abs(dir.y);
        float t = Math.min(tx, ty);
        return new Vector2f(center.x + dir.x * t, center.y + dir.y * t);
    }

    @Nullable
    protected Marker<L> markerAt(float worldX, float worldY) {
        float reach = Math.max(MARKER_RADIUS, ARROW_HIT / getScale());
        for (List<L> pair : linkPairs().values()) {
            for (Marker<L> marker : markersOf(pair)) {
                if (marker.position().distance(worldX, worldY) <= reach) {
                    return marker;
                }
            }
        }
        return null;
    }

    // ---- drawing (runs before children render → arrows sit under the boxes; base draws the grid) ----

    @Override
    public void drawBackgroundAdditional(GUIContext guiContext) {
        super.drawBackgroundAdditional(guiContext);
        if (!hasGraph()) {
            return;
        }
        GuiGraphics graphics = guiContext.graphics;
        beginDrawingLinks();
        for (List<L> pair : linkPairs().values()) {
            drawPair(graphics, pair);
        }
        for (L link : links()) {
            if (isPlainArrow(link)) {
                drawPlainArrow(graphics, link);
            }
        }
        if (activeLink != null) {
            @SuppressWarnings("unchecked")
            BoxHit<N> from = boxOf((N) activeLink.from());
            if (from != null) {
                Vector2f center = from.center();
                drawLine(graphics, center.x, center.y, ghostWorldX, ghostWorldY, SELECTED_COLOR);
            }
        }
    }

    /**
     * One shared line for the pair, an arrowhead per travelled direction, a marker per arrow — and, while a crossfade
     * along it runs, Unreal's active-transition highlight ({@code SGraphNodeAnimTransition::StaticGetTransitionColor},
     * {@code IsTransitionActive}) with a dot at how far it has got.
     */
    private void drawPair(GuiGraphics graphics, List<L> pair) {
        Vector2f[] line = pairLine(pair.getFirst());
        if (line == null) {
            return;
        }
        // the line dims only when every arrow on it is off: it belongs to the pair, which with one of three disabled
        // is still a way through, and the marker that is off says so itself
        boolean allDisabled = true;
        for (L link : pair) {
            allDisabled &= isLinkDisabled(link);
        }
        int lineColor = allDisabled ? DISABLED_COLOR : ARROW_COLOR;
        // the shared line stays neutral when one of its arrows is selected: the selection is one marker on it, whose
        // ring already says which
        drawLine(graphics, line[0].x, line[0].y, line[1].x, line[1].y, lineColor);
        // an arrowhead per travelled direction, so the line reads as directional on its own; line[0] is on the first
        // arrow's SOURCE box, so "forward" points at line[1]
        int forwardCount = countForward(pair);
        Vector2f dir = new Vector2f(line[1]).sub(line[0]).normalize();
        if (forwardCount > 0) {
            drawArrowHead(graphics, line[1], dir, lineColor);
        }
        if (forwardCount < pair.size()) {
            drawArrowHead(graphics, line[0], new Vector2f(dir).negate(), lineColor);
        }
        // over the neutral line, under the markers: a crossfade in flight is the line lit along its direction, with
        // a dot at how far it has got
        for (L link : pair) {
            float alpha = linkProgress(link);
            if (alpha < 0f) {
                continue;
            }
            // line[0] sits on the pair's first arrow's source; an arrow the other way runs line[1] → line[0]
            boolean forward = fromOf(link).equals(fromOf(pair.getFirst()));
            Vector2f start = forward ? line[0] : line[1];
            Vector2f end = forward ? line[1] : line[0];
            drawLine(graphics, start.x, start.y, end.x, end.y, ACTIVE_COLOR, LINE_THICKNESS * 2.5f);
            float px = start.x + (end.x - start.x) * alpha;
            float py = start.y + (end.y - start.y) * alpha;
            float radius = MARKER_RADIUS * 0.45f * getScale();
            drawCircle(graphics, viewX(px), viewY(py), radius, ACTIVE_COLOR, 0, 0);
        }
        for (Marker<L> marker : markersOf(pair)) {
            drawMarker(graphics, marker);
        }
    }

    private int countForward(List<L> pair) {
        N reference = fromOf(pair.getFirst());
        int count = 0;
        for (L link : pair) {
            if (fromOf(link).equals(reference)) {
                count++;
            }
        }
        return count;
    }

    /** A plain arrow — a state machine's entry wire: a single line with a mid arrowhead, no marker. */
    private void drawPlainArrow(GuiGraphics graphics, L link) {
        BoxHit<N> from = boxOf(fromOf(link));
        BoxHit<N> to = boxOf(toOf(link));
        if (from == null || to == null) {
            return;
        }
        Vector2f a = from.center();
        Vector2f b = to.center();
        Vector2f dir = new Vector2f(b).sub(a);
        if (dir.lengthSquared() < 1e-4f) {
            dir.set(1, 0);
        }
        dir.normalize();
        Vector2f perp = new Vector2f(-dir.y, dir.x);
        Vector2f start = rectEdgePoint(from, dir).add(new Vector2f(perp).mul(PLAIN_ARROW_OFFSET));
        Vector2f end = rectEdgePoint(to, new Vector2f(dir).negate()).add(new Vector2f(perp).mul(PLAIN_ARROW_OFFSET));
        drawLine(graphics, start.x, start.y, end.x, end.y, PLAIN_ARROW_COLOR);
        Vector2f mid = new Vector2f(start).add(end).mul(0.5f);
        drawArrowHead(graphics, mid, dir, PLAIN_ARROW_COLOR);
    }

    /** How many arrows are drawn switched off — what a test asks instead of reading pixels. */
    public int disabledLinkCount() {
        int count = 0;
        for (List<L> pair : linkPairs().values()) {
            for (L link : pair) {
                if (isLinkDisabled(link)) {
                    count++;
                }
            }
        }
        return count;
    }

    /** A "V" opening backwards from {@code tip}, pointing along {@code dir}. */
    private void drawArrowHead(GuiGraphics graphics, Vector2f tip, Vector2f dir, int color) {
        Vector2f perp = new Vector2f(-dir.y, dir.x);
        float bx = tip.x - dir.x * 8, by = tip.y - dir.y * 8;
        drawLine(graphics, tip.x, tip.y, bx + perp.x * 5, by + perp.y * 5, color);
        drawLine(graphics, tip.x, tip.y, bx - perp.x * 5, by - perp.y * 5, color);
    }

    /** The arrow's handle: a round chip carrying a small arrow that shows which way it goes — and its label beside it. */
    private void drawMarker(GuiGraphics graphics, Marker<L> marker) {
        boolean selected = idOfLink(marker.link()).equals(selectedLink);
        // an arrow that is off is greyed out, as Unreal greys a disabled transition: the switch is three groups down
        // the details panel, and the graph is where the author is looking
        boolean off = isLinkDisabled(marker.link());
        float radius = MARKER_RADIUS * getScale();
        float cx = viewX(marker.position().x);
        float cy = viewY(marker.position().y);
        if (selected) {
            drawCircle(graphics, cx, cy, radius + 2.5f * getScale(), SELECTED_COLOR, 0, 0);
        }
        drawCircle(
                graphics,
                cx,
                cy,
                radius,
                off ? DISABLED_FILL : MARKER_FILL,
                off ? DISABLED_COLOR : MARKER_BORDER,
                Math.max(1f, getScale()));
        // glyph, in world space so it scales with the canvas like everything else
        Vector2f dir = marker.direction();
        Vector2f perp = new Vector2f(-dir.y, dir.x);
        Vector2f tip = new Vector2f(marker.position()).add(dir.x * MARKER_RADIUS * 0.5f, dir.y * MARKER_RADIUS * 0.5f);
        Vector2f tail =
                new Vector2f(marker.position()).sub(dir.x * MARKER_RADIUS * 0.35f, dir.y * MARKER_RADIUS * 0.35f);
        drawLine(
                graphics,
                tip.x,
                tip.y,
                tail.x + perp.x * MARKER_RADIUS * 0.45f,
                tail.y + perp.y * MARKER_RADIUS * 0.45f,
                MARKER_GLYPH,
                GLYPH_THICKNESS);
        drawLine(
                graphics,
                tip.x,
                tip.y,
                tail.x - perp.x * MARKER_RADIUS * 0.45f,
                tail.y - perp.y * MARKER_RADIUS * 0.45f,
                MARKER_GLYPH,
                GLYPH_THICKNESS);
        String label = linkLabel(marker.link());
        if (label != null && !label.isEmpty()) {
            drawLabel(graphics, marker, label, selected ? SELECTED_COLOR : LABEL_COLOR);
        }
    }

    /** {@code text} on the far side of the marker from its line, scaling with the canvas. */
    private void drawLabel(GuiGraphics graphics, Marker<L> marker, String text, int color) {
        Font font = Minecraft.getInstance().font;
        float scale = LABEL_SCALE * getScale();
        float width = font.width(text) * scale;
        float height = font.lineHeight * scale;
        Vector2f out = marker.outward();
        float gap = (MARKER_RADIUS + 2f) * getScale();
        float cx = viewX(marker.position().x) + out.x * gap;
        float cy = viewY(marker.position().y) + out.y * gap;
        // grow away from the marker: to the right when the marker's outside faces right, upwards when it faces up
        float x = out.x >= 0 ? cx : cx - width;
        float y = Math.abs(out.y) < 0.3f ? cy - height / 2f : out.y > 0 ? cy : cy - height;
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(scale, scale, 1f);
        // the marker textures leave their colour in the shader: untinted, or the text comes out grey
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        // shadowed, as the boxes' titles are: it sits on the dark grid, not on a plate
        graphics.drawString(font, text, 0, 0, color, true);
        pose.popPose();
    }

    private void drawCircle(
            GuiGraphics graphics, float centerX, float centerY, float radius, int fill, int border, float stroke) {
        markerTexture.rotate(0f);
        markerTexture.setColor(fill).setBorderColor(border).setStroke(stroke).setRadius(radius);
        markerTexture.draw(graphics, 0, 0, centerX - radius, centerY - radius, radius * 2, radius * 2, 0);
    }

    private void drawLine(GuiGraphics graphics, float worldX1, float worldY1, float worldX2, float worldY2, int color) {
        drawLine(graphics, worldX1, worldY1, worldX2, worldY2, color, LINE_THICKNESS);
    }

    /**
     * One stroke, drawn as a rotated rounded rect: an SDF capsule rather than a quad strip, which is hard-edged and
     * stair-stepped on the diagonals a graph like this is made of. The signed-distance shader anti-aliases the edge and
     * rounds the caps, so strokes join cleanly and arrowheads do not look like two glued rectangles.
     */
    private void drawLine(
            GuiGraphics graphics,
            float worldX1,
            float worldY1,
            float worldX2,
            float worldY2,
            int color,
            float worldThickness) {
        float x1 = viewX(worldX1), y1 = viewY(worldY1);
        float x2 = viewX(worldX2), y2 = viewY(worldY2);
        float dx = x2 - x1, dy = y2 - y1;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        float thickness = Math.max(1f, worldThickness * getScale());
        if (length < 1e-3f) {
            return;
        }
        // the capsule is drawn axis-aligned around the midpoint and rotated into place (Transform2D pivots on the
        // centre), with the corner radius at half the thickness = round caps
        markerTexture.rotate((float) Math.toDegrees(Math.atan2(dy, dx)));
        markerTexture.setColor(color).setStroke(0f).setRadius(thickness / 2f);
        markerTexture.draw(
                graphics, 0, 0, (x1 + x2) / 2f - length / 2f, (y1 + y2) / 2f - thickness / 2f, length, thickness, 0);
        markerTexture.rotate(0f);
    }

    // ---- for the screenshot tests: honest screen points, through the same projection as the markers ----

    /** The element of the first box that is not the entry, or null. */
    @Nullable
    public BoxElement<N> firstBox() {
        for (BoxHit<N> box : boxHits()) {
            if (!box.entry()) {
                return boxes.get(idOf(box.node()));
            }
        }
        return null;
    }

    /** The element of the box for {@code node}, or null. */
    @Nullable
    public BoxElement<N> boxFor(N node) {
        return boxes.get(idOf(node));
    }

    /** A point on the first box's outer frame band — where dragging pulls an arrow. */
    @Nullable
    public Vector2f frameZonePoint() {
        for (BoxHit<N> box : boxHits()) {
            if (!box.entry()) {
                return framePointOf(box.node());
            }
        }
        return null;
    }

    /** A point on {@code node}'s frame band, in screen coordinates — its middle, not its edge: it is a few pixels wide. */
    @Nullable
    public Vector2f framePointOf(N node) {
        BoxHit<N> box = boxOf(node);
        return box == null
                ? null
                : new Vector2f(viewX(box.x() + BoxElement.FRAME_INSET / 2f), viewY(box.y() + box.h() / 2f));
    }

    /** A point inside the first box's body — where dragging moves the box. */
    @Nullable
    public Vector2f bodyZonePoint() {
        for (BoxHit<N> box : boxHits()) {
            if (!box.entry()) {
                return bodyPointOf(box.node());
            }
        }
        return null;
    }

    /** The centre of {@code node}'s box, in screen coordinates, or null. */
    @Nullable
    public Vector2f bodyPointOf(N node) {
        BoxHit<N> box = boxOf(node);
        if (box == null) {
            return null;
        }
        Vector2f centre = box.center();
        return new Vector2f(viewX(centre.x), viewY(centre.y));
    }

    /** Every box's screen rectangle, the entry's included, as {@code {left, top, right, bottom}}. */
    public List<float[]> boxScreenBounds() {
        List<float[]> bounds = new ArrayList<>();
        for (BoxHit<N> box : boxHits()) {
            bounds.add(
                    new float[] {viewX(box.x()), viewY(box.y()), viewX(box.x() + box.w()), viewY(box.y() + box.h())});
        }
        return bounds;
    }

    /**
     * Marker centres in screen coordinates, in draw order — so a test can click a marker for real (the markers are drawn,
     * not laid out, so they have no element a test could target).
     */
    public List<Vector2f> markerScreenPositions() {
        List<Vector2f> positions = new ArrayList<>();
        for (List<L> pair : linkPairs().values()) {
            for (Marker<L> marker : markersOf(pair)) {
                positions.add(new Vector2f(viewX(marker.position().x), viewY(marker.position().y)));
            }
        }
        return positions;
    }

    /** The screen centre of {@code link}'s marker, or null when it has none. */
    @Nullable
    public Vector2f markerScreenPosition(L link) {
        UUID id = idOfLink(link);
        for (List<L> pair : linkPairs().values()) {
            for (Marker<L> marker : markersOf(pair)) {
                if (idOfLink(marker.link()).equals(id)) {
                    return new Vector2f(viewX(marker.position().x), viewY(marker.position().y));
                }
            }
        }
        return null;
    }
}
