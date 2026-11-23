package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeWidgets;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviewScene;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/**
 * The preview's origin in Details (doc 69 §32, §33): what every place the sequence keys is measured from, one group for
 * all of it. First what it is for and whether it is saved; then where it is now; in a preview scene its numbers (the
 * scene's) and an anchor to lay it out on — anywhere else a world's numbers are nothing of the sequence's, so none are
 * shown; then here, on a body or back where it starts. Its handles are in the picture with the sequence's own row
 * picked.
 */
final class SequenceOriginRows {

    private SequenceOriginRows() {}

    /** Of a row, what its name takes: the same in every row of the sequence's own Details, the origin's included. */
    private static final float NAME_SHARE = 42f;

    /** Most a scene's number can be, either way: a world's border. */
    private static final float FARTHEST = 30_000_000f;

    /** {@code row} with its value starting where every other row's on the sequence's own Details does. */
    static <T extends Configurator> T aligned(T row) {
        return ConfiguratorLayouts.labelShare(row, NAME_SHARE);
    }

    /** One of the origin's numbers in the scene, typed to move it along that axis. */
    private static NumberConfigurator axis(String name, Direction.Axis axis, SequenceEditorPreview preview) {
        NumberConfigurator row = new NumberConfigurator(
                name,
                () -> {
                    SequenceOrigin now = preview.layoutOrigin();
                    // + 0: no -0 shown
                    return now == null ? 0f : (float) now.position().get(axis) + 0f;
                },
                value -> {
                    SequenceOrigin now = preview.layoutOrigin();
                    Vec3 at = now == null ? Vec3.ZERO : now.position();
                    preview.setOriginNumbers(at.with(axis, value.doubleValue()), now == null ? 0f : now.yaw());
                },
                0f,
                true);
        row.setRange(-FARTHEST, FARTHEST);
        row.setWheel(0.5f);
        row.setId("es_sequence_origin_" + axis.getName());
        row.setTips(Component.translatable("es.sequence.origin.at.tips"));
        return row;
    }

    static ConfiguratorGroup group(SequenceEditorView view, SequenceEditorPreview preview, SequenceDocument document) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.sequence.origin", false);
        group.setId("es_sequence_origin");
        group.setTips(Component.translatable("es.sequence.origin.tips"));

        Label about = StateTreeWidgets.wrap(new Label());
        about.setId("es_sequence_origin_about");
        about.setText(about(preview));
        about.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        group.addConfigurator(new Configurator().addInlineChild(about));

