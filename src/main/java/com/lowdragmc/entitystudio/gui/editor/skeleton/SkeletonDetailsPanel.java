package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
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
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything about this rig that is not a bone in a tree: which model to look at it on, the tables
 * it carries, and — for the selected table — its mode, the selected bone's value, and the entry
 * list <b>in order</b>.
 *
 * <p>The entry list is not a duplicate of the tree. The tree shows every bone and what it ends up
 * worth; this shows the handful the author actually wrote and, crucially, <b>what order they are
 * applied in</b> — which is the only place "the whole arm, except the hand" can be read or fixed.
 */
public class SkeletonDetailsPanel extends UIElement {

    private final SkeletonEditorState state;
    private final SkeletonPreviewPanel preview;
    private final Inspector inspector = new Inspector();
    /** Wraps a mutation as one undo step; set by the view. */
    private java.util.function.BiConsumer<String, Runnable> editor = (key, mutation) -> mutation.run();

    /** Document version the rows were built at — configurator rows never re-read their suppliers. */
    private int builtVersion = -1;
    private String builtBone = " ";      // no bone name can equal this, so the first build happens
    private String builtProfile = " ";
    /**
     * How many bones the previewed body had that this rig does not, last time the pane was built.
     *
     * <p>Part of the staleness key because the preview resolves a frame or two after the document
     * opens, and no version change accompanies it — without this the mismatch warning would only
     * ever appear after some unrelated edit.
     */
    private int builtForeignBones = -1;

