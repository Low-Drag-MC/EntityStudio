package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESEditorActions;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import net.minecraft.resources.ResourceLocation;

/**
 * Play in green while nothing is simulating, Stop in red while something is (doc 63 §11.9) — in the middle of the
 * Scene's bar and the Game view's alike, so the button that started a simulation is where the one that stops it is.
 * And Resume, while paused, in Play's green.
 *
 * <p>⚠️ Built here rather than subclassed: a subclass of an element is not matched by the theme's type selectors.
 */
public final class PlayButton {

    public static final int SIZE = 14;
    /** The Runtime tab's play mark is this green too (tools/make_view_icons.py). */
    private static final IGuiTexture PLAY = ESIcons.TRANSPORT_PLAY.copy().setColor(0xFF2EAA46);

    private static final IGuiTexture STOP = ESIcons.TRANSPORT_STOP.copy().setColor(0xFFD83B3B);

    private PlayButton() {}

    public static Button create(ESEditor editor, String id) {
        Button button = make(
                editor,
                id,
                DynamicTexture.of(() -> SimulationState.active() ? STOP : PLAY),
                "entitystudio.simulation.play.tips",
                ESEditorActions.SIMULATION_PLAY);
        button.setOnClick(e -> editor.simulation.playOrStop());
        return button;
    }

    public static Button resume(ESEditor editor, String id) {
        Button button = make(editor, id, PLAY, "entitystudio.simulation.resume.tips", ESEditorActions.SIMULATION_PAUSE);
        button.setOnClick(e -> ClientSimulation.togglePause());
        return button;
    }

    private static Button make(ESEditor editor, String id, IGuiTexture icon, String tips, ResourceLocation action) {
        Button button = new Button();
        button.noText().addPreIcon(icon).layout(l -> {
            l.width(SIZE);
            l.height(SIZE);
            l.paddingAll(1);
        });
        button.setId(id);
        button.moveInlineAsDefault();
        ShortcutTips.keep(button, editor, tips, action);
        return button;
    }
}
