package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.client.notify.PreviewPhotonFx;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.prefab.PrefabSceneAdapter;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What this viewport is drawing and what it costs</b> — Persona's Mesh Info, in the top-left
 * corner of a preview scene: the client's frame rate, the milliseconds the preview's own animation
 * spends on the CPU, the triangles and vertices being drawn, the rig's bones, and the particles in
 * the air.
 *
 * <p>The drawing only. What the lines say, and the counting behind them, is {@link PreviewStats} —
 * a class with no {@code UIElement} in it, and therefore one a headless test can load.
 *
 * <p>Not hit-tested and drawn over the scene: a readout, never a control.
 */
public final class PreviewStatsOverlay extends UIElement {

    private static final int TEXT_COLOR = 0xFFE6E6E6;
    private static final int DIM_COLOR = 0xFF9A9A9A;
    private static final int BACKGROUND = 0x99000000;
    private static final float SCALE = 0.7f;
    private static final float LINE = 8f;
    private static final float PADDING = 3f;
    /**
     * The box the plate is drawn inside — four lines of the widest reading, plus room to be pushed
     * clear of the gizmo bar ({@link #leftEdge()}). The plate itself measures its own text; this
     * only has to contain it, and the element draws nothing of its own and takes no clicks.
     */
    private static final int WIDTH = 144;

    private static final int HEIGHT = 40;

    private final PreviewStats.Source source;
    private final BooleanSupplier shown;
    /** Something inside the scene's left edge to start clear of — the gizmo bar. See {@link #attachTo}. */
    @Nullable
    private UIElement clearOf;

    public PreviewStatsOverlay(PreviewStats.Source source, BooleanSupplier shown) {
        this.source = source;
        this.shown = shown;
        addClass("es-preview-stats");
        layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.left(2);
            l.top(2);
            l.width(WIDTH);
            l.height(HEIGHT);
        });
        setAllowHitTest(false);
    }

    /**
     * Puts the readout on a viewport, top-left, shown while {@code shown} says so.
     *
     * <p>Top-left because {@link ViewAxes} has the bottom-left of every one of these viewports, and
     * because that is the corner Unreal puts its own statistics in.
     *
     * <p>⚠️ Takes the whole {@link SceneEditor} rather than its scene, for the <b>gizmo bar</b>: it
     * is a vertical strip of buttons drawn inside the scene's own left edge, so a readout that
     * simply started at the left had its first four characters behind those icons — "58 fps" read
     * "fps". The clip editor has the bar (it poses bones); the montage and skeleton viewports switch
     * the gizmo off and do not, so the readout follows the bar rather than budgeting for it.
     */
    public static PreviewStatsOverlay attachTo(
            SceneEditor sceneEditor, PreviewStats.Source source, BooleanSupplier shown) {
        PreviewStatsOverlay overlay = new PreviewStatsOverlay(source, shown);
        overlay.setId("es_preview_stats");
        overlay.clearOf = sceneEditor.gizmoBar;
        sceneEditor.scene.addChild(overlay);
        return overlay;
    }

    /**
     * The View-menu entry that switches this on, for every viewport that has one.
     *
     * <p>Straight onto {@link EditorPrefs}, with no editor state in between: unlike the other view
     * options there is nothing per-document about it — a preview either says what it costs or it does
     * not, and a Persona user expects the answer to be the same in the next window they open.
     */
    public static PreviewOptionsMenu.Option option() {
        return new PreviewOptionsMenu.Option(
                "es.preview.stats",
                () -> EditorPrefs.flag(EditorPrefs.SHOW_STATS, SHOWN_BY_DEFAULT),
                on -> EditorPrefs.setFlag(EditorPrefs.SHOW_STATS, on));
    }

    /** On until an author turns it off, as the other view options are. */
    private static final boolean SHOWN_BY_DEFAULT = true;

    /** Whether the option is on — what an owner hands {@link #attachTo} as its {@code shown}. */
    public static boolean isShown() {
        return EditorPrefs.flag(EditorPrefs.SHOW_STATS, SHOWN_BY_DEFAULT);
    }

    /**
     * The usual source: the adapter that drives the tree, the tree itself, its rig and its particle
     * scene — every preview viewport here has all four, and this spares each of them an anonymous
     * class saying the same thing.
     *
     * <p>Every part is asked for again on each frame rather than captured: a preview rebuilds its
     * whole tree whenever the author picks another model, and a readout holding the previous one
     * would quietly describe a body that is no longer on screen.
     */
    public static PreviewStats.Source of(
            @Nullable PrefabSceneAdapter adapter,
            Supplier<@Nullable ESObject> root,
            Supplier<@Nullable Skeleton> rig,
            Supplier<@Nullable PreviewPhotonFx> effects) {
        return of(
                adapter,
                root,
                () -> {
                    Skeleton skeleton = rig.get();
                    return skeleton == null ? 0 : skeleton.jointCount();
                },
                effects);
    }

    /** As above, for a viewport with no single previewed rig: its bones counted however it likes. */
    public static PreviewStats.Source of(
            @Nullable PrefabSceneAdapter adapter,
            Supplier<@Nullable ESObject> root,
            IntSupplier bones,
            Supplier<@Nullable PreviewPhotonFx> effects) {
        return new PreviewStats.Source() {
            @Override
            public float animationMillis() {
                return adapter == null ? -1f : adapter.animationMillis();
            }

            @Override
            public PreviewStats.Counts counts() {
                return PreviewStats.of(root.get()).withBones(bones.getAsInt());
            }

            @Override
            public int particles() {
                PreviewPhotonFx scene = effects.get();
                return scene == null ? -1 : scene.liveParticles();
            }
        };
    }

    @Override
    public void drawBackgroundAdditional(GUIContext context) {
        super.drawBackgroundAdditional(context);
        if (!shown.getAsBoolean()) {
            return;
        }
        List<String> lines = lines();
        float left = leftEdge();
        float y = getPositionY() + PADDING;
        DrawerHelper.drawSolidRect(
                context.graphics, left, getPositionY(), width(lines), PADDING * 2 + LINE * lines.size(), BACKGROUND);
        for (int i = 0; i < lines.size(); i++) {
            DrawerHelper.drawText(
                    context.graphics,
                    lines.get(i),
                    left + PADDING,
                    y + i * LINE,
                    SCALE,
                    i == 0 ? TEXT_COLOR : DIM_COLOR,
                    false);
        }
    }

    /** Where the plate starts: this element's own left edge, or clear of the gizmo bar if it is up. */
    private float leftEdge() {
        float left = getPositionX();
        if (clearOf == null || !clearOf.isDisplayed()) {
            return left;
        }
        float barRight = clearOf.getPositionX() + clearOf.getSizeWidth();
        return barRight > left ? barRight + PADDING : left;
    }

    /**
     * The panel's backing plate, sized to the text rather than to a guess.
     *
     * <p>Counts change width as they grow — "0 tris" and "1.20M tris" are not the same string — and
     * a fixed plate is either too wide for the small case or too narrow for the big one, which is
     * the case an author turns this on for.
     */
    private float width(List<String> lines) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.font == null) {
            return getSizeWidth();
        }
        float widest = 0f;
        for (String line : lines) {
            widest = Math.max(widest, minecraft.font.width(line) * SCALE);
        }
        return widest + PADDING * 2;
    }

    /** The readout, as text — what this element draws, and what a UI test reads back off it. */
    public List<String> lines() {
        Minecraft minecraft = Minecraft.getInstance();
        return PreviewStats.lines(minecraft == null ? 0 : minecraft.getFps(), source);
    }
}
