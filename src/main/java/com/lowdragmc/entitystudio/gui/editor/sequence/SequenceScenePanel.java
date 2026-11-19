package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.gui.editor.simulation.GamePicture;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.GuiTextureGroup;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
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
    private static final Object HANDLE_DRAG = new Object();

    private final SequenceEditorPreview preview;
    private final Supplier<SequenceTimelineView> timeline;
    private final SequenceWorldView world;
    private final UIElement frame;

    /** The right button held over the picture in free view. */
    private boolean flying;

    /**
     * @param timeline    the tab's timeline: the slot picked there is the one the picture's handles move
     * @param editorShown whether the editor this is in is on the screen at all (not minimised, not behind the game)
     */
    public SequenceScenePanel(
            SequenceEditorPreview preview, Supplier<SequenceTimelineView> timeline, BooleanSupplier editorShown) {
        this.preview = preview;
        this.timeline = timeline;
        this.world = new SequenceWorldView(preview, timeline);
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
                if (world.isDragging() && !dragging(HANDLE_DRAG)) {
                    world.release();
                }
                // Where the pointer is in the picture — and, while a handle is dragged, where it is beyond the
                // picture's edge too: a drag carried past the edge goes on along its handle, and "nowhere" would be
                // read as the picture's far corner and throw the slot there.
                double u = picture == null ? -1 : (pointerX - picture[0]) / picture[2];
                double v = picture == null ? -1 : (pointerY - picture[1]) / picture[3];
                boolean within = u >= 0 && u <= 1 && v >= 0 && v <= 1;
                boolean pointed = picture != null && (within || world.isDragging());
                world.frame(picture != null && onScreen(), pointed ? u : -1, pointed ? v : -1);
                String readout = world.readout();
                if (readout != null) {
                    context.graphics.drawString(
                            Minecraft.getInstance().font,
                            readout,
                            (int) pointerX + 10,
                            (int) pointerY + 10,
                            0xFFFFFFFF,
                            true);
                }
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
            if (world.isDragging()) {
                // the right button undoes a handle's drag, as the Scene's and the Game view's do
                if (e.button == 1) {
                    world.cancel();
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
                return;
            }
            float[] picture = GamePicture.within(frame);
            double[] at = picture == null ? null : inPicture(picture, e.x, e.y);
            if (e.button == 0 && at != null && world.isShown()) {
                pointerX = e.x;
                pointerY = e.y;
                if (world.press(at[0], at[1])) {
                    // a handle of the slot picked in the timeline: dragged, it is keyed where it is dragged to
                    frame.startDrag(HANDLE_DRAG, null);
                } else {
                    // or a key along a path: its slot is the one picked, and the playhead goes to it
                    SequenceWorldView.PickedKey key = world.keyAt(at[0], at[1], picture[2], picture[3]);
                    if (key != null) {
                        timeline.get().selectSlot(key.slot());
                        preview.state().setPlayhead(key.time());
                    }
                }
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
            Object dragged = e.dragHandler == null ? null : e.dragHandler.getDraggingObject();
            if (flying && dragged == CAMERA_DRAG) {
                FreeCamera.turn(e.deltaX, e.deltaY);
            } else if (dragged == HANDLE_DRAG) {
                // the pointer the handles follow: no move of the mouse is told to the picture while it drags
                pointerX = e.x;
                pointerY = e.y;
            }
        });
        frame.addEventListener(UIEvents.DRAG_END, e -> {
            Object dragged = e.dragHandler == null ? null : e.dragHandler.getDraggingObject();
            if (dragged == CAMERA_DRAG) {
                flying = false;
            } else if (dragged == HANDLE_DRAG) {
                world.release();
            }
        });
        frame.addChildren(buildTools(), buildNotice());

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

    /** A point of the screen as {@code u, v} of the picture, each 0..1 from its top left; null outside it. */
    private static double @Nullable [] inPicture(float[] picture, float x, float y) {
        double u = (x - picture[0]) / picture[2];
        double v = (y - picture[1]) / picture[3];
        return u < 0 || u > 1 || v < 0 || v > 1 ? null : new double[] {u, v};
    }

    /**
     * The two tools of the picture's handles, at its top left: move and turn. There while the handles can be — in
     * free view, with the sequence laid out in the level.
     */
    private UIElement buildTools() {
        UIElement bar = new UIElement();
        bar.setId(ID + "_tools");
        bar.layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.top(3);
            l.left(3);
            l.flexDirection(FlexDirection.ROW);
            l.gapAll(2);
        });
        Button move = toolButton(TransformGizmo.Mode.TRANSLATE, Icons.TRANSFORM_TRANSLATE, "es.sequence.scene.move");
        Button turn = toolButton(TransformGizmo.Mode.ROTATE, Icons.TRANSFORM_ROTATE, "es.sequence.scene.turn");
        bar.addChildren(move, turn);
        // asked by the panel, not by the bar itself: what is not shown is not ticked, and would never be shown again
        addEventListener(UIEvents.TICK, e -> bar.setDisplay(world.isShown() && preview.state().writable));
        bar.setDisplay(false);
        return bar;
    }

    private Button toolButton(TransformGizmo.Mode mode, IGuiTexture icon, String tips) {
        Button button = new Button();
        button.noText()
                .setOnClick(e -> world.setMode(mode))
                .setId(ID + "_tool_" + mode.name().toLowerCase(Locale.ROOT))
                .layout(l -> {
                    l.width(14);
                    l.height(14);
                    l.paddingAll(1);
                });
        // lit while it is the tool that is out
        button.buttonStyle(style -> {
            IGuiTexture lit = new GuiTextureGroup(ColorPattern.T_BLUE.rectTexture(), icon);
            IGuiTexture plain = new GuiTextureGroup(ColorPattern.T_BLACK.rectTexture(), icon);
            style.baseTexture(DynamicTexture.of(() -> world.mode() == mode ? lit : plain));
            style.hoverTexture(lit);
            style.pressedTexture(lit);
        });
        button.style(style -> style.tooltips(Component.translatable(tips)));
        return button;
    }

    /**
     * What an author is not otherwise told, said over the picture's top: that a role has nobody to play it, and in
     * free view what the handles are on and how a key is picked. Nothing through the shots, with every role filled.
     */
    private UIElement buildNotice() {
        Label notice = new Label();
        notice.setId(ID + "_notice");
        notice.bindDataSource(SupplierDataSource.of(this::notices));
        notice.textStyle(style -> style.textShadow(true).textWrap(TextWrap.WRAP).adaptiveHeight(true));
        notice.layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.top(3);
            l.left(38);
            l.right(3);
            l.paddingAll(2);
        });
        // a dark ground of its own: the picture under it is sky one moment and snow the next
        notice.style(style -> style.backgroundTexture(ColorPattern.T_BLACK.rectTexture()));
        // asked by the panel, as the tools are: with nothing to say there is no dark strip over the picture
        addEventListener(
                UIEvents.TICK, e -> notice.setDisplay(!notices().getString().isEmpty()));
        notice.setDisplay(false);
        return notice;
    }

    private Component notices() {
        if (!preview.isOn()) {
            return Component.empty();
        }
        String nobody = preview.rolesWithNobody();
        if (!nobody.isEmpty()) {
            return Component.translatable("es.sequence.scene.nobody", nobody)
                    .withStyle(style -> style.withColor(ColorPattern.YELLOW.color));
        }
        if (!world.isShown() || !preview.state().writable) {
            return Component.empty();
        }
        SequenceDocument.Slot handled = world.handled();
        return (handled == null
                        ? Component.translatable("es.sequence.scene.pick_slot")
                        : Component.translatable("es.sequence.scene.handles", handled.name))
                .withStyle(style -> style.withColor(ColorPattern.LIGHT_GRAY.color));
    }

    /** The sequence's paths and keys into the level, for whichever tab's picture shows them ({@link GameSelection}). */
    public static void drawInLevel(PoseStack pose, MultiBufferSource.BufferSource buffers, Vec3 cameraAt) {
        SequenceWorldView.drawPaths(pose, buffers, cameraAt);
    }

    /** The handles on the picked slot, over the level, for whichever tab's picture shows them. */
    public static void drawHandles(
            Matrix4f cameraTurn, Vec3 cameraAt, MultiBufferSource.BufferSource buffers, float partialTicks) {
        SequenceWorldView.drawHandles(cameraTurn, cameraAt, buffers, partialTicks);
    }

    // ---- for a test to ask where things are, and act on them as a hand would ----

    /** The slot the picture's handles are on; null with none. */
    @Nullable
    public SequenceDocument.Slot handledForTests() {
        return world.handled();
    }

    /** Where on the screen a point along the handle on {@code axis} is; null with no handles, or out of the picture. */
    public float @Nullable [] arrowForTests(int axis, double along) {
        return onScreenForTests(world.arrowForTests(axis, along));
    }

    /** Where on the screen the ring about {@code axis} is at {@code degrees} round it; null as the arrows are. */
    public float @Nullable [] ringForTests(int axis, double degrees) {
        return onScreenForTests(world.ringForTests(axis, degrees));
    }

    /** Where on the screen the mark of {@code slot}'s position key at {@code time} is; null out of the picture. */
    public float @Nullable [] markForTests(SequenceDocument.Slot slot, float time) {
        return onScreenForTests(world.markForTests(slot, time));
    }

    /** How many slots have a path drawn in the level, and how many keys are marked along them. */
    public int[] drawnForTests() {
        return world.drawnForTests();
    }

    private float @Nullable [] onScreenForTests(double @Nullable [] at) {
        float[] picture = GamePicture.within(frame);
        return at == null || picture == null || at[0] < 0 || at[0] > 1 || at[1] < 0 || at[1] > 1
                ? null
                : new float[] {(float) (picture[0] + at[0] * picture[2]), (float) (picture[1] + at[1] * picture[3])};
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
        return dragging(CAMERA_DRAG);
    }

    private boolean dragging(Object what) {
        ModularUI ui = frame.getModularUI();
        return ui != null
                && ui.getDragHandler().isDragging()
                && ui.getDragHandler().getDraggingObject() == what;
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
