package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.core.montage.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRows;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The montage's own properties — what {@code UAnimMontage}'s Asset Details shows (BlendOption,
 * SyncGroup) plus the preview settings that live on the document, and the two bulk section
 * actions Persona keeps in its Montage Sections tab (doc 24 §9-15). Every row goes through the
 * view's undo bracket.
 */
public class MontageBasicSettingsPanel extends UIElement {

    private final MontageEditorState state;
    private final MontageEditorView view;
    private final Inspector inspector = new Inspector();
    private boolean rebuildPending;
    private int drawnVersion = -1;

    public MontageBasicSettingsPanel(MontageEditorState state, MontageEditorView view) {
        this.state = state;
        this.view = view;
        addClass("es-clip-basic-settings");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        inspector.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        addChild(inspector);
        addEventListener(UIEvents.TICK, e -> {
            if (rebuildPending) {
                rebuildPending = false;
                rebuild();
            }
        });
        rebuild();
        state.addReloadListener(() -> rebuildPending = true);
    }

    private void rebuild() {
        drawnVersion = state.document.version();
        inspector.inspect(build());
    }

    /** Rebuilds when the document changed behind these rows — not when one of them changed it. */
    public void refresh() {
        if (view.isRowEditing()) {
            return;   // one of these rows is making the change it is about to be told about
        }
        int version = state.document.version();
        if (version != drawnVersion && version != view.lastRowEditVersion()) {
            rebuildPending = true;
        }
    }

