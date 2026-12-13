package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.ESEditorActions;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackUIState;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLinks;
import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.PrefabRefRow;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.gui.editor.simulation.ShortcutTips;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCamera;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.Vector3fAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The header row a slot's tracks hang under, and the one for the sequence's own: its name, its buttons (add track,
 * key from view, pilot, disable) and, picked, the slot's settings in Details. A role's also says who plays it in this
 * tab's preview, with the button that begins casting a body of the level ({@link SequenceEditorPreview#cast}).
 */
public final class SequenceHeaderEditor extends ClipTrackEditor {

    public static final SequenceHeaderEditor INSTANCE = new SequenceHeaderEditor();

    private SequenceHeaderEditor() {}

    private static final List<String> KINDS = List.of(
            SequenceBinding.Kind.ROLE.name(),
            SequenceBinding.Kind.SPAWN.name(),
            SequenceBinding.Kind.CAMERA.name(),
            SequenceBinding.Kind.LIGHT.name());

    @Nullable
    private static Slot slotOf(ClipTrack track) {
        return ((SequenceTracks.Header) track).slot();
    }

    @Nullable
    private static SequenceEditorPreview previewOf(ClipTimelineContext ctx) {
        return ctx instanceof SequenceTimelineView timeline ? timeline.preview() : null;
    }

    /** The colour the level boxes a body in as it is picked. */
    private static final int CAST_COLOR = 0xFF33CCFF;

    /** The slot's name, then for a cast role the body's name, in yellow when the server could not find it. */
    private static Component nameOf(Slot slot, @Nullable SequenceEditorPreview preview) {
        boolean role = preview != null && slot.kind == SequenceBinding.Kind.ROLE;
        Component who = role ? preview.castName(slot) : null;
        if (who == null) {
            return Component.literal(slot.name);
        }
        int colour = preview.isCastMissing(slot) ? ColorPattern.YELLOW.color : CAST_COLOR;
        return Component.literal(slot.name + "  ").append(who.copy().withStyle(style -> style.withColor(colour)));
    }

    /** One line on the kind, for its icon's tooltip and the kind selector. */
    static Component kindSays(SequenceBinding.Kind kind) {
        return Component.translatable(
                switch (kind) {
                    case ROLE -> "es.sequence.kind.role.tips";
                    case SPAWN -> "es.sequence.kind.spawn.tips";
                    case CAMERA -> "es.sequence.kind.camera.tips";
                    case LIGHT -> "es.sequence.kind.light.tips";
                });
    }

    static Component kindName(SequenceBinding.Kind kind) {
        return Component.translatable(
                switch (kind) {
                    case ROLE -> "es.sequence.kind.role";
                    case SPAWN -> "es.sequence.kind.spawn";
                    case CAMERA -> "es.sequence.kind.camera";
                    case LIGHT -> "es.sequence.kind.light";
                });
    }

    private static Component castSays(Slot slot, SequenceEditorPreview preview) {
        Component who = preview.castName(slot);
        if (who == null) {
            // a role that names no prefab has no stand-in either: it is previewed empty
            return Component.translatable(
                            slot.prefab.isEmpty() ? "es.sequence.slot.cast.nobody" : "es.sequence.slot.cast.none")
                    .withStyle(style -> style.withColor(ColorPattern.LIGHT_GRAY.color));
        }
        return preview.isCastMissing(slot)
                ? Component.translatable("es.sequence.slot.cast.missing", who)
                        .withStyle(style -> style.withColor(ColorPattern.YELLOW.color))
                : who.copy().withStyle(style -> style.withColor(CAST_COLOR));
    }

