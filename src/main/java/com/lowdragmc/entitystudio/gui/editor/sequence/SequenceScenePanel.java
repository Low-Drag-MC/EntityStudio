package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.gui.editor.simulation.GamePicture;
import com.lowdragmc.entitystudio.gui.editor.simulation.GizmoBar;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.vfyjxf.taffy.style.FlexDirection;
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
 * The sequence editor's live picture of the level, where a clip or montage tab has its preview. A sequence is laid out
 * in a level and shot by cameras in it, so the picture is the game frame ({@link GameFrame}), as in the Game view.
 *
 * <p>With the preview on it shows the sequence through its shots; in free view it is flown like the Scene (right
 * button, {@code W A S D Q E}, wheel for speed) from where the shot's camera stood, and {@code K} keys a slot where the
 * view is ({@link SequenceEditorPreview}). While a slot is being cast, the body under the mouse is boxed in the level
 * and named under the picture, and a click casts it.
 *
 * @implNote Unreal's Sequencer has no viewport of its own and is edited against the level viewport (here the Game
 *     view). This brings that picture into the tab so the timeline and its effect are seen together without
 *     re-docking.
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
     * @param timeline    the slot picked there is the one the handles move
     * @param tools       the Scene's gizmo, whose tool and space the handles take, so a tool is the same in every view
     *                    and the Scene's keys choose it here too
     * @param editorShown whether the editor is on screen at all (not minimised, not behind the game)
     */
    public SequenceScenePanel(
            SequenceEditorPreview preview,
            Supplier<SequenceTimelineView> timeline,
            Supplier<TransformGizmo> tools,
            BooleanSupplier editorShown) {
        this.preview = preview;
        this.timeline = timeline;
        this.world = new SequenceWorldView(preview, timeline, tools);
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
                boolean casting = isPicking();
                if (casting && !wasCasting) {
                    // Esc cancels casting (SequenceEditorView) via the focus chain; the button that started casting may
                    // not keep focus, so the picture takes it
                    focus();
                }
                wasCasting = casting;
                // each frame, not on mouse move: a body walks under a mouse held still
                bodyOver = bodyUnder(pointerX, pointerY);
                if (world.isDragging() && !dragging(HANDLE_DRAG)) {
                    world.release();
                }
                // While a handle is dragged the pointer counts beyond the picture's edge too: the drag goes on along
                // its handle, whereas "nowhere" would be read as the far corner and throw the slot there.
                double u = picture == null ? -1 : (pointerX - picture[0]) / picture[2];
                double v = picture == null ? -1 : (pointerY - picture[1]) / picture[3];
                boolean within = u >= 0 && u <= 1 && v >= 0 && v <= 1;
                boolean pointed = picture != null && (within || world.isDragging());
                world.frame(picture != null && onScreen(), pointed ? u : -1, pointed ? v : -1, flying);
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
            if (e.button == 0 && (casting != null || preview.isPlacing())) {
                // the click position, not the last mouse move
                pointerX = e.x;
                pointerY = e.y;
                Entity body = bodyAt(bodyUnder(e.x, e.y));
                if (body != null && casting != null) {
                    preview.cast(casting, body);
                } else if (body != null) {
                    preview.layOutOn(body);
                }
                e.stopPropagation();
                return;
            }
            if (world.isDragging()) {
                // the right button cancels a handle drag, as in the Scene and the Game view
                if (e.button == 1) {
                    world.cancel();
                }
                e.stopPropagation();
                return;
            }
            // whoever started the flight: there is one fly camera for the game window, and this is a picture of it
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
                // click order: a handle of the picked slot (drag keys it), then the shape of one of its rig's controls
                // (picks the control, the handles going to it), then a key mark on its path (moves the playhead there,
                // and dragged on moves the key), then a body the sequence plays on (picks its slot, as in the timeline)
                SequenceWorldView.PickedKey key;
                if (world.press(at[0], at[1])) {
                    frame.startDrag(HANDLE_DRAG, null);
                } else if (world.pickControl(at[0], at[1], picture[2], picture[3])) {
                    // picked: the handles come to it on the next frame
                } else if ((key = world.keyAt(at[0], at[1], picture[2], picture[3])) != null) {
                    if (world.pressKey(key, at[0], at[1], picture[2], picture[3])) {
                        frame.startDrag(HANDLE_DRAG, null);
                    }
                } else {
                    Entity body = GameSelection.bodyAt(at[0], at[1], each -> preview.slotOf(each) != null);
                    SequenceDocument.Slot slot = body == null ? null : preview.slotOf(body);
                    // nothing there: a control picked is let go of, its object staying picked
                    SequenceDocument.Slot holding = world.handledControl() == null
                            ? null
                            : timeline.get().selectedSlot();
                    if (slot != null || holding != null) {
                        timeline.get().selectSlot(slot != null ? slot : holding);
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
                // the picture gets no MOUSE_MOVE while it drags, so the handles follow this instead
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
        // The Scene's tool bar at the picture's top left (no header above it), shown while there are handles. Its
        // visibility is driven by the panel's tick, not the bar's: a hidden element is not ticked and would never
        // show again.
        GizmoBar bar = new GizmoBar(ID, tools);
        bar.layout(l -> l.top(0).left(0));
        bar.setDisplay(false);
        addEventListener(UIEvents.TICK, e -> {
            bar.setDisplay(world.isShown() && preview.state().writable);
            bar.mirror();
            bar.setActive(world.handled() != null || world.handledControl() != null);
            // As the Game view's bar for a body. Nothing in a sequence scales: the tool is shown disabled so that,
            // when it is chosen in the Scene, the bar explains why there are no handles. A body's rings are always
            // in its own space, so the space toggle is off for them.
            bar.tool(TransformGizmo.Mode.SCALE).setActive(false);
            bar.space()
                    .setActive(world.handledControl() != null
                            || world.handled() != null
                                    && !(world.handledTurnsAsBody()
                                            && tools.get().getMode() == TransformGizmo.Mode.ROTATE));
        });
        // the bar swallows its clicks: let through, a click on a tool would also pick whatever is behind the button
        bar.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
        frame.addChild(bar);

        // notices go under the picture, never over it: the picture is what is being looked at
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

        // the fly camera is the game window's view: with the picture off screen the game gets its own view back
        preview.sceneShownBy(() -> editorShown.getAsBoolean() && onScreen());
    }

    /** {@code u, v} in the picture, each 0..1 from its top left; null outside it. */
    private static double @Nullable [] inPicture(float[] picture, float x, float y) {
        double u = (x - picture[0]) / picture[2];
        double v = (y - picture[1]) / picture[3];
        return u < 0 || u > 1 || v < 0 || v > 1 ? null : new double[] {u, v};
    }

    /** Paths and keys in the level, for whichever tab's picture shows them ({@link GameSelection}). */
    public static void drawInLevel(PoseStack pose, MultiBufferSource.BufferSource buffers, Vec3 cameraAt) {
        SequenceWorldView.drawPaths(pose, buffers, cameraAt);
    }

    public static void drawHandles(
            Matrix4f cameraTurn, Vec3 cameraAt, MultiBufferSource.BufferSource buffers, float partialTicks) {
        SequenceWorldView.drawHandles(cameraTurn, cameraAt, buffers, partialTicks);
    }

    // Test hooks. Screen positions are null when the thing is not there or is outside the picture.

    @Nullable
    public SequenceDocument.Slot handledForTests() {
        return world.handled();
    }

    /** The handles are on the origin. */
    public boolean originHandledForTests() {
        return world.originHandled();
    }

    public float @Nullable [] arrowForTests(int axis, double along) {
        return onScreenForTests(world.arrowForTests(axis, along));
    }

    /** The control the handles are on, by name; null for none. */
    @Nullable
    public String handledControlForTests() {
        return world.handledControl();
    }

    /** A point on the shape of the picked object's control {@code name}, on screen; null when none is drawn. */
    public float @Nullable [] controlForTests(String name) {
        return onScreenForTests(world.controlForTests(name));
    }

    public float @Nullable [] ringForTests(int axis, double degrees) {
        return onScreenForTests(world.ringForTests(axis, degrees));
    }

    public float @Nullable [] markForTests(SequenceDocument.Slot slot, float time) {
        return onScreenForTests(world.markForTests(slot, time));
    }

    /** Empty when nothing is drawn. */
    public String drawnSlotForTests() {
        return world.drawnForTests().slot();
    }

    public int drawnKeysForTests() {
        return world.drawnForTests().keys();
    }

    /** Whether a line is drawn to what a picked look-at or focus track of the drawn slot aims at. */
    public boolean drawnAimForTests() {
        return world.drawnForTests().aimed();
    }

    /** The drawn light's type and range ({@code "SPOT 10.0"}); empty when no light's reach is drawn. */
    public String drawnReachForTests() {
        return world.drawnForTests().reach();
    }

    /** The drawn camera frame's level yaw, pitch and roll (entity convention); null when not drawn. */
    public float @Nullable [] framedForTests(SequenceDocument.Slot slot) {
        return world.framedForTests(slot);
    }

    private float @Nullable [] onScreenForTests(double @Nullable [] at) {
        float[] picture = GamePicture.within(frame);
        return at == null || picture == null || at[0] < 0 || at[0] > 1 || at[1] < 0 || at[1] > 1
                ? null
                : new float[] {(float) (picture[0] + at[0] * picture[2]), (float) (picture[1] + at[1] * picture[3])};
    }

    /** Checks every ancestor: a tab behind another hides the view, not the frame. */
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

    /** Once a frame: the Scene's fly keys while the right button is held. */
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

    /** Where the mouse was last seen over the picture. */
    private float pointerX;

    private float pointerY;

    /** While a slot is being cast, the client entity id under the mouse; -1 for none. */
    private int bodyOver = -1;

    private boolean wasCasting;

    /**
     * Client entity id of the nearest castable body at {@code (x, y)}. -1 when nothing is being cast, the mouse is
     * elsewhere, or the view is being flown (the right-button drag belongs to the camera).
     */
    private int bodyUnder(float x, float y) {
        float[] picture = GamePicture.within(frame);
        if (!isPicking() || picture == null || flying || !frame.isSelfOrChildHover()) {
            return -1;
        }
        double u = (x - picture[0]) / picture[2];
        double v = (y - picture[1]) / picture[3];
        if (u < 0 || u > 1 || v < 0 || v > 1) {
            return -1;
        }
        Entity body = GameSelection.bodyAt(u, v, preview.casting() != null ? preview::mayCast : preview::mayPlaceOn);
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

    /** The picture, across all open tabs, a body was last looked for in; weak so a closed tab is not kept. */
    private static WeakReference<SequenceScenePanel> picked = new WeakReference<>(null);

    /**
     * The body a click would cast, in whichever sequence picture the mouse is over; the level boxes it
     * ({@link GameSelection}) as it does a dragged prefab's target.
     */
    @Nullable
    public static Entity castTarget() {
        SequenceScenePanel panel = picked.get();
        if (panel == null || panel.getModularUI() == null || !panel.isPicking() || !panel.frame.isSelfOrChildHover()) {
            return null;
        }
        return bodyAt(panel.bodyOver);
    }

    /** A body is being picked in the picture: for a role, or to lay the preview out on. */
    private boolean isPicking() {
        return preview.casting() != null || preview.isPlacing();
    }

    /** The status line under the picture. */
    private Component says() {
        SequenceDocument.Slot casting = preview.casting();
        if (casting != null) {
            Entity body = bodyAt(bodyOver);
            return body == null
                    ? Component.translatable("es.sequence.scene.cast", casting.name)
                    : Component.translatable("es.sequence.scene.cast.over", body.getDisplayName(), casting.name);
        }
        if (preview.isPlacing()) {
            Entity body = bodyAt(bodyOver);
            return body == null
                    ? Component.translatable("es.sequence.scene.place")
                    : Component.translatable("es.sequence.scene.place.over", body.getDisplayName());
        }
        // an uncast role is the first thing to fix, so it comes before any usage hint
        String nobody = preview.isOn() ? preview.rolesWithNobody() : "";
        if (!nobody.isEmpty()) {
            return Component.translatable("es.sequence.scene.nobody", nobody)
                    .withStyle(style -> style.withColor(ColorPattern.YELLOW.color));
        }
        SequenceDocument.Slot flown = preview.isFlying() ? preview.piloted() : null;
        if (flown != null) {
            return Component.translatable("es.sequence.scene.piloting", flown.name);
        }
        String control = world.handledControl();
        if (control != null) {
            return Component.translatable("es.sequence.scene.control_handles", control);
        }
        SequenceDocument.Slot handled = world.handled();
        if (handled != null) {
            return Component.translatable(
                    world.handledIsKeptTurned() ? "es.sequence.scene.handles.kept_turned" : "es.sequence.scene.handles",
                    handled.name);
        }
        if (FreeCamera.active()) {
            // whoever started the flight, it can be flown from here
            return Component.translatable(
                    "es.sequence.scene.free", String.format(Locale.ROOT, "%.0f", FreeCamera.speed()));
        }
        return Component.translatable(preview.isOn() ? "es.sequence.scene.shots" : "es.sequence.scene.off");
    }

    /** The picture, across all open tabs, last flown in; weak so a closed tab is not kept. */
    private static WeakReference<SequenceScenePanel> flown = new WeakReference<>(null);

    /**
     * Whether the right button is held over some sequence picture to fly: until released, keys drive the camera
     * instead of the editor's bare-key shortcuts, as in the Scene and the Game view.
     */
    public static boolean isCameraMoving() {
        SequenceScenePanel panel = flown.get();
        return panel != null && panel.flying && panel.dragging();
    }
}
