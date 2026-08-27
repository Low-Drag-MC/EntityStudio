package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Additive Layer Tracks — Unreal's third timeline column, and the only place this editor writes bone
 * data at all.
 *
 * <p>Two levels, exactly as Unreal nests them: a <b>joint</b> row
 * ({@code FAnimTimelineTrack_TransformCurve}) holding up to nine curves, opening into three
 * <b>axis</b> rows ({@code FAnimTimelineTrack_VectorCurve}) for translation, rotation and scale —
 * and the joint row's nine curves are literally
 * {@code Translation.X/Y/Z, Rotation.Roll/Pitch/Yaw, Scale.X/Y/Z}, coloured red/green/blue by index
 * ({@code AnimTimelineTrack_TransformCurve.cpp:29-49}).
 *
 * <p>⚠️ <b>Editor-only.</b> Unreal's {@code FTransformCurve} is {@code WITH_EDITORONLY_DATA} and its
 * comment says why: <i>"TransformCurves are used to edit additive animation in editor"</i>
 * ({@code AnimCurveTypes.h:1068-1077}). Nothing at runtime evaluates one; it is baked into the
 * animation the game plays. Ours is the same — see
 * {@link com.lowdragmc.entitystudio.gui.editor.clip.AdditiveBake}.
 */
public final class AdditiveTrackEditor {

    public static final Joint JOINT = new Joint();
    public static final Axis AXIS = new Axis();

    private AdditiveTrackEditor() {
    }

    /** Below this, a correction is the identity and record mode has nothing to write. */
    private static final float RECORD_EPSILON = 1e-4f;

    private static final String[] AXIS_KEYS = {"x", "y", "z"};
    private static final String[] ROTATION_KEYS = {"roll", "pitch", "yaw"};

    private static String jointOf(ClipTrack track) {
        if (track instanceof AdditiveTrack.Joint joint) {
            return joint.jointName();
        }
        if (track instanceof AdditiveTrack.Axis axis) {
            return axis.channel().jointName();
        }
        return "";
    }

    /** "Translation.X", "Rotation.Roll" — Unreal's {@code GetFullCurveName}, one level shorter. */
    private static Component componentLabel(ClipDocument.AdditivePath path, int component) {
        String[] keys = path == ClipDocument.AdditivePath.ROTATION ? ROTATION_KEYS : AXIS_KEYS;
        return Component.translatable("es.clip.additive." + path.name().toLowerCase(Locale.ROOT))
                .append(".").append(Component.translatable("es.clip.axis." + keys[component]));
    }

