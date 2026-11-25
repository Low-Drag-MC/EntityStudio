package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import it.unimi.dsi.fastutil.ints.IntLinkedOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What the cloth editor's panes agree on that is not the cloth: painting or simulating, what is painted (a layer, or the
 * skin blend), the tool and its settings for this tab, the gradient's points and what they were picked on, the preview's
 * wind and gravity, and the last thing the status bar was told. Panes talk through this, as the physics asset editor's
 * do through its state.
 */
public final class ClothEditorState {

    public enum Mode {
        /** The simulation off, the values drawn on the cloth, the brush in the viewport */
        PAINT,
        /** The cloth running as it does in the game */
        SIMULATE
    }

    public enum Tool {
        PAINT,
        SMOOTH,
        FILL,
        GRADIENT
    }

    /** How long a message stays in the status bar, milliseconds */
    private static final long MESSAGE_MILLIS = 6000;

    /**
     * {@link #layerIndex()} while the skin blend is what is painted: the Layers pane's fixed entry, not a layer — one
     * value a vertex of the cloth part, no use, no Low/High (doc 72 §4.6)
     */
    public static final int SKIN_BLEND = -2;

    private static final Object SKIN_BLEND_TARGET = new Object();

    public final ClothDocument document;
    /** False for a cloth nothing may be written to — a built-in, or one registered in Java */
    public final boolean writable;

    private Mode mode;
    private int layer;
    private Tool tool = Tool.PAINT;
    /** What the brush and the fill paint, and Fill All sets */
    private float value = 1;
    /** The fill spreads to points within this much of the one clicked */
    private float threshold = 0.05f;

    private float gradientLow = 0, gradientHigh = 1;
    private float multiplyBy = 0.5f;
    private final IntLinkedOpenHashSet gradientLows = new IntLinkedOpenHashSet();
    private final IntLinkedOpenHashSet gradientHighs = new IntLinkedOpenHashSet();
    /** What the gradient's points were picked on ({@link #gradientOn}) */
    @Nullable
    private Object gradientTarget, gradientMesh;
    /** The value range coloured, when it is not worked out from the layer */
    private float viewMin = 0, viewMax = 1;

    // ---- the preview ----
    /** Blocks per second; 0 is still air */
    private float windSpeed;
    /** Degrees about the vertical, 0 blowing towards +Z */
    private float windYaw;

    private float gravityScale = 1;
    private boolean pauseWithAnimation;
    private ClothViewOptions.Sections sections = ClothViewOptions.Sections.ALL;

    @Nullable
    private Component message;

    private long messageAt;
    private boolean messageWarning;

    private final List<Runnable> listeners = new ArrayList<>();
    private final List<Runnable> reloadListeners = new ArrayList<>();

    public ClothEditorState(ClothDocument document, boolean writable) {
        this.document = document;
        this.writable = writable;
        ClothAsset asset = document.asset();
        ClothMask distance = asset.enabledMask(ClothTarget.MAX_DISTANCE);
        layer = distance == null ? 0 : asset.masks.indexOf(distance);
        // a cloth that cannot move yet opens to be painted; one that can, to be looked at
        mode = writable && allPinned(asset) ? Mode.PAINT : Mode.SIMULATE;
    }

    public ClothAsset asset() {
        return document.asset();
    }

