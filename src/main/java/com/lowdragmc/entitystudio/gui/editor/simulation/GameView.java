package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameGizmo;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.client.simulation.GameViewInput;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESEditorActions;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.editor.keymap.KeyChord;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.browser.AssetBrowser;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.io.File;

/**
 * The editor's Game view (doc 63 §11): the game, live, beside the Scene — watched, played when clicked into, or, with
 * Select on, clicked to pick what to inspect in the Runtime pane. Its bar carries what Play starts, Pause, and the
 * simulation's switches; the Scene's carries Play alone.
 */
public final class GameView extends View {

    public static final String ID = "es_game_view";
    private static final int SIZE = PlayButton.SIZE;
    /** Two seconds for a dropped body to arrive and be listed. */
    private static final int SELECT_PLACED_TICKS = 40;
    /** What a drag of a gizmo handle carries. */
    private static final Object GIZMO_DRAG = new Object();

    private static final IGuiTexture FRAME = (graphics, mouseX, mouseY, x, y, width, height, partialTicks) -> {
        int texture = GameFrame.texture();
        if (texture < 0) {
            return;
        }
        // ⚠️ drawn at once while the UI's drawing waits in a batch: the view's background would be drawn over it
        graphics.flush();
        var pose = graphics.pose().last().pose();
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, texture);
        buffer.addVertex(pose, x + width, y + height, 0).setUv(1, 0);
        buffer.addVertex(pose, x + width, y, 0).setUv(1, 1);
        buffer.addVertex(pose, x, y, 0).setUv(0, 1);
        buffer.addVertex(pose, x, y + height, 0).setUv(0, 0);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    };

    private final ESEditor editor;
    private final Label status = new Label();
    private final Toggle select;
    private final UIElement frame;
    private final Button pause;
    private final Button resume;
    private final Button step;
    private final GameGizmo gizmo = new GameGizmo();
    /** {@code u, v} of the picture, from its top left. */
    private double pointerU = -1;
    private double pointerV = -1;
    /** What the input is handed to when the picture is clicked into. */
    private final GameViewInput.Owner owner = new GameViewInput.Owner() {
        @Override
        public boolean shortcut(KeyChord chord) {
            return GameView.this.shortcut(chord);
        }

        /** ⚠️ The view in front of its pane, and the editor on screen: a tab behind another hides the view, not the frame. */
        @Override
        public boolean takesInputBack() {
            if (!SimulationState.active() || select.isOn() || !editor.isOnScreen() || editor.getWindow() == null
                    || editor.getWindow().isInOsWindow()) {
                return false;
            }
            for (UIElement at = frame; at != null && at != editor; at = at.getParent()) {
                if (!at.isDisplayed()) {
                    return false;
                }
            }
            return true;
        }
    };
    /** The body a drop put down, until it is selected or given up on. */
    private int placing = -1;
    private int placingTicks;
    private int shownFor = -1;
    private boolean shownCaptured;
    private boolean shownSelecting;
    private boolean shownPaused;
    @Nullable
    private KeyChord shownRelease;

    public GameView(ESEditor editor) {
        super("entitystudio.view.game", ESIcons.TRANSPORT_PLAY);
        this.editor = editor;
        setId(ID);
        // the frame and its input are the game window's
        setFloatable(false);
        layout(l -> l.flexDirection(FlexDirection.COLUMN));

        Button fullscreen = button("es_game_fullscreen", Icons.WINDOW_MAXIMIZE, "entitystudio.simulation.fullscreen.tips",
                ESEditorActions.SIMULATION_FULLSCREEN);
        fullscreen.setOnClick(e -> ClientSimulation.playFullscreen(editor));
        // sized as LDLib2's own icon toggles are: the theme's height for a bar's buttons would make its button wider
        // than itself, over what comes next
        select = (Toggle) new Toggle()
                .setText("")
                .setOn(false, false)
                .toggleButton(button -> button.layout(l -> {
                    l.widthPercent(100);
                    l.heightPercent(100);
                }))
                .layout(l -> {
                    l.paddingAll(0);
                    l.width(SIZE);
                    l.height(SIZE);
                })
                .moveInlineAsDefault();
        select.toggleLabel.setDisplay(false);
        // ⚠️ after: its icon is what it is, not the theme's tick
        select.toggleStyle(style -> {
            style.unmarkTexture(Icons.CURSOR.copy().setColor(ColorPattern.GRAY.color));
            style.markTexture(Icons.CURSOR.copy());
        });
        select.setId("es_game_select");
        ShortcutTips.keep(select, editor, "entitystudio.simulation.select.tips", ESEditorActions.SIMULATION_SELECT);

        // Unreal's Pause, then Resume and Frame Skip while paused (doc 63 §11.10): beside Stop, which keeps the middle
        pause = button("es_game_pause", ESIcons.TRANSPORT_PAUSE, "entitystudio.simulation.pause.tips",
                ESEditorActions.SIMULATION_PAUSE);
        pause.setOnClick(e -> ClientSimulation.togglePause());
        resume = PlayButton.resume(editor, "es_game_resume");
        step = button("es_game_step", ESIcons.TRANSPORT_STEP_FORWARD, "entitystudio.simulation.step.tips",
                ESEditorActions.SIMULATION_STEP);
        step.setOnClick(e -> ClientSimulation.requestStep());
        pause.setDisplay(false);
        resume.setDisplay(false);
        step.setDisplay(false);
        UIElement space = new UIElement();
        space.layout(l -> l.flexGrow(1));

        // what Play starts on the left, Play itself in the middle where the Scene has it, the switches on the right
        UIElement left = side(new SimulationControls(editor));
        left.setId(ID + "_left");
        UIElement bar = bar(left, PlayButton.create(editor, "es_game_play"),
                side(pause, resume, step, space, select, fullscreen));

        frame = new UIElement() {
            @Override
            public void drawBackgroundAdditional(GUIContext context) {
                GameFrame.request();
                float[] picture = picture();
                if (picture != null) {
                    context.drawTexture(FRAME, picture[0], picture[1], picture[2], picture[3]);
                    if (gizmo.isDragging() && !draggingHandle()) {
                        gizmo.release();
                        sendMove();
                    }
                    // ⚠️ while dragging, the drag events' pointer: the context's is in whole pixels, and following both
                    // jittered between them — far along a floor, a third of a block a pixel
                    if (!gizmo.isDragging()) {
                        pointer(picture, context.mouseX, context.mouseY);
                    }
                    gizmo.frame(gizmoTarget(), pointerU, pointerV, 0);
                }
            }
        };
        frame.setId(ID + "_frame");
        frame.setFocusable(true);
        frame.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        }).style(style -> style.backgroundTexture(Sprites.RECT_SOLID)).moveInlineAsDefault()
                .addClass("__ui-editor-view_canvas__");
        // clicked into, it plays the game (GameViewInput); these carry the input handed to the screen directly
        frame.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            Entity selected = gizmoTarget();
            float[] picture = picture();
            if (gizmo.isDragging()) {
                // another button mid-drag picks nothing
                e.stopPropagation();
            } else if (GameViewInput.button(e.button, true)) {
                e.stopPropagation();
            } else if (selected != null && picture != null && e.button == 0
                    && pointer(picture, e.x, e.y) && gizmo.press(pointerU, pointerV)) {
                frame.startDrag(GIZMO_DRAG, null);
                e.stopPropagation();
            } else if (select.isOn()) {
                pick(e.x, e.y);
                e.stopPropagation();
            } else if (SimulationState.active() && editor.getWindow() != null && !editor.getWindow().isInOsWindow()) {
                GameViewInput.capture(frame, owner);
                e.stopPropagation();
            }
        });
        frame.addEventListener(UIEvents.MOUSE_UP, e -> {
            if (GameViewInput.button(e.button, false)) {
                e.stopPropagation();
            }
        });
        frame.addEventListener(UIEvents.MOUSE_WHEEL, e -> {
            if (GameViewInput.scroll(e.deltaY)) {
                e.stopPropagation();
            }
        });
        frame.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (GameViewInput.key(e.keyCode, e.scanCode, e.modifiers, true)) {
                e.stopPropagation();
            }
        });
        frame.addEventListener(UIEvents.KEY_UP, e -> {
            if (GameViewInput.key(e.keyCode, e.scanCode, e.modifiers, false)) {
                e.stopPropagation();
            }
        });
        frame.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            float[] picture = picture();
            if (e.dragHandler != null && e.dragHandler.getDraggingObject() == GIZMO_DRAG && picture != null) {
                pointer(picture, e.x, e.y);
                gizmo.frame(gizmoTarget(), pointerU, pointerV, 0);
            }
        });
        frame.addEventListener(UIEvents.DRAG_END, e -> {
            if (e.dragHandler != null && e.dragHandler.getDraggingObject() == GIZMO_DRAG) {
                gizmo.release();
                sendMove();
            }
        });
        // a prefab dragged in from the Resources panel, put down where it is dropped — in the sandbox alone
        frame.addEventListener(UIEvents.DRAG_PERFORM, e -> {
            if (!SimulationState.active()
                    || !(e.dragHandler.getDraggingObject() instanceof AssetBrowser.DraggedAssets assets)) {
                return;
            }
            float[] picture = picture();
            Vec3 at = picture == null ? null
                    : GameSelection.dropAt((e.x - picture[0]) / picture[2], (e.y - picture[1]) / picture[3]);
            if (at == null) {
                return;
            }
            for (File file : assets.files()) {
                ResourceLocation prefab = PrefabLoader.idFor(file);
                if (prefab != null) {
                    ClientSimulation.requestPlace(prefab, at);
                }
            }
        });

        status.setId(ID + "_status");
        status.textStyle(style -> style.textAlignVertical(Vertical.CENTER)).layout(l -> {
            l.height(SIZE);
            l.flex(1);
        }).moveInlineAsDefault();
        addChildren(bar, frame, bar(status));
        addEventListener(UIEvents.TICK, e -> {
            refresh();
            selectPlaced();
            sendMove();
        });
    }

    private static UIElement bar(UIElement... children) {
        UIElement bar = new UIElement();
        bar.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.widthPercent(100);
            l.height(16);
            l.paddingAll(1);
            l.gapAll(2);
        }).style(style -> style.backgroundTexture(Sprites.RECT_SOLID)).moveInlineAsDefault()
                .addClass("__ui-editor-view_header__");
        bar.setOverflowVisible(false);
        bar.addChildren(children);
        return bar;
    }

    /** A bar's side: both take the same share of what the middle leaves, so the middle is the bar's middle. */
    private static UIElement side(UIElement... children) {
        UIElement side = new UIElement();
        side.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.flexGrow(1);
            l.flexShrink(1);
            l.flexBasis(0);
            l.minWidth(0);
            l.gapAll(2);
        });
        side.setOverflowVisible(false);
        side.addChildren(children);
        return side;
    }

    private Button button(String id, IGuiTexture icon, String tips, ResourceLocation action) {
        Button button = new Button();
        button.noText().addPreIcon(icon).layout(l -> {
            l.width(SIZE);
            l.height(SIZE);
            l.paddingAll(1);
        });
        button.addClass("__white_icon__");
        button.setId(id);
        button.moveInlineAsDefault();
        ShortcutTips.keep(button, editor, tips, action);
        return button;
    }

    /** F8: Select on or off, the view brought forward to click in. Only while simulating. */
    public boolean toggleSelect() {
        if (!SimulationState.active()) {
            return false;
        }
        select.setOn(!select.isOn(), true);
        if (select.isOn()) {
            ESEditor.bringForward(this);
        }
        return true;
    }

    /**
     * The simulation's own keys, the editor's even while the game has the input, as Unreal's F8 ejects mid-play.
     *
     * @return whether the chord was one of them
     */
    private boolean shortcut(KeyChord chord) {
        var keymap = editor.getKeymap();
        if (keymap.bindingsOf(ESEditorActions.SIMULATION_RELEASE).matches(chord)) {
            GameViewInput.release();
        } else if (keymap.bindingsOf(ESEditorActions.SIMULATION_SELECT).matches(chord)) {
            GameViewInput.release();
            toggleSelect();
        } else if (keymap.bindingsOf(ESEditorActions.SIMULATION_PLAY).matches(chord)) {
            GameViewInput.release();
            editor.simulation.playOrStop();
        } else if (keymap.bindingsOf(ESEditorActions.SIMULATION_FULLSCREEN).matches(chord)) {
            GameViewInput.release();
            ClientSimulation.playFullscreen(editor);
        } else if (keymap.bindingsOf(ESEditorActions.SIMULATION_PAUSE).matches(chord)) {
            GameViewInput.pausePlay();
            ClientSimulation.togglePause();
        } else if (keymap.bindingsOf(ESEditorActions.SIMULATION_STEP).matches(chord)) {
            // the input kept: looking round a paused world, a tick at a time
            ClientSimulation.requestStep();
        } else {
            return false;
        }
        return true;
    }

    /** Where the picture is drawn: the whole frame at the window's proportions, letterboxed. Null with none. */
    @Nullable
    private float[] picture() {
        if (GameFrame.texture() < 0 || GameFrame.height() == 0) {
            return null;
        }
        float aspect = GameFrame.width() / (float) GameFrame.height();
        float width = frame.getContentWidth();
        float height = width / aspect;
        if (height > frame.getContentHeight()) {
            height = frame.getContentHeight();
            width = height * aspect;
        }
        return new float[]{frame.getContentX() + (frame.getContentWidth() - width) / 2,
                frame.getContentY() + (frame.getContentHeight() - height) / 2, width, height};
    }

    public GameGizmo gizmo() {
        return gizmo;
    }

    /** Into the game's picture rather than over the view, so it stays on the body however the picture is laid out. */
    public void drawGizmo(Matrix4f cameraTurn, Vec3 cameraAt, MultiBufferSource.BufferSource buffers,
                          float partialTicks) {
        if (gizmoTarget() != null && frame.isDisplayed() && isDisplayed()) {
            gizmo.draw(cameraTurn, cameraAt, buffers, partialTicks);
        }
    }

    /** @return true, so it can sit in a condition */
    private boolean pointer(float[] picture, float x, float y) {
        pointerU = (x - picture[0]) / picture[2];
        pointerV = (y - picture[1]) / picture[3];
        return true;
    }

    /** Screen {@code x, y} of a point along the arrow on {@code axis}, and its direction {@code dx, dy}; null off screen. */
    @Nullable
    public float[] arrowForTests(int axis, double along) {
        float[] picture = picture();
        double[] at = picture == null ? null : gizmo.arrowForTests(axis, along);
        double[] further = picture == null ? null : gizmo.arrowForTests(axis, along + 0.1);
        if (at == null || further == null) {
            return null;
        }
        float x = (float) (picture[0] + at[0] * picture[2]);
        float y = (float) (picture[1] + at[1] * picture[3]);
        float dx = (float) ((further[0] - at[0]) * picture[2]);
        float dy = (float) ((further[1] - at[1]) * picture[3]);
        float length = (float) Math.hypot(dx, dy);
        return length < 1e-3f ? null : new float[]{x, y, dx / length, dy / length};
    }

    /** Screen {@code x, y} of a point in the gizmo's own units; null off screen. */
    @Nullable
    public float[] pointForTests(float x, float y, float z) {
        float[] picture = picture();
        double[] at = picture == null ? null : gizmo.pointForTests(x, y, z);
        return at == null ? null
                : new float[]{(float) (picture[0] + at[0] * picture[2]), (float) (picture[1] + at[1] * picture[3])};
    }

    /** Screen {@code x, y} of the ring about up at {@code degrees} from the world's east; null off screen. */
    @Nullable
    public float[] ringForTests(double degrees) {
        float[] picture = picture();
        double[] at = picture == null ? null : gizmo.ringForTests(degrees);
        return at == null ? null
                : new float[]{(float) (picture[0] + at[0] * picture[2]), (float) (picture[1] + at[1] * picture[3])};
    }

    /** The selected body while Select is on. Not a player: the server will not move one. */
    @Nullable
    private Entity gizmoTarget() {
        Entity selected = editor.runtime.selectedEntity();
        return SimulationState.active() && select.isOn() && selected != null && selected.isAlive()
                && !(selected instanceof Player) ? selected : null;
    }

    /** Once a tick, and once more on release. */
    private void sendMove() {
        for (GameGizmo.Change change : gizmo.takeChanges()) {
            ClientSimulation.requestMove(change.entityId(), change.position(), change.yaw());
        }
    }

    /**
     * ⚠️ A drag the screen ended without telling this view would leave the gizmo following the pointer, no button down.
     */
    private boolean draggingHandle() {
        ModularUI ui = frame.getModularUI();
        return ui != null && ui.getDragHandler().isDragging() && ui.getDragHandler().getDraggingObject() == GIZMO_DRAG;
    }

    /** The body a drop put down, selected once it has arrived and the Runtime pane can list it, as Unreal's is. */
    private void selectPlaced() {
        int placed = SimulationState.takePlaced();
        if (placed >= 0) {
            placing = placed;
            placingTicks = SELECT_PLACED_TICKS;
        }
        if (placing < 0) {
            return;
        }
        var level = Minecraft.getInstance().level;
        Entity entity = level == null ? null : level.getEntity(placing);
        if (entity != null && DebugHierarchyNode.lists(entity, DebugHierarchyNode.Listing.EVERYTHING)) {
            editor.runtime.select(entity);
            ESEditor.bringForward(editor.runtimeView);
            placing = -1;
        } else if (--placingTicks <= 0) {
            placing = -1;
        }
    }

    /** What is under the click, selected in the Runtime pane and shown there; a click on nothing deselects. */
    private void pick(float x, float y) {
        float[] picture = picture();
        var picked = picture == null ? null
                : GameSelection.at((x - picture[0]) / picture[2], (y - picture[1]) / picture[3]);
        editor.runtime.select(picked);
        if (picked != null) {
            ESEditor.bringForward(editor.runtimeView);
        }
    }

    private void refresh() {
        boolean captured = GameViewInput.captured();
        boolean selecting = select.isOn();
        boolean paused = ClientSimulation.paused();
        KeyChord release = editor.getKeymap().bindingsOf(ESEditorActions.SIMULATION_RELEASE).primary();
        if (shownFor == SimulationState.generation() && shownCaptured == captured && shownSelecting == selecting
                && shownPaused == paused && release.equals(shownRelease)) {
            return;
        }
        shownFor = SimulationState.generation();
        shownCaptured = captured;
        shownSelecting = selecting;
        shownPaused = paused;
        shownRelease = release;
        SimulationPayloads.State state = SimulationState.last();
        pause.setDisplay(state.active() && !paused);
        resume.setDisplay(paused);
        step.setDisplay(paused);
        // Esc gives the input back whatever the keymap says, so it is never lost
        String releaseKey = release.isBound() ? release.toDisplayString() : "Esc";
        status.setText(captured ? Component.translatable("entitystudio.simulation.game.captured", releaseKey)
                : paused ? Component.translatable("entitystudio.simulation.game.paused")
                : state.active() && selecting ? Component.translatable("entitystudio.simulation.game.selecting")
                : state.active() ? Component.translatable("entitystudio.simulation.game.running",
                        state.prefab().toString(), Component.translatable(state.mode().translationKey()),
                        Component.translatable(state.stage().translationKey()))
                : Component.translatable("entitystudio.simulation.game.idle"));
    }
}
