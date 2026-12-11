package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.resources.ResourceLocation;

/**
 * The ids of the shortcuts EntityStudio adds on top of LDLib2's built-ins, and their keymap
 * categories. Public like {@code EditorActions}: an id is how a saved keymap, a tooltip or a
 * subclass refers to a binding.
 */
public final class ESEditorActions {

    private ESEditorActions() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, path);
    }

    public static final String CATEGORY_PLAYBACK = "keymap.category.es.playback";
    public static final String CATEGORY_SCENE = "keymap.category.es.scene";
    public static final String CATEGORY_SIMULATION = "keymap.category.es.simulation";
    public static final String CATEGORY_SEQUENCE = "keymap.category.es.sequence";
    public static final String CATEGORY_HIERARCHY = "keymap.category.es.hierarchy";

    // Playback — act on the transport of whichever pane the author is in
    public static final ResourceLocation PLAY_PAUSE = id("playback.play_pause");
    public static final ResourceLocation TO_START = id("playback.to_start");
    public static final ResourceLocation TO_END = id("playback.to_end");
    public static final ResourceLocation STEP_BACK = id("playback.step_back");
    public static final ResourceLocation STEP_FORWARD = id("playback.step_forward");
    public static final ResourceLocation TOGGLE_LOOP = id("playback.toggle_loop");
    public static final ResourceLocation SLOWER = id("playback.slower");
    public static final ResourceLocation FASTER = id("playback.faster");

    // Scene — the gizmo tools on Unity's Q/W/E/R, as Photon's editor has them
    public static final ResourceLocation GIZMO_NONE = id("scene.gizmo_none");
    public static final ResourceLocation GIZMO_TRANSLATE = id("scene.gizmo_translate");
    public static final ResourceLocation GIZMO_ROTATE = id("scene.gizmo_rotate");
    public static final ResourceLocation GIZMO_SCALE = id("scene.gizmo_scale");
    public static final ResourceLocation GIZMO_SPACE = id("scene.gizmo_space");
    // the preview viewports' camera, on Unreal's keys: F, and Alt+G/H/J/K with Shift for the opposite side
    public static final ResourceLocation VIEW_FOCUS = id("scene.view_focus");
    public static final ResourceLocation VIEW_PERSPECTIVE = id("scene.view_perspective");
    public static final ResourceLocation VIEW_FRONT = id("scene.view_front");
    public static final ResourceLocation VIEW_BACK = id("scene.view_back");
    public static final ResourceLocation VIEW_TOP = id("scene.view_top");
    public static final ResourceLocation VIEW_BOTTOM = id("scene.view_bottom");
    public static final ResourceLocation VIEW_LEFT = id("scene.view_left");
    public static final ResourceLocation VIEW_RIGHT = id("scene.view_right");

    // Save the document editor being worked in, wherever the focus is in it
    public static final ResourceLocation SAVE_DOCUMENT = id("file.save_document");

    // Hierarchy — on the object selected in the open prefab's Hierarchy, after a click on its row too
    public static final ResourceLocation HIERARCHY_RENAME = id("hierarchy.rename");
    public static final ResourceLocation HIERARCHY_DELETE = id("hierarchy.delete");
    public static final ResourceLocation HIERARCHY_DUPLICATE = id("hierarchy.duplicate");
    public static final ResourceLocation HIERARCHY_COPY = id("hierarchy.copy");
    public static final ResourceLocation HIERARCHY_PASTE = id("hierarchy.paste");
    public static final ResourceLocation HIERARCHY_SELECT_ALL = id("hierarchy.select_all");

    // Simulation — Unreal's Play In Editor keys where Minecraft leaves them free; heard while playing in the Game view
    public static final ResourceLocation SIMULATION_PLAY = id("simulation.play");
    public static final ResourceLocation SIMULATION_SELECT = id("simulation.select");
    public static final ResourceLocation SIMULATION_FULLSCREEN = id("simulation.fullscreen");
    public static final ResourceLocation SIMULATION_RELEASE = id("simulation.release");
    public static final ResourceLocation SIMULATION_PAUSE = id("simulation.pause");
    public static final ResourceLocation SIMULATION_STEP = id("simulation.step");
    public static final ResourceLocation SIMULATION_DELETE = id("simulation.delete");
    public static final ResourceLocation SIMULATION_FOCUS = id("simulation.focus");
    public static final ResourceLocation SIMULATION_TO_FLOOR = id("simulation.to_floor");

    // Sequence — the sequence tab's toolbar, and its object buttons on the object last picked; heard in that tab
    public static final ResourceLocation SEQUENCE_PREVIEW = id("sequence.preview");
    public static final ResourceLocation SEQUENCE_FREE_VIEW = id("sequence.free_view");
    public static final ResourceLocation SEQUENCE_ADD_OBJECT = id("sequence.add_object");
    public static final ResourceLocation SEQUENCE_PLACE_HERE = id("sequence.place_here");
    public static final ResourceLocation SEQUENCE_PLACE_PICK = id("sequence.place_pick");
    public static final ResourceLocation SEQUENCE_PLACE_FRONT = id("sequence.place_front");
    public static final ResourceLocation SEQUENCE_KEY_FROM_VIEW = id("sequence.key_from_view");
    public static final ResourceLocation SEQUENCE_PILOT = id("sequence.pilot");
    public static final ResourceLocation SEQUENCE_CAST = id("sequence.cast");
    public static final ResourceLocation SEQUENCE_DISABLE = id("sequence.disable");
}
