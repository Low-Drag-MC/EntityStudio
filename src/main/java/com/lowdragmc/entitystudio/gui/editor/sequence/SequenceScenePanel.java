package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.gui.editor.simulation.GamePicture;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * The sequence editor's picture of what it is editing: the level itself, live, in the tab — where a clip's or a
 * montage's tab has its preview. A sequence is laid out in a level and shot by cameras standing in it, so what there
 * is to look at is the game: its frame ({@link GameFrame}), which the editor's Game view draws too.
 *
 * <p>With the preview on it is the sequence, through its shots; in free view it is flown as the Scene is — the right
 * button held over the picture, {@code W A S D}, {@code Q} and {@code E}, the wheel for speed — from where the shot's
 * camera stood, and a slot's {@code K} keys it where the view has got to ({@link SequenceEditorPreview}).
 *
 * @implNote Unreal's Sequencer has no viewport of its own: it is edited against the level viewport, which here is the
 *     Game view. This is that picture brought into the tab, so the timeline and what it does are seen together
 *     without re-docking the editor.
 */
public class SequenceScenePanel extends UIElement {

    public static final String ID = "es_sequence_scene";

    private static final Object CAMERA_DRAG = new Object();

    private final SequenceEditorPreview preview;
    private final UIElement frame;

    /** The right button held over the picture in free view. */
    private boolean flying;

    /**
     * @param editorShown whether the editor this is in is on the screen at all (not minimised, not behind the game)
     */
    public SequenceScenePanel(SequenceEditorPreview preview, BooleanSupplier editorShown) {
        this.preview = preview;
        setId(ID);
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });
        frame = new UIElement() {
            @Override
            public void drawBackgroundAdditional(GUIContext context) {
                GameFrame.request();
                float[] picture = GamePicture.within(this);
                if (picture != null) {
                    context.drawTexture(GamePicture.FRAME, picture[0], picture[1], picture[2], picture[3]);
                }
                fly();
            }
        };
        frame.setId(ID + "_frame");
        frame.setFocusable(true);
        frame.layout(l -> {
                    l.widthPercent(100);
                    l.flex(1);
                })
                .style(style -> style.backgroundTexture(Sprites.RECT_SOLID))
                .moveInlineAsDefault()
                .addClass("__ui-editor-view_canvas__");
        frame.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            // whoever's flight it is: there is one fly camera for the game window, and this is a picture of that window
            if (e.button == 1 && FreeCamera.active()) {
                flying = true;
                flown = new WeakReference<>(this);
                FreeCamera.startFlying();
                frame.startDrag(CAMERA_DRAG, null);
                e.stopPropagation();
            }
        });
        frame.addEventListener(UIEvents.MOUSE_UP, e -> {
            if (e.button == 1) {
                flying = false;
            }
        });
        frame.addEventListener(UIEvents.MOUSE_WHEEL, e -> {
            if (flying) {
                FreeCamera.changeSpeed(e.deltaY);
                e.stopPropagation();
            }
        });
        frame.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (flying && e.dragHandler != null && e.dragHandler.getDraggingObject() == CAMERA_DRAG) {
                FreeCamera.turn(e.deltaX, e.deltaY);
            }
        });
        frame.addEventListener(UIEvents.DRAG_END, e -> {
            if (e.dragHandler != null && e.dragHandler.getDraggingObject() == CAMERA_DRAG) {
                flying = false;
            }
        });

        Label status = new Label();
        status.setId(ID + "_status");
        status.bindDataSource(SupplierDataSource.of(this::says));
        status.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .textAlignVertical(Vertical.CENTER)
                .textWrap(TextWrap.HOVER_ROLL));
        status.setOverflowVisible(false);
        status.layout(l -> {
            l.widthPercent(100);
            l.height(12);
            l.paddingHorizontal(3);
        });
        addChildren(frame, status);

        // the fly camera is the game window's view: with the picture off the screen the game has its own back
        preview.sceneShownBy(() -> editorShown.getAsBoolean() && onScreen());
    }

    /** Whether the picture is in front of its pane: a tab behind another hides the view, not the frame. */
    private boolean onScreen() {
        if (getModularUI() == null) {
            return false;
        }
        for (UIElement at = frame; at != null; at = at.getParent()) {
            if (!at.isDisplayed()) {
                return false;
            }
        }
        return true;
    }

    /** Once a frame: the Scene's keys while the right button is held, along where the view looks. */
    private void fly() {
        if (flying && !(dragging() && FreeCamera.active())) {
            flying = false;
        }
        if (flying) {
            FreeCamera.fly(
                    UIElement.isKeyDown(GLFW.GLFW_KEY_W),
                    UIElement.isKeyDown(GLFW.GLFW_KEY_S),
                    UIElement.isKeyDown(GLFW.GLFW_KEY_A),
                    UIElement.isKeyDown(GLFW.GLFW_KEY_D),
                    UIElement.isKeyDown(GLFW.GLFW_KEY_E),
                    UIElement.isKeyDown(GLFW.GLFW_KEY_Q),
                    UIElement.isShiftDown());
        }
    }

    private boolean dragging() {
        ModularUI ui = frame.getModularUI();
        return ui != null
                && ui.getDragHandler().isDragging()
                && ui.getDragHandler().getDraggingObject() == CAMERA_DRAG;
    }

    /** What the picture is of just now, and in free view how it is flown. */
    private Component says() {
        if (FreeCamera.active()) {
            // whoever began the flight: it is flown from here either way
            return Component.translatable(
                    "es.sequence.scene.free", String.format(Locale.ROOT, "%.0f", FreeCamera.speed()));
        }
        return Component.translatable(preview.isOn() ? "es.sequence.scene.shots" : "es.sequence.scene.off");
    }

    /** The picture last flown in, of every open tab's; weakly, a closed tab is not kept by it. */
    private static WeakReference<SequenceScenePanel> flown = new WeakReference<>(null);

    /**
     * Whether the right button is held over some sequence's picture to fly: the keys are the camera's till it is let
     * go, not the editor's bare-key shortcuts — as for the Scene and the Game view.
     */
    public static boolean isCameraMoving() {
        SequenceScenePanel panel = flown.get();
        return panel != null && panel.flying && panel.dragging();
    }
}
