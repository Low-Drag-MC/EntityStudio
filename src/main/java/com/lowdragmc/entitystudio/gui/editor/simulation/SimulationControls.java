package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** What Play starts — the mode and the stage — on the Game view's bar (doc 63 §5.5, §11.9). */
public final class SimulationControls extends UIElement {

    /** A few letters of the choice and the arrow. */
    private static final int MIN_WIDTH = 40;

    private final EditorSimulation simulation;
    private final Selector<SimulationMode> mode;
    private final Selector<SimulationStage> stage;

    @Nullable
    private SimulationMode recommended;

    private List<SimulationMode> shownModes = List.of();

    public SimulationControls(ESEditor editor) {
        this.simulation = editor.simulation;
        // given less than they want — half the bar, beside Play in its middle — the selectors shrink rather than slide
        // out of it
        layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
            l.flexShrink(1);
            l.minWidth(0);
        });

        mode = new Selector<SimulationMode>()
                .setCandidates(simulation.modes())
                .setValue(SimulationMode.PLACE_PROP, false)
                .setOnValueChanged(picked -> {
                    if (picked != null) {
                        simulation.pickMode(picked);
                    }
                })
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style ->
                                style.textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER))
                        .setText(label(candidate)));
        mode.setId("es_simulation_mode");
        mode.layout(l -> {
            // "Play as Player (Recommended)" whole
            l.width(180);
            l.minWidth(MIN_WIDTH);
            l.flexShrink(1);
            l.height(PlayButton.SIZE);
        });
        mode.style(style -> style.tooltips(Component.translatable("es.simulation.mode.tips")))
                .moveInlineAsDefault();

        stage = new Selector<SimulationStage>()
                .setCandidates(EditorSimulation.PREFAB_STAGES)
                .setValue(simulation.stage(), false)
                .setOnValueChanged(picked -> {
                    if (picked != null) {
                        simulation.pickStage(picked);
                    }
                })
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style ->
                                style.textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER))
                        .setText(
                                candidate == null
                                        ? Component.literal("---")
                                        : Component.translatable(candidate.translationKey())));
        stage.setId("es_simulation_stage");
        stage.layout(l -> {
            l.width(90);
            l.minWidth(MIN_WIDTH);
            l.flexShrink(1);
            l.height(PlayButton.SIZE);
        });
        stage.style(style -> style.tooltips(Component.translatable("es.simulation.stage.tips")))
                .moveInlineAsDefault();

        addChildren(mode, stage);
        addEventListener(UIEvents.TICK, e -> refresh());
        refresh();
    }

    private Component label(@Nullable SimulationMode candidate) {
        if (candidate == null) {
            return Component.literal("---");
        }
        Component name = Component.translatable(candidate.translationKey());
        return candidate == recommended
                ? Component.empty().append(name).append(Component.translatable("es.simulation.recommended"))
                : name;
    }

    private void refresh() {
        SimulationMode now = simulation.recommendedMode();
        List<SimulationMode> modes = simulation.modes();
        if (now != recommended || !modes.equals(shownModes)) {
            recommended = now;
            shownModes = modes;
            // the candidates again, so their labels move the "recommended" mark
            mode.setCandidates(modes);
        }
        // a scene is simulated on itself
        stage.setDisplay(!simulation.forScene());
        SimulationMode wanted = simulation.mode();
        if (mode.getValue() != wanted) {
            mode.setValue(wanted, false);
        }
        SimulationStage where = simulation.stage();
        if (stage.getValue() != where) {
            stage.setValue(where, false);
        }
    }
}
