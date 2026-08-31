package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything about this rig that is not a bone in a tree: which model to look at it on, the tables
 * it carries, and — for the selected table — its mode, and its entries <b>in order</b>.
 *
 * <p>The entry list is not a duplicate of the tree. The tree shows every bone and what it ends up
 * worth; this shows the handful the author actually wrote and, crucially, <b>what order they are
 * applied in</b> — which is the only place "the whole arm, except the hand" can be read or fixed.
 *
 * <h2>Lists are lists, not stacks of configurator rows</h2>
 *
 * <p>⚠️ The two collections here are drawn as <b>rows</b> ({@link PanelConfigurator}), not as one
 * configurator per item. A configurator is "a name on the left, a widget on the right", so a list
 * built out of them gives every item a label column it cannot use — and the item's own name is then
 * pushed into the widget, leaving the label to say something like "Edit". The first version of this
 * pane did exactly that: profiles read <i>"Edit | UpperBody"</i> and the selected one read
 * <i>"Editing | UpperBody"</i>, which announced selection in words instead of looking selected, and
 * an entry needed four separate rows to offer its four verbs.
 *
 * <p>A row instead carries the item's own name and every verb that applies to it — value, subtree
 * flag, reorder, delete — and says which one is current by <b>being highlighted</b>.
 */
public class SkeletonDetailsPanel extends UIElement {

