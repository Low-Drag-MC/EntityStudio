package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.lowdraglib2.client.shader.LDLibRenderTypes;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.WireElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector2f;

/**
 * A pose wire that shows what is flowing through it while the blueprint's preview runs — Unreal's
 * Animation Blueprint debugging, where an active pose link thickens and carries travelling
 * highlights and a dead one stays a thin line.
 *
 * <p>Everything is derived from one number: the update weight of the node feeding the wire, read
 * live from the preview instance through {@link AnimGraphDebug}. The stock wire underneath is left
 * alone (colours, selection, hover and hit-testing all stay upstream behaviour) — this only paints
 * on top of it, so a graph with no preview looks exactly like it did before.
 */
public class AnimWireElement extends WireElement {

    /** Bubble spacing along the wire, in local units. */
    private static final float BUBBLE_SPACING = 34f;

    private static final float BUBBLE_MAX_RADIUS = 3.4f;
    /** Local units per second the bubbles travel at full weight. */
    private static final float BUBBLE_SPEED = 44f;

    private static final int GLOW_COLOR = 0x00FFFFFF;
    private static final int BUBBLE_COLOR = 0xFFFFFFFF;
    /** Flow colours while the wire is selected — the stock selection colour, kept legible. */
    private static final int SELECTED_GLOW_COLOR = ColorPattern.BLUE.color & 0x00FFFFFF;

    private static final int SELECTED_BUBBLE_COLOR = 0xFFBFD8FF;

    private final SDFRectTexture bubble = new SDFRectTexture();
    /** Advanced by real time, but only while the preview is actually playing. */
    private float phase;

    private long lastPhaseNanos;

    public AnimWireElement(WireModel wireModel) {
        super(wireModel);
        addClass("es-anim-wire");
    }

    @Override
    public void drawBackgroundAdditional(@NotNull GUIContext guiContext) {
        super.drawBackgroundAdditional(guiContext);
        if (drawPoints.isEmpty() || !isPoseWire()) {
            return;
        }
        float weight = liveWeight();
        advancePhase(weight);
        if (weight < AnimGraphDebug.ACTIVE_EPS) {
            return;
        }
        // A white overlay on a selected wire buries the blue the framework painted underneath, and
        // the wire you just clicked becomes the one you can no longer pick out. So the flow takes
        // the selection's colour instead of covering it — a selected wire still reads as selected,
        // it just also flows.
        boolean selected = isSelected() || isUnderRegionSelection();
        int glow = selected ? SELECTED_GLOW_COLOR : GLOW_COLOR;
        // the wire "lights up": a translucent overlay whose width tracks the weight, so a 30% blend
        // reads as a faint thickening and a full-weight link as a bright cable
        int alpha = (int) (40 + 150 * Math.min(1f, weight));
        DrawerHelper.drawTexLines(
                guiContext.graphics,
                LDLibRenderTypes.graphWire(),
                drawPoints,
                glow | (alpha << 24),
                glow | (alpha << 24),
                7f * (1f + 0.55f * Math.min(1f, weight)));
        drawBubbles(guiContext, weight, selected);
    }

    /** Only pose links carry weight; value wires keep the stock look (no per-pin value record yet). */
    private boolean isPoseWire() {
        var fromPort = getModel().getFromPort();
        return fromPort != null && AnimTypeHandles.POSE_LOCAL.equals(fromPort.getDataTypeHandle());
    }

    private float liveWeight() {
        AnimGraphInstance instance = AnimGraphDebug.instanceOf(this);
        var fromPort = getModel().getFromPort();
        var node = fromPort == null ? null : fromPort.getNodeModel();
        return node == null ? 0f : AnimGraphDebug.weightOf(instance, node.getUid());
    }

    /**
     * Wall-clock phase advance. Frozen while the preview is paused: bubbles that keep marching on a
     * stopped preview claim motion that isn't happening.
     */
    private void advancePhase(float weight) {
        long now = System.nanoTime();
        long previous = lastPhaseNanos;
        lastPhaseNanos = now;
        if (previous == 0 || !AnimGraphDebug.isPlaying(this)) {
            return;
        }
        float dt = Math.min(0.1f, (now - previous) / 1_000_000_000f);
        phase = (phase + dt * BUBBLE_SPEED * (0.35f + 0.65f * Math.min(1f, weight))) % BUBBLE_SPACING;
    }

    /** Walks the polyline by arc length and drops a dot every {@link #BUBBLE_SPACING} units. */
    private void drawBubbles(GUIContext guiContext, float weight, boolean selected) {
        List<Vector2f> path = drawPoints;
        float radius = BUBBLE_MAX_RADIUS * (0.45f + 0.55f * Math.min(1f, weight));
        bubble.setColor(selected ? SELECTED_BUBBLE_COLOR : BUBBLE_COLOR).setRadius(radius);
        for (Vector2f point : bubblePoints(path)) {
            bubble.draw(guiContext.graphics, 0, 0, point.x - radius, point.y - radius, radius * 2, radius * 2, 0);
        }
    }

    private List<Vector2f> bubblePoints(List<Vector2f> path) {
        List<Vector2f> points = new ArrayList<>();
        float travelled = 0f;
        float next = phase;
        for (int i = 1; i < path.size(); i++) {
            Vector2f a = path.get(i - 1);
            Vector2f b = path.get(i);
            float length = a.distance(b);
            if (length <= 1e-4f) {
                continue;
            }
            while (next <= travelled + length) {
                float t = (next - travelled) / length;
                points.add(new Vector2f(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t));
                next += BUBBLE_SPACING;
            }
            travelled += length;
        }
        return points;
    }
}
