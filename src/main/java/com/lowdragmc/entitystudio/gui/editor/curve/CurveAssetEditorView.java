package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.gui.editor.DocumentSave;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.runtime.curve.CurveFloat;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A curve asset's own tab — Unreal's {@code FCurveAssetEditor}: the curve editor panel
 * ({@link CurveEditorPanel}) over a copy of the asset, with this project's document bar above it — Save, whether it is saved,
 * and for a built-in Create Editable Copy — as every asset tab here has ({@code InputAssetEditorView}). Edits are the
 * tab's until Save, each one an undo step of the editor's; closing with some unsaved asks first; a built-in opens to be read.
 */
public class CurveAssetEditorView extends View implements CurveEditor.Host, DocumentSave {

    private static final String VIEW_NAME = "es.curve_asset_editor";

    /** A detached copy: the library's object is what the game reads until a save puts this in its place. */
    private final CurveFloat working;

    private final boolean writable;
    private final Predicate<CurveFloat> onSave;
    private final Runnable onCreateCopy;
    public final CurveEditorPanel panel;

    /** Bumped by every edit, undo and redo; compared with {@link #savedVersion}. */
    private int version;

    private int savedVersion;

    @Nullable
    private IResourcePath assetPath;
    /** The curve as it was when the change being made began. */
    @Nullable
    private CompoundTag pendingBefore;

    public CurveAssetEditorView(
            CurveFloat working, boolean writable, Predicate<CurveFloat> onSave, Runnable onCreateCopy) {
        super(VIEW_NAME, Icons.CURVE);
        this.working = working;
        this.writable = writable;
        this.onSave = onSave;
        this.onCreateCopy = onCreateCopy;
        setDynamicName(this::tabName);
        addChild(buildToolbar());
        panel = new CurveEditorPanel(working.floatCurve, this);
        panel.setId("es_curve_asset_panel");
        panel.layout(layout -> layout.widthPercent(100).flex(1));
        addChild(panel);
    }

    /** Unreal names the curve of a {@code UCurveFloat} after the asset ({@code UCurveFloat::GetCurves}). */
    @Override
    public String curveName() {
        return assetPath == null ? Component.translatable(VIEW_NAME).getString() : AssetLookup.displayName(assetPath);
    }

    /** Unreal's asset editor is never read-only; a built-in here is, until copied. */
    @Override
    public boolean canEdit() {
        return writable;
    }

    @Override
    public void beginChange() {
        if (pendingBefore == null) {
            pendingBefore = RichCurveCodec.writeCurve(working.floatCurve);
        }
    }

    /** The change made since {@link #beginChange()}, one step of the editor's undo history — none if nothing changed. */
    @Override
    public void endChange(Component name) {
        CompoundTag before = pendingBefore;
        pendingBefore = null;
        if (before == null) {
            return;
        }
        CompoundTag after = RichCurveCodec.writeCurve(working.floatCurve);
        if (before.equals(after)) {
            return;
        }
        version++;
        Editor editor = getEditor();
        if (editor != null) {
            // execute = false: the change already happened, this only records how to get back
            editor.historyView.pushHistory(
                    name, EditAction.of(() -> restore(after), () -> restore(before)), null, false);
        }
    }

    /** An undo or a redo: the curve read back in place — the panel keeps the same curve, its keys new. */
    private void restore(CompoundTag state) {
        RichCurveCodec.readCurve(state, working.floatCurve);
        version++;
    }

    // ---- the document bar ----

    private UIElement buildToolbar() {
        UIElement row = new UIElement();
        row.addClass("es-curve-asset-toolbar");
        row.layout(layout -> {
            layout.widthPercent(100);
            layout.height(18);
            layout.flexDirection(FlexDirection.ROW);
            layout.alignItems(AlignItems.CENTER);
            layout.gapAll(3);
            layout.paddingHorizontal(3);
        });
        Button save = new Button();
        save.setText("es.input.save").setOnClick(e -> save()).setId("es_curve_asset_save");
        save.style(style ->
                style.tooltips(Component.translatable(writable ? "es.input.save.tips" : "es.input.save.read_only")));
        row.addEventListener(UIEvents.TICK, e -> save.setActive(writable && isDirty()));
        Label status = new Label();
        status.setId("es_curve_asset_status");
        status.bindDataSource(SupplierDataSource.of(() -> Component.translatable(
                writable
                        ? (isDirty() ? "es.input.status.unsaved" : "es.input.status.saved")
                        : "es.input.status.read_only")));
        status.textStyle(style -> style.textColor(writable ? ColorPattern.LIGHT_GRAY.color : ColorPattern.YELLOW.color)
                .textAlignVertical(Vertical.CENTER));
        status.layout(layout -> layout.flex(1).heightPercent(100));
        row.addChild(save);
        if (!writable) {
            Button copy = new Button();
            copy.setText("es.input.make_copy")
                    .setOnClick(e -> onCreateCopy.run())
                    .setId("es_curve_asset_make_copy");
            copy.style(style -> style.tooltips(Component.translatable("es.input.make_copy.tips")));
            row.addChild(copy);
        }
        row.addChild(status);
        return row;
    }

    // ---- the document ----

    public boolean isDirty() {
        return version != savedVersion;
    }

    /** The library path it was opened from; the tab's title. */
    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
    }

    private Component tabName() {
        String name =
                assetPath == null ? Component.translatable(VIEW_NAME).getString() : AssetLookup.displayName(assetPath);
        if (!writable) {
            return Component.literal(name);
        }
        return Component.literal(isDirty() ? name + " *" : name);
    }

    @Override
    public boolean saveDocument() {
        return save();
    }

    /** Puts the copy into the library; false — and a notice — when that did not happen. No-op for a built-in. */
    public boolean save() {
        if (!writable) {
            return false;
        }
        if (!onSave.test(working)) {
            Editor editor = getEditor();
            if (editor != null) {
                Dialog.showNotification("es.input.save.failed", "es.input.save.write_error", null)
                        .show(editor);
            }
            return false;
        }
        savedVersion = version;
        return true;
    }

    /** Unsaved edits are the author's to keep — the prompt every document editor here shows. */
    @Override
    protected void onClose() {
        if (!isDirty()) {
            removeSelf();
            return;
        }
        Dialog.showCancelableCheck(
                        "Dialog.notify",
                        "view.save_before_close.info",
                        shouldSave -> {
                            if (shouldSave && !save()) {
                                return;
                            }
                            removeSelf();
                        },
                        () -> {})
                .show(this);
    }
}