        Label says = new Label();
        says.bindDataSource(SupplierDataSource.of(() -> says(preview, document)));
        // centred as the row's name is: a Label's own text sits at its top
        says.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER));
        says.setOverflowVisible(false);
        says.layout(l -> l.flex(1).minWidth(0).height(14));
        Configurator laidOut = new Configurator("es.sequence.origin.laid_out").addInlineChild(says);
        laidOut.setId("es_sequence_origin_says");
        laidOut.setTips(Component.translatable("es.sequence.origin.laid_out.tips"));
        group.addConfigurator(aligned(laidOut));

        // a row an axis: three fields side by side do not fit a Details pane beside a name
        NumberConfigurator x = axis("es.sequence.origin.x", Direction.Axis.X, preview);
        NumberConfigurator y = axis("es.sequence.origin.y", Direction.Axis.Y, preview);
        NumberConfigurator z = axis("es.sequence.origin.z", Direction.Axis.Z, preview);
        NumberConfigurator yaw = new NumberConfigurator(
                "es.sequence.origin.yaw",
                () -> {
                    SequenceOrigin now = preview.layoutOrigin();
                    return now == null ? 0f : now.yaw() + 0f;
                },
                value -> {
                    SequenceOrigin now = preview.layoutOrigin();
                    preview.setOriginNumbers(now == null ? Vec3.ZERO : now.position(), value.floatValue());
                },
                0f,
                true);
        yaw.setRange(-360f, 360f);
        yaw.setWheel(5f);
        yaw.setId("es_sequence_origin_yaw");
        yaw.setTips(Component.translatable("es.sequence.origin.yaw.tips"));
        Configurator anchor = SequencePreviewSceneRows.origin(view, document);
        group.addConfigurators(aligned(x), aligned(y), aligned(z), aligned(yaw), aligned(anchor));

        Button here = new Button();
        here.setText("es.sequence.origin.here")
                .setOnClick(e -> preview.layOutHere())
                .setId("es_sequence_origin_here");
        here.style(style -> style.tooltips(Component.translatable("es.sequence.origin.here.tips")));
        Button onBody = new Button();
        onBody.setOnClick(e -> {
                    if (preview.isPlacing()) {
                        preview.stopPlacing();
                    } else {
                        preview.beginPlacing();
                    }
                })
                .setId("es_sequence_origin_pick");
        onBody.style(style -> style.tooltips(Component.translatable("es.sequence.origin.pick.tips")));
        SequenceHeaderEditor.markWhile(onBody, preview::isPlacing);
        Button back = new Button();
        back.setText("es.sequence.origin.back")
                .setOnClick(e -> preview.layOutInFront())
                .setId("es_sequence_origin_back");
        back.style(style -> style.tooltips(Component.translatable("es.sequence.origin.back.tips")));
        for (Button button : new Button[] {here, onBody, back}) {
            button.layout(l -> l.flex(1).flexShrink(1).minWidth(0));
        }
        Configurator buttons = new Configurator().addInlineChildren(here, onBody, back);
        buttons.inlineContainer.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2));
        buttons.setId("es_sequence_origin_buttons");
        group.addConfigurator(buttons);

        Label hint = StateTreeWidgets.wrap(new Label());
        hint.setText(Component.translatable("es.sequence.origin.drag_hint"));
        hint.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        group.addConfigurator(new Configurator().addInlineChild(hint));

        // checked every tick, as the scene and what it is laid out at change from these same panes; on the group, as a
        // button greyed out is not ticked
        Runnable shown = () -> {
            Component aboutNow = about(preview);
            if (!aboutNow.equals(about.getText())) {
                about.setText(aboutNow);
            }
            boolean scene = !document.previewScene().isNone();
            boolean writes = preview.mayMoveOrigin();
            // a world's numbers are no place of the sequence's: only a scene's are shown
            for (Configurator number : new Configurator[] {x, y, z, yaw, anchor}) {
                number.setDisplay(scene);
                number.setActive(writes);
            }
            onBody.setText(preview.isPlacing() ? "es.sequence.origin.picking" : "es.sequence.origin.pick");
            back.setActive(writes && preview.isLaidOutElsewhere());
            here.setActive(writes);
            onBody.setActive(writes);
        };
        shown.run();
        group.addEventListener(UIEvents.TICK, e -> shown.run());
        return group;
    }

    /** What the origin is for here: whether it is saved, and what in the game lays the sequence out. */
    private static Component about(SequenceEditorPreview preview) {
        if (!preview.inScene()) {
            return Component.translatable("es.sequence.origin.about.tab");
        }
        return Component.translatable(
                preview.atScene() ? "es.sequence.origin.about.scene" : "es.sequence.origin.about.away");
    }

    /** Where it is laid out now, in a few words. */
    private static Component says(SequenceEditorPreview preview, SequenceDocument document) {
        SequencePreviewScene scene = document.previewScene();
        if (!scene.isNone()) {
            if (scene.anchor() != null) {
                SequenceSceneObjects.Entry anchor = SequenceSceneObjects.find(scene.sceneId(), scene.anchor());
                return anchor == null
                        ? Component.translatable("es.sequence.scene_object.missing")
                                .withStyle(style -> style.withColor(ColorPattern.YELLOW.color))
                        : Component.translatable("es.sequence.origin.on_anchor", anchor.label());
            }
            return Component.translatable(
                    scene.atSceneOrigin() ? "es.sequence.origin.scene_origin" : "es.sequence.origin.scene_spot");
        }
        return Component.translatable(
                preview.place() != null ? "es.sequence.origin.tab_spot" : "es.sequence.origin.in_front");
    }
}
