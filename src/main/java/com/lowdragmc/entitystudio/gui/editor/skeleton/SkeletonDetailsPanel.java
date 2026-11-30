package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.skeleton.TranslationRetarget;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRows;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Everything about this rig that is not a bone in a tree: which model to look at it on, the tables it carries, the
 * selected bone, and the selected table's entries in order.
 *
 * <p>Selected Bone is the editor: click a bone anywhere (tree, entry list) and its value, subtree flag and removal
 * are in one box, always in the same place. A version with only per-entry widgets broke that flow: a bone with no
 * entry could only get a value from a right-click menu, and one with an entry had to be found again in a list. The
 * entry list below is the ordered view and deliberately not a second editor. Order is the semantics
 * ({@code BlendProfile.expand} applies entries in sequence and later ones win), so a row shows what only a list can:
 * its position, what it comes out as, and the arrows that move it.
 *
 * <p>This pane must not rebuild on every document change. LDLib2 configurator rows read their supplier once at build
 * time, but a rebuild destroys the field being typed into and these rows commit on every keystroke, so keying the
 * rebuild off the document version lost the keyboard after one character. Both of these are needed: the rebuild is
 * keyed off the pane's structure ({@link #signature()}), which a changed number does not touch; and anything showing
 * a number it does not own is bound to a supplier. A structural change while a field is focused (typing a new name into
 * the profile's Name field renames it and changes the selected profile) is deferred until the keyboard leaves; see
 * {@link #refresh()}.
 */
public class SkeletonDetailsPanel extends UIElement {

    /**
     * A name, a number: what an author reads. Not {@code ColorPattern.GRAY} ({@code #666666}), barely legible against
     * this editor's {@code #1E1E1E} panels.
     */
    private static final int TEXT = 0xFFDCDCDC;
    /** Secondary: a row's index, a hint, a value that is inherited rather than authored. */
    private static final int TEXT_DIM = 0xFF9A9A9A;
    /** The current row. */
    private static final int TEXT_STRONG = 0xFFFFFFFF;
    /** Side of a square icon button. Matches Button's own 14px height, so a row is one line tall. */
    private static final int ICON_BUTTON = 14;
    /** Width of the value column on an entry row (display only; see the class comment). */
    private static final int VALUE_WIDTH = 30;

    private final SkeletonEditorState state;
    private final SkeletonPreviewPanel preview;
    private final Inspector inspector = new Inspector();
    /** Wraps a mutation as one undo step; set by the view. */
    private BiConsumer<String, Runnable> editor = (key, mutation) -> mutation.run();
    /** Where the rig lives: the key the sidecar records its preview subject under. */
    private Supplier<IResourcePath> assetPath = () -> null;

    /**
     * What the pane was last built out of ({@link #signature()}); {@code null} until the first build, rather than a
     * sentinel string (see {@link LiveRowList}).
     */
    @Nullable
    private String builtSignature;
    /** The two lists, which follow the document on their own (see {@link LiveRowList}). */
    @Nullable
    private LiveRowList profileList;

    @Nullable
    private LiveRowList entryList;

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
        // Polled rather than pushed: the preview resolves a frame or two after the document opens with no state change
        // to announce it, and a deferred rebuild has to be retried once focus leaves. One string comparison per tick.
        addEventListener(UIEvents.TICK, e -> refresh());
        rebuild();
    }

    public SkeletonDetailsPanel setEditor(BiConsumer<String, Runnable> editor) {
        this.editor = editor;
        return this;
    }

    public SkeletonDetailsPanel setAssetPath(Supplier<IResourcePath> assetPath) {
        this.assetPath = assetPath;
        return this;
    }

    /**
     * Rebuilds when, and only when, the pane's structure has moved, and never while a field in it holds the keyboard:
     * renaming the profile in its Name field changes the selected profile, a structural change, and without the focus
     * check the first character would destroy the field it was typed into.
     */
    public void refresh() {
        if (signature().equals(builtSignature)) {
            return; // equals(null) is false, so the first call always builds
        }
        if (isChildFocused()) {
            return; // retried next tick: builtSignature still disagrees
        }
        rebuild();
    }

    /** Forces a rebuild, for an undo, which moves every value behind every row's back. */
    public void reload() {
        rebuild();
    }

    /**
     * Everything this pane is built out of, as one string. Deliberately narrow: it leaves out what the pane follows
     * without a rebuild (the two {@link LiveRowList}s, and every supplier-bound number and title), so what is left is
     * what decides which configurators exist, the things that read their supplier once and can go stale.
     */
    private String signature() {
        StringBuilder out = new StringBuilder();
        out.append(state.document.previewSubject())
                .append('|')
                .append(preview.previewOnlyBones().size())
                .append('|')
                .append(state.writable)
                .append('|');
        String selected = state.selectedProfile();
        out.append(selected).append('|');
        if (selected != null) {
            var profile = state.document.profile(selected);
            // the mode decides the Scale field's range, so it is a rebuild and not just a label
            out.append(profile == null ? null : profile.mode)
                    .append('|')
                    .append(missingBones(selected).size())
                    .append('|');
        }
        // The bone, but not its value: typing in Scale changes the value on every keystroke, which would leave a
        // rebuild pending behind the focus gate, and editing a value must never queue one.
        out.append(state.focusedBone());
        return out.toString();
    }

    /** What the profile list is built from: the names, in order, and which is current. */
    private String profilesSignature() {
        return state.document.profileNames() + "|" + state.selectedProfile() + "|" + state.writable;
    }

    /** What the entry list is built from: the bones, in order, their subtree flags, and the focus. */
    private String entriesSignature() {
        StringBuilder out = new StringBuilder();
        out.append(state.selectedProfile()).append('|');
        for (SkeletonDocument.Entry entry : entries()) {
            out.append(entry.bone).append(entry.includeChildren ? "+;" : ";");
        }
        return out.append('|')
                .append(state.focusedBone())
                .append('|')
                .append(state.writable)
                .toString();
    }

    /** A view setting, not an edit: recorded in the library sidecar at once, never in the rig. */
    private void choosePreview(PreviewSubject subject) {
        state.document.setPreviewSubject(subject);
        EditorMeta.setPreview(assetPath.get(), subject, "");
    }

    private void rebuild() {
        builtSignature = signature();
        inspector.clear();
        inspector.inspect(IConfigurable.create(father -> {
            // This chooses a body to look at the rig on, not the rig: the bone tree, the weights and everything saved
            // come from the skeleton asset (Unreal's editor-only USkeleton::PreviewSkeletalMesh). Not through the
            // undo bracket: a view setting the sidecar keeps, not an edit to the rig.
            father.addConfigurator(PreviewRows.subjectRow(
                    "es.preview.subject", () -> state.document.previewSubject(), this::choosePreview));
            var foreign = preview.previewOnlyBones();
            if (!foreign.isEmpty()) {
                father.addConfigurator(previewMismatchGroup(foreign));
            }
            father.addConfigurator(selectedBoneGroup());
            father.addConfigurator(compatibleSkeletonsGroup());
            father.addConfigurator(profilesGroup());
            String selected = state.selectedProfile();
            if (selected != null) {
                father.addConfigurator(entriesGroup());
                var missing = missingBones(selected);
                if (!missing.isEmpty()) {
                    father.addConfigurator(missingGroup(missing));
                }
            }
        }));
    }

    // ------------------------------------------------------------------ row building blocks

    /** One line of a list: a band that can be hovered, selected and filled with whatever it holds. */
    private static UIElement row(boolean selected) {
        UIElement row = new UIElement();
        row.addClass("es-skeleton-list-row");
        if (selected) {
            // A class rather than an inline background, so the "current" colour stays in the stylesheet. Not LDLib2's
            // :selected pseudo-state, which belongs to widgets that own a selection model.
            row.addClass("es-selected");
        }
        row.layout(l -> {
            l.widthPercent(100);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
            l.paddingHorizontal(2);
            l.minHeight(ICON_BUTTON + 2);
        });
        return row;
    }

    /** A square icon-only button: the × and the two arrows on the rows here. */
    private static Button iconButton(IGuiTexture icon, String tip, Runnable onClick) {
        Button button = new Button();
        button.noText()
                .addPreIcon(icon)
                .setOnClick(e -> {
                    // the row underneath is a click target too; a button press is not a row press
                    e.stopPropagation();
                    onClick.run();
                })
                .layout(l -> {
                    l.width(ICON_BUTTON);
                    l.height(ICON_BUTTON);
                    l.flexShrink(0);
                });
        button.style(style -> style.tooltips(Component.translatable(tip)));
        return button;
    }

    /** The item's own name, taking the slack in the row and clipped rather than overflowing it. */
    private static Label rowName(String text, int color) {
        Label label = new Label();
        label.setValue(Component.literal(text));
        label.textStyle(style -> style.textColor(color));
        label.layout(l -> l.flex(1).minWidth(0));
        label.setOverflowVisible(false);
        return label;
    }

    /**
     * A wrapped sentence of explanation; its own element because a group's title cannot wrap.
     *
     * <p>All three text settings are needed. {@code textWrap(WRAP)} alone does nothing on a Label:
     * {@code TextElement.recompute} only wraps at the content width when {@code adaptiveWidth} is off (otherwise it
     * measures against {@code Float.MAX_VALUE}), and without {@code adaptiveHeight} the element keeps one line's height
     * and draws the rest over whatever is below.
     */
    private static UIElement note(Component text) {
        return boundNote(() -> text);
    }

    /**
     * The same, following a supplier: for a sentence about something the author can change while looking at it, which
     * must not wait for a rebuild that may be held off.
     */
    private static UIElement boundNote(Supplier<Component> text) {
        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(text));
        label.textStyle(style -> style.textColor(TEXT_DIM)
                .textWrap(TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true));
        label.layout(l -> l.widthPercent(100).paddingHorizontal(2).paddingVertical(1));
        return label;
    }

    /**
     * A group whose title follows the document (a count, a name that can be renamed under it). {@code setLabel} writes
     * the text once, so such a title went stale exactly while the pane's rebuild was deferred.
     */
    private static void bindTitle(ConfiguratorGroup group, Supplier<Component> title) {
        group.label.bindDataSource(SupplierDataSource.of(title));
    }

    /** Two decimals, without a trailing {@code .00} on the two values almost every bone has. */
    static String format(float weight) {
        if (Math.abs(weight - Math.round(weight)) < 1e-4f) {
            return Integer.toString(Math.round(weight));
        }
        return String.format(Locale.ROOT, "%.2f", weight);
    }

    // ------------------------------------------------------------------ the tables

    /**
     * The rig's tables: which exist, which is being edited, add / drop, and the edited one's name and mode. A rig
     * carries several (an upper-body mask, a hands-only mask, a transition profile); this list is the editor's
     * top-level navigation, and the bone tree shows exactly one of them.
     */
    private ConfiguratorGroup profilesGroup() {
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.profiles", false);
        bindTitle(
                group,
                () -> Component.translatable(
                        "es.skeleton.profiles", state.document.profileNames().size()));

        profileList = new LiveRowList(this::profilesSignature, list -> {
            var names = state.document.profileNames();
            for (int i = 0; i < names.size(); i++) {
                list.addChild(profileRow(names.get(i), i));
            }
            if (names.isEmpty()) {
                list.addChild(note(Component.translatable("es.skeleton.profiles.none")));
            }
        });
        group.addConfigurator(new PanelConfigurator(profileList));
        if (state.writable) {
            Button add = new Button();
            add.setText("es.skeleton.profile.add")
                    .addPreIcon(Icons.ADD)
                    .setOnClick(e -> editor.accept(
                            "es.skeleton.edit.add_profile",
                            () -> state.setSelectedProfile(
                                    state.document.addProfile("Blend Mask", BlendProfileMode.BLEND_MASK))))
                    .setId("es_skeleton_add_profile")
                    .layout(l -> l.widthPercent(100));
            group.addConfigurator(new PanelConfigurator(add));
        }

        if (state.selectedProfile() != null) {
            // These read state.selectedProfile() when they run and never capture the name: this field renames on
            // every keystroke, so a captured name is stale one character in (see below).
            StringConfigurator name = new StringConfigurator(
                    "es.skeleton.profile.name",
                    () -> state.selectedProfile() == null ? "" : state.selectedProfile(),
                    // Refused rather than merged when the name is taken: a graph names a table, so two of one name
                    // would make which one a layer reads depend on map order.
                    value -> editor.accept("es.skeleton.edit.rename_profile", () -> {
                        String current = state.selectedProfile();
                        if (current != null && state.document.renameProfile(current, value)) {
                            state.setSelectedProfile(value.trim());
                        }
                    }),
                    state.selectedProfile(),
                    false);
            name.textField.setId("es_skeleton_profile_name_field");
            group.addConfigurator(ConfiguratorLayouts.shrinkLabel(name));
            SelectorConfigurator<BlendProfileMode> mode = new SelectorConfigurator<>(
                    "es.skeleton.profile.mode",
                    () -> selectedMode(),
                    value -> editor.accept("es.skeleton.edit.mode", () -> {
                        String current = state.selectedProfile();
                        if (current != null) {
                            state.document.setMode(current, value);
                        }
                    }),
                    BlendProfileMode.BLEND_MASK,
                    false,
                    List.of(BlendProfileMode.values()),
                    value -> Component.translatable(value.translationKey()).getString());
            mode.selector.layout(l -> l.widthPercent(100));
            group.addConfigurator(ConfiguratorLayouts.shrinkLabel(mode));
            // Switching the mode changes every bone the author never mentioned (0 for a mask, 1 for the two
            // factors), a whole-rig change with no other visible cause on screen.
            group.addConfigurator(new PanelConfigurator(boundNote(() -> {
                BlendProfileMode current = selectedMode();
                return Component.translatable(
                        "es.skeleton.profile.mode.default",
                        Component.translatable(current.translationKey()),
                        format(current.defaultScale()));
            })));
        }
        return group;
    }

    // ------------------------------------------------------------------ live reads of the selection
    //
    // Nothing in this pane captures the selected profile's name. A rename makes it a different key in the document,
    // the rebuild is deferred while the Name field has the keyboard, and the field commits on every keystroke, so a
    // captured name is stale one character in: a rename applied its first letter and then silently did nothing.

    /** The selected table's mode, or the mask default when nothing is selected. */
    private BlendProfileMode selectedMode() {
        var profile = selectedProfile();
        return profile == null ? BlendProfileMode.BLEND_MASK : profile.mode;
    }

    @Nullable
    private SkeletonDocument.Profile selectedProfile() {
        String selected = state.selectedProfile();
        return selected == null ? null : state.document.profile(selected);
    }

    /** The selected table's entries in order, or empty. */
    private List<SkeletonDocument.Entry> entries() {
        var profile = selectedProfile();
        return profile == null ? List.of() : profile.entries;
    }

    private boolean hasEntry(String bone) {
        String selected = state.selectedProfile();
        return selected != null && state.document.hasEntry(selected, bone);
    }

    @Nullable
    private SkeletonDocument.Entry entryFor(String bone) {
        String selected = state.selectedProfile();
        return selected == null ? null : state.document.entryFor(selected, bone);
    }

    private float scaleOf(String bone) {
        String selected = state.selectedProfile();
        return selected == null ? 0f : state.document.scaleOf(selected, bone);
    }

    /** Runs a mutation against whatever table is selected when the click happens, or not at all. */
    private void onSelected(Consumer<String> mutation) {
        String selected = state.selectedProfile();
        if (selected != null) {
            mutation.accept(selected);
        }
    }

    private UIElement profileRow(String name, int index) {
        boolean selected = name.equals(state.selectedProfile());
        UIElement row = row(selected);
        row.setId("es_skeleton_profile_" + index);
        row.addEventListener(UIEvents.MOUSE_DOWN, e -> state.setSelectedProfile(name));
        row.addChild(rowName(name, selected ? TEXT_STRONG : TEXT));
        // How many bones this profile names: the one fact worth seeing about a profile you are not editing.
        // adaptiveWidth explicitly: bindDataSource fills the text after layout has run, so a label left to size
        // itself measured the empty string and the column never appeared.
        Label count = new Label();
        count.bindDataSource(SupplierDataSource.of(() -> {
            var profile = state.document.profile(name);
            return Component.literal(String.valueOf(profile == null ? 0 : profile.entries.size()));
        }));
        count.textStyle(style -> style.textColor(TEXT_DIM).adaptiveWidth(true));
        count.style(style -> style.tooltips(Component.translatable("es.skeleton.profile.entry_count")));
        count.layout(l -> l.flexShrink(0).paddingHorizontal(2));
        row.addChild(count);
        if (state.writable) {
            Button remove = iconButton(
                    Icons.CLOSE,
                    "es.skeleton.profile.remove",
                    () -> editor.accept("es.skeleton.edit.remove_profile", () -> state.document.removeProfile(name)));
            remove.setId("es_skeleton_profile_remove_" + index);
            row.addChild(remove);
        }
        return row;
    }

    // ------------------------------------------------------------------ compatible skeletons

    private String compatibleSignature() {
        return state.document.compatibleWith() + "|" + state.writable;
    }

    private ConfiguratorGroup compatibleSkeletonsGroup() {
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.compatible", false);
        group.setId("es_skeleton_compatible");
        bindTitle(
                group,
                () -> Component.translatable(
                        "es.skeleton.compatible",
                        state.document.compatibleWith().size()));
        LiveRowList compatList = new LiveRowList(this::compatibleSignature, list -> {
            List<String> refs = state.document.compatibleWith();
            for (int i = 0; i < refs.size(); i++) {
                String ref = refs.get(i);
                UIElement row = row(false);
                row.setId("es_skeleton_compat_" + i);
                String labelText = AssetLookup.displayName(ref);
                UIElement nameLabel = rowName(labelText.isEmpty() ? ref : labelText, TEXT);
                nameLabel.style(style -> style.tooltips(Component.literal(ref)));
                row.addChild(nameLabel);
                if (state.writable) {
                    Button remove = iconButton(
                            Icons.CLOSE,
                            "es.skeleton.compatible.remove",
                            () -> editor.accept(
                                    "es.skeleton.edit.remove_compatible",
                                    () -> state.document.removeCompatibleSkeleton(ref)));
                    remove.setId("es_skeleton_compat_remove_" + i);
                    row.addChild(remove);
                }
                list.addChild(row);
            }
            if (refs.isEmpty()) {
                list.addChild(note(Component.translatable("es.skeleton.compatible.none")));
            }
        });
        group.addConfigurator(new PanelConfigurator(compatList));
        if (state.writable) {
            var picker = AssetPickers.row("es.skeleton.compatible.add", ESAssetKinds.SKELETON, () -> "", ref -> {
                if (ref != null && !ref.isEmpty()) {
                    editor.accept("es.skeleton.edit.add_compatible", () -> state.document.addCompatibleSkeleton(ref));
                }
            });
            picker.setId("es_skeleton_compat_add");
            group.addConfigurator(ConfiguratorLayouts.shrinkLabel(picker));
        }
        return group;
    }

    // ------------------------------------------------------------------ the selected bone

    /**
     * The editor: whatever bone is selected (tree or entry list), its value is set here, in the same place whether or
     * not the bone is in the table yet. Typing a Scale for a bone with no entry creates one
     * ({@link SkeletonDocument#setScale}): select, type, done. The tree's right-click menu is a shortcut for the two
     * common values, not the way in.
     */
    private ConfiguratorGroup selectedBoneGroup() {
        String bone = state.focusedBone();
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.selected", false);
        group.setId("es_skeleton_selected_bone");
        if (bone == null || bone.isEmpty()) {
            group.setLabel(Component.translatable("es.skeleton.selected.none"));
            group.addConfigurator(new PanelConfigurator(note(Component.translatable("es.skeleton.selected.hint"))));
            return group;
        }
        group.setLabel(Component.translatable("es.skeleton.selected", bone));
        // Per-bone translation retargeting mode (always editable for a focused bone, independent of blend profiles)
        SelectorConfigurator<TranslationRetarget> retargetMode = new SelectorConfigurator<>(
                "es.skeleton.retarget.mode",
                () -> state.document.translationRetarget(bone),
                value -> {
                    if (state.writable && value != null) {
                        editor.accept(
                                "es.skeleton.edit.retarget",
                                () -> state.document.setTranslationRetarget(bone, value, false));
                    }
                },
                state.document.translationRetarget(bone),
                true,
                List.of(TranslationRetarget.values()),
                value -> Component.translatable(
                                "es.skeleton.retarget.mode." + value.name().toLowerCase(Locale.ROOT))
                        .getString());
        retargetMode.setId("es_skeleton_retarget_mode");
        retargetMode.selector.layout(l -> l.widthPercent(100));
        retargetMode.setActive(state.writable);
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(retargetMode));

        if (state.writable) {
            Button applySubtree = new Button();
            applySubtree.setId("es_skeleton_retarget_subtree");
            applySubtree.setText("es.skeleton.retarget.apply_subtree");
            applySubtree.setOnClick(e -> {
                TranslationRetarget current = state.document.translationRetarget(bone);
                editor.accept(
                        "es.skeleton.edit.retarget", () -> state.document.setTranslationRetarget(bone, current, true));
            });
            applySubtree.layout(l -> l.widthPercent(100));
            group.addConfigurator(new PanelConfigurator(applySubtree));
        }

        if (state.selectedProfile() == null) {
            return group;
        }
        // Bound: typing a value here creates the entry, and whether a bone has an entry is not part of the pane's
        // signature, so nothing rebuilds this row when it stops being true.
        group.addConfigurator(new PanelConfigurator(boundNote(() -> hasEntry(bone)
                ? Component.empty()
                : Component.translatable("es.skeleton.selected.absent", format(state.weightOf(bone))))));
        boolean isMask = selectedMode().isMask();
        NumberConfigurator scale = new NumberConfigurator(
                "es.skeleton.scale",
                () -> scaleOf(bone),
                value -> editor.accept("es.skeleton.edit.scale", () -> {
                    String current = state.selectedProfile();
                    if (current != null) {
                        state.document.setScale(current, bone, value.floatValue());
                    }
                }),
                // forceUpdate: without it the row reads its supplier once, so a value changed without changing the
                // pane's shape (the tree's "Include Bone and Children" on the selected bone) left it stale, and the
                // next keystroke here wrote the stale number back over the edit. Not fixed by widening signature():
                // an edit must never queue a rebuild. Safe while typing because NumberConfigurator's passive update
                // returns early when the value equals what this field last committed.
                scaleOf(bone),
                true);
        // masks are alphas and cannot exceed 1; the two factors are multipliers and can, which is the case the
        // viewport paints in its own colour
        scale.setRange(0f, isMask ? 1f : 4f).setWheel(0.05f);
        scale.setId("es_skeleton_scale");
        // the field, not the row: a test that clicks the row's centre lands on the label half
        scale.textField.setId("es_skeleton_scale_field");
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(scale));

        BooleanConfigurator children = new BooleanConfigurator(
                "es.skeleton.include_children",
                () -> {
                    var entry = entryFor(bone);
                    return entry != null && entry.includeChildren;
                },
                value -> editor.accept("es.skeleton.edit.include_children", () -> {
                    String current = state.selectedProfile();
                    if (current != null) {
                        state.document.setIncludeChildren(current, bone, value);
                    }
                }),
                // live for the same reason as Scale above
                false,
                true);
        children.setId("es_skeleton_include_children");
        children.setTips(Component.translatable("es.skeleton.include_children.tip"));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(children));
        // No "Remove From This Profile" here: the bone's entry row (highlighted, below) already has an × for it, and a
        // second button was one more thing to read that appeared and disappeared as the entry came and went.
        return group;
    }

    // ------------------------------------------------------------------ the entries

    /**
     * Every authored entry, in application order; not a second editor (see the class comment). Later entries win, so
     * an author who adds "the arm" after "not the hand" has undone the second, and this list is the only way to see
     * and fix that.
     */
    private ConfiguratorGroup entriesGroup() {
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.entries", false);
        bindTitle(
                group,
                () -> Component.translatable("es.skeleton.entries", entries().size()));
        entryList = new LiveRowList(this::entriesSignature, list -> {
            var entries = entries();
            for (int i = 0; i < entries.size(); i++) {
                list.addChild(entryRow(entries.get(i), i, entries.size()));
            }
            if (entries.isEmpty()) {
                list.addChild(note(Component.translatable("es.skeleton.entries.none")));
            }
        });
        group.addConfigurator(new PanelConfigurator(entryList));
        return group;
    }

    private UIElement entryRow(SkeletonDocument.Entry entry, int index, int count) {
        boolean focused = entry.bone.equals(state.focusedBone());
        UIElement row = row(focused);
        row.setId("es_skeleton_entry_" + index);
        row.addEventListener(UIEvents.MOUSE_DOWN, e -> state.setFocusedBone(entry.bone));
        row.style(style -> style.tooltips(Component.translatable("es.skeleton.entry.tip")));

        // the position, because the position is the semantics. An explicit width: beside a name that takes all the
        // slack, an adaptive one measured to nothing and the column never appeared.
        Label order = new Label();
        order.setValue(Component.literal((index + 1) + "."));
        order.textStyle(style -> style.textColor(TEXT_DIM));
        order.layout(l -> l.width(11).flexShrink(0));
        row.addChild(order);

        // A "+" after the name rather than a checkbox: the flag is toggled in the Selected Bone box, and a second
        // control here made this list a second editor that could disagree with the first.
        row.addChild(rowName(entry.bone + (entry.includeChildren ? " +" : ""), focused ? TEXT_STRONG : TEXT));

        // Bound, not read once: the value is edited above, and rebuilding on every keystroke destroys the field being
        // typed into.
        Label value = new Label();
        value.bindDataSource(SupplierDataSource.of(() -> Component.literal(format(scaleOf(entry.bone)))));
        value.textStyle(style -> style.textColor(focused ? TEXT_STRONG : TEXT));
        value.layout(l -> l.width(VALUE_WIDTH).flexShrink(0));
        row.addChild(value);

        if (state.writable) {
            Button earlier = iconButton(
                    Icons.UP,
                    "es.skeleton.entry.earlier",
                    () -> editor.accept(
                            "es.skeleton.edit.reorder",
                            () -> onSelected(current -> state.document.moveEarlier(current, entry))));
            earlier.setId("es_skeleton_entry_up_" + index);
            earlier.setActive(index > 0);
            row.addChild(earlier);

            Button later = iconButton(
                    Icons.DOWN,
                    "es.skeleton.entry.later",
                    () -> editor.accept(
                            "es.skeleton.edit.reorder",
                            () -> onSelected(current -> state.document.moveLater(current, entry))));
            later.setId("es_skeleton_entry_down_" + index);
            later.setActive(index < count - 1);
            row.addChild(later);

            Button remove = iconButton(
                    Icons.CLOSE,
                    "es.skeleton.entry.remove",
                    () -> editor.accept(
                            "es.skeleton.edit.clear",
                            () -> onSelected(current -> state.document.remove(current, entry.bone))));
            remove.setId("es_skeleton_entry_remove_" + index);
            row.addChild(remove);
        }
        return row;
    }

    // ------------------------------------------------------------------ warnings

    /**
     * How the previewed body differs from the rig being edited: a warning, not a setting. Point the Preview Model at a
     * different character and the viewport fills with bones that can never take a weight; without this the only
     * symptom was a skeleton that refused to colour.
     */
    private ConfiguratorGroup previewMismatchGroup(List<String> foreign) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.preview_mismatch", false);
        group.setLabel(Component.translatable("es.skeleton.preview_mismatch", foreign.size()));
        group.addConfigurator(new PanelConfigurator(note(Component.translatable("es.skeleton.preview_mismatch.tip"))));
        return group;
    }

    /**
     * Entries naming a bone this skeleton does not have. The edited rig, not the previewed one: asking the preview
     * would make swapping the model flag entries the table never had.
     *
     * <p>{@code AnimGraphBinding} reports the same as a diagnostic when a graph binds, but that only reaches the log.
     * Normally empty; it fills up when a table is pasted onto a different rig.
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

    private ConfiguratorGroup missingGroup(List<String> missing) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.missing", false);
        group.setLabel(Component.translatable("es.skeleton.missing", missing.size()));
        UIElement list = new UIElement();
        list.addClass("es-skeleton-list");
        list.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        for (String bone : missing) {
            UIElement row = row(false);
            row.addChild(rowName(bone, TEXT_DIM));
            row.addChild(iconButton(
                    Icons.CLOSE,
                    "es.skeleton.missing.remove",
                    () -> editor.accept(
                            "es.skeleton.edit.clear",
                            () -> onSelected(current -> state.document.remove(current, bone)))));
            list.addChild(row);
        }
        group.addConfigurator(new PanelConfigurator(list));
        return group;
    }
}
