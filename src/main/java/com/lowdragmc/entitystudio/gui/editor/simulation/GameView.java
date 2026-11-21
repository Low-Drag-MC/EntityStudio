package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameGizmo;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.client.simulation.GameViewInput;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESEditorActions;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.scene.ScenePaste;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.NbtPatch;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.editor.keymap.KeyChord;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.browser.AssetBrowser;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.GuiTextureGroup;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEventListener;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.io.File;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * The editor's Game view (doc 63 §11): the game, live, beside the Scene — watched, or played when clicked into. In
 * Edit Mode (§11.19), Unreal's ejected viewport: the camera leaves the player and flies as the Scene's does, a click
 * picks what to inspect in the Runtime pane, and the Scene's gizmo moves what the Inspector shows. Its bar carries what
 * Play starts, Pause, and the simulation's switches; the Scene's carries Play alone.
 */
public final class GameView extends View {

    public static final String ID = "es_game_view";
    private static final int SIZE = PlayButton.SIZE;
    /** Two seconds for a dropped body to arrive and be listed. */
    private static final int SELECT_PLACED_TICKS = 40;
    /** How long an object of the server's may keep a frame waiting to say where it is. */
    private static final long SERVER_READ_MS = 50;

    private static final Object GIZMO_DRAG = new Object();
    private static final Object CAMERA_DRAG = new Object();

