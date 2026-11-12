package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import static com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext.safeKey;

import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.KeyedDocument;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * One named float curve — Unreal's {@code FAnimTimelineTrack_FloatCurve}, the Curves column.
 *
 * <p>A curve here is <b>a name and some keys</b>, bound to nothing. That is Unreal's model and it is
 * deliberate: the engine has no code anywhere that matches a curve name against a variable
 * ({@code FindPropertyByName} returns nothing across the whole animation module), so an Animation
 * Blueprint reads one by asking for it — {@code GetCurveValue(FName)}
 * ({@code AnimInstance.h:1239-1265}). Our {@code Get Curve Value} node is that, and this row is what
 * fills the curve it reads.
 *
 * <p>Everything about editing keys lives in {@link CurveRowEditor}; this class only says which
 * curve, what to call it and what to put in the header.
 */
public class CurveTrackEditor extends CurveRowEditor {

    public static final CurveTrackEditor INSTANCE = new CurveTrackEditor();

    private CurveTrackEditor() {}

    @Override
    protected List<CurveRef> curvesOf(ClipTimelineContext ctx, ClipTrack track) {
        ClipDocument.Curve curve = curveOf(ctx, track);
        return curve == null
                ? List.of()
                : List.of(new CurveRef(curve, 0, Component.literal(curve.name()), FLOAT_COLOR));
    }

    /**
     * The document's curve of this row's name, or null once it has been deleted.
     *
     * <p>Looked up by name rather than held: a {@link CurveTrack} record is rebuilt from the document
     * on every rebuild, and an undo that removes a curve leaves the previous record pointing at an
     * object nothing owns any more.
     */
    @Nullable
    private ClipDocument.Curve curveOf(ClipTimelineContext ctx, ClipTrack track) {
        if (track instanceof CurveTrack row) {
            return ClipTimelineContext.curveDocument(ctx).curve(row.curve().name());
        }
        return null;
    }

    // ------------------------------------------------------------------ header

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        UIElement row = labelHeader(
                ctx.idPrefix() + "_curve_header_" + safeKey(track),
                "es-clip-track-curve",
                track.displayName(),
                ColorPattern.LIGHT_GRAY.color);

        // Unreal shows a curve's value at the playhead right in the outliner row, and it is the one
        // number an author actually wants from a curve they are not editing.
        Label value = new Label();
        value.setId(ctx.idPrefix() + "_curve_value_" + safeKey(track));
        value.bindDataSource(SupplierDataSource.of(() -> {
            ClipDocument.Curve curve = curveOf(ctx, track);
            return Component.literal(
                    curve == null
                            ? "-"
                            : String.format(
                                    Locale.ROOT,
                                    "%.3f",
                                    ClipTimelineContext.curveDocument(ctx).sampleCurve(curve, ctx.playhead())));
        }));
        value.textStyle(style -> style.textColor(ColorPattern.GRAY.color));
        ClipTimelineContext.styleLabel(value);
        value.layout(l -> l.width(32).heightPercent(100));

        row.addChild(value);
        return row;
    }

    @Override
    @Nullable
    public UIElement buildHeaderControls(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        if (!ctx.writable()) {
            return null;
        }
        Button remove = new Button();
        remove.noText()
                .buttonStyle(style -> style.baseTexture(Icons.REMOVE_FILE))
                .setOnClick(e -> removeCurve(ctx, track))
                .setId(ctx.idPrefix() + "_curve_remove_" + safeKey(track))
                .layout(l -> {
                    l.width(9);
                    l.height(9);
                });
        remove.style(style -> style.tooltips(Component.translatable("es.clip.curve.remove")));
        return remove;
    }

    // ------------------------------------------------------------------ inspector / menu

    @Override
    @Nullable
    public IConfigurable trackConfigurator(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        ClipDocument.Curve curve = curveOf(ctx, track);
        if (curve == null) {
            return null;
        }
        return channelConfigurator(ctx, track, curve);
    }

    @Override
    protected IConfigurable channelConfigurator(
            ClipTimelineContext ctx, ClipTrack track, ClipDocument.KeyChannel channel) {
        IConfigurable base = super.channelConfigurator(ctx, track, channel);
        if (!(channel instanceof ClipDocument.Curve curve)) {
            return base;
        }
        boolean readOnly = !ctx.writable();
        return IConfigurable.create(group -> {
            StringConfigurator rename = new StringConfigurator(
                    "es.clip.curve.name",
                    curve::name,
                    value -> {
                        String previous = curve.name();
                        if (ClipTimelineContext.curveDocument(ctx).renameCurve(curve, value)) {
                            // the row's key IS the name, so its UI state is a different row afterwards
                            ctx.pushApplied(
                                    "es.clip.edit.rename_curve",
                                    () -> renameTo(ctx, curve, value),
                                    () -> renameTo(ctx, curve, previous));
                            ctx.requestRebuild();
                        }
                    },
                    curve.name(),
                    readOnly);
            rename.setTips(Component.translatable("es.clip.curve.name.tips"));
            group.addConfigurator(rename);
            base.buildConfigurator(group);
        });
    }

    private void renameTo(ClipTimelineContext ctx, ClipDocument.Curve curve, String name) {
        ClipTimelineContext.curveDocument(ctx).renameCurve(curve, name);
        ctx.requestRebuild();
    }

    @Override
    public void buildTrackMenu(
            TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        if (!ctx.writable()) {
            return;
        }
        menu.leaf("es.clip.curve.remove", () -> removeCurve(ctx, track));
    }

    // ------------------------------------------------------------------ add / remove

    /**
     * Adds an empty curve. The "+" on the Curves group header calls this — where Unreal puts it too
     * ({@code AnimTimelineTrack_Curves.cpp:158-292}).
     *
     * <p>LINEAR, not CUBIC: a curve with no keys yet has no shape to preserve, and a linear ramp is
     * what an author reading two numbers off a timeline expects between them. Switching is one
     * dropdown on the row.
     */
    public void addCurve(ClipTimelineContext ctx) {
        if (!ctx.writable()) {
            return;
        }
        KeyedDocument document = ClipTimelineContext.curveDocument(ctx);
        ClipDocument.Curve created = document.addCurve("Curve", Interpolation.LINEAR);
        ctx.pushApplied(
                "es.clip.edit.add_curve",
                () -> {
                    document.insertCurve(created);
                    ctx.requestRebuild();
                    ctx.refreshPreview();
                },
                () -> {
                    document.removeCurve(created);
                    ctx.requestRebuild();
                    ctx.refreshPreview();
                });
        ctx.requestRebuild();
        ctx.refreshPreview();
    }

    private void removeCurve(ClipTimelineContext ctx, ClipTrack track) {
        ClipDocument.Curve curve = curveOf(ctx, track);
        if (curve == null || !ctx.writable()) {
            return;
        }
        KeyedDocument document = ClipTimelineContext.curveDocument(ctx);
        document.removeCurve(curve);
        ctx.pushApplied(
                "es.clip.edit.remove_curve",
                () -> {
                    document.removeCurve(curve);
                    ctx.requestRebuild();
                    ctx.refreshPreview();
                },
                () -> {
                    document.insertCurve(curve);
                    ctx.requestRebuild();
                    ctx.refreshPreview();
                });
        ctx.clearInspection();
        ctx.requestRebuild();
        ctx.refreshPreview();
    }
}