    /** Whether no point may move: no Max Distance layer, or one of zeros with Low at 0. */
    public static boolean allPinned(ClothAsset asset) {
        if (asset.config.maxDistance.low > 0) {
            return false;
        }
        ClothMask distance = asset.enabledMask(ClothTarget.MAX_DISTANCE);
        if (distance == null || !(asset.config.maxDistance.high > 0)) {
            return true;
        }
        for (float v : distance.values) {
            if (v > 0) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ listeners

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    public void notifyChanged() {
        for (Runnable listener : listeners) {
            listener.run();
        }
    }

    /** The cloth was put back wholesale — an undo — so panes built out of rows are built again. */
    public void addReloadListener(Runnable listener) {
        reloadListeners.add(listener);
    }

    public void notifyReloaded() {
        clampLayer();
        // the points picked may be other points now, or none: an undo, a Remap, another part
        clearGradient();
        for (Runnable listener : reloadListeners) {
            listener.run();
        }
        notifyChanged();
    }

    // ------------------------------------------------------------------ mode

    public Mode mode() {
        return mode;
    }

    public void setMode(Mode mode) {
        if (this.mode != mode) {
            this.mode = mode;
            notifyChanged();
        }
    }

    public boolean painting() {
        return mode == Mode.PAINT;
    }

    // ------------------------------------------------------------------ the layer being painted

    /** The layer the tools paint, or null for none: a cloth with no layers, or the skin blend selected. */
    @Nullable
    public ClothMask layer() {
        List<ClothMask> masks = asset().masks;
        return layer >= 0 && layer < masks.size() ? masks.get(layer) : null;
    }

    /** The selected layer's place in the cloth's list, or {@link #SKIN_BLEND}. */
    public int layerIndex() {
        return layer;
    }

    public void selectLayer(int index) {
        if (layer != index) {
            layer = index;
            clearGradient();
            notifyChanged();
        }
    }

    /** The skin blend to paint: the Layers pane's fixed entry. */
    public void selectSkinBlend() {
        selectLayer(SKIN_BLEND);
    }

    public boolean paintingSkinBlend() {
        return layer == SKIN_BLEND;
    }

    /** Whether there is something to paint: a layer, or the skin blend. */
    public boolean hasPaintTarget() {
        return paintingSkinBlend() || layer() != null;
    }

    /** What is painted, as the gradient's points belong to it: the layer itself, or a token for the skin blend. */
    public Object paintTarget() {
        return paintingSkinBlend() ? SKIN_BLEND_TARGET : layer();
    }

    private void clampLayer() {
        if (layer == SKIN_BLEND) {
            return;
        }
        int count = asset().masks.size();
        if (layer >= count) {
            layer = count - 1;
        }
        if (layer < 0 && count > 0) {
            layer = 0;
        }
    }

    // ------------------------------------------------------------------ the tool

    public Tool tool() {
        return tool;
    }

    public void setTool(Tool tool) {
        if (this.tool != tool) {
            this.tool = tool;
            clearGradient();
            notifyChanged();
        }
    }

    public float value() {
        return value;
    }

    public void setValue(float value) {
        this.value = Math.clamp(value, 0f, 1f);
    }

    public float threshold() {
        return threshold;
    }

    public void setThreshold(float threshold) {
        this.threshold = Math.clamp(threshold, 0f, 1f);
    }

    public float gradientLow() {
        return gradientLow;
    }

    public void setGradientLow(float low) {
        gradientLow = Math.clamp(low, 0f, 1f);
    }

    public float gradientHigh() {
        return gradientHigh;
    }

    public void setGradientHigh(float high) {
        gradientHigh = Math.clamp(high, 0f, 1f);
    }

    public float multiplyBy() {
        return multiplyBy;
    }

    public void setMultiplyBy(float factor) {
        multiplyBy = Math.max(0, factor);
    }

    public IntLinkedOpenHashSet gradientLows() {
        return gradientLows;
    }

    public IntLinkedOpenHashSet gradientHighs() {
        return gradientHighs;
    }

    /**
     * The gradient's points are about to be used on {@code target} (a layer, or {@link #paintTarget}'s token) over the
     * part {@code mesh} was made of: picked on anything else — another layer at the selected place since a delete, the
     * part made again — they are point numbers of something else, and go.
     */
    public void gradientOn(@Nullable Object target, @Nullable Object mesh) {
        if (target != gradientTarget || mesh != gradientMesh) {
            clearGradient();
            gradientTarget = target;
            gradientMesh = mesh;
        }
    }

    public void clearGradient() {
        gradientLows.clear();
        gradientHighs.clear();
    }

    public float viewMin() {
        return viewMin;
    }

    public float viewMax() {
        return viewMax;
    }

    public void setViewRange(float min, float max) {
        viewMin = Math.clamp(min, 0f, 1f);
        viewMax = Math.clamp(max, 0f, 1f);
    }

    // ------------------------------------------------------------------ the preview

    public float windSpeed() {
        return windSpeed;
    }

    public void setWindSpeed(float speed) {
        windSpeed = Math.clamp(speed, 0f, 40f);
    }

    public float windYaw() {
        return windYaw;
    }

    public void setWindYaw(float degrees) {
        windYaw = degrees;
    }

    /** The preview's wind as a velocity, level axes. */
    public Vector3f wind(Vector3f out) {
        double yaw = Math.toRadians(windYaw);
        return out.set((float) Math.sin(yaw) * windSpeed, 0, (float) Math.cos(yaw) * windSpeed);
    }

    public float gravityScale() {
        return gravityScale;
    }

    public void setGravityScale(float scale) {
        gravityScale = Math.clamp(scale, 0f, 4f);
    }

    public boolean pauseWithAnimation() {
        return pauseWithAnimation;
    }

    public void setPauseWithAnimation(boolean on) {
        pauseWithAnimation = on;
    }

    public ClothViewOptions.Sections sections() {
        return sections;
    }

    public void setSections(ClothViewOptions.Sections sections) {
        this.sections = sections;
    }

    // ------------------------------------------------------------------ the status bar

    /** Says something in the status bar for a few seconds: what an action did that the author did not ask for. */
    public void tell(Component text, boolean warning) {
        message = text;
        messageWarning = warning;
        messageAt = System.currentTimeMillis();
    }

    @Nullable
    public Component message() {
        return message != null && System.currentTimeMillis() - messageAt < MESSAGE_MILLIS ? message : null;
    }

    public boolean messageIsWarning() {
        return messageWarning;
    }
}
