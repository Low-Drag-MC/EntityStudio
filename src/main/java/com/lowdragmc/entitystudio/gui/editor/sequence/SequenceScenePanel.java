package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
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
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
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
 * <p>It is also where a role is cast: while a slot is being cast, the body under the mouse is boxed in the level and
 * named under the picture, and a click fills the slot with it.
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
                boolean casting = preview.casting() != null;
                if (casting && !wasCasting) {
                    // Esc gives the picking up (SequenceEditorView), and keys go to what has the focus and up from
                    // there: the button that began the picking may not keep it, the picture does
                    focus();
                }
                wasCasting = casting;
                // each frame, not each move of the mouse: a body walks under a mouse held still
                bodyOver = bodyUnder(pointerX, pointerY);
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
        frame.addEventListener(UIEvents.MOUSE_MOVE, e -> {
            pointerX = e.x;
            pointerY = e.y;
        });
        frame.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            SequenceDocument.Slot casting = preview.casting();
            if (e.button == 0 && casting != null) {
                // where the click is, not where the mouse was last seen to move
                pointerX = e.x;
                pointerY = e.y;
                Entity body = bodyAt(bodyUnder(e.x, e.y));
                if (body != null) {
                    preview.cast(casting, body);
                }
                e.stopPropagation();
                return;
            }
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

    // ---- a body picked in the picture, for a slot being cast (SequenceEditorPreview) ----

    /** Where the mouse was last seen over the picture. */
    private float pointerX;

    private float pointerY;

    /** While a slot is being cast, the body the mouse is over, as this client's level numbers it; -1 for none. */
    private int bodyOver = -1;

    private boolean wasCasting;

    /**
     * The body a click at {@code (x, y)} would cast, as this client's level numbers it: the nearest the picture shows
     * there that a slot can be cast with. -1 with no slot being cast, with the mouse elsewhere, or while the view is
     * being flown — the right button's drag is the camera's.
     */
    private int bodyUnder(float x, float y) {
        float[] picture = GamePicture.within(frame);
        if (preview.casting() == null || picture == null || flying || !frame.isSelfOrChildHover()) {
            return -1;
        }
        double u = (x - picture[0]) / picture[2];
        double v = (y - picture[1]) / picture[3];
        if (u < 0 || u > 1 || v < 0 || v > 1) {
            return -1;
        }
        Entity body = GameSelection.bodyAt(u, v, preview::mayCast);
        if (body == null) {
            return -1;
        }
        picked = new WeakReference<>(this);
        return body.getId();
    }

    @Nullable
    private static Entity bodyAt(int id) {
        var level = Minecraft.getInstance().level;
        Entity body = id < 0 || level == null ? null : level.getEntity(id);
        return body != null && body.isAlive() ? body : null;
    }

    /** The picture a body was last looked for in, of every open tab's; weakly, a closed tab is not kept by it. */
    private static WeakReference<SequenceScenePanel> picked = new WeakReference<>(null);

    /**
     * The body a click would cast in the slot being cast, in whichever sequence's picture the mouse is over: what the
     * level draws a box round ({@link GameSelection}), as it does round what a dragged prefab would be put on. Null
     * for none.
     */
    @Nullable
    public static Entity castTarget() {
        SequenceScenePanel panel = picked.get();
        if (panel == null
                || panel.getModularUI() == null
                || panel.preview.casting() == null
                || !panel.frame.isSelfOrChildHover()) {
            return null;
        }
        return bodyAt(panel.bodyOver);
    }

    /** What the picture is of just now, and in free view how it is flown. */
    private Component says() {
        SequenceDocument.Slot casting = preview.casting();
        if (casting != null) {
            Entity body = bodyAt(bodyOver);
            return body == null
                    ? Component.translatable("es.sequence.scene.cast", casting.name)
                    : Component.translatable("es.sequence.scene.cast.over", body.getDisplayName(), casting.name);
        }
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
