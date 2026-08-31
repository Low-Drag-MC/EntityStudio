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

    /** What the pane was built out of; see {@link #signature()}. Never equal to a real one. */
    private String builtSignature = " ";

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
            return;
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
     * <p>⚠️ Deliberately excludes the entry <i>values</i>: those are shown by supplier-bound labels
     * and edited in a field of their own, so neither needs the pane rebuilt around it. Everything
     * that decides which rows exist, in what order, and which of them is current is here.
     */
    private String signature() {
        StringBuilder out = new StringBuilder();
        out.append(state.document.previewSource()).append('|')
                .append(preview.previewOnlyBones().size()).append('|')
                .append(state.writable).append('|')
                .append(state.document.profileNames()).append('|');
        String selected = state.selectedProfile();
        out.append(selected).append('|');
        if (selected != null) {
            var profile = state.document.profile(selected);
            if (profile != null) {
                out.append(profile.mode).append('|');
                for (SkeletonDocument.Entry entry : profile.entries) {
                    out.append(entry.bone).append(entry.includeChildren ? "+;" : ";");
                }
            }
            out.append('|').append(missingBones(selected)).append('|');
        }
        String bone = state.focusedBone();
        out.append(bone).append('|')
                .append(selected != null && bone != null && state.document.hasEntry(selected, bone));
        return out.toString();
    }

    private void rebuild() {
        builtSignature = signature();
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
                father.addConfigurator(selectedBoneGroup(selected));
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
        Label label = new Label();
        label.setValue(text);
        label.textStyle(style -> style.textColor(TEXT_DIM)
                .textWrap(TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true));
        label.layout(l -> l.widthPercent(100).paddingHorizontal(2).paddingVertical(1));
        return label;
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
            list.addChild(note(Component.translatable("es.skeleton.profiles.none")));
        }
        group.addConfigurator(new PanelConfigurator(list));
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

        String selected = state.selectedProfile();
        if (selected != null) {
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
            // Not decoration: switching the mode silently changes every bone the author never
            // mentioned (0 for a mask, 1 for the two factors), which is a whole-rig change with no
            // other visible cause on screen.
            var profile = state.document.profile(selected);
            BlendProfileMode current = profile == null ? BlendProfileMode.BLEND_MASK : profile.mode;
            group.addConfigurator(new PanelConfigurator(note(Component.translatable(
                    "es.skeleton.profile.mode.default",
                    Component.translatable(current.translationKey()),
                    format(current.defaultScale())))));
        }
        return group;
    }

    private UIElement profileRow(String name, int index) {
        boolean selected = name.equals(state.selectedProfile());
        UIElement row = row(selected);
        row.setId("es_skeleton_profile_" + index);
        row.addEventListener(UIEvents.MOUSE_DOWN, e -> state.setSelectedProfile(name));
        row.addChild(rowName(name, selected ? TEXT_STRONG : TEXT));
        // how many bones it names — bound, so adding one does not have to rebuild this list
        Label count = new Label();
        count.bindDataSource(SupplierDataSource.of(() -> {
            var profile = state.document.profile(name);
            return Component.literal(String.valueOf(profile == null ? 0 : profile.entries.size()));
        }));
        count.textStyle(style -> style.textColor(TEXT_DIM));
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
    private ConfiguratorGroup selectedBoneGroup(String selected) {
        String bone = state.focusedBone();
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.selected", false);
        if (bone == null || bone.isEmpty()) {
            group.setLabel(Component.translatable("es.skeleton.selected.none"));
            group.addConfigurator(new PanelConfigurator(
                    note(Component.translatable("es.skeleton.selected.hint"))));
            return group;
        }
        group.setLabel(Component.translatable("es.skeleton.selected", bone));
        boolean authored = state.document.hasEntry(selected, bone);
        if (!authored) {
            // what it is worth WITHOUT an entry — inherited from an ancestor's subtree entry, or the
            // mode's default. Typing over it is what puts the bone in the table.
            group.addConfigurator(new PanelConfigurator(note(Component.translatable(
                    "es.skeleton.selected.absent", format(state.weightOf(bone))))));
        }
        var profile = state.document.profile(selected);
        boolean isMask = profile == null || profile.mode.isMask();
        NumberConfigurator scale = new NumberConfigurator("es.skeleton.scale",
                () -> state.document.scaleOf(selected, bone),
                value -> editor.accept("es.skeleton.edit.scale",
                        () -> state.document.setScale(selected, bone, value.floatValue())),
                state.document.scaleOf(selected, bone), false);
        // masks are alphas and cannot exceed 1; the two factors are multipliers and can, which is
        // exactly the case the viewport paints in its own colour
        scale.setRange(0f, isMask ? 1f : 4f).setWheel(0.05f);
        scale.setId("es_skeleton_scale");
        // the field, not the row: a test that clicks the row's centre lands on the label half
        scale.textField.setId("es_skeleton_scale_field");
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(scale));

        BooleanConfigurator children = new BooleanConfigurator("es.skeleton.include_children",
                () -> {
                    var entry = state.document.entryFor(selected, bone);
                    return entry != null && entry.includeChildren;
                },
                value -> editor.accept("es.skeleton.edit.include_children",
                        () -> state.document.setIncludeChildren(selected, bone, value)),
                false, false);
        children.setId("es_skeleton_include_children");
        children.setTips(Component.translatable("es.skeleton.include_children.tip"));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(children));

        if (authored && state.writable) {
            ButtonConfigurator clear = new ButtonConfigurator(
                    "es.skeleton.clear_bone", "es.skeleton.clear_bone.button",
                    click -> editor.accept("es.skeleton.edit.clear",
                            () -> state.document.remove(selected, bone)));
            clear.setId("es_skeleton_clear_bone");
            group.addConfigurator(ConfiguratorLayouts.shrinkLabel(clear));
        }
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
    private ConfiguratorGroup entriesGroup(String selected) {
        var profile = state.document.profile(selected);
        var entries = profile == null ? List.<SkeletonDocument.Entry>of() : profile.entries;
        ConfiguratorGroup group = new ConfiguratorGroup("es.skeleton.entries", false);
        group.setLabel(Component.translatable("es.skeleton.entries", entries.size()));

        UIElement list = new UIElement();
        list.addClass("es-skeleton-list");
        list.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        for (int i = 0; i < entries.size(); i++) {
            list.addChild(entryRow(selected, entries.get(i), i, entries.size()));
        }
        if (entries.isEmpty()) {
            list.addChild(note(Component.translatable("es.skeleton.entries.none")));
        }
        group.addConfigurator(new PanelConfigurator(list));
        return group;
    }

    private UIElement entryRow(String selected, SkeletonDocument.Entry entry, int index, int count) {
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
                Component.literal(format(state.document.scaleOf(selected, entry.bone)))));
        value.textStyle(style -> style.textColor(focused ? TEXT_STRONG : TEXT));
        value.layout(l -> l.width(VALUE_WIDTH).flexShrink(0));
        row.addChild(value);

        if (state.writable) {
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

    private ConfiguratorGroup missingGroup(String selected, List<String> missing) {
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
                            () -> state.document.remove(selected, bone))));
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
}
