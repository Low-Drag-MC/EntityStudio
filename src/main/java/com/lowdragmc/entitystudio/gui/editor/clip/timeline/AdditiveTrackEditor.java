package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import static com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext.safeKey;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorState;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Additive Layer Tracks — Unreal's third timeline root, and the only place this editor writes bone data.
 *
 * <p>Two levels, as Unreal nests them: a joint row ({@code FAnimTimelineTrack_TransformCurve}) holding up to nine
 * curves, opening into three axis rows ({@code FAnimTimelineTrack_VectorCurve}) for translation, rotation and scale.
 * The nine are {@code Translation.X/Y/Z, Rotation.Roll/Pitch/Yaw, Scale.X/Y/Z}, coloured red/green/blue by index, as
 * in Unreal.
 *
 * <p>Editor-only: Unreal's {@code FTransformCurve} is {@code WITH_EDITORONLY_DATA} ("used to edit additive animation
 * in editor"); nothing at runtime evaluates one, it is baked into the animation the game plays. Ours too — see
 * {@link com.lowdragmc.entitystudio.gui.editor.clip.AdditiveBake}.
 */
public final class AdditiveTrackEditor {

    public static final Joint JOINT = new Joint();
    public static final Axis AXIS = new Axis();

    private AdditiveTrackEditor() {}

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
                .append(".")
                .append(Component.translatable("es.clip.axis." + keys[component]));
    }

    private static List<CurveRowEditor.CurveRef> curvesFor(
            ClipDocument document, String jointName, @Nullable ClipDocument.AdditivePath only) {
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
                out.add(new CurveRowEditor.CurveRef(
                        channel, c, componentLabel(path, c), CurveRowEditor.AXIS_COLORS[c]));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ the joint row

    /**
     * A corrected joint: nine curves drawn, three child rows to edit them in.
     *
     * <p>Not curve-box-expandable: its expand toggle shows the three axis rows, where the graphs live. Unreal's
     * {@code ShowCurves()} likewise hides curves in parent tracks when children are expanded.
     */
    public static final class Joint extends CurveRowEditor {

        private Joint() {}

        @Override
        public boolean isExpandable() {
            return false; // the three axis rows are the expansion; see the class comment
        }

        @Override
        protected List<CurveRef> curvesOf(ClipTimelineContext ctx, ClipTrack track) {
            return curvesFor(ClipTimelineContext.clipDocument(ctx), jointOf(track), null);
        }

        @Override
        public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
            return labelHeader(
                    ctx.idPrefix() + "_additive_header_" + safeKey(track),
                    "es-clip-track-additive",
                    track.displayName(),
                    ColorPattern.LIGHT_GRAY.color);
        }

        /**
         * The remove button. No record toggle: keying is a button in the viewport (Unreal's Key), not a mode armed on
         * a row, and a bone is dragged whenever the author likes. The toggle that used to be here made a drag do
         * nothing until it was found.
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
                        .setId(ctx.idPrefix() + "_additive_remove_" + safeKey(track))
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
        public void buildTrackMenu(
                TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
            if (!ctx.writable()) {
                return;
            }
            menu.leaf("es.clip.key", () -> {
                ((ClipEditorState) ctx.state()).setFocusedJoint(jointOf(track));
                ctx.keyPosedBones();
            });
            menu.leaf("es.clip.additive.remove", () -> removeJoint(ctx, track));
        }

        @Override
        @Nullable
        public IConfigurable trackConfigurator(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
            return null; // a joint row is a container; the Details pane keeps showing the bone
        }

        // -------------------------------------------------------------- mutations

        private static void applyLayer(ClipTimelineContext ctx, ClipDocument document, CompoundTag layer) {
            document.applyEditorSegment(layer);
            ctx.requestRebuild();
            ctx.refreshPreview();
        }

        private void removeJoint(ClipTimelineContext ctx, ClipTrack track) {
            ClipDocument document = ClipTimelineContext.clipDocument(ctx);
            CompoundTag before = document.editorSegment();
            if (!document.removeAdditiveJoint(jointOf(track))) {
                return;
            }
            CompoundTag after = document.editorSegment();
            ctx.pushApplied(
                    "es.clip.edit.remove_additive",
                    () -> applyLayer(ctx, document, after),
                    () -> applyLayer(ctx, document, before));
            ctx.clearInspection();
            ctx.requestRebuild();
            ctx.refreshPreview();
        }
    }

    // ------------------------------------------------------------------ the axis rows

    /** One axis set of one joint's correction — Unreal's {@code FAnimTimelineTrack_VectorCurve}. */
    public static final class Axis extends CurveRowEditor {

        private Axis() {}

        @Override
        protected List<CurveRef> curvesOf(ClipTimelineContext ctx, ClipTrack track) {
            if (track instanceof AdditiveTrack.Axis row) {
                return curvesFor(
                        ClipTimelineContext.clipDocument(ctx),
                        row.channel().jointName(),
                        row.channel().path());
            }
            return List.of();
        }

        @Override
        public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
            return labelHeader(
                    ctx.idPrefix() + "_additive_axis_" + safeKey(track),
                    "es-clip-track-additive-axis",
                    track.displayName(),
                    ColorPattern.GRAY.color);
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
     * <p>Empty on purpose: writing three keys on press pinned all three axis sets for the whole clip before the
     * author had touched anything. An empty row costs nothing (the bake,
     * {@link com.lowdragmc.entitystudio.gui.editor.clip.AdditiveBake#bake}, skips a channel with no keys) and is what
     * keying then fills.
     */
    public static void addJoint(ClipTimelineContext ctx, @Nullable String jointName) {
        if (!ctx.writable() || jointName == null || jointName.isEmpty()) {
            return;
        }
        ClipDocument document = ClipTimelineContext.clipDocument(ctx);
        if (document.additiveChannel(jointName, ClipDocument.AdditivePath.TRANSLATION) != null) {
            return; // already has a row
        }
        CompoundTag before = document.editorSegment();
        for (ClipDocument.AdditivePath path : ClipDocument.AdditivePath.values()) {
            document.ensureAdditiveChannel(jointName, path);
        }
        CompoundTag after = document.editorSegment();
        ctx.pushApplied(
                "es.clip.edit.add_additive",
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
