package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRows;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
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
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Everything about this rig that is not a bone in a tree: which model to look at it on, the tables
 * it carries, the bone that is selected, and the selected table's entries <b>in order</b>.
 *
 * <h2>One place to edit, one place to read</h2>
 *
 * <p>⚠️ <b>Selected Bone is the editor.</b> Click a bone anywhere — the tree, the entry list — and
 * its value, its subtree flag and its removal are in one box that is always in the same place. That
 * is the flow this editor is for, and a version of this pane that offered only per-entry widgets
 * broke it: a bone with no entry yet had nowhere to be given a value except a right-click menu, and
 * a bone that had one had to be found again in a list to change it.
 *
 * <p>The <b>entry list</b> below it is the ordered view, and is deliberately not a second editor.
 * Order <i>is</i> the semantics — {@code BlendProfile.expand} applies entries in sequence and later
 * ones win — so a row shows the things only a list can show: where it sits, what it comes out as,
 * and the two arrows that move it.
 *
 * <h2>⚠️ Why this pane must not rebuild whenever the document changes</h2>
 *
 * <p>LDLib2 configurator rows read their supplier once, at build time, so a value edited elsewhere
 * would go on showing the old number unless the pane is rebuilt. But a rebuild <b>destroys the
 * widget being typed into</b>, and these rows commit on every keystroke — so keying the rebuild off
 * the document version, which every keystroke bumps, made every field in this pane lose the keyboard
 * after one character. Two things fix it and both are needed:
 *
 * <ul>
 *   <li>the rebuild is keyed off the pane's <b>structure</b> ({@link #signature()}) rather than off
 *       the document version, so changing a number changes nothing this pane is built out of; and</li>
 *   <li>anything displaying a number it does not own is <b>bound to a supplier</b>, so it follows the
 *       document without anybody rebuilding anything.</li>
 * </ul>
 *
 * <p>A structural change while a field <i>is</i> focused — typing a value into a bone that had no
 * entry creates one — is <b>deferred</b> until the keyboard leaves; see {@link #refresh()}.
 */
public class SkeletonDetailsPanel extends UIElement {

    /**
     * A name, a number: what an author reads.
     *
     * <p>⚠️ Not {@code ColorPattern.GRAY}, which is {@code #666666} — against this editor's
     * {@code #1E1E1E} panels that is barely legible, and it was being used for every row's name.
     */
    private static final int TEXT = 0xFFDCDCDC;
    /** Secondary: a row's index, a hint, a value that is inherited rather than authored. */
    private static final int TEXT_DIM = 0xFF9A9A9A;
    /** The current row. */
    private static final int TEXT_STRONG = 0xFFFFFFFF;
    /** Side of a square icon button. Matches Button's own 14px height, so a row is one line tall. */
    private static final int ICON_BUTTON = 14;
    /** Width of the value column on an entry row — display only; see the class comment. */
    private static final int VALUE_WIDTH = 30;

    private final SkeletonEditorState state;
    private final SkeletonPreviewPanel preview;
    private final Inspector inspector = new Inspector();
    /** Wraps a mutation as one undo step; set by the view. */
    private java.util.function.BiConsumer<String, Runnable> editor = (key, mutation) -> mutation.run();
    /** Where the rig lives — the key the sidecar records its preview subject under. */
    private java.util.function.Supplier<IResourcePath> assetPath = () -> null;

    /**
     * What the pane was last built out of; see {@link #signature()}. {@code null} until the first
     * build.
     *
     * <p>⚠️ <b>null, not a magic string.</b> A "no value can equal this" sentinel here wants to be a
     * raw NUL, which compiles and runs perfectly and makes the whole file <b>binary to git</b> — a
     * trap this package has now walked into four times. {@code null} cannot be typed wrong.
     */
    @org.jetbrains.annotations.Nullable
    private String builtSignature;
    /** The two lists, which follow the document on their own — see {@link LiveRowList}. */
    @org.jetbrains.annotations.Nullable
    private LiveRowList profileList;
    @org.jetbrains.annotations.Nullable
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
        // Polled rather than pushed: the preview resolves a frame or two after the document opens and
        // no state change accompanies it, and a deferred rebuild has to be retried once focus leaves.
        // refresh() compares one string, so this costs nothing on a tick where nothing has moved.
        addEventListener(UIEvents.TICK, e -> refresh());
        rebuild();
    }

    public SkeletonDetailsPanel setEditor(java.util.function.BiConsumer<String, Runnable> editor) {
        this.editor = editor;
        return this;
    }

    public SkeletonDetailsPanel setAssetPath(java.util.function.Supplier<IResourcePath> assetPath) {
        this.assetPath = assetPath;
        return this;
    }

    /**
     * Rebuilds when — and only when — the pane's own structure has moved, and never while a field in
     * it holds the keyboard.
     *
     * <p>⚠️ The focus check is not politeness. Typing into a bone that has no entry creates one,
     * which <i>is</i> a structural change; without this, the first character an author typed
     * destroyed the field they were typing it into.
     */
    public void refresh() {
        if (signature().equals(builtSignature)) {
            return;   // equals(null) is false, so the first call always builds
        }
        if (isChildFocused()) {
            return;   // retried next tick — builtSignature still disagrees, so nothing is lost
        }
        rebuild();
    }

    /** Forces a rebuild — for an undo, which moves every value behind every row's back. */
    public void reload() {
        rebuild();
    }

    /**
     * Everything this pane is <b>built out of</b>, as one string.
     *
     * <p>⚠️ Deliberately narrow. It excludes everything the pane can follow without being rebuilt:
     * <ul>
     *   <li>the two <b>lists</b>, which are {@link LiveRowList}s and refresh themselves — a rebuild
     *       held off because a field has the keyboard used to freeze them too, so setting a value on
     *       a bone with no entry created one that the entry list did not show, and renaming a
     *       profile left the old name in the profile list;</li>
     *   <li>every <b>number and title</b> that this pane displays but does not own, which are
     *       supplier-bound.</li>
     * </ul>
     * What is left is what genuinely decides which <i>configurators</i> exist — and those are the
     * things that read their supplier once and can therefore go stale.
     */
    private String signature() {
        StringBuilder out = new StringBuilder();
        out.append(state.document.previewSubject()).append('|')
                .append(preview.previewOnlyBones().size()).append('|')
                .append(state.writable).append('|');
        String selected = state.selectedProfile();
        out.append(selected).append('|');
        if (selected != null) {
            var profile = state.document.profile(selected);
            // the mode decides the Scale field's range, so it is a rebuild and not just a label
            out.append(profile == null ? null : profile.mode).append('|')
                    .append(missingBones(selected).size()).append('|');
        }
        // ⚠️ The bone, but NOT what it is worth. A value belongs to a field that is live (see
        // below), not to the signature: putting it here makes typing in Scale — which bumps the
        // document version on every keystroke — leave a rebuild pending behind the focus gate, and
        // this pane's whole contract is that editing a value never queues one.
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
        return out.append('|').append(state.focusedBone()).append('|').append(state.writable)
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
            // ⚠️ This chooses a BODY to look at the rig on. It does not choose the rig — the bone
            // tree, every weight and everything saved come from the skeleton asset itself. Unreal
            // keeps the same field on its Skeleton for the same purpose
            // (USkeleton::PreviewSkeletalMesh, Skeleton.h:578, editor-only).
            // One subject, two ways to name it — a Source Model whole, or a Prefab as assembled.
            // Not through the undo bracket: a view setting the sidecar keeps, not an edit to the rig.
            father.addConfigurator(new AssetRefConfigurator<>("es.skeleton.preview_source",
                    () -> state.document.previewSubject().sourceRef(),
                    source -> choosePreview(PreviewSubject.source(source)),
                    SourceModelResource.INSTANCE, SourceModel.class, name -> Icons.MESH));
            father.addConfigurator(PreviewRows.prefabRow("es.skeleton.preview_prefab",
                    () -> state.document.previewSubject().prefabId(),
                    id -> choosePreview(PreviewSubject.prefab(id))));
            var foreign = preview.previewOnlyBones();
            if (!foreign.isEmpty()) {
                father.addConfigurator(previewMismatchGroup(foreign));
            }
            father.addConfigurator(profilesGroup());
            String selected = state.selectedProfile();
            if (selected != null) {
                father.addConfigurator(selectedBoneGroup());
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
            // ⚠️ A class rather than an inline background, so which colour "current" is stays in the
            // stylesheet with every other state in this editor. LDLib2's own :selected pseudo-state
            // belongs to widgets that own a selection model; these rows are drawn by us.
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

    /** A square button that is only an icon — the × and the two arrows on every row here. */
    private static Button iconButton(IGuiTexture icon, String tip, Runnable onClick) {
        Button button = new Button();
        button.noText().addPreIcon(icon)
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
     * A wrapped sentence of explanation. Its own element because a group's title cannot wrap — which
     * is how every one of these used to be a line of text cut off mid-word at the pane's edge.
     *
     * <p>⚠️ <b>All three settings are needed.</b> {@code textWrap(WRAP)} alone does nothing on a
     * Label: {@code TextElement.recompute} only wraps at the content width when
     * {@code adaptiveWidth} is <b>off</b> (otherwise the width it measures against is
     * {@code Float.MAX_VALUE}), and without {@code adaptiveHeight} the element keeps one line's
     * height and draws the rest of the sentence over whatever is below it.
     */
    private static UIElement note(Component text) {
        return boundNote(() -> text);
    }

    /**
     * The same, following a supplier — for a sentence about something the author can change while
     * looking at it, which must not wait for a rebuild that may be being held off.
     */
    private static UIElement boundNote(java.util.function.Supplier<Component> text) {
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
     * A group whose title follows the document — a count, a name that can be renamed under it.
     *
     * <p>{@code setLabel} writes the text once, so a group titled "1 Blend Profiles" or
     * "Selected Bone — b_Head_05" went stale exactly when the pane's rebuild was being deferred.
     */
    private static void bindTitle(ConfiguratorGroup group, java.util.function.Supplier<Component> title) {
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
     * The rig's tables: what exists, which one is being edited, how to add or drop one, and — for
     * the one being edited — its name and its mode.
     *
     * <p>A rig carries several; an upper-body mask and a "hands only" mask and a transition profile
     * all belong to the same skeleton. This list is the editor's top-level navigation, and the bone
     * tree beside it is always showing exactly one of them.
     */
    private ConfiguratorGroup profilesGroup() {
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.profiles", false);
        bindTitle(group, () -> Component.translatable("es.skeleton.profiles",
                state.document.profileNames().size()));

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
                    .setOnClick(e -> editor.accept("es.skeleton.edit.add_profile",
                            () -> state.setSelectedProfile(state.document.addProfile(
                                    "Blend Mask", BlendProfileMode.BLEND_MASK))))
                    .setId("es_skeleton_add_profile")
                    .layout(l -> l.widthPercent(100));
            group.addConfigurator(new PanelConfigurator(add));
        }

        if (state.selectedProfile() != null) {
            // ⚠️ Every one of these reads state.selectedProfile() at the moment it runs, and none of
            // them captures the name. A renamed profile is a DIFFERENT key in the document, and this
            // field renames on every keystroke — so a captured name is stale one character in, and
            // the setter then renames a profile that no longer exists. Typing "Torso" over
            // "UpperBody" left it called "T" and every later keystroke did nothing at all.
            StringConfigurator name = new StringConfigurator(
                    "es.skeleton.profile.name",
                    () -> state.selectedProfile() == null ? "" : state.selectedProfile(),
                    // Refused rather than merged when the name is taken: a graph names a table, so
                    // two of one name would make which one a layer reads depend on map order.
                    value -> editor.accept("es.skeleton.edit.rename_profile", () -> {
                        String current = state.selectedProfile();
                        if (current != null && state.document.renameProfile(current, value)) {
                            state.setSelectedProfile(value.trim());
                        }
                    }),
                    state.selectedProfile(), false);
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
                    BlendProfileMode.BLEND_MASK, false,
                    List.of(BlendProfileMode.values()),
                    value -> Component.translatable(value.translationKey()).getString());
            mode.selector.layout(l -> l.widthPercent(100));
            group.addConfigurator(ConfiguratorLayouts.shrinkLabel(mode));
            // Not decoration: switching the mode silently changes every bone the author never
            // mentioned (0 for a mask, 1 for the two factors), which is a whole-rig change with no
            // other visible cause on screen.
            group.addConfigurator(new PanelConfigurator(boundNote(() -> {
                BlendProfileMode current = selectedMode();
                return Component.translatable("es.skeleton.profile.mode.default",
                        Component.translatable(current.translationKey()),
                        format(current.defaultScale()));
            })));
        }
        return group;
    }

    // ------------------------------------------------------------------ live reads of the selection
    //
    // ⚠️ Nothing in this pane captures the selected profile's NAME. A rename makes it a different key
    // in the document, this pane's rebuild is deferred while the Name field has the keyboard, and the
    // field commits on every keystroke — so a captured name is stale one character in. It cost a
    // rename that only applied its first letter and then silently did nothing.

    /** The selected table's mode, or the mask default when nothing is selected. */
    private BlendProfileMode selectedMode() {
        var profile = selectedProfile();
        return profile == null ? BlendProfileMode.BLEND_MASK : profile.mode;
    }

    @org.jetbrains.annotations.Nullable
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

    @org.jetbrains.annotations.Nullable
    private SkeletonDocument.Entry entryFor(String bone) {
        String selected = state.selectedProfile();
        return selected == null ? null : state.document.entryFor(selected, bone);
    }

    private float scaleOf(String bone) {
        String selected = state.selectedProfile();
        return selected == null ? 0f : state.document.scaleOf(selected, bone);
    }

    /** Runs a mutation against whatever table is selected <b>when the click happens</b>, or not at all. */
    private void onSelected(java.util.function.Consumer<String> mutation) {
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
        // How many bones this profile names — the one fact worth seeing about a profile you are NOT
        // editing, since the group below only ever describes the one you are.
        //
        // ⚠️ adaptiveWidth explicitly: bindDataSource fills the text after layout has already run,
        // so a label left to size itself measured the empty string and the column never appeared.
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
            Button remove = iconButton(Icons.CLOSE, "es.skeleton.profile.remove",
                    () -> editor.accept("es.skeleton.edit.remove_profile",
                            () -> state.document.removeProfile(name)));
            remove.setId("es_skeleton_profile_remove_" + index);
            row.addChild(remove);
        }
        return row;
    }

    // ------------------------------------------------------------------ the selected bone

    /**
     * <b>The editor.</b> Whatever bone is selected — in the tree, in the entry list — this is where
     * its value is set, and it is in the same place whether or not that bone is already in the table.
     *
     * <p>⚠️ Typing a Scale for a bone with no entry <b>creates</b> one
     * ({@link SkeletonDocument#setScale}), which is what makes this the workflow rather than a
     * read-out: select, type, done. The tree's right-click menu is a shortcut for the two common
     * values, not the way in — which is briefly what it became.
     */
    private ConfiguratorGroup selectedBoneGroup() {
        String bone = state.focusedBone();
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.selected", false);
        group.setId("es_skeleton_selected_bone");
        if (bone == null || bone.isEmpty()) {
            group.setLabel(Component.translatable("es.skeleton.selected.none"));
            group.addConfigurator(new PanelConfigurator(
                    note(Component.translatable("es.skeleton.selected.hint"))));
            return group;
        }
        group.setLabel(Component.translatable("es.skeleton.selected", bone));
        // ⚠️ Bound, and it must be: typing a value here CREATES the entry, so this sentence stops
        // being true under the author's fingers — while the pane's own rebuild is being held off
        // precisely because they are typing.
        group.addConfigurator(new PanelConfigurator(boundNote(() ->
                hasEntry(bone)
                        ? Component.empty()
                        : Component.translatable("es.skeleton.selected.absent",
                                format(state.weightOf(bone))))));
        boolean isMask = selectedMode().isMask();
        NumberConfigurator scale = new NumberConfigurator("es.skeleton.scale",
                () -> scaleOf(bone),
                value -> editor.accept("es.skeleton.edit.scale", () -> {
                    String current = state.selectedProfile();
                    if (current != null) {
                        state.document.setScale(current, bone, value.floatValue());
                    }
                }),
                // ⚠️⚠️ forceUpdate. This row is built once and reads its supplier once, so a value
                // changed WITHOUT changing the pane's shape left it stale — the tree's own "Include
                // Bone and Children" on the bone already selected does exactly that, and the next
                // keystroke here then wrote the stale number back over the edit. Not fixed by
                // widening signature(): a rebuild must never be queued by an edit, which this pane's
                // own scenario pins. Safe while typing because NumberConfigurator's passive update
                // returns early when the value already equals what this field last committed.
                scaleOf(bone), true);
        // masks are alphas and cannot exceed 1; the two factors are multipliers and can, which is
        // exactly the case the viewport paints in its own colour
        scale.setRange(0f, isMask ? 1f : 4f).setWheel(0.05f);
        // ⚠️⚠️ Live while unfocused. These two rows are built once and read their supplier once, so
        // an edit that changed the value WITHOUT changing the pane's shape left them stale — the
        // tree's own "Include Bone and Children" on the bone already selected does exactly that,
        // and the next keystroke in Scale then wrote the stale number back over the edit. Refreshed
        // here rather than by widening signature(), because a rebuild must never be queued by an
        // edit: the guard is the same one BranchFilterEntryConfigurator uses — never push a value
        // into a field whose own text the author is in the middle of.
        scale.setId("es_skeleton_scale");
        // the field, not the row: a test that clicks the row's centre lands on the label half
        scale.textField.setId("es_skeleton_scale_field");
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(scale));

        BooleanConfigurator children = new BooleanConfigurator("es.skeleton.include_children",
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
                false, true);
        children.setId("es_skeleton_include_children");
        children.setTips(Component.translatable("es.skeleton.include_children.tip"));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(children));
        // ⚠️ No "Remove From This Profile" here. Every entry's row already carries an × that does
        // exactly this, and the bone whose entry it would remove is the highlighted row two groups
        // down — a second button for it was one more thing to read and one more thing that could
        // appear and disappear as an entry came and went.
        return group;
    }

    // ------------------------------------------------------------------ the entries

    /**
     * Every authored entry, in application order.
     *
     * <p>⚠️ Not a second editor — see the class comment. A row shows what only a <i>list</i> can
     * show: its position, whether it carries its subtree, what it comes out as, and the two arrows.
     * {@code BlendProfile.expand} applies entries in sequence and later ones win, so an author who
     * adds "the arm" after "not the hand" has silently undone the second one and has no other way to
     * see or fix it.
     */
    private ConfiguratorGroup entriesGroup() {
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.entries", false);
        bindTitle(group, () -> Component.translatable("es.skeleton.entries", entries().size()));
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

        // the position, because the position is the semantics. ⚠️ An explicit width: beside a name
        // that takes all the slack, an adaptive one measured to nothing and the column never appeared.
        Label order = new Label();
        order.setValue(Component.literal((index + 1) + "."));
        order.textStyle(style -> style.textColor(TEXT_DIM));
        order.layout(l -> l.width(11).flexShrink(0));
        row.addChild(order);

        // ⚠️ A "+" after the name rather than a checkbox widget. The flag is toggled in the Selected
        // Bone box above; a second control for it down here is how this list turned into a second
        // editor that could disagree with the first one.
        row.addChild(rowName(entry.bone + (entry.includeChildren ? " +" : ""),
                focused ? TEXT_STRONG : TEXT));

        // ⚠️ Bound, not read once. The value is edited above, and a label read at build time would go
        // on showing the old number until something forced a rebuild — and forcing one on every
        // keystroke is what used to destroy the field being typed into.
        Label value = new Label();
        value.bindDataSource(SupplierDataSource.of(() ->
                Component.literal(format(scaleOf(entry.bone)))));
        value.textStyle(style -> style.textColor(focused ? TEXT_STRONG : TEXT));
        value.layout(l -> l.width(VALUE_WIDTH).flexShrink(0));
        row.addChild(value);

        if (state.writable) {
            Button earlier = iconButton(Icons.UP, "es.skeleton.entry.earlier",
                    () -> editor.accept("es.skeleton.edit.reorder",
                            () -> onSelected(current -> state.document.moveEarlier(current, entry))));
            earlier.setId("es_skeleton_entry_up_" + index);
            earlier.setActive(index > 0);
            row.addChild(earlier);

            Button later = iconButton(Icons.DOWN, "es.skeleton.entry.later",
                    () -> editor.accept("es.skeleton.edit.reorder",
                            () -> onSelected(current -> state.document.moveLater(current, entry))));
            later.setId("es_skeleton_entry_down_" + index);
            later.setActive(index < count - 1);
            row.addChild(later);

            Button remove = iconButton(Icons.CLOSE, "es.skeleton.entry.remove",
                    () -> editor.accept("es.skeleton.edit.clear",
                            () -> onSelected(current -> state.document.remove(current, entry.bone))));
            remove.setId("es_skeleton_entry_remove_" + index);
            row.addChild(remove);
        }
        return row;
    }

    // ------------------------------------------------------------------ warnings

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
        group.addConfigurator(new PanelConfigurator(
                note(Component.translatable("es.skeleton.preview_mismatch.tip"))));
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

    private ConfiguratorGroup missingGroup(List<String> missing) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.missing", false);
        group.setLabel(Component.translatable("es.skeleton.missing", missing.size()));
        UIElement list = new UIElement();
        list.addClass("es-skeleton-list");
        list.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        for (String bone : missing) {
            UIElement row = row(false);
            row.addChild(rowName(bone, TEXT_DIM));
            row.addChild(iconButton(Icons.CLOSE, "es.skeleton.missing.remove",
                    () -> editor.accept("es.skeleton.edit.clear",
                            () -> onSelected(current -> state.document.remove(current, bone)))));
            list.addChild(row);
        }
        group.addConfigurator(new PanelConfigurator(list));
        return group;
    }

    /** The entries this rig cannot resolve — a test hook; see {@link #missingBones}. */
    public List<String> missingBonesForTest() {
        String selected = state.selectedProfile();
        return selected == null ? List.of() : missingBones(selected);
    }

    /** Whether a field in this pane holds the keyboard — a test hook; see {@link #refresh()}. */
    public boolean isEditing() {
        return isChildFocused();
    }

    /** What the pane would be rebuilt from right now — a test hook; see {@link #signature()}. */
    public String signatureForTest() {
        return signature();
    }

    /** What the pane was last built from — a test hook: equal to the above means it is up to date. */
    public String builtSignatureForTest() {
        return builtSignature;
    }

    /** The bones the entry list is <b>showing</b> — a test hook, read off its rows and not the document. */
    public List<String> entryRowsForTest() {
        List<String> bones = new ArrayList<>();
        if (entryList != null) {
            for (UIElement child : entryList.getChildren()) {
                if (child.getId() != null && child.getId().startsWith("es_skeleton_entry_")) {
                    bones.add(child.getChildren().stream()
                            .filter(Label.class::isInstance).map(Label.class::cast)
                            .skip(1).findFirst()
                            .map(label -> label.getValue().getString().replace(" +", ""))
                            .orElse(""));
                }
            }
        }
        return bones;
    }

    /** The names the profile list is <b>showing</b> — a test hook, read off its rows. */
    public List<String> profileRowsForTest() {
        List<String> names = new ArrayList<>();
        if (profileList != null) {
            for (UIElement child : profileList.getChildren()) {
                if (child.getId() != null && child.getId().startsWith("es_skeleton_profile_")) {
                    names.add(child.getChildren().stream()
                            .filter(Label.class::isInstance).map(Label.class::cast)
                            .findFirst().map(label -> label.getValue().getString()).orElse(""));
                }
            }
        }
        return names;
    }
}