    @Override
    public ClipTrackUIState createState() {
        ClipTrackUIState state = new ClipTrackUIState();
        state.expanded = true;
        return state;
    }

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        Slot slot = slotOf(track);
        SequenceEditorPreview preview = previewOf(ctx);
        UIElement row = labelHeader(
                ctx.idPrefix() + "_group_header_" + ClipTimelineContext.safeKey(track),
                "es-clip-track-group",
                () -> slot == null ? track.displayName() : nameOf(slot, preview),
                slot != null && slot.disabled ? OFF_NAME : ColorPattern.WHITE.color);
        if (slot == null) {
            SequenceIcons.lead(
                    row,
                    SequenceIcons.sequence(),
                    Component.translatable("es.sequence.timeline.sequence"),
                    Component.translatable("es.sequence.timeline.sequence.tips")
                            .withStyle(style -> style.withColor(ColorPattern.LIGHT_GRAY.color)));
        } else {
            SequenceIcons.lead(
                    row,
                    SequenceIcons.of(slot.kind),
                    kindName(slot.kind),
                    kindSays(slot.kind).copy().withStyle(style -> style.withColor(ColorPattern.LIGHT_GRAY.color)));
            // dragged onto a field that takes an object: an event's body parameter
            SequenceSlotDrag.from(row, slot.id, () -> slot.name, () -> ctx.selectTrack(track));
        }
        if (slot != null && slot.kind == SequenceBinding.Kind.ROLE && preview != null) {
            // casting is not an edit of the sequence, so it is offered on a read-only one too
            Button cast = new Button();
            // dark like the text of the buttons beside it: the icon comes white, on a light button
            cast.noText()
                    .addPreIcon(Icons.CURSOR.copy().setColor(ColorPattern.BLACK.color))
                    .setOnClick(e -> preview.toggleCasting(slot))
                    .setId(ctx.idPrefix() + "_cast_" + ClipTimelineContext.safeKey(track))
                    .layout(l -> l.width(BUTTON).height(BUTTON));
            ShortcutTips.onHover(cast, editorOf(ctx), "es.sequence.timeline.cast", ESEditorActions.SEQUENCE_CAST);
            markWhile(cast, () -> preview.isCasting(slot));
            row.addChild(cast);
        }
        if (ctx.writable()) {
            Button add = new Button();
            add.setText("+")
                    .setOnClick(e -> {
                        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
                        addMenu(menu, ctx, track);
                        ctx.openMenu(e.x, e.y, menu);
                    })
                    .setId(ctx.idPrefix() + "_add_" + ClipTimelineContext.safeKey(track))
                    .layout(l -> l.width(BUTTON).height(BUTTON));
            add.style(style -> style.tooltips(Component.translatable("es.sequence.timeline.add_track")));
            if (slot != null && slot.kind.isBuiltIn() && preview != null) {
                row.addChild(pilotButton(
                        ctx, ctx.idPrefix() + "_pilot_" + ClipTimelineContext.safeKey(track), slot, preview));
            }
            if (slot != null) {
                Button key = new Button();
                key.setText("K")
                        .setOnClick(e -> keyFromView(ctx, slot))
                        .setId(ctx.idPrefix() + "_key_" + ClipTimelineContext.safeKey(track))
                        .layout(l -> l.width(BUTTON).height(BUTTON));
                ShortcutTips.onHover(
                        key,
                        editorOf(ctx),
                        "es.sequence.timeline.key_from_view",
                        ESEditorActions.SEQUENCE_KEY_FROM_VIEW);
                row.addChild(key);
            }
            row.addChild(add);
            if (slot != null) {
                // last, so the signs of every object are in one column
                row.addChild(
                        disableButton(ctx, ctx.idPrefix() + "_disable_" + ClipTimelineContext.safeKey(track), slot));
            }
        }
        return row;
    }

    /** The side of every button of a header: a square, with the button's own padding. */
    private static final float BUTTON = 14;

    /** The no-entry sign of a disabled object, and the red its rows are veiled in. */
    private static final int OFF = 0xFFE53935;

    /** A disabled object's name: lighter, to be read through the veil. */
    private static final int OFF_NAME = 0xFFFF8A80;

    /**
     * The button that leaves {@code slot} out of every playing, or has it back; its sign is red while it is left out.
     * Made again with the row on every change, so it shows the slot as it is.
     */
    private static Button disableButton(ClipTimelineContext ctx, String id, Slot slot) {
        UIElement sign = new UIElement();
        sign.layout(l -> l.heightPercent(100).setAspectRatio(1f));
        sign.style(style ->
                style.backgroundTexture(SequenceIcons.disabled(slot.disabled ? OFF : ColorPattern.BLACK.color)));
        Button disable = new Button();
        disable.noText().setOnClick(e -> toggleDisabled(ctx, slot)).setId(id).layout(l -> l.width(BUTTON)
                .height(BUTTON));
        disable.addChildAt(sign, 0);
        ShortcutTips.onHover(
                disable,
                editorOf(ctx),
                slot.disabled ? "es.sequence.timeline.enable" : "es.sequence.timeline.disable",
                ESEditorActions.SEQUENCE_DISABLE);
        return disable;
    }

    /** For a tooltip naming the key that does what its button does: the editor holds the keymap. */
    private static Supplier<@Nullable Editor> editorOf(ClipTimelineContext ctx) {
        return () -> ctx instanceof SequenceTimelineView timeline ? timeline.editor() : null;
    }

    /**
     * One step of History. On the slot as the document has it now: a menu left open over an undo still holds the slot
     * of before, which is in no document.
     */
    static void toggleDisabled(ClipTimelineContext ctx, Slot slot) {
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        Slot now = document.slot(slot.id);
        if (now == null) {
            return;
        }
        SequenceSettingsRowEditor.edit(
                ctx,
                now.disabled ? "es.sequence.edit.enable" : "es.sequence.edit.disable",
                () -> document.setDisabled(now, !now.disabled));
    }

    /**
     * Marks {@code button} as switched on while {@code on} holds, as the editor's toggles are marked: for a button that
     * starts something waiting on the author (picking a body in the picture), which is on until that is done.
     */
    static void markWhile(Button button, BooleanSupplier on) {
        boolean[] marked = {false};
        button.addEventListener(UIEvents.TICK, e -> {
            boolean now = on.getAsBoolean();
            if (now != marked[0]) {
                marked[0] = now;
                button.style(
                        style -> style.overlayTexture(now ? ColorPattern.T_BLUE.rectTexture() : IGuiTexture.EMPTY));
            }
        });
    }

    /** Drawn on the button while its camera is the one flown: the red of something being recorded. */
    private static final int FLOWN = 0xFFE53935;

    /**
     * The button that has the view flown as {@code slot} ({@link SequenceEditorPreview#togglePilot}); its mark is red
     * while it is.
     */
    private static Button pilotButton(ClipTimelineContext ctx, String id, Slot slot, SequenceEditorPreview preview) {
        UIElement plane = new UIElement();
        plane.layout(l -> l.heightPercent(100).setAspectRatio(1f));
        Button pilot = new Button();
        pilot.noText().setOnClick(e -> preview.togglePilot(slot)).setId(id).layout(l -> l.width(BUTTON)
                .height(BUTTON));
        pilot.addChildAt(plane, 0);
        ShortcutTips.onHover(pilot, editorOf(ctx), "es.sequence.timeline.pilot", ESEditorActions.SEQUENCE_PILOT);
        boolean[] flown = {false};
        // dark like the text of the buttons beside it, on a light button
        plane.style(style -> style.backgroundTexture(SequenceIcons.pilot(ColorPattern.BLACK.color)));
        pilot.addEventListener(UIEvents.TICK, e -> {
            boolean now = preview.isPiloting(slot);
            if (now != flown[0]) {
                flown[0] = now;
                plane.style(
                        style -> style.backgroundTexture(SequenceIcons.pilot(now ? FLOWN : ColorPattern.BLACK.color)));
            }
        });
        return pilot;
    }

    @Override
    public UIElement buildLane(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        UIElement lane = new UIElement();
        lane.setId(ctx.idPrefix() + "_group_lane_" + ClipTimelineContext.safeKey(track));
        lane.addClass("es-clip-lane-group");
        lane.layout(l -> {
            l.widthPercent(100);
            l.height(ClipTimelineContext.ROW_HEIGHT);
        });
        lane.setOverflowVisible(false);
        lane.addEventListener(UIEvents.MOUSE_WHEEL, ctx::wheel);
        return lane;
    }

    /** One step of History. Needs the preview showing: its origin is what the place is measured from. */
    public static void keyFromView(ClipTimelineContext ctx, Slot slot) {
        if (!(ctx instanceof SequenceTimelineView timeline)) {
            return;
        }
        SequenceEditorPreview preview = timeline.preview();
        SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.key_from_view", () -> preview.keyFromView(slot));
    }

    /**
     * Each track kind that fits the header, but not a single kind already there; for an object, also each keyable
     * property of its components not keyed yet, by name, and its mesh renderers' materials and custom data.
     */
    private static void addMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track) {
        Slot slot = slotOf(track);
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        List<SequenceDocument.Row> there = slot == null ? document.rows() : slot.rows;
        for (SequenceRowType type : SequenceRowTypes.TRACKS) {
            // a property or a renderer's materials are added by what they key, below, not as a kind of track
            if (type == SequenceRowTypes.PROPERTY
                    || type == SequenceRowTypes.COLOR
                    || type == SequenceRowTypes.MATERIAL_PARAMETERS
                    || type == SequenceRowTypes.CUSTOM_PRIMITIVE_DATA
                    || !type.fits(slot)) {
                continue;
            }
            if (type.single() && there.stream().anyMatch(row -> row.type == type)) {
                continue;
            }
            if (type == SequenceRowTypes.CONTROL_RIG) {
                menu.branch(
                        SequenceIcons.of(type),
                        Component.translatable(type.nameKey()),
                        rigs -> controlRigMenu(rigs, ctx, slot));
                continue;
            }
            menu.leaf(
                    SequenceIcons.of(type),
                    Component.translatable(type.nameKey()),
                    () -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.add_track", () -> {
                        SequenceDocument.Row row = SequenceRowTypes.create(type);
                        if (type == SequenceRowTypes.LIFETIME) {
                            // there the whole length to begin with, to be cut down: with no section it is never there
                            SequenceDocument.Point whole = new SequenceDocument.Point(0f);
                            whole.duration = document.duration();
                            row.points.add(whole);
                        }
                        document.addRow(slot, row);
                        SequencePostEffects.sync(row, true);
                    }));
        }
        if (slot == null) {
            return;
        }
        List<ComponentPath> components = SequenceMaterialRows.keyableOf(slot);
        if (components.isEmpty()) {
            return;
        }
        menu.crossLine();
        for (ComponentPath component : components) {
            menu.branch(
                    SequenceIcons.of(SequenceRowTypes.PROPERTY),
                    SequenceProperties.nameOf(slot, component),
                    properties -> {
                        propertyMenu(properties, ctx, slot, component);
                        materialMenu(properties, ctx, slot, component);
                    });
        }
    }

    /**
     * For a mesh renderer: its materials' parameters, on all of them or on one slot's, and its custom primitive data;
     * each once, as a second would only write over the first.
     */
    private static void materialMenu(
            TreeBuilder.Menu menu, ClipTimelineContext ctx, Slot slot, ComponentPath component) {
        MeshRendererBase renderer = SequenceMaterialRows.rendererOf(slot, component);
        if (renderer == null) {
            return;
        }
        if (!SequenceProperties.of(component.kind()).isEmpty()) {
            menu.crossLine();
        }
        List<Integer> free = new ArrayList<>();
        for (int at = MeshRendererBase.ALL_SLOTS; at < SequenceMaterialRows.slotCount(renderer); at++) {
            if (!keys(slot, SequenceRowTypes.MATERIAL_PARAMETERS, component, at)) {
                free.add(at);
            }
        }
        if (!free.isEmpty()) {
            menu.branch(
                    SequenceIcons.of(SequenceRowTypes.MATERIAL_PARAMETERS),
                    Component.translatable(SequenceRowTypes.MATERIAL_PARAMETERS.nameKey()),
                    slots -> {
                        for (int at : free) {
                            slots.leaf(
                                    SequenceIcons.of(SequenceRowTypes.MATERIAL_PARAMETERS),
                                    SequenceMaterialRows.slotName(renderer, at),
                                    () -> addMaterialRow(
                                            ctx, slot, component, SequenceRowTypes.MATERIAL_PARAMETERS, at));
                        }
                    });
        }
        if (!keys(slot, SequenceRowTypes.CUSTOM_PRIMITIVE_DATA, component, MeshRendererBase.ALL_SLOTS)) {
            menu.leaf(
                    SequenceIcons.of(SequenceRowTypes.CUSTOM_PRIMITIVE_DATA),
                    Component.translatable(SequenceRowTypes.CUSTOM_PRIMITIVE_DATA.nameKey()),
                    () -> addMaterialRow(
                            ctx, slot, component, SequenceRowTypes.CUSTOM_PRIMITIVE_DATA, MeshRendererBase.ALL_SLOTS));
        }
    }

    /** Whether a row of {@code type} keys that renderer already, on {@code at} for a material row. */
    private static boolean keys(Slot slot, SequenceRowType type, ComponentPath component, int at) {
        return slot.rows.stream()
                .anyMatch(row -> row.type == type
                        && SequenceProperties.canonical(slot, SequenceRowTypes.componentOf(row.settings))
                                .equals(component)
                        && (type != SequenceRowTypes.MATERIAL_PARAMETERS
                                || SequenceRowTypes.materialSlotOf(row) == at));
    }

    private static void addMaterialRow(
            ClipTimelineContext ctx, Slot slot, ComponentPath component, SequenceRowType type, int at) {
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.add_track", () -> {
            SequenceDocument.Row row = SequenceRowTypes.create(type);
            SequenceRowTypes.putComponent(row.settings, component);
            if (type == SequenceRowTypes.MATERIAL_PARAMETERS) {
                row.settings.put(SequenceRowTypes.MATERIAL_SLOT, at);
            }
            document.addRow(slot, row);
            SequenceMaterialRows.sync(row, slot);
        });
    }

    /**
     * A rig made from the body's skeleton (when it has one), a rig asset (picked after, in Details), and the rig of each
     * of its Control Rig components.
     */
    private static void controlRigMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, @Nullable Slot slot) {
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        if (SequenceControlRigs.skeletonOf(slot) != null) {
            menu.leaf(
                    SequenceIcons.of(SequenceRowTypes.CONTROL_RIG),
                    Component.translatable("es.sequence.menu.rig_fk"),
                    () -> addControlRig(ctx, document, slot, row -> {}));
        }
        menu.leaf(
                SequenceIcons.of(SequenceRowTypes.CONTROL_RIG),
                Component.translatable("es.sequence.menu.rig_asset"),
                () -> addControlRig(ctx, document, slot, row -> {
                    row.settings.put(SequenceRowTypes.RIG_SOURCE, SequenceRowTypes.RIG_ASSET);
                    row.settings.put(SequenceRowTypes.RIG_BLEND, ControlRigLayer.Blend.ABSOLUTE.name());
                }));
        for (ComponentPath path : SequenceControlRigs.rigComponentsOf(slot)) {
            menu.leaf(
                    SequenceIcons.of(SequenceRowTypes.CONTROL_RIG),
                    Component.translatable("es.sequence.menu.rig_component", SequenceProperties.nameOf(slot, path)),
                    () -> addControlRig(ctx, document, slot, row -> {
                        row.settings.put(SequenceRowTypes.RIG_SOURCE, SequenceRowTypes.RIG_COMPONENT);
                        SequenceRowTypes.putComponent(row.settings, path);
                    }));
        }
    }

    private static void addControlRig(
            ClipTimelineContext ctx,
            SequenceDocument document,
            @Nullable Slot slot,
            java.util.function.Consumer<SequenceDocument.Row> made) {
        SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.add_track", () -> {
            SequenceDocument.Row row = SequenceRowTypes.create(SequenceRowTypes.CONTROL_RIG);
            made.accept(row);
            document.addRow(slot, row);
            SequenceControlRigs.sync(row, slot);
        });
    }

    private static void propertyMenu(
            TreeBuilder.Menu menu, ClipTimelineContext ctx, Slot slot, ComponentPath component) {
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        for (SequenceProperties.Keyable property : SequenceProperties.of(component.kind())) {
            SequenceRowType type = property.colour() ? SequenceRowTypes.COLOR : SequenceRowTypes.PROPERTY;
            boolean keyed = slot.rows.stream()
                    .anyMatch(row -> row.type == type
                            && SequenceProperties.canonical(slot, SequenceRowTypes.componentOf(row.settings))
                                    .equals(component)
                            && row.text(SequenceRowTypes.PROPERTY_NAME).equals(property.property()));
            if (keyed) {
                continue; // one track a property: a second would only write over the first
            }
            menu.leaf(
                    SequenceIcons.of(type),
                    property.name(),
                    () -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.add_track", () -> {
                        SequenceDocument.Row row = SequenceRowTypes.create(type);
                        SequenceRowTypes.putComponent(row.settings, component);
                        row.settings.put(SequenceRowTypes.PROPERTY_NAME, property.property());
                        document.addRow(slot, row);
                    }));
        }
    }

    @Override
    public void buildTrackMenu(
            TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        Slot slot = slotOf(track);
        SequenceEditorPreview preview = previewOf(ctx);
        if (slot != null && slot.kind == SequenceBinding.Kind.ROLE && preview != null) {
            menu.leaf(Component.translatable("es.sequence.menu.cast"), () -> preview.beginCasting(slot));
            if (preview.isCast(slot)) {
                menu.leaf(Component.translatable("es.sequence.menu.uncast"), () -> preview.uncast(slot));
            }
        }
        if (slot != null && slot.kind == SequenceBinding.Kind.ROLE && ctx instanceof SequenceTimelineView timeline) {
            bakeMenu(menu, timeline.view(), slot);
        }
        if (!ctx.writable()) {
            return;
        }
        menu.branch(Component.translatable("es.sequence.timeline.add_track"), sub -> addMenu(sub, ctx, track));
        if (slot != null) {
            SequenceDocument document = SequenceEditorState.documentOf(ctx);
            menu.leaf(
                    Component.translatable(slot.disabled ? "es.sequence.menu.enable" : "es.sequence.menu.disable"),
                    () -> toggleDisabled(ctx, slot));
            menu.leaf(
                    Component.translatable("es.sequence.menu.remove_slot"),
                    () -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.remove_slot", () -> {
                        ctx.dropSelections();
                        document.removeSlot(slot);
                    }));
        }
    }

    /**
     * A role's rigs baked into a new clip, or a new clip this sequence is then written into on each save: Unreal's Bake
     * Animation Sequence and Create Linked Animation Sequence. Greyed, with the reason, for a role with no stand-in to
     * read a skeleton from, and the linked one for a sequence that is linked already (it keeps one link).
     */
    private static void bakeMenu(TreeBuilder.Menu menu, SequenceEditorView view, Slot slot) {
        menu.branch(Component.translatable("es.clip_link.bake.menu"), sub -> {
            boolean body = slot.prefab != null && !slot.prefab.isEmpty();
            if (body) {
                sub.leaf(
                        Component.translatable("es.clip_link.bake.new"),
                        () -> ClipLinks.bakeToNewClip(view, slot, false));
            } else {
                sub.disabledLeaf(Component.translatable("es.clip_link.bake.new.no_body"));
            }
            if (!body) {
                sub.disabledLeaf(Component.translatable("es.clip_link.bake.linked.no_body"));
            } else if (view.state().document.clipLink() != null || view.assetPath() == null) {
                sub.disabledLeaf(Component.translatable("es.clip_link.bake.linked.already"));
            } else {
                sub.leaf(
                        Component.translatable("es.clip_link.bake.linked"),
                        () -> ClipLinks.bakeToNewClip(view, slot, true));
            }
        });
    }

    @Override
    @Nullable
    public IConfigurable trackConfigurator(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        Slot slot = slotOf(track);
        if (slot == null) {
            return null;
        }
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        return IConfigurable.create(group -> {
            StringConfigurator called = new StringConfigurator(
                    "es.sequence.slot.name",
                    () -> slot.name,
                    value -> SequenceSettingsRowEditor.edit(
                            ctx, "es.sequence.edit.slot", () -> document.renameSlot(slot, value)),
                    slot.name,
                    false);
            called.setTips(Component.translatable("es.sequence.slot.name.tips"));
            group.addConfigurator(called);
            SelectorConfigurator<String> kind = new SelectorConfigurator<>(
                    "es.sequence.slot.kind",
                    () -> slot.kind.name(),
                    value -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.slot", () -> {
                        SequenceBinding.Kind to = SequenceBinding.Kind.valueOf(value);
                        if (to != slot.kind) {
                            slot.kind = to;
                            // built-in kinds are always made by each client for itself
                            slot.clientOnly = to.isBuiltIn() || to == SequenceBinding.Kind.SPAWN && slot.clientOnly;
                            slot.keep = to == SequenceBinding.Kind.SPAWN && slot.keep;
                            // a light's settings and a role's stand-in place mean nothing to another kind
                            slot.settings = new CompoundTag();
                            document.touch();
                        }
                    }),
                    slot.kind.name(),
                    true,
                    KINDS,
                    name -> kindName(SequenceBinding.Kind.valueOf(name)).getString());
            kind.selector.layout(l -> l.widthPercent(100));
            kind.setTips(
                    Component.translatable("es.sequence.slot.kind.tip"),
                    kindName(SequenceBinding.Kind.ROLE).copy().append(": ").append(kindSays(SequenceBinding.Kind.ROLE)),
                    kindName(SequenceBinding.Kind.SPAWN)
                            .copy()
                            .append(": ")
                            .append(kindSays(SequenceBinding.Kind.SPAWN)),
                    kindName(SequenceBinding.Kind.CAMERA)
                            .copy()
                            .append(": ")
                            .append(kindSays(SequenceBinding.Kind.CAMERA)),
                    kindName(SequenceBinding.Kind.LIGHT)
                            .copy()
                            .append(": ")
                            .append(kindSays(SequenceBinding.Kind.LIGHT)));
            group.addConfigurator(kind);
            SequenceStartRows.add(group, ctx, slot, document, previewOf(ctx));
            // one field, two meanings: what a spawn is made from, and what stands in for a role in the preview only
            Configurator prefab = prefabRow(ctx, slot, document, "es.sequence.slot.prefab");
            prefab.setId("es_sequence_slot_prefab");
            prefab.setTips(Component.translatable("es.sequence.slot.prefab.tip"));
            Configurator standIn = prefabRow(ctx, slot, document, "es.sequence.slot.stand_in");
            standIn.setId("es_sequence_slot_stand_in");
            standIn.setTips(Component.translatable("es.sequence.slot.stand_in.tip"));
            Configurator standsAt = STAND_IN_AT.create(
                    "es.sequence.slot.stand_in_at",
                    () -> {
                        SequenceBinding.StandIn at = standInOf(slot);
                        return new Vector3f(at.x(), at.y(), at.z());
                    },
                    value -> {
                        SequenceBinding.StandIn at = standInOf(slot);
                        placeStandIn(
                                ctx,
                                slot,
                                document,
                                new SequenceBinding.StandIn(value.x, value.y, value.z, at.yaw()),
                                "stand_in_at");
                    },
                    true,
                    null,
                    null);
            standsAt.setId("es_sequence_slot_stand_in_at");
            standsAt.setTips(Component.translatable("es.sequence.slot.stand_in_at.tips"));
            NumberConfigurator faces = new NumberConfigurator(
                    "es.sequence.slot.stand_in_yaw",
                    () -> standInOf(slot).yaw(),
                    value -> {
                        SequenceBinding.StandIn at = standInOf(slot);
                        placeStandIn(
                                ctx,
                                slot,
                                document,
                                new SequenceBinding.StandIn(at.x(), at.y(), at.z(), value.floatValue()),
                                "stand_in_yaw");
                    },
                    0f,
                    true);
            faces.setRange(-360f, 360f);
            faces.setWheel(5f);
            faces.setId("es_sequence_slot_stand_in_yaw");
            faces.setTips(Component.translatable("es.sequence.slot.stand_in_yaw.tips"));
            group.addConfigurators(prefab, standIn, standsAt, faces);
            SequenceEditorPreview preview = previewOf(ctx);
            if (preview != null) {
                // the tab's, not the sequence's: no step of History
                Label who = new Label();
                who.bindDataSource(SupplierDataSource.of(() -> castSays(slot, preview)));
                who.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER));
                who.setOverflowVisible(false);
                who.layout(l -> l.flex(1).height(14));
                // tooltip on the name, not a tips mark at the row's end: the mark would take the name's last letters
                who.style(style -> style.tooltips(Component.translatable("es.sequence.slot.cast.tip")));
                Configurator cast = new Configurator("es.sequence.slot.cast").addInlineChild(who);
                cast.setId("es_sequence_slot_cast");
                // pressed again while picking, it stops: the same as the timeline's button and Esc
                ButtonConfigurator pick =
                        new ButtonConfigurator("", "es.sequence.slot.cast.pick", click -> preview.toggleCasting(slot));
                pick.button().setId("es_sequence_slot_cast_pick");
                markWhile(pick.button(), () -> preview.isCasting(slot));
                boolean[] picking = {false};
                pick.addEventListener(UIEvents.TICK, e -> {
                    boolean now = preview.isCasting(slot);
                    if (now != picking[0]) {
                        picking[0] = now;
                        pick.setButtonLabel(Component.translatable(
                                now ? "es.sequence.slot.cast.picking" : "es.sequence.slot.cast.pick"));
                    }
                });
                ButtonConfigurator clear =
                        new ButtonConfigurator("", "es.sequence.slot.cast.clear", click -> preview.uncast(slot));
                clear.button().setId("es_sequence_slot_cast_clear");
                // in a preview scene, who plays the role is one of its objects, saved with the sequence; picked in the
                // picture with the same button
                Configurator sceneObject = SequencePreviewSceneRows.role(
                        document,
                        slot,
                        object -> SequenceSettingsRowEditor.edit(
                                ctx, "es.sequence.edit.scene_object", () -> document.setSceneObject(slot, object)));
                group.addConfigurators(cast, sceneObject, pick, clear);
                // roles only; checked every tick, as the kind and the preview scene are changed from these same panes
                Runnable shown = () -> {
                    boolean role = slot.kind == SequenceBinding.Kind.ROLE;
                    boolean scene = preview.inScene();
                    cast.setDisplay(role && !scene);
                    sceneObject.setDisplay(role && scene);
                    pick.setDisplay(role);
                    clear.setDisplay(role && preview.isCast(slot));
                };
                shown.run();
                group.addEventListener(UIEvents.TICK, e -> shown.run());
            }
            BooleanConfigurator clientOnly = new BooleanConfigurator(
                    "es.sequence.slot.client_only",
                    () -> slot.clientOnly,
                    value -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.slot", () -> {
                        if (slot.kind == SequenceBinding.Kind.SPAWN && value != slot.clientOnly) {
                            slot.clientOnly = value;
                            document.touch();
                        }
                    }),
                    false,
                    true);
            clientOnly.setTips(Component.translatable("es.sequence.slot.client_only.tips"));
            BooleanConfigurator keep = new BooleanConfigurator(
                    "es.sequence.slot.keep",
                    () -> slot.keep,
                    value -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.slot", () -> {
                        if (slot.kind == SequenceBinding.Kind.SPAWN && value != slot.keep) {
                            slot.keep = value;
                            document.touch();
                        }
                    }),
                    false,
                    true);
            keep.setTips(Component.translatable("es.sequence.slot.keep.tips"));
            group.addConfigurators(clientOnly, keep);
            BooleanConfigurator disabled = new BooleanConfigurator(
                    "es.sequence.slot.disabled",
                    () -> slot.disabled,
                    value -> {
                        if (value != slot.disabled) {
                            toggleDisabled(ctx, slot);
                        }
                    },
                    false,
                    true);
            disabled.setId("es_sequence_slot_disabled");
            disabled.setTips(Component.translatable("es.sequence.slot.disabled.tips"));
            group.addConfigurator(disabled);
            ConfiguratorGroup light = lightSettings(ctx, slot, document);
            group.addConfigurator(light);
            // by kind; checked every tick, as above
            Runnable ofKind = () -> {
                prefab.setDisplay(slot.kind == SequenceBinding.Kind.SPAWN);
                standIn.setDisplay(slot.kind == SequenceBinding.Kind.ROLE);
                standsAt.setDisplay(slot.kind == SequenceBinding.Kind.ROLE);
                faces.setDisplay(slot.kind == SequenceBinding.Kind.ROLE);
                clientOnly.setDisplay(slot.kind == SequenceBinding.Kind.SPAWN);
                keep.setDisplay(slot.kind == SequenceBinding.Kind.SPAWN);
                light.setDisplay(slot.kind == SequenceBinding.Kind.LIGHT);
            };
            ofKind.run();
            group.addEventListener(UIEvents.TICK, e -> ofKind.run());
        });
    }

    private static final Vector3fAccessor STAND_IN_AT = new Vector3fAccessor();

    /** Where a role's stand-in stands, as its settings say ({@link SequenceBinding#standIn}). */
    static SequenceBinding.StandIn standInOf(Slot slot) {
        return slot.kind == SequenceBinding.Kind.ROLE
                ? SequenceBinding.StandIn.of(slot.settings)
                : SequenceBinding.StandIn.ORIGIN;
    }

    /** One step of History per {@code field} (the row that wrote it), so a drag of that row is one step. */
    private static void placeStandIn(
            ClipTimelineContext ctx, Slot slot, SequenceDocument document, SequenceBinding.StandIn at, String field) {
        if (slot.kind != SequenceBinding.Kind.ROLE || at.equals(standInOf(slot))) {
            return;
        }
        SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.slot", List.of(slot.id, field), () -> {
            slot.settings = SequenceBinding.StandIn.with(slot.settings, at);
            document.touch();
        });
    }

    private static Configurator prefabRow(ClipTimelineContext ctx, Slot slot, SequenceDocument document, String label) {
        return PrefabRefRow.row(
                label,
                () -> slot.prefab,
                value -> SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.slot", () -> {
                    if (!value.equals(slot.prefab)) {
                        slot.prefab = value;
                        // another body, another skeleton and other rigs, other materials: the rows of their controls
                        // and parameters are made again
                        SequenceControlRigs.syncSlot(slot);
                        SequenceMaterialRows.syncSlot(slot);
                        document.touch();
                    }
                }));
    }

    /**
     * A light's own settings — its type, its colour, its cone: the rows its component has in a prefab's Inspector,
     * over a component of this pane's own. What they write to it is taken up into the slot a tick later, each change a
     * step of History; a track that keys one of them plays over it.
     */
    private static ConfiguratorGroup lightSettings(ClipTimelineContext ctx, Slot slot, SequenceDocument document) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.sequence.slot.light", false);
        group.setId("es_sequence_slot_light");
        group.setTips(Component.translatable("es.sequence.slot.light.tips"));
        LightComponent shown = SequenceCamera.lightOf(slot.settings);
        shown.buildConfigurator(group);
        CompoundTag[] kept = {shown.serialize()};
        CompoundTag[] read = {slot.settings};
        group.addEventListener(UIEvents.TICK, e -> {
            if (slot.kind != SequenceBinding.Kind.LIGHT) {
                return;
            }
            if (slot.settings != read[0]) {
                // changed from elsewhere (its kind to a camera and back, which empties it): shown again as the slot
                // has it, or the next change made here would write back all that was shown before. Whole, from a
                // light as it is made: reading an empty tag leaves every field as it was
                shown.deserialize(SequenceCamera.lightOf(slot.settings).serialize());
                read[0] = slot.settings;
                kept[0] = shown.serialize();
                return;
            }
            CompoundTag now = shown.serialize();
            if (now.equals(kept[0])) {
                return;
            }
            // by what changed: a field dragged is one step, another field another
            Set<String> changed = new TreeSet<>();
            for (String key : now.getAllKeys()) {
                if (!Objects.equals(now.get(key), kept[0].get(key))) {
                    changed.add(key);
                }
            }
            kept[0] = now;
            SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.slot", List.of(slot.id, changed), () -> {
                slot.settings = now.copy();
                read[0] = slot.settings;
                document.touch();
            });
        });
        return group;
    }
}