    /** Width of the value field on an entry row. Fits "-0.05" with the spinner arrows. */
    private static final int VALUE_WIDTH = 40;
    /** Side of a square icon button. Matches Button's own 14px height, so a row is one line tall. */
    private static final int ICON_BUTTON = 14;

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
        addEventListener(UIEvents.TICK, e -> refresh());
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
                father.addConfigurator(profileSettingsGroup(selected));
                father.addConfigurator(entriesGroup(selected));
                var missing = missingBones(selected);
                if (!missing.isEmpty()) {
                    father.addConfigurator(missingGroup(selected, missing));
                }
            }
        }));
    }

    // ------------------------------------------------------------------ row building blocks

    /** One line of a list: a band that can be hovered, selected and filled with whatever it holds. */
    private static UIElement row(String styleClass, boolean selected) {
        UIElement row = new UIElement();
        row.addClass(styleClass);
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

    // ------------------------------------------------------------------ the tables

    /**
     * The rig's tables: what exists, which one is being edited, and how to add or drop one.
     *
     * <p>A rig carries several — an upper-body mask and a "hands only" mask and a transition profile
     * all belong to the same skeleton — so this list is the editor's top-level navigation, and the
     * bone tree beside it is always showing exactly one of them.
     */
    private ConfiguratorGroup profilesGroup() {
        var names = state.document.profileNames();
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.profiles", false);
        group.setLabel(Component.translatable("es.skeleton.profiles", names.size()));

        UIElement list = new UIElement();
        list.addClass("es-skeleton-list");
        list.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        for (int i = 0; i < names.size(); i++) {
            list.addChild(profileRow(names.get(i), i));
        }
        if (names.isEmpty()) {
            Label empty = new Label();
            empty.setValue(Component.translatable("es.skeleton.profiles.none"));
            empty.textStyle(style -> style.textColor(ColorPattern.GRAY.color));
            empty.layout(l -> l.widthPercent(100).paddingHorizontal(2));
            list.addChild(empty);
        }
        if (state.writable) {
            Button add = new Button();
            add.setText("es.skeleton.profile.add")
                    .addPreIcon(Icons.ADD)
                    .setOnClick(e -> editor.accept("es.skeleton.edit.add_profile",
                            () -> state.setSelectedProfile(state.document.addProfile(
                                    "Blend Mask", BlendProfileMode.BLEND_MASK))))
                    .setId("es_skeleton_add_profile")
                    .layout(l -> l.widthPercent(100));
            list.addChild(add);
        }
        group.addConfigurator(new PanelConfigurator(list));
        return group;
    }

    private UIElement profileRow(String name, int index) {
        boolean selected = name.equals(state.selectedProfile());
        UIElement row = row("es-skeleton-list-row", selected);
        row.setId("es_skeleton_profile_" + index);
        row.addEventListener(UIEvents.MOUSE_DOWN, e -> state.setSelectedProfile(name));
        row.addChild(rowName(name, selected ? ColorPattern.WHITE.color : ColorPattern.GRAY.color));
        // how many bones it actually names, which is the one fact worth seeing without opening it
        var profile = state.document.profile(name);
        Label count = new Label();
        count.setValue(Component.literal(String.valueOf(profile == null ? 0 : profile.entries.size())));
        count.textStyle(style -> style.textColor(ColorPattern.GRAY.color));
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

    /** The selected table's own settings — its name and its mode. Deleting it is on its row. */
    private ConfiguratorGroup profileSettingsGroup(String selected) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.profile", false);
        group.setLabel(Component.translatable("es.skeleton.profile", selected));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new StringConfigurator(
                "es.skeleton.profile.name",
                () -> selected,
                // ⚠️ Refused rather than merged when the name is taken: a graph names a table, so
                // two of one name would make which one a layer reads depend on map order.
                value -> editor.accept("es.skeleton.edit.rename_profile", () -> {
                    if (state.document.renameProfile(selected, value)) {
                        state.setSelectedProfile(value.trim());
                    }
                }),
                selected, false)));
        SelectorConfigurator<BlendProfileMode> mode = new SelectorConfigurator<>(
                "es.skeleton.profile.mode",
                () -> {
                    var profile = state.document.profile(selected);
                    return profile == null ? BlendProfileMode.BLEND_MASK : profile.mode;
                },
                value -> editor.accept("es.skeleton.edit.mode",
                        () -> state.document.setMode(selected, value)),
                BlendProfileMode.BLEND_MASK, false,
                List.of(BlendProfileMode.values()),
                value -> Component.translatable(value.translationKey()).getString());
        mode.selector.layout(l -> l.widthPercent(100));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(mode));
        // Not decoration: switching the mode silently changes every bone the author never mentioned
        // (0 for a mask, 1 for the two factors), which is a whole-rig change with no other visible
        // cause on screen.
        var profile = state.document.profile(selected);
        BlendProfileMode current = profile == null ? BlendProfileMode.BLEND_MASK : profile.mode;
        group.addConfigurator(new PanelConfigurator(note(Component.translatable(
                "es.skeleton.profile.mode.default",
                Component.translatable(current.translationKey()),
                String.valueOf(current.defaultScale())))));
        return group;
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
        Label label = new Label();
        label.setValue(text);
        label.textStyle(style -> style.textColor(ColorPattern.GRAY.color)
                .textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true));
        label.layout(l -> l.widthPercent(100).paddingHorizontal(2).paddingVertical(1));
        return label;
    }

    // ------------------------------------------------------------------ the entries

    /**
     * Every authored entry, in application order, each carrying everything that can be done to it.
     *
     * <p>⚠️ The arrows are the feature, not a nicety: {@code BlendProfile.expand} applies entries in
     * order and later ones win, so an author who adds "the arm" after "not the hand" has silently
     * undone the second one and has no other way to see or fix it.
     */
    private ConfiguratorGroup entriesGroup(String selected) {
        var profile = state.document.profile(selected);
        var entries = profile == null ? List.<SkeletonDocument.Entry>of() : profile.entries;
        boolean isMask = profile == null || profile.mode.isMask();
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.entries", false);
        group.setLabel(Component.translatable("es.skeleton.entries", entries.size()));

        UIElement list = new UIElement();
        list.addClass("es-skeleton-list");
        list.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        for (int i = 0; i < entries.size(); i++) {
            list.addChild(entryRow(selected, entries.get(i), i, entries.size(), isMask));
        }
        if (entries.isEmpty()) {
            Label empty = new Label();
            empty.setValue(Component.translatable("es.skeleton.entries.none"));
            empty.textStyle(style -> style.textColor(ColorPattern.GRAY.color));
            empty.layout(l -> l.widthPercent(100).paddingHorizontal(2));
            list.addChild(empty);
        }
        group.addConfigurator(new PanelConfigurator(list));
        // and the one thing an entry row cannot offer: putting a bone that has no row into the table
        UIElement add = addFocusedBoneRow(selected);
        if (add != null) {
            group.addConfigurator(new PanelConfigurator(add));
        }
        return group;
    }

    private UIElement entryRow(String selected, SkeletonDocument.Entry entry, int index, int count,
                               boolean isMask) {
        boolean focused = entry.bone.equals(state.focusedBone());
        UIElement row = row("es-skeleton-list-row", focused);
        row.setId("es_skeleton_entry_" + index);
        row.addEventListener(UIEvents.MOUSE_DOWN, e -> state.setFocusedBone(entry.bone));
        row.addChild(rowName(entry.bone,
                focused ? ColorPattern.WHITE.color : ColorPattern.GRAY.color));

        // ⚠️ A toggle, not a label. "+ children" used to be a separate BooleanConfigurator row about
        // "the selected bone", which is a different subject from the row you are looking at — so
        // with two entries on screen there was no way to tell which one it was about.
        Button children = iconButton(
                entry.includeChildren ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK,
                "es.skeleton.include_children",
                () -> editor.accept("es.skeleton.edit.include_children",
                        () -> state.document.setIncludeChildren(selected, entry.bone,
                                !entry.includeChildren)));
        children.setId("es_skeleton_entry_children_" + index);
        row.addChild(children);

        // the value, edited where it is read. masks are alphas and cannot exceed 1; the two factors
        // are multipliers and can, which is exactly the case the viewport paints in its own colour
        NumberConfigurator value = new NumberConfigurator("es.skeleton.scale",
                () -> state.document.scaleOf(selected, entry.bone),
                number -> editor.accept("es.skeleton.edit.scale",
                        () -> state.document.setScale(selected, entry.bone, number.floatValue())),
                entry.scale, false);
        value.setRange(0f, isMask ? 1f : 4f).setWheel(0.05f);
        value.label.setDisplay(false);
        value.setId("es_skeleton_entry_value_" + index);
        value.layout(l -> l.width(VALUE_WIDTH).flexShrink(0));
        row.addChild(value);

        Button earlier = iconButton(Icons.UP, "es.skeleton.entry.earlier",
                () -> editor.accept("es.skeleton.edit.reorder",
                        () -> state.document.moveEarlier(selected, entry)));
        earlier.setId("es_skeleton_entry_up_" + index);
        earlier.setActive(index > 0);
        row.addChild(earlier);

        Button later = iconButton(Icons.DOWN, "es.skeleton.entry.later",
                () -> editor.accept("es.skeleton.edit.reorder",
                        () -> state.document.moveLater(selected, entry)));
        later.setId("es_skeleton_entry_down_" + index);
        later.setActive(index < count - 1);
        row.addChild(later);

        Button remove = iconButton(Icons.CLOSE, "es.skeleton.entry.remove",
                () -> editor.accept("es.skeleton.edit.clear",
                        () -> state.document.remove(selected, entry.bone)));
        remove.setId("es_skeleton_entry_remove_" + index);
        row.addChild(remove);
        return row;
    }

    /**
     * The selected bone, when it has no entry yet — the only thing the list above cannot say.
     *
     * <p>⚠️ This replaces a "Selected: {@code <bone>}" group that carried a value field, a subtree
     * checkbox and a Remove button <i>whatever</i> the bone's state was. Beside a list whose rows
     * carry the same three things, it read as a second, disagreeing copy of one of the rows. It is
     * now only shown for the case the rows genuinely cannot cover: a bone that is not in the table.
     *
     * @return null when the focused bone already has a row of its own, or when nothing is focused
     */
    private UIElement addFocusedBoneRow(String selected) {
        String bone = state.focusedBone();
        if (!state.writable || bone == null || bone.isEmpty()
                || state.document.hasEntry(selected, bone)) {
            return null;
        }
        UIElement block = new UIElement();
        block.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN).gapAll(2));
        block.addChild(note(Component.translatable("es.skeleton.selected.absent", bone)));

        UIElement buttons = new UIElement();
        buttons.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.ROW).gapAll(2));
        buttons.addChildren(
                addButton("es.skeleton.menu.include_subtree", "es_skeleton_include_subtree",
                        () -> state.document.set(selected, bone, 1f, true), "es.skeleton.edit.include"),
                addButton("es.skeleton.menu.include_bone", "es_skeleton_include_bone",
                        () -> state.document.set(selected, bone, 1f, false), "es.skeleton.edit.include"),
                addButton("es.skeleton.menu.exclude_bone", "es_skeleton_exclude_bone",
                        () -> state.document.set(selected, bone, 0f, false), "es.skeleton.edit.exclude"));
        block.addChild(buttons);
        return block;
    }

    private Button addButton(String text, String id, Runnable mutation, String undoKey) {
        Button button = new Button();
        button.setText(text)
                .setOnClick(e -> editor.accept(undoKey, mutation))
                .setId(id)
                .layout(l -> l.flex(1).minWidth(0));
        button.text.layout(l -> l.widthPercent(100));
        button.text.setOverflowVisible(false);
        return button;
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
