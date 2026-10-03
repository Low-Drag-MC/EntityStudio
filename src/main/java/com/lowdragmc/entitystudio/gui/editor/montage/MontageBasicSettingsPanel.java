package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageBoneBlend;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRows;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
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
import org.jetbrains.annotations.Nullable;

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

            // rows of tag pickers, not a text box: the vocabulary is the registry's, and a picker is
            // how an author finds out what is in it
            var tagsRow = new com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator(
                    "es.montage.tags", document::tagsText,
                    value -> {
                        if (readOnly) return;
                        view.editRow("es.montage.edit.tags", () -> document.setTagsText(value));
                    }, false);
            tagsRow.setTips(Component.translatable("es.montage.tags.tips"));
            group.addConfigurator(tagsRow);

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

            // --- preview: saved with the montage, like the clip's — one subject, one row
            group.addConfigurator(PreviewRows.subjectRow("es.preview.subject",
                    state::previewSubject,
                    subject -> {
                        if (readOnly) return;
                        view.editRow("es.montage.edit.preview", () -> state.setPreviewSubject(subject));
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

    /**
     * One blend, as a collapsible group — {@code FAlphaBlendArgs}' time, shape and drawn curve, and the blend profile
     * beside it. The shape is picked by its picture, as a transition's and a blend list's are; the curve is what a
     * {@code Custom} shape follows.
     */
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
                getter.get().option().name(), false, MontageDocument.blendOptionNames(),
                name -> EnumAccessor.getEnumDisplayKey(AlphaBlendOption.parse(name, AlphaBlendOption.DEFAULT)));
        // the shape beside its name — a Custom one is the curve drawn below
        curve.selector.setCandidateUIProvider(name -> {
            AlphaBlendOption option = name == null ? null : AlphaBlendOption.parse(name, AlphaBlendOption.DEFAULT);
            // the curve read once a drawing, not once a sample
            java.util.function.Supplier<com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator
                    .Sampler> shape = option == null ? () -> alpha -> alpha : () -> {
                        BlendCurve drawn = getter.get().customCurve();
                        return alpha -> option.apply(alpha, drawn);
                    };
            return new com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator.Swatch(shape,
                    () -> option == null ? "---"
                            : Component.translatable(EnumAccessor.getEnumDisplayKey(option)).getString());
        });
        curve.selector.layout(l -> l.widthPercent(100));
        curve.setTips(Component.translatable("es.montage.blend.curve.tips"));
        // es_montage_blend_in_option / es_montage_blend_out_option, and the plots' likewise
        String id = "es_montage_" + nameKey.substring(nameKey.lastIndexOf('.') + 1);
        curve.selector.setId(id + "_option");
        rows.addConfigurator(curve);
        var customCurve = new com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator(
                "es.montage.blend.custom_curve",
                () -> getter.get().customCurve(),
                drawn -> {
                    if (readOnly) return;
                    view.editRow("es.montage.edit.blend", () -> setter.accept(getter.get().withCustomCurve(drawn)));
                }).withInterpolation();
        customCurve.setTips(Component.translatable("es.montage.blend.custom_curve.tips"));
        customCurve.plot.setId(id + "_curve");
        customCurve.interpolation.selector.setId(id + "_curve_interp");
        rows.addConfigurator(customCurve);
        SelectorConfigurator<String> profile = new SelectorConfigurator<>("es.montage.blend.profile",
                () -> getter.get().blendProfile(),
                name -> {
                    if (readOnly) return;
                    view.editRow("es.montage.edit.blend",
                            () -> setter.accept(getter.get().withProfile(name)));
                },
                getter.get().blendProfile(), false, blendProfileNames(getter.get().blendProfile()),
                name -> name.isEmpty()
                        ? Component.translatable("es.montage.blend.profile.none").getString() : name);
        profile.selector.layout(l -> l.widthPercent(100));
        profile.setTips(Component.translatable("es.montage.blend.profile.tips"));
        rows.addConfigurator(profile);
        return rows;
    }

    /**
     * The per-bone tables this montage's blends may name: none, plus the preview rig's own.
     *
     * <p>⚠️ <b>Blend masks are left out</b>, as Unreal's own montage picker leaves them out
     * ({@code SBlendProfilePicker.cpp:421-427}): a mask is a layer's per-bone alpha, whose
     * unmentioned bones are worth <i>nothing</i>, and a montage scaling its blend by one would drop
     * every bone the author did not list. The runtime refuses one too ({@link MontageBoneBlend}).
     *
     * <p>⚠️ And {@code current} is kept in the list even when the rig does not have it. A name is
     * resolved against whatever skeleton the montage is played on, so a montage opened without its
     * preview rig — or authored against another one — must not lose what it says the moment its
     * Details are drawn.
     *
     * <p>⚠️ Asked once, when the row is built. Pointing the montage at another Preview Skeleton is a
     * document edit, so the pane is rebuilt from {@code MontageEditorView.onStateChanged} and the
     * list is asked again then; nothing here polls the library.
     */
    private List<String> blendProfileNames(String current) {
        List<String> names = new ArrayList<>();
        names.add("");
        com.lowdragmc.entitystudio.core.skeleton.Skeleton rig = previewRig();
        if (rig != null) {
            for (var entry : rig.profiles().entrySet()) {
                if (!entry.getValue().mode().isMask()) {
                    names.add(entry.getKey());
                }
            }
        }
        if (!current.isEmpty() && !names.contains(current)) {
            names.add(current);
        }
        return names;
    }

    /** The skeleton the montage previews on: its own Preview Skeleton, else its subject's. */
    @Nullable
    private com.lowdragmc.entitystudio.core.skeleton.Skeleton previewRig() {
        String ref = state.previewSkeletonRef();
        if (ref.isEmpty()) {
            ref = PreviewRig.skeletonRefOf(state.previewSubject());
        }
        return ref.isEmpty() ? null
                : AssetLookup.findByRef(SkeletonResource.INSTANCE, ref);
    }
}