    private static List<CurveRowEditor.CurveRef> curvesFor(ClipDocument document, String jointName,
                                                           @Nullable ClipDocument.AdditivePath only) {
        List<CurveRowEditor.CurveRef> out = new ArrayList<>(9);
        for (ClipDocument.AdditivePath path : ClipDocument.AdditivePath.values()) {
            if (only != null && path != only) {
                continue;
            }
            ClipDocument.AdditiveChannel channel = document.additiveChannel(jointName, path);
            if (channel == null) {
                continue;
            }
            for (int c = 0; c < 3; c++) {
                out.add(new CurveRowEditor.CurveRef(channel, c, componentLabel(path, c),
                        CurveRowEditor.AXIS_COLORS[c]));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ the joint row

    /**
     * A corrected joint: nine curves drawn, three child rows to edit them in, and the record button.
     *
     * <p>Not curve-box-expandable — its expand toggle shows the three axis rows, which is where the
     * graphs live. Unreal does the same: {@code ShowCurves()} is documented as <i>"by default, hide
     * curves in parent tracks when children are expanded"</i> ({@code AnimTimelineTrack_Curve.h:52}).
     */
    public static final class Joint extends CurveRowEditor {

        private Joint() {
        }

        @Override
        public boolean isExpandable() {
            return false;   // the three axis rows are the expansion; see the class comment
        }

        @Override
        protected List<CurveRef> curvesOf(ClipTimelineContext ctx, ClipTrack track) {
            return curvesFor(ctx.state().document, jointOf(track), null);
        }

        @Override
        public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
            UIElement row = new UIElement();
            row.setId("es_clip_additive_header_" + safeKey(track));
            row.addClass("es-clip-track-additive");
            row.layout(l -> {
                l.flex(1);
                l.heightPercent(100);
                l.flexDirection(FlexDirection.ROW);
                l.alignItems(AlignItems.CENTER);
                l.gapAll(2);
            });
            Label label = new Label();
            label.setValue(track.displayName());
            label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
            ClipTimelineContext.styleLabel(label);
            label.layout(l -> l.flex(1).heightPercent(100));
            row.addChild(label);
            return row;
        }

        /**
         * "Select this bone" and "remove its correction".
         *
         * <p>⚠️ There is no record toggle here any more. Keying is a <b>button in the viewport</b>
         * (Unreal's Key), not a mode armed on a timeline row, and a bone is dragged whenever the
         * author likes. The toggle that used to live here made a drag do nothing until it was found.
         */
        @Override
        @Nullable
        public UIElement buildHeaderControls(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
            UIElement bar = new UIElement();
            bar.layout(l -> {
                l.flexDirection(FlexDirection.ROW);
                l.alignItems(AlignItems.CENTER);
                l.gapAll(2);
            });
            if (ctx.writable()) {
                Button remove = new Button();
                remove.noText()
                        .buttonStyle(style -> style.baseTexture(Icons.REMOVE_FILE))
                        .setOnClick(e -> removeJoint(ctx, track))
                        .setId("es_clip_additive_remove_" + safeKey(track))
                        .layout(l -> {
                            l.width(9);
                            l.height(9);
                        });
                remove.style(style -> style.tooltips(Component.translatable("es.clip.additive.remove")));
                bar.addChild(remove);
            }
            return bar;
        }

        @Override
        public void buildTrackMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track,
                                   ClipTrackUIState state) {
            if (!ctx.writable()) {
                return;
            }
            menu.leaf("es.clip.key", () -> {
                ctx.state().setFocusedJoint(jointOf(track));
                ctx.keyPosedBones();
            });
            menu.leaf("es.clip.additive.remove", () -> removeJoint(ctx, track));
        }

        @Override
        @Nullable
        public IConfigurable trackConfigurator(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
            return null;   // a joint row is a container; the Details pane keeps showing the bone
        }

        // -------------------------------------------------------------- mutations

        private static void applyLayer(ClipTimelineContext ctx, ClipDocument document, CompoundTag layer) {
            document.applyEditorSegment(layer);
            ctx.requestRebuild();
            ctx.refreshPreview();
        }

        private void removeJoint(ClipTimelineContext ctx, ClipTrack track) {
            ClipDocument document = ctx.state().document;
            CompoundTag before = document.editorSegment();
            if (!document.removeAdditiveJoint(jointOf(track))) {
                return;
            }
            CompoundTag after = document.editorSegment();
            ctx.pushApplied("es.clip.edit.remove_additive",
                    () -> applyLayer(ctx, document, after), () -> applyLayer(ctx, document, before));
            ctx.clearInspection();
            ctx.requestRebuild();
            ctx.refreshPreview();
        }
    }

    // ------------------------------------------------------------------ the axis rows

    /** One axis set of one joint's correction — Unreal's {@code FAnimTimelineTrack_VectorCurve}. */
    public static final class Axis extends CurveRowEditor {

        private Axis() {
        }

        @Override
        protected List<CurveRef> curvesOf(ClipTimelineContext ctx, ClipTrack track) {
            if (track instanceof AdditiveTrack.Axis row) {
                return curvesFor(ctx.state().document, row.channel().jointName(), row.channel().path());
            }
            return List.of();
        }

        @Override
        public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
            UIElement row = new UIElement();
            row.setId("es_clip_additive_axis_" + safeKey(track));
            row.addClass("es-clip-track-additive-axis");
            row.layout(l -> {
                l.flex(1);
                l.heightPercent(100);
                l.flexDirection(FlexDirection.ROW);
                l.alignItems(AlignItems.CENTER);
                l.gapAll(2);
            });
            Label label = new Label();
            label.setValue(track.displayName());
            label.textStyle(style -> style.textColor(ColorPattern.GRAY.color));
            ClipTimelineContext.styleLabel(label);
            label.layout(l -> l.flex(1).heightPercent(100));
            row.addChild(label);
            return row;
        }

        @Override
        @Nullable
        public IConfigurable trackConfigurator(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
            if (track instanceof AdditiveTrack.Axis row) {
                return channelConfigurator(ctx, track, row.channel());
            }
            return null;
        }
    }

    // ------------------------------------------------------------------ adding a joint

    /**
     * Opens an empty correction on a joint — the "+" on the Additive Layer Tracks group.
     *
     * <p>Empty, deliberately. The previous version wrote three keys the moment you pressed it, which
     * pinned all three axis sets for the whole clip before the author had touched anything. An empty
     * row costs nothing ({@link ClipDocument#sourceAsset()} skips a channel with no keys) and is what
     * the record button then fills.
     */
    public static void addJoint(ClipTimelineContext ctx, @Nullable String jointName) {
        if (!ctx.writable() || jointName == null || jointName.isEmpty()) {
            return;
        }
        ClipDocument document = ctx.state().document;
        if (document.additiveChannel(jointName, ClipDocument.AdditivePath.TRANSLATION) != null) {
            return;   // already has a row
        }
        CompoundTag before = document.editorSegment();
        for (ClipDocument.AdditivePath path : ClipDocument.AdditivePath.values()) {
            document.ensureAdditiveChannel(jointName, path);
        }
        CompoundTag after = document.editorSegment();
        ctx.pushApplied("es.clip.edit.add_additive",
                () -> {
                    document.applyEditorSegment(after);
                    ctx.requestRebuild();
                },
                () -> {
                    document.applyEditorSegment(before);
                    ctx.requestRebuild();
                });
        ctx.requestRebuild();
    }
}
