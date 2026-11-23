package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedFiles;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.SearchComponent;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * What Play starts, on the Game view's bar (doc 63 §5.5, §11.9): the mode and the stage, and for a scene the scene and
 * where the player starts (doc 65 §10.22, §10.23).
 */
public final class SimulationControls extends UIElement {

    /** A few letters of the choice and the arrow. */
    private static final int MIN_WIDTH = 40;

    private final EditorSimulation simulation;
    private final Selector<SimulationMode> mode;
    private final Selector<SimulationStage> stage;
    /** Searched, or a scene's file dropped on it from the asset browser: there may be many. */
    private final SearchComponent<ResourceLocation> scene;
    /** Shown for a scene's own simulation, or a prefab's on the Scene stage. */
    private final Selector<EditorSimulation.SceneStart> start;
    /** Shown while the mode is Play as Player. */
    private final Selector<Integer> wornAs;

    private final Label noScene;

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

        scene = new SearchComponent<>(new SearchComponent.ISearchUI<ResourceLocation>() {
            @Override
            public String resultText(ResourceLocation value) {
                return value.toString();
            }

            @Override
            public void onResultSelected(@Nullable ResourceLocation value) {}

            // listed at each search, off the editor's thread, so a scene saved since the field was made is found
            @Override
            public void search(String word, IResultHandler<ResourceLocation> found) {
                String lower = word.toLowerCase(Locale.ROOT);
                for (ResourceLocation id : SceneLoader.list()) {
                    if (Thread.currentThread().isInterrupted()) {
                        return;
                    }
                    if (id.toString().contains(lower)) {
                        found.accept(id);
                    }
                }
            }
        });
        scene.setCandidateUIProvider(candidate ->
                sceneLabel(candidate == null ? Component.literal("---") : Component.literal(candidate.toString())));
        scene.setOnValueChanged(simulation::pickScene);
        scene.setId("es_simulation_scene");
        scene.layout(l -> {
            // room for a scene id a folder or two deep
            l.width(180);
            l.minWidth(MIN_WIDTH);
            l.flexShrink(1);
            l.height(PlayButton.SIZE);
        });
        scene.style(style -> style.tooltips(Component.translatable("es.simulation.scene.tips")))
                .moveInlineAsDefault();
        scene.addEventListener(
                UIEvents.DRAG_ENTER,
                e -> {
                    if (dropped(e.dragHandler.draggingObject) != null) {
                        scene.style(style -> style.overlayTexture(ColorPattern.T_BLUE.rectTexture()));
                    }
                },
                true);
        scene.addEventListener(
                UIEvents.DRAG_LEAVE, e -> scene.style(style -> style.overlayTexture(IGuiTexture.EMPTY)), true);
        scene.addEventListener(UIEvents.DRAG_PERFORM, e -> {
            ResourceLocation id = dropped(e.dragHandler.draggingObject);
            if (id != null) {
                scene.setValue(id, true);
                e.stopPropagation();
            }
            scene.style(style -> style.overlayTexture(IGuiTexture.EMPTY));
        });
        noScene = sceneLabel(Component.translatable("es.simulation.scene.pick"));
        noScene.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));

        start = new Selector<EditorSimulation.SceneStart>()
                .setCandidates(List.of(EditorSimulation.SceneStart.values()))
                .setValue(simulation.sceneStart(), false)
                .setOnValueChanged(picked -> {
                    if (picked != null) {
                        simulation.pickSceneStart(picked);
                    }
                })
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style ->
                                style.textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER))
                        .setText(
                                candidate == null
                                        ? Component.literal("---")
                                        : Component.translatable(candidate.translationKey())));
        start.setId("es_simulation_scene_start");
        start.layout(l -> {
            l.width(110);
            l.minWidth(MIN_WIDTH);
            l.flexShrink(1);
            l.height(PlayButton.SIZE);
        });
        start.style(style -> style.tooltips(Component.translatable("es.simulation.scene_start.tips")))
                .moveInlineAsDefault();

        // how Play as Player wears the prefab this time: as the prefab says, or one of the ways a mount can be worn
        wornAs = new Selector<Integer>()
                .setCandidates(WORN_AS)
                .setValue(simulation.wornAs(), false)
                .setOnValueChanged(picked -> {
                    if (picked != null) {
                        simulation.pickWornAs(picked);
                    }
                })
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style ->
                                style.textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER))
                        .setText(wornAsLabel(candidate)));
        wornAs.setId("es_simulation_worn_as");
        wornAs.layout(l -> {
            l.width(110);
            l.minWidth(MIN_WIDTH);
            l.flexShrink(1);
            l.height(PlayButton.SIZE);
        });
        wornAs.style(style -> style.tooltips(Component.translatable("es.simulation.worn_as.tips")))
                .moveInlineAsDefault();

        addChildren(mode, wornAs, stage, scene, start);
        addEventListener(UIEvents.TICK, e -> refresh());
        refresh();
    }

    /** As the prefab says, then the ways of wearing one that make sense for a body someone plays. */
    private static final List<Integer> WORN_AS =
            List.of(ESObject.WORN_AS_AUTO, ESMountFlags.SKIN, ESMountFlags.REPLACE, ESMountFlags.ADDITIVE);

    private static Component wornAsLabel(@Nullable Integer flags) {
        if (flags == null) {
            return Component.literal("---");
        }
        return flags == ESObject.WORN_AS_AUTO
                ? Component.translatable("es.simulation.worn_as.prefab")
                : Component.translatable(MountPreset.of(flags).translationKey());
    }

    private static Label sceneLabel(Component text) {
        Label label = new Label();
        label.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL)
                .textAlignHorizontal(Horizontal.LEFT)
                .textAlignVertical(Vertical.CENTER));
        label.setText(text);
        label.setOverflowVisible(false);
        return label;
    }

    /** The one scene whose file a drag from the asset browser carries. */
    @Nullable
    private static ResourceLocation dropped(@Nullable Object dragged) {
        return DraggedFiles.single(dragged, SceneLoader::idFor);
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
        scene.setDisplay(!simulation.forScene() && where == SimulationStage.SCENE_FILE);
        ResourceLocation on = simulation.scene().orElse(null);
        if (!Objects.equals(scene.getValue(), on)) {
            scene.setValue(on, false);
        }
        // the placeholder with none picked, put back whenever setting a value has emptied the preview
        if (on == null && scene.preview.getChildren().isEmpty()) {
            scene.preview.addChild(noScene);
        }
        start.setDisplay(simulation.picksStart());
        wornAs.setDisplay(wanted == SimulationMode.PLAY);
        Integer worn = simulation.wornAs();
        if (!worn.equals(wornAs.getValue())) {
            wornAs.setValue(worn, false);
        }
        EditorSimulation.SceneStart from = simulation.sceneStart();
        if (start.getValue() != from) {
            start.setValue(from, false);
        }
    }
}