    public SkeletonDetailsPanel(SkeletonEditorState state, SkeletonPreviewPanel preview) {
        this.state = state;
        this.preview = preview;
        addClass("es-skeleton-details");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        inspector.layout(l -> l.widthPercent(100).heightPercent(100));
        addChild(inspector);
        // The preview resolves a frame or two after the document opens and no state change
        // accompanies it, so the mismatch warning needs a poll to appear at all. refresh() is
        // guarded, so this costs one comparison a tick and rebuilds nothing that has not moved.
        addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.TICK, e -> refresh());
        rebuild();
    }

    public SkeletonDetailsPanel setEditor(java.util.function.BiConsumer<String, Runnable> editor) {
        this.editor = editor;
        return this;
    }

    /**
     * Rebuilds only when something it shows actually moved.
     *
     * <p>⚠️ It has to rebuild at all because LDLib2 configurator rows read their supplier once, at
     * build time — a {@code NumberConfigurator} never re-reads it — so a value changed from the tree
     * would go on showing the old number forever. And it must not rebuild on every notification,
     * because these rows commit on every keystroke and a rebuild mid-word tears down the field being
     * typed into. Version, bone and table together are the narrowest test that tells the two apart.
     */
    public void refresh() {
        String bone = state.focusedBone() == null ? "" : state.focusedBone();
        String profile = state.selectedProfile() == null ? "" : state.selectedProfile();
        if (builtVersion == state.document.version() && builtBone.equals(bone)
                && builtProfile.equals(profile)
                && builtForeignBones == preview.previewOnlyBones().size()) {
            return;
        }
        rebuild();
    }

    /** Forces a rebuild — for an undo, which moves every value behind every row's back. */
    public void reload() {
        rebuild();
    }

    private void rebuild() {
        builtVersion = state.document.version();
        builtBone = state.focusedBone() == null ? "" : state.focusedBone();
        builtProfile = state.selectedProfile() == null ? "" : state.selectedProfile();
        builtForeignBones = preview.previewOnlyBones().size();
        inspector.clear();
        inspector.inspect(IConfigurable.create(father -> {
            // ⚠️ This chooses a BODY to look at the rig on. It does not choose the rig — the bone
            // tree, every weight and everything saved come from the skeleton asset itself. Unreal
            // keeps the same field on its Skeleton for the same purpose
            // (USkeleton::PreviewSkeletalMesh, Skeleton.h:578, editor-only).
            father.addConfigurator(new AssetRefConfigurator<>("es.skeleton.preview_source",
                    state.document::previewSource,
                    source -> editor.accept("es.skeleton.edit.preview_source",
                            () -> state.document.setPreviewSource(source)),
                    SourceModelResource.INSTANCE, SourceModel.class, name -> Icons.MESH));
            var foreign = preview.previewOnlyBones();
            if (!foreign.isEmpty()) {
                father.addConfigurator(previewMismatchGroup(foreign));
            }
            father.addConfigurator(profilesGroup());
            String selected = state.selectedProfile();
            if (selected != null) {
                father.addConfigurator(profileGroup(selected));
                father.addConfigurator(selectedBoneGroup(selected));
                father.addConfigurator(entriesGroup(selected));
                var missing = missingBones(selected);
                if (!missing.isEmpty()) {
                    father.addConfigurator(missingGroup(selected, missing));
                }
            }
        }));
    }

    /**
     * The rig's tables: what exists, which one is being edited, and how to add or drop one.
     *
     * <p>A rig carries several — an upper-body mask and a "hands only" mask and a transition profile
     * all belong to the same skeleton — so this list is the editor's top-level navigation, and the
     * bone tree below is always showing exactly one of them.
     */
    private ConfiguratorGroup profilesGroup() {
        var names = state.document.profileNames();
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.profiles", false);
        group.setLabel(Component.translatable("es.skeleton.profiles", names.size()));
        for (String name : names) {
            group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new ButtonConfigurator(
                    name.equals(state.selectedProfile())
                            ? "es.skeleton.profile.selected" : "es.skeleton.profile.select",
                    click -> state.setSelectedProfile(name))
                    .setButtonLabel(Component.literal(name))));
        }
        if (state.writable) {
            group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new ButtonConfigurator(
                    "es.skeleton.profile.add", click -> editor.accept("es.skeleton.edit.add_profile",
                    () -> state.setSelectedProfile(
                            state.document.addProfile("Blend Mask", BlendProfileMode.BLEND_MASK))))));
        }
        return group;
    }

    /** The selected table's own settings: its name, its mode, and how to delete it. */
    private ConfiguratorGroup profileGroup(String selected) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.profile", false);
        group.setLabel(Component.translatable("es.skeleton.profile", selected));
        group.addConfigurator(new StringConfigurator("es.skeleton.profile.name",
                () -> selected,
                // ⚠️ Refused rather than merged when the name is taken: a graph names a table, so
                // two of one name would make which one a layer reads depend on map order.
                value -> editor.accept("es.skeleton.edit.rename_profile", () -> {
                    if (state.document.renameProfile(selected, value)) {
                        state.setSelectedProfile(value.trim());
                    }
                }),
                selected, false));
        group.addConfigurator(new SelectorConfigurator<>("es.skeleton.profile.mode",
                () -> {
                    var profile = state.document.profile(selected);
                    return profile == null ? BlendProfileMode.BLEND_MASK : profile.mode;
                },
                mode -> editor.accept("es.skeleton.edit.mode",
                        () -> state.document.setMode(selected, mode)),
                BlendProfileMode.BLEND_MASK, false,
                List.of(BlendProfileMode.values()),
                mode -> Component.translatable(mode.translationKey()).getString()));
        // Not decoration: switching the mode silently changes every bone the author never mentioned
        // (0 for a mask, 1 for the two factors), which is a whole-rig change with no other visible
        // cause on screen.
        var profile = state.document.profile(selected);
        BlendProfileMode mode = profile == null ? BlendProfileMode.BLEND_MASK : profile.mode;
        ConfiguratorGroup explain = new ConfiguratorGroup("es.skeleton.profile.mode.explain", false);
        explain.setLabel(Component.translatable("es.skeleton.profile.mode.default",
                Component.translatable(mode.translationKey()), String.valueOf(mode.defaultScale())));
        group.addConfigurator(explain);
        if (state.writable) {
            group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new ButtonConfigurator(
                    "es.skeleton.profile.remove",
                    click -> editor.accept("es.skeleton.edit.remove_profile",
                            () -> state.document.removeProfile(selected)))));
        }
        return group;
    }

    /** The bone the tree is on: its number, whether it carries its subtree, and how to drop it. */
    private ConfiguratorGroup selectedBoneGroup(String selected) {
        String bone = state.focusedBone();
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.selected", false);
        if (bone == null || bone.isEmpty()) {
            group.setLabel(Component.translatable("es.skeleton.selected.none"));
            return group;
        }
        group.setLabel(Component.translatable("es.skeleton.selected", bone));
        var profile = state.document.profile(selected);
        boolean isMask = profile == null || profile.mode.isMask();
        float current = state.weightOf(bone);
        group.addConfigurator(new NumberConfigurator("es.skeleton.scale",
                () -> state.document.scaleOf(selected, bone),
                value -> editor.accept("es.skeleton.edit.scale",
                        () -> state.document.setScale(selected, bone, value.floatValue())),
                current, false)
                // masks are alphas and cannot exceed 1; the two factors are multipliers and can,
                // which is exactly the case the viewport paints in its own colour
                .setRange(0f, isMask ? 1f : 4f)
                .setWheel(0.05f));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new BooleanConfigurator(
                "es.skeleton.include_children",
                () -> {
                    var entry = state.document.entryFor(selected, bone);
                    return entry != null && entry.includeChildren;
                },
                value -> editor.accept("es.skeleton.edit.include_children",
                        () -> state.document.setIncludeChildren(selected, bone, value)),
                false, false)));
        if (state.document.hasEntry(selected, bone)) {
            group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new ButtonConfigurator(
                    "es.skeleton.clear_bone",
                    click -> editor.accept("es.skeleton.edit.clear",
                            () -> state.document.remove(selected, bone)))));
        }
        return group;
    }

    /**
     * Every authored entry, in application order, with the two arrows that change it.
     *
     * <p>⚠️ The arrows are the feature, not a nicety: {@code BlendProfile.expand} applies entries in
     * order and later ones win, so an author who adds "the arm" after "not the hand" has silently
     * undone the second one and has no other way to see or fix it.
     */
    private ConfiguratorGroup entriesGroup(String selected) {
        var profile = state.document.profile(selected);
        var entries = profile == null ? List.<SkeletonDocument.Entry>of() : profile.entries;
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.entries", false);
        group.setLabel(Component.translatable("es.skeleton.entries", entries.size()));
        for (int i = 0; i < entries.size(); i++) {
            SkeletonDocument.Entry entry = entries.get(i);
            ConfiguratorGroup row = new ConfiguratorGroup("es.skeleton.entry", false);
            row.setLabel(Component.literal((i + 1) + ". " + entry.bone
                    + (entry.includeChildren ? " +" : "") + "  =  " + entry.scale));
            row.setCollapse(!entry.bone.equals(state.focusedBone()));
            row.addConfigurator(ConfiguratorLayouts.shrinkLabel(new ButtonConfigurator(
                    "es.skeleton.entry.select",
                    click -> state.setFocusedBone(entry.bone))));
            row.addConfigurator(ConfiguratorLayouts.shrinkLabel(new ButtonConfigurator(
                    "es.skeleton.entry.earlier",
                    click -> editor.accept("es.skeleton.edit.reorder",
                            () -> state.document.moveEarlier(selected, entry)))));
            row.addConfigurator(ConfiguratorLayouts.shrinkLabel(new ButtonConfigurator(
                    "es.skeleton.entry.later",
                    click -> editor.accept("es.skeleton.edit.reorder",
                            () -> state.document.moveLater(selected, entry)))));
            row.addConfigurator(ConfiguratorLayouts.shrinkLabel(new ButtonConfigurator(
                    "es.skeleton.entry.remove",
                    click -> editor.accept("es.skeleton.edit.clear",
                            () -> state.document.remove(selected, entry.bone)))));
            group.addConfigurator(row);
        }
        return group;
    }

    /**
     * How the previewed body differs from the rig being edited — a warning, not a setting.
     *
     * <p>The Preview Model has exactly one visible effect and this is the failure mode of it: point
     * it at a different character and the viewport fills with bones that can never take a weight.
     * Before this was said out loud, the only symptom was a skeleton that refused to colour.
     */
    private ConfiguratorGroup previewMismatchGroup(List<String> foreign) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.preview_mismatch", false);
        group.setLabel(Component.translatable("es.skeleton.preview_mismatch", foreign.size()));
        ConfiguratorGroup explain = new ConfiguratorGroup("es.skeleton.preview_mismatch.explain", false);
        explain.setLabel(Component.translatable("es.skeleton.preview_mismatch.tip"));
        group.addConfigurator(explain);
        return group;
    }

    /**
     * Entries naming a bone <b>this skeleton</b> does not have.
     *
     * <p>⚠️ The edited rig, not the previewed one. Asking the preview would make swapping the model
     * accuse the table of entries it never had, and would clear the accusation again the moment the
     * model resolved — the question is about the asset, and so is the answer.
     *
     * <p>The same thing {@code AnimGraphBinding} reports as a diagnostic when a graph binds — but
     * that one only reaches the log, and by then the author is looking at a character rather than at
     * this rig. Normally empty, since a table authored here is authored against these very bones;
     * it fills up when a table is pasted onto a different rig.
     */
    private List<String> missingBones(String selected) {
        Skeleton skeleton = state.skeleton();
        var profile = state.document.profile(selected);
        if (profile == null) {
            return List.of();
        }
        List<String> missing = new ArrayList<>();
        for (SkeletonDocument.Entry entry : profile.entries) {
            if (skeleton.indexOf(entry.bone) < 0 && !missing.contains(entry.bone)) {
                missing.add(entry.bone);
            }
        }
        return missing;
    }

    private ConfiguratorGroup missingGroup(String selected, List<String> missing) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.missing", false);
        group.setLabel(Component.translatable("es.skeleton.missing", missing.size()));
        for (String bone : missing) {
            group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new ButtonConfigurator(
                    "es.skeleton.missing.remove",
                    click -> editor.accept("es.skeleton.edit.clear",
                            () -> state.document.remove(selected, bone)))
                    .setButtonLabel(Component.literal(bone))));
        }
        return group;
    }

    /** The entries this rig cannot resolve — a test hook; see {@link #missingBones}. */
    public List<String> missingBonesForTest() {
        String selected = state.selectedProfile();
        return selected == null ? List.of() : missingBones(selected);
    }
}