    private IConfigurable build() {
        MontageDocument document = state.document;
        // ⚠️ A configurator's 5th argument is `forceUpdate`, NOT "read only". Passing `readOnly`
        // there left a read-only montage fully editable — every field took the edit, the tab went
        // dirty, and Save refused. The gate is the early return in every setter below, and there
        // is one on every row that writes the document, the three preview rows included: those
        // three live on the document too and are saved with it.
        boolean readOnly = !state.writable;
        return IConfigurable.create(group -> {
            group.addConfigurator(new StringConfigurator("es.montage.name", document::name,
                    value -> {
                        if (readOnly) return;
                        view.editRow("es.montage.edit.name", () -> document.setName(value));
                    },
                    document.name(), false));
            StringConfigurator groupRow = new StringConfigurator("es.montage.group", document::group,
                    value -> {
                        if (readOnly) return;
                        view.editRow("es.montage.edit.group", () -> document.setGroup(value));
                    },
                    document.group(), false);
            groupRow.setTips(Component.translatable("es.montage.group.tips"));
            group.addConfigurator(groupRow);

            group.addConfigurator(blendRows("es.montage.blend_in", document::blendIn, document::setBlendIn, readOnly));
            group.addConfigurator(blendRows("es.montage.blend_out", document::blendOut, document::setBlendOut, readOnly));

            NumberConfigurator trigger = new NumberConfigurator("es.montage.blend_out_trigger",
                    document::blendOutTriggerTime,
                    value -> {
                        if (readOnly) return;
                        view.editRow("es.montage.edit.blend",
                                () -> document.setBlendOutTriggerTime(value.floatValue()));
                    },
                    document.blendOutTriggerTime(), false);
            trigger.setRange(-1f, Float.MAX_VALUE);
            trigger.setTips(Component.translatable("es.montage.blend_out_trigger.tips"));
            group.addConfigurator(trigger);
            BooleanConfigurator auto = new BooleanConfigurator("es.montage.auto_blend_out",
                    document::autoBlendOut,
                    value -> {
                        if (readOnly) return;
                        view.editRow("es.montage.edit.blend", () -> document.setAutoBlendOut(value));
                    },
                    document.autoBlendOut(), false);
            auto.setTips(Component.translatable("es.montage.auto_blend_out.tips"));
            group.addConfigurator(auto);
            group.addConfigurator(new StringConfigurator("es.montage.sync_group", document::syncGroup,
                    value -> {
                        if (readOnly) return;
                        view.editRow("es.montage.edit.sync_group", () -> document.setSyncGroup(value));
                    },
                    document.syncGroup(), false));

            // --- sections: the two bulk actions of Persona's Montage Sections tab
            ButtonConfigurator defaults = new ButtonConfigurator("es.montage.sections.default",
                    "es.montage.sections.default.button",
                    button -> {
                        if (readOnly) return;
                        view.edit("es.montage.edit.link_sections", document::linkSectionsInOrder);
                    });
            defaults.setTips(Component.translatable("es.montage.sections.default.tips"));
            group.addConfigurator(defaults);
            ButtonConfigurator clear = new ButtonConfigurator("es.montage.sections.clear",
                    "es.montage.sections.clear.button",
                    button -> {
                        if (readOnly) return;
                        view.edit("es.montage.edit.link_sections", document::clearSectionLinks);
                    });
            clear.setTips(Component.translatable("es.montage.sections.clear.tips"));
            group.addConfigurator(clear);

            // --- preview: saved with the montage, like the clip's — one subject, two ways to name it
            group.addConfigurator(new AssetRefConfigurator<>("es.montage.preview_model",
                    () -> state.previewSubject().sourceRef(),
                    ref -> {
                        if (readOnly) return;
                        view.editRow("es.montage.edit.preview", () -> state.setPreviewSubject(PreviewSubject.source(ref)));
                    },
                    SourceModelResource.INSTANCE, SourceModel.class, ref -> Icons.MESH));
            group.addConfigurator(PreviewRows.prefabRow("es.montage.preview_prefab",
                    () -> state.previewSubject().prefabId(),
                    id -> {
                        if (readOnly) return;
                        view.editRow("es.montage.edit.preview", () -> state.setPreviewSubject(PreviewSubject.prefab(id)));
                    }));
            group.addConfigurator(new AssetRefConfigurator<>("es.montage.preview_skeleton",
                    state::previewSkeletonRef,
                    ref -> {
                        if (readOnly) return;
                        view.editRow("es.montage.edit.preview", () -> state.setPreviewSkeletonRef(ref));
                    },
                    SkeletonResource.INSTANCE, com.lowdragmc.entitystudio.core.skeleton.Skeleton.class,
                    ref -> Icons.MODEL));
            List<String> slotNames = new ArrayList<>();
            for (MontageDocument.Slot slot : document.slots()) {
                slotNames.add(slot.name());
            }
            SelectorConfigurator<String> previewSlot = new SelectorConfigurator<>("es.montage.preview_slot",
                    state::previewSlot,
                    slot -> {
                        if (readOnly) return;
                        view.editRow("es.montage.edit.preview", () -> state.setPreviewSlot(slot));
                    },
                    document.previewSlot(), false, slotNames, name -> name);
            previewSlot.selector.layout(l -> l.widthPercent(100));
            previewSlot.setTips(Component.translatable("es.montage.preview_slot.tips"));
            group.addConfigurator(previewSlot);

            NumberConfigurator frameRate = new NumberConfigurator("es.clip.frame_rate",
                    state::frameRate, value -> state.setFrameRate(value.intValue()), state.frameRate(), false);
            frameRate.setRange(1, 240);
            frameRate.setTips(Component.translatable("es.clip.frame_rate.tips"));
            group.addConfigurator(frameRate);
            BooleanConfigurator snap = new BooleanConfigurator("es.clip.snap",
                    state::snapToFrames, state::setSnapToFrames, state.snapToFrames(), true);
            snap.setTips(Component.translatable("es.clip.snap.tips"));
            group.addConfigurator(snap);
        });
    }

    /** Time and curve for one blend, as a collapsible group — {@code FAlphaBlend}'s two fields. */
    private ConfiguratorGroup blendRows(String nameKey, java.util.function.Supplier<MontageBlend> getter,
                                        java.util.function.Consumer<MontageBlend> setter, boolean readOnly) {
        ConfiguratorGroup rows = new ConfiguratorGroup(nameKey, false);
        NumberConfigurator time = new NumberConfigurator("es.montage.blend.time",
                () -> getter.get().time(),
                value -> {
                    if (readOnly) return;
                    view.editRow("es.montage.edit.blend",
                            () -> setter.accept(getter.get().withTime(value.floatValue())));
                },
                getter.get().time(), false);
        time.setRange(0f, Float.MAX_VALUE);
        rows.addConfigurator(time);
        SelectorConfigurator<String> curve = new SelectorConfigurator<>("es.montage.blend.curve",
                () -> getter.get().option().name(),
                name -> {
                    if (readOnly) return;
                    view.editRow("es.montage.edit.blend", () -> setter.accept(
                            getter.get().withOption(AlphaBlendOption.parse(name, AlphaBlendOption.DEFAULT))));
                },
                getter.get().option().name(), false, MontageDocument.blendOptionNames(), name -> name);
        curve.selector.layout(l -> l.widthPercent(100));
        rows.addConfigurator(curve);
        return rows;
    }
}