    private static final IGuiTexture FRAME = (graphics, mouseX, mouseY, x, y, width, height, partialTicks) -> {
        int texture = GameFrame.texture();
        if (texture < 0) {
            return;
        }
        // drawn at once while the UI's drawing waits in a batch: the view's background would be drawn over it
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

    /** The server's objects, read and written on its thread. One for good: the gizmo keeps a target by its side. */
    private static final GameGizmo.Side SERVER = new GameGizmo.Side() {
        @Nullable
        @Override
        public GameGizmo.Placement read(Supplier<GameGizmo.Placement> measure) {
            return ServerSide.read(measure, SERVER_READ_MS);
        }

        @Override
        public void write(Runnable write) {
            ServerSide.writes(null).execute(write);
        }
    };

    private final ESEditor editor;
    private final Label status = new Label();
    private final Toggle editMode;
    private final UIElement frame;
    private final UIElement toolBar;
    private final Map<TransformGizmo.Mode, Toggle> modeTools = new EnumMap<>(TransformGizmo.Mode.class);
    private final Toggle scaleTool;
    private final Toggle spaceTool;
    private final Button pause;
    private final Button resume;
    private final Button step;
    private final SimulationControls controls;
    private final Button play;
    private final QuickTools quickTools = new QuickTools();
    private final GameGizmo gizmo = new GameGizmo();
    /** {@code u, v} of the picture, from its top left. */
    private double pointerU = -1;

    private double pointerV = -1;
    private boolean flying;
    /** What the input is handed to when the picture is clicked into. */
    private final GameViewInput.Owner owner = new GameViewInput.Owner() {
        @Override
        public boolean shortcut(KeyChord chord) {
            return GameView.this.shortcut(chord);
        }

        /** The view in front of its pane, and the editor on screen: a tab behind another hides the view, not the frame. */
        @Override
        public boolean takesInputBack() {
            if (!ClientSimulation.inSandbox()
                    || editMode.isOn()
                    || !editor.isOnScreen()
                    || editor.getWindow() == null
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
    /**
     * A prefab's object in a scene's edit level, dragged by the gizmo: what the drag does to it is the scene's, as a
     * change of the Inspector's rows is (doc 65 §10.18) — said once it comes to rest. Null between such drags.
     */
    @Nullable
    private ESObject authoring;
    /** Its own properties as they were when last said to be the scene's. */
    @Nullable
    private CompoundTag authoredSeen;

    /** The body a drop put down, until it is selected or given up on. */
    private int placing = -1;
    /** By id: a drag ending anywhere else does not clear it, and a body held here would hold its whole level. */
    private int dropTarget = -1;

    private int placingTicks;
    private int shownFor = -1;
    private int shownSceneFor = -1;
    private int shownPreviewFor = -1;
    private boolean shownCaptured;
    private boolean shownEditing;
    private boolean shownFlying;
    private float shownSpeed;
    private boolean shownPaused;

    @Nullable
    private KeyChord shownRelease;

    public GameView(ESEditor editor) {
        super("es.view.game", ESIcons.TRANSPORT_PLAY);
        this.editor = editor;
        setId(ID);
        // the frame and its input are the game window's
        setFloatable(false);
        layout(l -> l.flexDirection(FlexDirection.COLUMN));

        Button fullscreen = button(
                "es_game_fullscreen",
                Icons.WINDOW_MAXIMIZE,
                "es.simulation.fullscreen.tips",
                ESEditorActions.SIMULATION_FULLSCREEN);
        fullscreen.setOnClick(e -> ClientSimulation.playFullscreen(editor));
        // sized as LDLib2's own icon toggles are: the theme's height for a bar's buttons would make its button wider
        // than itself, over what comes next
        editMode = (Toggle) new Toggle()
                .setText("")
                .setOn(false, false)
                .toggleButton(button -> button.layout(l -> {
                    l.widthPercent(100);
                    l.heightPercent(100);
                }))
                .setOnToggleChanged(this::editing)
                .layout(l -> {
                    l.paddingAll(0);
                    l.width(SIZE);
                    l.height(SIZE);
                })
                .moveInlineAsDefault();
        editMode.toggleLabel.setDisplay(false);
        // after: its icon is what it is, not the theme's tick
        editMode.toggleStyle(style -> {
            style.unmarkTexture(Icons.CURSOR.copy().setColor(ColorPattern.GRAY.color));
            style.markTexture(Icons.CURSOR.copy());
        });
        editMode.setId("es_game_select");
        ShortcutTips.keep(editMode, editor, "es.simulation.select.tips", ESEditorActions.SIMULATION_SELECT);

        // Unreal's Pause, then Resume and Frame Skip while paused (doc 63 §11.10): beside Stop, which keeps the middle
        pause = button(
                "es_game_pause", ESIcons.TRANSPORT_PAUSE, "es.simulation.pause.tips", ESEditorActions.SIMULATION_PAUSE);
        pause.setOnClick(e -> ClientSimulation.togglePause());
        resume = PlayButton.resume(editor, "es_game_resume");
        step = button(
                "es_game_step",
                ESIcons.TRANSPORT_STEP_FORWARD,
                "es.simulation.step.tips",
                ESEditorActions.SIMULATION_STEP);
        step.setOnClick(e -> ClientSimulation.requestStep());
        pause.setDisplay(false);
        resume.setDisplay(false);
        step.setDisplay(false);
        UIElement space = new UIElement();
        space.layout(l -> l.flexGrow(1));

        // what Play starts is set before it starts: its quick tools take its place while it runs
        controls = new SimulationControls(editor);
        quickTools.setDisplay(false);
        UIElement left = side(controls, quickTools);
        left.setId(ID + "_left");
        play = PlayButton.create(editor, "es_game_play");
        UIElement bar = bar(left, play, side(pause, resume, step, space, editMode, fullscreen));

        frame = new UIElement() {
            @Override
            public void drawBackgroundAdditional(GUIContext context) {
                GameFrame.request();
                float[] picture = picture();
                if (picture != null) {
                    context.drawTexture(FRAME, picture[0], picture[1], picture[2], picture[3]);
                    followFrame(picture, context);
                }
            }

            @Override
            public void drawBackgroundOverlay(GUIContext context) {
                super.drawBackgroundOverlay(context);
                drawReadout(context);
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
        // clicked into, it plays the game (GameViewInput); these carry the input handed to the screen directly
        frame.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            float[] picture = picture();
            if (gizmo.isDragging() || flying) {
                // the right button undoes a handle's drag, as the Scene's does; any other mid-drag does nothing
                if (gizmo.isDragging() && e.button == 1) {
                    gizmo.cancel();
                    sendMoves();
                    endAuthoring();
                }
                e.stopPropagation();
            } else if (GameViewInput.button(e.button, true)) {
                e.stopPropagation();
            } else if (editMode.isOn()) {
                if (e.button == 1) {
                    flying = true;
                    FreeCamera.startFlying();
                    frame.startDrag(CAMERA_DRAG, null);
                } else if (e.button == 0
                        && picture != null
                        && pointer(picture, e.x, e.y)
                        && gizmo.press(pointerU, pointerV)) {
                    frame.startDrag(GIZMO_DRAG, null);
                    authorFrom(gizmo.objectHere());
                } else if (e.button == 0) {
                    pick(e.x, e.y);
                }
                e.stopPropagation();
            } else if (ClientSimulation.inSandbox()
                    && editor.getWindow() != null
                    && !editor.getWindow().isInOsWindow()) {
                GameViewInput.capture(frame, owner);
                e.stopPropagation();
            }
        });
        frame.addEventListener(UIEvents.MOUSE_UP, e -> {
            if (e.button == 1) {
                flying = false;
            }
            if (GameViewInput.button(e.button, false)) {
                e.stopPropagation();
            }
        });
        frame.addEventListener(UIEvents.MOUSE_WHEEL, e -> {
            if (flying) {
                FreeCamera.changeSpeed(e.deltaY);
                e.stopPropagation();
            } else if (GameViewInput.scroll(e.deltaY)) {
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
            Object dragged = e.dragHandler == null ? null : e.dragHandler.getDraggingObject();
            float[] picture = picture();
            if (dragged == GIZMO_DRAG && picture != null) {
                pointer(picture, e.x, e.y);
                gizmo.frame(tools(), pointerU, pointerV, 0);
                authorDrag();
            } else if (dragged == CAMERA_DRAG && flying) {
                FreeCamera.turn(e.deltaX, e.deltaY);
            }
        });
        frame.addEventListener(UIEvents.DRAG_END, e -> {
            Object dragged = e.dragHandler == null ? null : e.dragHandler.getDraggingObject();
            if (dragged == GIZMO_DRAG) {
                gizmo.release();
                sendMoves();
                endAuthoring();
            } else if (dragged == CAMERA_DRAG) {
                flying = false;
            }
        });
        // doc 63 §11.12, §11.24: put on the body under the cursor, or with none put down where it is dropped
        frame.addEventListener(UIEvents.DRAG_PERFORM, e -> {
            List<ResourceLocation> prefabs = prefabsIn(e.dragHandler.getDraggingObject());
            float[] picture = picture();
            dropTarget = -1;
            if (!mayDrop() || prefabs.isEmpty() || picture == null) {
                return;
            }
            double u = (e.x - picture[0]) / picture[2], v = (e.y - picture[1]) / picture[3];
            Entity onto = GameSelection.wearerAt(u, v);
            Vec3 at = onto == null ? GameSelection.dropAt(u, v) : null;
            if (onto != null || at != null) {
                MountDialog.show(
                        editor,
                        frame,
                        prefabs.stream()
                                .map(prefab -> new MountDialog.Drop(prefab, onto, at))
                                .toList());
            }
        });
        UIEventListener dragOver = e -> {
            float[] picture = picture();
            Entity target = picture == null
                            || !mayDrop()
                            || prefabsIn(e.dragHandler.getDraggingObject()).isEmpty()
                    ? null
                    : GameSelection.wearerAt((e.x - picture[0]) / picture[2], (e.y - picture[1]) / picture[3]);
            dropTarget = target == null ? -1 : target.getId();
        };
        frame.addEventListener(UIEvents.DRAG_ENTER, dragOver);
        frame.addEventListener(UIEvents.DRAG_UPDATE, dragOver);

        // the Scene's gizmo bar, the same tools: the Scene's gizmo is what they set
        var tools = new Toggle.ToggleGroup().setAllowEmpty(true);
        scaleTool = toolToggle(tools, TransformGizmo.Mode.SCALE, Icons.TRANSFORM_SCALE);
        spaceTool = spaceToggle();
        toolBar = new UIElement();
        toolBar.layout(l -> {
                    l.positionType(TaffyPosition.ABSOLUTE);
                    l.top(18);
                    l.width(20);
                    l.paddingAll(3);
                    l.gapAll(1);
                })
                .style(style -> style.backgroundTexture(Sprites.BORDER_RT0))
                .moveInlineAsDefault()
                .addClass("__editor-gizmo-bar__");
        toolBar.setId(ID + "_tools");
        toolBar.addChildren(
                toolToggle(tools, TransformGizmo.Mode.TRANSLATE, Icons.TRANSFORM_TRANSLATE),
                toolToggle(tools, TransformGizmo.Mode.ROTATE, Icons.TRANSFORM_ROTATE),
                scaleTool,
                spaceTool);
        toolBar.setDisplay(false);

        status.setId(ID + "_status");
        status.textStyle(style -> style.textAlignVertical(Vertical.CENTER))
                .layout(l -> {
                    l.height(SIZE);
                    l.flex(1);
                })
                .moveInlineAsDefault();
        addChildren(bar, frame, bar(status), toolBar);
        addEventListener(UIEvents.TICK, e -> {
            refresh();
            selectPlaced();
            sendMoves();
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
                })
                .style(style -> style.backgroundTexture(Sprites.RECT_SOLID))
                .moveInlineAsDefault()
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

    private Toggle toolToggle(Toggle.ToggleGroup group, TransformGizmo.Mode mode, IGuiTexture icon) {
        Toggle toggle = (Toggle) new Toggle()
                .setToggleGroup(group)
                .setText("")
                .setOn(tools().getMode() == mode, false)
                .toggleButton(button -> button.layout(l -> {
                    l.widthPercent(100);
                    l.heightPercent(100);
                }))
                .setOnToggleChanged(on -> tools().setMode(on ? mode : TransformGizmo.Mode.NONE))
                .toggleStyle(style -> {
                    style.baseTexture(IGuiTexture.EMPTY);
                    style.hoverTexture(ColorPattern.T_BLUE.rectTexture());
                    style.unmarkTexture(icon);
                    style.markTexture(new GuiTextureGroup(ColorPattern.T_BLUE.rectTexture(), icon));
                })
                .layout(l -> {
                    l.paddingAll(0);
                    l.widthPercent(100);
                    l.setAspectRatio(1f);
                })
                .addClass("__editor-gizmo-bar-toggle__");
        toggle.setId(ID + "_tool_" + mode.name().toLowerCase(Locale.ROOT));
        modeTools.put(mode, toggle);
        return toggle;
    }

    private Toggle spaceToggle() {
        Toggle toggle = (Toggle) new Toggle()
                .setText("")
                .setOn(tools().getSpace() == TransformGizmo.Space.GLOBAL, false)
                .toggleButton(button -> button.layout(l -> {
                    l.widthPercent(100);
                    l.heightPercent(100);
                }))
                .setOnToggleChanged(
                        on -> tools().setSpace(on ? TransformGizmo.Space.GLOBAL : TransformGizmo.Space.LOCAL))
                .toggleStyle(style -> {
                    style.baseTexture(IGuiTexture.EMPTY);
                    style.hoverTexture(ColorPattern.T_BLUE.rectTexture());
                    style.unmarkTexture(Icons.LOCAL);
                    style.markTexture(new GuiTextureGroup(ColorPattern.T_BLUE.rectTexture(), Icons.GLOBAL));
                })
                .layout(l -> {
                    l.paddingAll(0);
                    l.widthPercent(100);
                    l.setAspectRatio(1f);
                })
                .style(style -> style.tooltips("editor.gizmo.space"))
                .addClass("__editor-gizmo-bar-toggle__");
        toggle.setId(ID + "_tool_space");
        return toggle;
    }

    /**
     * The bar showing the Scene's gizmo as it is, set by a key or by the Scene's own bar. From the view's tick: a bar with
     * nothing to work on is inactive, and an inactive element is not ticked. Off before on, quietly: turned on over
     * another, the group turns that one off out loud, and its listener sets no tool at all.
     */
    private void mirrorTools() {
        TransformGizmo.Mode mode = tools().getMode();
        modeTools.forEach((tool, toggle) -> {
            if (tool != mode) {
                toggle.setValue(false, false);
            }
        });
        Toggle on = modeTools.get(mode);
        if (on != null) {
            on.setValue(true, false);
        }
        spaceTool.setValue(tools().getSpace() == TransformGizmo.Space.GLOBAL, false);
    }

    /** The open prefab's Scene's gizmo, or the editor's own: its tool and its space are the Game view's too. */
    private TransformGizmo tools() {
        return editor.gizmoTools();
    }

    public boolean isEditing() {
        return editMode.isOn();
    }

    /** Whether the right button is held to fly: the Scene's keys are the camera's, not the editor's, till it is let go. */
    public boolean isCameraMoving() {
        return flying;
    }

    public boolean toggleEditMode() {
        if (!ClientSimulation.inSandbox()) {
            return false;
        }
        editMode.setOn(!editMode.isOn(), true);
        if (editMode.isOn()) {
            ESEditor.bringForward(this);
        }
        return true;
    }

    /** Unreal's F. */
    public boolean frameSelected() {
        Entity selected = editor.runtime.selectedEntity();
        return selected != null && frame(selected);
    }

    /** The free camera onto {@code body}, into Edit Mode first: the camera is the player's till then. */
    public boolean frame(Entity body) {
        if (!ClientSimulation.inSandbox() || !body.isAlive()) {
            return false;
        }
        if (!editMode.isOn()) {
            toggleEditMode();
        }
        if (!FreeCamera.active()) {
            return false;
        }
        ESEditor.bringForward(this);
        FreeCamera.frame(body.getBoundingBox());
        return true;
    }

    /** Unreal's End — the player themselves too, not another, whom the server will not move. */
    public boolean dropSelectedToFloor() {
        Entity selected = editor.runtime.selectedEntity();
        if (!ClientSimulation.editsWorld()
                || selected == null
                || !selected.isAlive()
                || selected instanceof Player && selected != Minecraft.getInstance().player) {
            return false;
        }
        Vec3 floor = GameSelection.floorUnder(selected);
        if (floor == null) {
            return false;
        }
        float yaw = Simulations.yawOf(selected);
        float pitch = Simulations.pitchOf(selected);
        ClientSimulation.requestMove(selected.getId(), floor, yaw, pitch);
        // frozen, it takes no position from the server: put there here too, as a drag puts it
        if (selected.level().tickRateManager().isEntityFrozen(selected)) {
            Simulations.moveTo(selected, floor, yaw, pitch);
        }
        return true;
    }

    private void editing(boolean on) {
        flying = false;
        if (on) {
            GameViewInput.release();
            // the game window given back its camera when the editor's own window is minimised: played there then
            FreeCamera.enter(() -> editMode.isOn() && ClientSimulation.inSandbox() && editor.isShown());
        } else {
            gizmo.release();
            sendMoves();
            endAuthoring();
            FreeCamera.exit();
        }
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
            toggleEditMode();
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
        return new float[] {
            frame.getContentX() + (frame.getContentWidth() - width) / 2,
            frame.getContentY() + (frame.getContentHeight() - height) / 2,
            width,
            height
        };
    }

    public GameGizmo gizmo() {
        return gizmo;
    }

    /** What of the running world it holds, let go of: hidden, it does not tick, and the world it is in is going. */
    public void letGo() {
        gizmo.forget();
        quickTools.letGo();
        authoring = null;
        authoredSeen = null;
    }

    /**
     * While dragging, the drag events' pointer alone: the context's is in whole pixels, and following both jittered
     * between them — far along a floor, a third of a block a pixel.
     */
    private void followFrame(float[] picture, GUIContext context) {
        if (flying && !dragging(CAMERA_DRAG)) {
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
        if (gizmo.isDragging() && !dragging(GIZMO_DRAG)) {
            gizmo.release();
            sendMoves();
        }
        aimGizmo();
        if (!gizmo.isDragging()) {
            pointer(picture, context.mouseX, context.mouseY);
        }
        gizmo.refresh();
        gizmo.frame(tools(), pointerU, pointerV, 0);
        // a drag that ended with no event here — let go of elsewhere, or the gizmo put on another mid-drag — said too
        if (gizmo.isDragging()) {
            authorDrag();
        } else {
            endAuthoring();
        }
        boolean onBody = gizmo.onBody();
        toolBar.setActive(gizmo.hasTarget());
        scaleTool.setActive(!onBody);
        spaceTool.setActive(!onBody || tools().getMode() != TransformGizmo.Mode.ROTATE);
    }

    /**
     * On what the Inspector shows: a body — the player themselves too, not another, whom the server will not move. In a
     * scene, a clip on its way in before anything; with nothing of the level picked, its bounds while their rows are
     * unfolded.
     */
    private void aimGizmo() {
        Object shown = editor.inspectorView.inspector.getInspectedConfigurable();
        SceneSession scene = editor.sceneSession();
        ScenePaste paste = scene == null ? null : scene.paste();
        if (!editMode.isOn() || !ClientSimulation.editsWorld()) {
            gizmo.aim(null);
        } else if (paste != null) {
            gizmo.aimAt(paste);
        } else if (scene != null && scene.handlesBounds() && editor.runtime.selectedRow() == null) {
            gizmo.aimAt(scene.boundsBox());
        } else if (shown instanceof RuntimeEntityInspector body) {
            Entity here = body.row().resolveEntity();
            gizmo.aim(
                    here != null
                                    && here.isAlive()
                                    && (here == Minecraft.getInstance().player || !(here instanceof Player))
                            ? here
                            : null);
        } else if (shown instanceof RuntimeObjectInspector object) {
            gizmo.aim(object.object(), object.copy() == RuntimeCopy.SERVER ? SERVER : GameGizmo.Side.HERE);
        } else {
            gizmo.aim(null);
        }
    }

    /** Into the game's picture rather than over the view, so it stays on its target however the picture is laid out. */
    public void drawGizmo(
            Matrix4f cameraTurn, Vec3 cameraAt, MultiBufferSource.BufferSource buffers, float partialTicks) {
        if (editMode.isOn() && frame.isDisplayed() && isDisplayed()) {
            gizmo.draw(cameraTurn, cameraAt, buffers, partialTicks);
        }
    }

    private void drawReadout(GUIContext context) {
        String readout = gizmo.isDragging() ? gizmo.readout() : null;
        if (readout != null) {
            context.graphics.drawString(
                    Minecraft.getInstance().font,
                    readout,
                    (int) context.mouseX + 8,
                    (int) context.mouseY - 12,
                    0xFFFFFF00,
                    true);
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
        return length < 1e-3f ? null : new float[] {x, y, dx / length, dy / length};
    }

    /** Screen {@code x, y} of a box's dot on its face along {@code axis}, the far one or the near; null for none. */
    @Nullable
    public float[] dotForTests(int axis, boolean outward) {
        return onScreen(gizmo.dotForTests(axis, outward));
    }

    /** Screen {@code x, y} of a point of the level; null off screen. */
    @Nullable
    public float[] toScreenForTests(Vec3 point) {
        return onScreen(GameSelection.toPicture(point));
    }

    /** Screen {@code x, y} of a point in the gizmo's own units; null off screen. */
    @Nullable
    public float[] pointForTests(float x, float y, float z) {
        return onScreen(gizmo.pointForTests(x, y, z));
    }

    /** Screen {@code x, y} of the ring about {@code axis} at {@code degrees} round it; null off screen. */
    @Nullable
    public float[] ringForTests(int axis, double degrees) {
        return onScreen(gizmo.ringForTests(axis, degrees));
    }

    @Nullable
    private float[] onScreen(@Nullable double[] at) {
        float[] picture = picture();
        return at == null || picture == null
                ? null
                : new float[] {(float) (picture[0] + at[0] * picture[2]), (float) (picture[1] + at[1] * picture[3])};
    }

    /** Once a tick, and once more on release. */
    private void sendMoves() {
        for (GameGizmo.Move move : gizmo.takeMoves()) {
            ClientSimulation.requestMove(move.entityId(), move.position(), move.yaw(), move.pitch());
        }
    }

    /** A drag begun on {@code object}: followed as the scene's while its values are the scene's to set. */
    private void authorFrom(@Nullable ESObject object) {
        endAuthoring();
        authoring = object != null && MountAuthoring.authors(object) ? object : null;
        authoredSeen = authoring == null ? null : authoring.ownProperties();
    }

    /**
     * What the drag has changed of the object since it was last looked at, the scene's — held back while the pointer
     * is down, as a row dragged in the Inspector is ({@link MountAuthoring#changed}).
     */
    private void authorDrag() {
        ESObject object = authoring;
        CompoundTag was = authoredSeen;
        if (object == null || was == null) {
            return;
        }
        CompoundTag now = object.ownProperties();
        authoredSeen = now;
        List<List<String>> touched = new ArrayList<>();
        for (NbtPatch.Change change : NbtPatch.diff(was, now)) {
            touched.add(change.path());
        }
        if (touched.isEmpty()) {
            return;
        }
        MountAuthoring.changed(object, null, touched, frame.getModularUI(), this::refusedInScene);
        // said here: not the Inspector's to say again with the next change of its rows
        if (editor.inspectorView.inspector.getInspectedConfigurable() instanceof RuntimeObjectInspector shown) {
            shown.ownSaidElsewhere(object);
        }
    }

    /** The drag over: what it did said at once, as a row's is once let go — an Undo straight after undoes it. */
    private void endAuthoring() {
        if (authoring == null) {
            return;
        }
        authorDrag();
        authoring = null;
        authoredSeen = null;
        MountAuthoring.sendAll();
    }

    private void refusedInScene(Component why) {
        ModularUI ui = frame.getModularUI();
        if (ui != null) {
            Dialog.showNotification("es.scene.overrides.refused", why.getString(), null)
                    .show(ui);
        }
    }

    /** A drag the screen ended without telling this view would leave it following the pointer, no button down. */
    private boolean dragging(Object what) {
        ModularUI ui = frame.getModularUI();
        return ui != null
                && ui.getDragHandler().isDragging()
                && ui.getDragHandler().getDraggingObject() == what;
    }

    public static List<ResourceLocation> prefabsIn(@Nullable Object dragged) {
        if (!(dragged instanceof AssetBrowser.DraggedAssets assets)) {
            return List.of();
        }
        List<ResourceLocation> prefabs = new ArrayList<>();
        for (File file : assets.files()) {
            ResourceLocation prefab = PrefabLoader.idFor(file);
            if (prefab != null) {
                prefabs.add(prefab);
            }
        }
        return prefabs;
    }

    /**
     * The body a prefab dragged over the picture would be put on, boxed in a colour of its own while it is (doc 63
     * §11.24); null when nothing would be, or nothing is being dragged over it.
     */
    @Nullable
    public Entity dropTarget() {
        ModularUI ui = frame.getModularUI();
        // asked as it is drawn: a drag let go of or gone elsewhere leaves the last one set
        boolean over = ui != null
                && dropTarget >= 0
                && mayDrop()
                && ui.getDragHandler().isDragging()
                && frame.isSelfOrChildHover()
                && !prefabsIn(ui.getDragHandler().getDraggingObject()).isEmpty();
        var level = Minecraft.getInstance().level;
        Entity target = over && level != null ? level.getEntity(dropTarget) : null;
        return target != null && target.isAlive() ? target : null;
    }

    /** What a drop needs to do anything: a world the editor changes, and this client one who may change it. */
    private static boolean mayDrop() {
        return ClientSimulation.editsWorld();
    }

    /** Selects a body in the Runtime pane once it is listed there — one a prefab was just put on may not be yet. */
    public void selectOnceListed(int entity) {
        placing = entity;
        placingTicks = SELECT_PLACED_TICKS;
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
        var picked =
                picture == null ? null : GameSelection.at((x - picture[0]) / picture[2], (y - picture[1]) / picture[3]);
        editor.runtime.select(picked);
        if (picked != null) {
            ESEditor.bringForward(editor.runtimeView);
        }
    }

    private void refresh() {
        // the camera given back by the game, or by the simulation's end: Edit Mode with it
        if (editMode.isOn() && !FreeCamera.active()) {
            editMode.setOn(false, true);
        }
        boolean captured = GameViewInput.captured();
        boolean editing = editMode.isOn();
        boolean paused = ClientSimulation.paused();
        float speed = FreeCamera.speed();
        KeyChord release = editor.getKeymap()
                .bindingsOf(ESEditorActions.SIMULATION_RELEASE)
                .primary();
        toolBar.setDisplay(editing);
        mirrorTools();
        boolean running = SimulationState.active();
        // a scene's preview too: flown and clicked in, as toggleEditMode has it
        editMode.setActive(ClientSimulation.inSandbox());
        controls.setDisplay(!running);
        // the server's own, in this process: not a server elsewhere's
        quickTools.setDisplay(running && Minecraft.getInstance().hasSingleplayerServer());
        if (running) {
            quickTools.refresh();
        } else {
            quickTools.letGo();
        }
        if (shownFor == SimulationState.generation()
                && shownSceneFor == SceneEditState.generation()
                && shownPreviewFor == SimulationState.previewGeneration()
                && shownCaptured == captured
                && shownEditing == editing
                && shownFlying == flying
                && shownSpeed == speed
                && shownPaused == paused
                && release.equals(shownRelease)) {
            return;
        }
        shownFor = SimulationState.generation();
        shownSceneFor = SceneEditState.generation();
        shownPreviewFor = SimulationState.previewGeneration();
        shownCaptured = captured;
        shownEditing = editing;
        shownFlying = flying;
        shownSpeed = speed;
        shownPaused = paused;
        shownRelease = release;
        SimulationPayloads.State state = SimulationState.last();
        pause.setDisplay(state.active() && !paused);
        resume.setDisplay(paused);
        step.setDisplay(paused);
        // Esc gives the input back whatever the keymap says, so it is never lost
        String releaseKey = release.isBound() ? release.toDisplayString() : "Esc";
        boolean inWorld = state.active()
                || SceneEditState.editing()
                || SimulationState.previewing().isPresent();
        status.setText(
                captured
                        ? Component.translatable("es.simulation.game.captured", releaseKey)
                        : inWorld && editing && flying
                                ? Component.translatable("es.simulation.game.flying", "%.1f".formatted(speed))
                                : inWorld && editing
                                        ? Component.translatable("es.simulation.game.selecting")
                                        : !state.active() && SceneEditState.editing()
                                                ? Component.translatable("es.scene.game.editing", sceneName())
                                                : !state.active()
                                                                && SimulationState.previewing()
                                                                        .isPresent()
                                                        ? Component.translatable(
                                                                "es.simulation.game.previewing",
                                                                SimulationState.previewing()
                                                                        .get()
                                                                        .toString())
                                                        : paused
                                                                ? Component.translatable("es.simulation.game.paused")
                                                                : state.active()
                                                                        ? running(state)
                                                                        : Component.translatable(
                                                                                "es.simulation.game.idle"));
    }

    private static Component running(SimulationPayloads.State state) {
        Component mode = Component.translatable(state.mode().translationKey());
        if (state.stage() == SimulationStage.SCENE) {
            return Component.translatable("es.scene.game.simulating", sceneName(), mode);
        }
        return Component.translatable(
                "es.simulation.game.running",
                state.prefab().toString(),
                mode,
                state.scene()
                        .<Component>map(scene -> Component.literal(scene.toString()))
                        .orElseGet(() -> Component.translatable(state.stage().translationKey())));
    }

    private static String sceneName() {
        return SceneEditState.last().scene().map(ResourceLocation::toString).orElseGet(() -> Component.translatable(
                        "es.scene.unsaved")
                .getString());
    }
}
