package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRows;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeWidgets;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * What the cloth is previewed on and in (doc 72 §5): the body and its animation, kept for the cloth in the library's
 * editor sidecar as the physics asset editor keeps its own; the preview's wind and gravity, Pause With Animation, what of
 * the body is drawn, and Reset. None of it is the cloth's: no undo, no unsaved mark.
 */
final class ClothPreviewSettingsPanel extends UIElement {

    private final ClothEditorState state;
    private final ClothPreviewPanel preview;
    private final Supplier<@Nullable IResourcePath> assetPath;
    private final Inspector inspector = new Inspector();

    ClothPreviewSettingsPanel(
            ClothEditorState state, ClothPreviewPanel preview, Supplier<@Nullable IResourcePath> assetPath) {
        this.state = state;
        this.preview = preview;
        this.assetPath = assetPath;
        addClass("es-cloth-preview-settings");
        layout(l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));
        inspector.layout(l -> l.widthPercent(100).flex(1).minHeight(0));
        addChild(inspector);
        inspector.inspect(IConfigurable.create(this::build));
    }

    private void build(ConfiguratorGroup father) {
        ConfiguratorGroup body = new ConfiguratorGroup("es.cloth.preview.body", false);
        body.setTips("es.cloth.preview.body.tips");
        body.addConfigurator(ConfiguratorLayouts.shrinkLabel(
                PreviewRows.subjectRow("es.preview.subject", state.document::previewSubject, this::chooseSubject)));
        Configurator skeleton = PreviewRows.skeletonRow(
                "es.cloth.preview.skeleton", state.document::previewSkeleton, this::chooseSkeleton);
        skeleton.setTips("es.cloth.preview.skeleton.tips");
        body.addConfigurator(assetField(skeleton));
        Configurator animation = InspectorFields.assetRef(
                "es.cloth.preview.animation",
                ESAssetKinds.CLIP,
                state.document::previewAnimation,
                this::chooseAnimation);
        animation.setTips("es.cloth.preview.animation.tips");
        body.addConfigurator(assetField(animation));
        father.addConfigurator(body);

        ConfiguratorGroup simulation = new ConfiguratorGroup("es.cloth.preview.simulation", false);
        simulation.setTips("es.cloth.preview.simulation.tips");
        simulation.addConfigurator(number("wind_speed", state::windSpeed, state::setWindSpeed, 0, 40, 0.5f));
        simulation.addConfigurator(number("wind_direction", state::windYaw, state::setWindYaw, -180, 180, 15));
        simulation.addConfigurator(number("gravity", state::gravityScale, state::setGravityScale, 0, 4, 0.05f));
        BooleanConfigurator pause = new BooleanConfigurator(
                "es.cloth.preview.pause_with_animation",
                state::pauseWithAnimation,
                state::setPauseWithAnimation,
                false,
                true);
        pause.setTips("es.cloth.preview.pause_with_animation.tips");
        simulation.addConfigurator(ConfiguratorLayouts.shrinkLabel(pause));
        SelectorConfigurator<ClothViewOptions.Sections> sections = new SelectorConfigurator<>(
                "es.cloth.preview.sections",
                state::sections,
                state::setSections,
                ClothViewOptions.Sections.ALL,
                true,
                List.of(ClothViewOptions.Sections.values()),
                s -> I18n.get("es.cloth.show.sections." + s.name().toLowerCase(Locale.ROOT)));
        sections.setTips("es.cloth.preview.sections.tips");
        simulation.addConfigurator(ConfiguratorLayouts.shrinkLabel(sections));
        Button reset = new Button();
        // the toolbar's Reset Cloth, by the same name
        reset.setText("es.cloth.reset").setOnClick(e -> preview.resetSimulation());
        reset.style(style -> style.tooltips(Component.translatable("es.cloth.reset.tips")));
        reset.setId("es_cloth_preview_reset");
        StateTreeWidgets.fit(reset);
        Configurator resetRow = new Configurator();
        resetRow.inlineContainer.addChild(reset);
        simulation.addConfigurator(resetRow);
        father.addConfigurator(simulation);
    }

    private Configurator number(
            String name,
            Supplier<Float> get,
            java.util.function.Consumer<Float> set,
            float min,
            float max,
            float wheel) {
        NumberConfigurator row = new NumberConfigurator(
                "es.cloth.preview." + name, get::get, v -> set.accept(v.floatValue()), get.get(), true);
        row.setRange(min, max).setWheel(wheel).setType(ConfigNumber.Type.FLOAT);
        row.setTips("es.cloth.preview." + name + ".tips");
        row.textField.setId("es_cloth_preview_" + name);
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    /**
     * An asset's row: its name gives way before the field, which has the asset's name and a button or two beside it to
     * share its width — half a narrow pane left the name two letters.
     */
    private static Configurator assetField(Configurator row) {
        ConfiguratorLayouts.shrinkLabel(row);
        row.inlineContainer.layout(l -> l.minWidth(ClothPartsPanel.ASSET_FIELD_MIN));
        return row;
    }

    /** View settings the sidecar keeps, as the physics asset editor's are: no undo, no unsaved mark. */
    private void chooseSubject(PreviewSubject subject) {
        state.document.setPreviewSubject(subject);
        EditorMeta.setPreview(assetPath.get(), subject, state.document.previewSkeleton());
    }

    private void chooseSkeleton(@Nullable String skeletonRef) {
        state.document.setPreviewSkeleton(skeletonRef);
        EditorMeta.setPreview(assetPath.get(), state.document.previewSubject(), state.document.previewSkeleton());
    }

    private void chooseAnimation(@Nullable String clipRef) {
        state.document.setPreviewAnimation(clipRef);
        EditorMeta.setPreviewAnimation(assetPath.get(), clipRef);
    }
}
