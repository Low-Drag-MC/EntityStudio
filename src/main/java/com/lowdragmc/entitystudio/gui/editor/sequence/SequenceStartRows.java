package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Where an object starts, said in its Details (doc 69 §32): with position keys, where the first has it; without, it
 * stands where it is when the sequence finds it — a scene's object where the scene has it, a body picked where it stood,
 * a stand-in where its role says — and one press keys it there at the start, to move it from there on.
 */
final class SequenceStartRows {

    private SequenceStartRows() {}

    /** Where it starts from, in the sequence's numbers (from the origin); yaw from the origin's facing. */
    private record Spot(Vector3f at, float yaw) {}

    static void add(
            ConfiguratorGroup group,
            ClipTimelineContext ctx,
            Slot slot,
            SequenceDocument document,
            @Nullable SequenceEditorPreview preview) {
        SequencePoses poses = new SequencePoses(document);
        Label says = new Label();
        says.bindDataSource(SupplierDataSource.of(() -> says(slot, document, poses, preview)));
        says.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER));
        says.setOverflowVisible(false);
        says.layout(l -> l.flex(1).height(14));
        Configurator start = new Configurator("es.sequence.slot.start").addInlineChild(says);
        start.setId("es_sequence_slot_start");
        start.setTips(Component.translatable("es.sequence.slot.start.tips"));
        Button here = new Button();
        here.setText("es.sequence.slot.start.key")
                .setOnClick(e -> {
                    Spot spot =
                            poses.of(slot) != null && poses.of(slot).placed() ? null : spotOf(slot, document, preview);
                    if (spot != null) {
                        SequenceSettingsRowEditor.edit(
                                ctx,
                                "es.sequence.edit.start_here",
                                () -> document.keyTransform(
                                        slot, 0f, spot.at().x, spot.at().y, spot.at().z, spot.yaw(), 0f));
                    }
                })
                .setId("es_sequence_slot_start_here");
        here.style(style -> style.tooltips(Component.translatable("es.sequence.slot.start.key.tips")));
        here.layout(l -> l.widthPercent(100));
        Configurator key = new Configurator().addInlineChild(here);
        group.addConfigurators(start, key);
        // checked every tick: keys come and go, and the role is cast from these same panes; on the group, as a button
        // greyed out is not ticked
        Runnable shown = () -> {
            boolean role = slot.kind == SequenceBinding.Kind.ROLE;
            key.setDisplay(role);
            SequencePoses.Track track = poses.of(slot);
            here.setActive(ctx.writable()
                    && (track == null || !track.placed())
                    && !followsAtStart(slot, preview)
                    && spotOf(slot, document, preview) != null);
        };
        shown.run();
        group.addEventListener(UIEvents.TICK, e -> shown.run());
    }

    private static Component says(
            Slot slot, SequenceDocument document, SequencePoses poses, @Nullable SequenceEditorPreview preview) {
        SequencePoses.Track track = poses.of(slot);
        if (track != null && track.placed()) {
            float first = track.firstKey();
            Vector3f at = track.position(first);
            return Component.translatable(
                    fromItsStart(slot) ? "es.sequence.slot.start.keyed_own" : "es.sequence.slot.start.keyed",
                    String.format(Locale.ROOT, "%.2f", first),
                    String.format(Locale.ROOT, "%.2f, %.2f, %.2f", at.x, at.y, at.z));
        }
        if (followsAtStart(slot, preview)) {
            return Component.translatable("es.sequence.slot.start.follows");
        }
        if (fromItsStart(slot)) {
            return Component.translatable("es.sequence.slot.start.own");
        }
        return Component.translatable(
                switch (slot.kind) {
                    case SPAWN -> "es.sequence.slot.start.spawn";
                    case CAMERA, LIGHT -> "es.sequence.slot.start.origin";
                    case ROLE -> {
                        if (preview != null && preview.inScene() && document.sceneObject(slot) != null) {
                            yield "es.sequence.slot.start.scene";
                        }
                        if (preview != null && !preview.inScene() && preview.isCast(slot)) {
                            yield "es.sequence.slot.start.cast";
                        }
                        yield slot.prefab.isEmpty()
                                ? "es.sequence.slot.start.nobody"
                                : "es.sequence.slot.start.stand_in";
                    }
                });
    }

    /** Where it stands now, measured from where the preview is laid out; null where that is not known. */
    @Nullable
    private static Spot spotOf(Slot slot, SequenceDocument document, @Nullable SequenceEditorPreview preview) {
        if (slot.kind != SequenceBinding.Kind.ROLE) {
            return null;
        }
        if (fromItsStart(slot)) {
            // measured from where it stands as the sequence begins: that is nought, whoever plays it
            return new Spot(new Vector3f(), 0f);
        }
        if (preview != null && preview.inScene() && document.sceneObject(slot) != null) {
            SequenceSceneObjects.Entry object =
                    SequenceSceneObjects.find(document.previewScene().sceneId(), document.sceneObject(slot));
            SequenceOrigin origin = preview.layoutOrigin();
            return object == null || origin == null ? null : measured(origin, object.at(), object.yaw());
        }
        if (preview != null && !preview.inScene() && preview.isCast(slot)) {
            SequenceTarget target = preview.target(slot);
            Entity body = target == null ? null : target.entity();
            SequenceOrigin origin = preview.origin();
            return body == null || origin == null ? null : measured(origin, body.position(), body.getYRot());
        }
        if (!slot.prefab.isEmpty()) {
            SequenceBinding.StandIn at = SequenceHeaderEditor.standInOf(slot);
            return new Spot(new Vector3f(at.x(), at.y(), at.z()), at.yaw());
        }
        return null;
    }

    /**
     * It follows another at the start: its keys are measured from that one, not the origin, so where it stands now is
     * no key for it.
     */
    private static boolean followsAtStart(Slot slot, @Nullable SequenceEditorPreview preview) {
        return preview != null && preview.followedAt(slot, 0f) != null;
    }

    /**
     * Its transform measured from where its body stands as the sequence begins, not the origin (doc 69 §34). A role's
     * alone: what the sequence makes (a spawn, a camera, a light) begins at the origin, where it is measured from anyway.
     */
    private static boolean fromItsStart(Slot slot) {
        if (slot.kind != SequenceBinding.Kind.ROLE) {
            return false;
        }
        for (SequenceDocument.Row row : slot.rows) {
            if (row.type == SequenceRowTypes.TRANSFORM) {
                return SequenceRowTypes.measuredFrom(row) == TransformTrack.From.START;
            }
        }
        return false;
    }

    private static Spot measured(SequenceOrigin origin, Vec3 at, float yaw) {
        return new Spot(origin.fromLevel(at), Mth.wrapDegrees(yaw - origin.yaw()));
    }
}
