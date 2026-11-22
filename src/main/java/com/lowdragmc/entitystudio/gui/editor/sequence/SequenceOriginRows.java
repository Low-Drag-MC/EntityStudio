package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviewScene;
import com.lowdragmc.lowdraglib2.configurator.accessors.Vector3fAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * The preview's origin in Details (doc 69 §32): what every place the sequence keys is measured from, one group for all
 * of it. What it is laid out at now and where that is; its numbers to type; in a preview scene, an anchor to lay it
 * out on; and here, on a body or back where it starts. Its handles are in the picture with the sequence's own row
 * picked.
 */
final class SequenceOriginRows {

    private SequenceOriginRows() {}

    private static final Vector3fAccessor AT = new Vector3fAccessor();

    static ConfiguratorGroup group(SequenceEditorView view, SequenceEditorPreview preview, SequenceDocument document) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.sequence.origin", false);
        group.setId("es_sequence_origin");
        group.setTips(Component.translatable("es.sequence.origin.tips"));

        Label says = new Label();
        says.bindDataSource(SupplierDataSource.of(() -> says(preview, document)));
        says.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL));
        says.setOverflowVisible(false);
        says.layout(l -> l.flex(1).height(14));
        Configurator laidOut = new Configurator("es.sequence.origin.laid_out").addInlineChild(says);
        laidOut.setId("es_sequence_origin_says");
        group.addConfigurator(laidOut);

        Configurator at = AT.create(
                "es.sequence.origin.at",
                () -> {
                    SequenceOrigin now = preview.layoutOrigin();
                    Vec3 position = now == null ? Vec3.ZERO : now.position();
                    return new Vector3f((float) position.x, (float) position.y, (float) position.z);
                },
                value -> {
                    SequenceOrigin now = preview.layoutOrigin();
                    preview.setOriginNumbers(new Vec3(value.x, value.y, value.z), now == null ? 0f : now.yaw());
                },
                true,
                null,
                null);
        at.setId("es_sequence_origin_at");
        at.setTips(Component.translatable("es.sequence.origin.at.tips"));
        NumberConfigurator yaw = new NumberConfigurator(
                "es.sequence.origin.yaw",
                () -> {
                    SequenceOrigin now = preview.layoutOrigin();
                    return now == null ? 0f : now.yaw();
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
        group.addConfigurators(at, yaw);

        Configurator anchor = SequencePreviewSceneRows.origin(view, document);
        group.addConfigurator(anchor);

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
        back.setOnClick(e -> preview.layOutInFront()).setId("es_sequence_origin_back");
        for (Button button : new Button[] {here, onBody, back}) {
            button.layout(l -> l.flex(1).flexShrink(1).minWidth(0));
        }
        Configurator buttons = new Configurator().addInlineChildren(here, onBody, back);
        buttons.inlineContainer.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2));
        buttons.setId("es_sequence_origin_buttons");
        group.addConfigurator(buttons);

        Label hint = new Label();
        hint.setText(Component.translatable("es.sequence.origin.drag_hint"));
        hint.textStyle(style -> style.textWrap(TextWrap.WRAP).textColor(ColorPattern.LIGHT_GRAY.color));
        hint.layout(l -> l.widthPercent(100));
        group.addConfigurator(new Configurator().addInlineChild(hint));

        // checked every tick, as the scene and what it is laid out at change from these same panes; on the group, as a
        // button greyed out is not ticked
        Runnable shown = () -> {
            boolean scene = !document.previewScene().isNone();
            anchor.setDisplay(scene);
            onBody.setText(preview.isPlacing() ? "es.sequence.origin.picking" : "es.sequence.origin.pick");
            back.setText(scene ? "es.sequence.origin.back_to_scene" : "es.sequence.origin.back_to_front");
            boolean writes = preview.mayMoveOrigin();
            back.setActive(writes && preview.isLaidOutElsewhere());
            here.setActive(writes);
            onBody.setActive(writes);
            at.setActive(writes);
            yaw.setActive(writes);
            anchor.setActive(writes);
        };
        shown.run();
        group.addEventListener(UIEvents.TICK, e -> shown.run());
        return group;
    }

    /** What it is laid out at now, in words. */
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
