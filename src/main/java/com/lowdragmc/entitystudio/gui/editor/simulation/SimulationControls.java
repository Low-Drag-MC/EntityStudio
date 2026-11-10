package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Play / Stop, the mode and the stage, on the scene's top bar (doc 63 §5.5). The mode follows what the prefab's
 * components recommend until the author picks one, which is then remembered for the prefab; the stage is where the
 * author tests rather than what, and the last one is remembered for every prefab.
 */
public final class SimulationControls extends UIElement {

    private static final int SIZE = 14;
    /** {@link EditorPrefs} compound: prefab id → mode. */
    private static final String PREF = "simulation.mode";
    /** {@link EditorPrefs} compound: {@code last} → stage. */
    private static final String STAGE_PREF = "simulation.stage";

    private final ESEditor editor;
    private final Selector<SimulationMode> mode;
    private final Selector<SimulationStage> stage;
    @Nullable
    private Object shownFor;
    @Nullable
    private SimulationMode recommended;
    /** The author picked the mode for this document, now or in an earlier session. */
    private boolean chosen;

    public SimulationControls(ESEditor editor) {
        this.editor = editor;
        layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.height(SIZE);
            l.marginLeft(4);
        });

        Button play = new Button();
        play.noText()
                .addPreIcon(DynamicTexture.of(() -> SimulationState.active() ? Icons.STOP : ESIcons.TRANSPORT_PLAY))
                .setOnClick(e -> onPlay())
                .layout(l -> {
                    l.width(SIZE);
                    l.height(SIZE);
                    l.paddingAll(1);
                });
        play.addClass("__white_icon__");
        play.setId("es_simulation_play");
        play.style(style -> style.tooltips(Component.translatable("entitystudio.simulation.play.tips")));
        addChild(play);

        mode = new Selector<SimulationMode>()
                .setCandidates(List.of(SimulationMode.values()))
                .setValue(SimulationMode.PLACE_PROP, false)
                .setOnValueChanged(this::picked)
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style -> style
                                .textAlignHorizontal(Horizontal.LEFT)
                                .textAlignVertical(Vertical.CENTER))
                        .setText(label(candidate)));
        mode.setId("es_simulation_mode");
        mode.layout(l -> {
            // "Play as Player (Recommended)" whole
            l.width(180);
            l.height(SIZE);
            l.marginLeft(2);
        });
        mode.style(style -> style.tooltips(Component.translatable("entitystudio.simulation.mode.tips")));
        addChild(mode);

        stage = new Selector<SimulationStage>()
                .setCandidates(List.of(SimulationStage.values()))
                .setValue(lastStage(), false)
                .setOnValueChanged(SimulationControls::rememberStage)
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style -> style
                                .textAlignHorizontal(Horizontal.LEFT)
                                .textAlignVertical(Vertical.CENTER))
                        .setText(candidate == null ? Component.literal("---")
                                : Component.translatable(candidate.translationKey())));
        stage.setId("es_simulation_stage");
        stage.layout(l -> {
            l.width(90);
            l.height(SIZE);
            l.marginLeft(2);
        });
        stage.style(style -> style.tooltips(Component.translatable("entitystudio.simulation.stage.tips")));
        addChild(stage);

        addEventListener(UIEvents.TICK, e -> refresh());
    }

    private static SimulationStage lastStage() {
        String name = EditorPrefs.compound(STAGE_PREF).getString("last");
        for (SimulationStage candidate : SimulationStage.values()) {
            if (candidate.getSerializedName().equals(name)) {
                return candidate;
            }
        }
        return SimulationStage.FLAT;
    }

    private static void rememberStage(@Nullable SimulationStage picked) {
        if (picked != null) {
            CompoundTag last = new CompoundTag();
            last.putString("last", picked.getSerializedName());
            EditorPrefs.setCompound(STAGE_PREF, last);
        }
    }

    private Component label(@Nullable SimulationMode candidate) {
        if (candidate == null) {
            return Component.literal("---");
        }
        Component name = Component.translatable(candidate.translationKey());
        return candidate == recommended
                ? Component.empty().append(name).append(Component.translatable("entitystudio.simulation.recommended"))
                : name;
    }

    private void refresh() {
        Object project = editor.getCurrentProject();
        SimulationMode now = SimulationMode.recommend(editor.prefabRoot());
        if (project != shownFor) {
            shownFor = project;
            recommended = now;
            SimulationMode remembered = remembered(ESPrefabProject.idOf(editor.getCurrentProjectFile()));
            chosen = remembered != null;
            show(chosen ? remembered : now);
        } else if (now != recommended) {
            recommended = now;
            show(chosen ? mode.getValue() : now);
        }
    }

    private void show(@Nullable SimulationMode value) {
        // the candidates again, so their labels move the "recommended" mark
        mode.setCandidates(List.of(SimulationMode.values()));
        mode.setValue(value != null ? value : recommended, false);
    }

    @Nullable
    private static SimulationMode remembered(@Nullable ResourceLocation id) {
        if (id == null) {
            return null;
        }
        String name = EditorPrefs.compound(PREF).getString(id.toString());
        for (SimulationMode candidate : SimulationMode.values()) {
            if (candidate.getSerializedName().equals(name)) {
                return candidate;
            }
        }
        return null;
    }

    private void picked(@Nullable SimulationMode picked) {
        if (picked != null) {
            chosen = true;
            remember(picked);
        }
    }

    private void remember(SimulationMode picked) {
        ResourceLocation id = ESPrefabProject.idOf(editor.getCurrentProjectFile());
        if (id != null) {
            CompoundTag byPrefab = EditorPrefs.compound(PREF);
            byPrefab.putString(id.toString(), picked.getSerializedName());
            EditorPrefs.setCompound(PREF, byPrefab);
        }
    }

    private void onPlay() {
        if (SimulationState.active()) {
            ClientSimulation.requestStop(editor);
            return;
        }
        if (editor.prefabRoot() == null) {
            return;
        }
        if (!ClientSimulation.canRequest()) {
            notify("entitystudio.simulation.unavailable");
            return;
        }
        if (editor.getCurrentProjectFile() != null && !editor.isCurrentProjectDirty()) {
            start();
            return;
        }
        // the server builds the prefab from its file (doc 63 §4.3)
        var ui = editor.getModularUI();
        if (ui == null) {
            return;
        }
        Dialog dialog = Dialog.showCheckBox("entitystudio.simulation.save.title", "entitystudio.simulation.save.info",
                save -> {
                    if (save) {
                        saveThenStart();
                    }
                });
        dialog.show(ui);
        var buttons = dialog.buttonContainer.getChildren();
        if (buttons.size() == 2 && buttons.get(0) instanceof Button confirm && buttons.get(1) instanceof Button reject) {
            confirm.setText("entitystudio.simulation.save.confirm");
            reject.setText("ldlib.gui.tips.cancel");
        }
    }

    private void saveThenStart() {
        if (editor.getCurrentProjectFile() == null) {
            // runs when the file dialog closes, cancelled or not
            editor.saveAsProject(() -> {
                if (editor.getCurrentProjectFile() != null && !editor.isCurrentProjectDirty()) {
                    start();
                }
            });
        } else if (editor.savePrefab() && !editor.isCurrentProjectDirty()) {
            start();
        }
    }

    private void start() {
        ResourceLocation id = ESPrefabProject.idOf(editor.getCurrentProjectFile());
        if (id == null) {
            notify(PrefabLoader.NAMING_RULE);
            return;
        }
        SimulationMode picked = mode.getValue() != null ? mode.getValue() : SimulationMode.recommend(editor.prefabRoot());
        if (chosen) {
            // picked before the document had a file to be remembered by
            remember(picked);
        }
        ClientSimulation.requestStart(editor, id, picked,
                stage.getValue() != null ? stage.getValue() : SimulationStage.FLAT);
    }

    private void notify(String message) {
        var ui = editor.getModularUI();
        if (ui != null) {
            Dialog.showNotification("entitystudio.simulation.title", message, null).show(ui);
        }
    }
}
