package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.gui.editor.configurator.StepwiseEdits;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.CurveResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourcePages;
import com.lowdragmc.entitystudio.runtime.curve.CurveFloat;
import com.lowdragmc.entitystudio.runtime.curve.RuntimeFloatCurve;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.EditorHost;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The Details row of a curve held in place</b> — Unreal's {@code FCurveStructCustomization}
 * ({@code DetailCustomizations/Private/CurveStructCustomization.cpp}) for a {@link RuntimeFloatCurve}: the curve's editor
 * ({@link InlineCurveEditor}, 150 high), then "External Curve" — the asset picker with "Convert to Internal Curve" beside it —
 * and "Create External Curve".
 *
 * <p>With an asset named and found, the editor shows the asset's curve, faded and taking no edit; double-clicking it opens the
 * asset's editor. Without one it edits the drawn curve, and double-clicking it opens a bigger editor over the same curve in a
 * window of its own — one per row. Converting copies the asset's keys over the drawn ones and clears the name; creating saves
 * the drawn keys as a new asset and names it — keys only, as Unreal's {@code CopyCurveData}: neither the default value nor the
 * extrapolation goes either way.
 *
 * <p>Laid out below the name, the whole row wide, rather than in the value column beside it as in Unreal: a fixed-size plot in
 * this panel's value slot overflows it (see {@code BlendCurveConfigurator}).
 */
public class RuntimeFloatCurveConfigurator extends Configurator implements StepwiseEdits {

    /** Unreal's {@code DEFAULT_WINDOW_SIZE}. */
    private static final float WINDOW_WIDTH = 800;
    private static final float WINDOW_HEIGHT = 500;

    /** One gesture of this row's curve editors: its changes are one undo step. */
    private record EditStep(RuntimeFloatCurveConfigurator row, int gesture) {
    }

    /** Counts the gestures of the row's editors — the drawn one and its pop-out. */
    private int gesture;

    private final Supplier<RuntimeFloatCurve> getter;
    private final Consumer<RuntimeFloatCurve> setter;
    private final String displayName;
    public final InlineCurveEditor curveEditor;
    public final Button convertButton = new Button();
    public final Button createButton = new Button();
    @Nullable
    private Dialog popOut;

    public RuntimeFloatCurveConfigurator(String name, Supplier<RuntimeFloatCurve> getter,
                                         Consumer<RuntimeFloatCurve> setter) {
        super(name);
        this.getter = getter;
        this.setter = setter;
        this.displayName = Component.translatable(name).getString();

        // Unreal's ViewMinInput / ViewMaxInput 0 → 5, HideUI false, desired 300 × 150, min width 200
        curveEditor = new InlineCurveEditor(owner(), 0.0f, 5.0f, false, null, null);
        curveEditor.setId("es_runtime_curve_editor");
        curveEditor.layout(layout -> layout.widthPercent(100).height(150).minWidth(200));
        curveEditor.addEventListener(UIEvents.DOUBLE_CLICK, this::onCurvePreviewDoubleClick);
        addChild(curveEditor);

        Configurator external = InspectorFields.assetRef("es.curve.external_curve", ESAssetKinds.CURVE,
                () -> held() == null ? "" : held().externalCurve.ref(), this::setExternalCurve);
        convertButton.setId("es_runtime_curve_convert");
        convertButton.noText().buttonStyle(style -> {
            style.baseTexture(Icons.REMOVE);
            style.hoverTexture(Icons.REMOVE.copy().setColor(ColorPattern.LIGHT_GRAY.color));
            style.pressedTexture(Icons.REMOVE.copy().setColor(ColorPattern.LIGHT_GRAY.color));
        });
        convertButton.layout(layout -> layout.width(12).height(12));
        convertButton.style(style -> style.tooltips(Component.translatable("es.curve.convert_to_internal")));
        convertButton.setOnClick(e -> convertToInternal());
        external.inlineContainer.addChild(convertButton);
        addChild(external);

        createButton.setId("es_runtime_curve_create");
        createButton.setText("es.curve.create_external");
        createButton.style(style -> style.tooltips(Component.translatable("es.curve.create_external.tips")));
        createButton.setOnClick(e -> createExternalCurve());
        UIElement createRow = new UIElement();
        createRow.layout(layout -> layout.widthPercent(100).paddingLeft(4));
        createRow.addChild(createButton);
        addChild(createRow);

        addEventListener(UIEvents.TICK, e -> {
            // Unreal's IsConvertButtonEnabled / IsCreateButtonEnabled
            convertButton.setActive(externalAsset() != null && isActiveInHierarchy());
            createButton.setActive(held() != null && externalName().isEmpty() && isActiveInHierarchy());
        });
        addEventListener(UIEvents.REMOVED, e -> destroyPopOutWindow());
    }

    @Nullable
    private RuntimeFloatCurve held() {
        return getter.get();
    }

    private String externalName() {
        RuntimeFloatCurve held = held();
        return held == null ? "" : held.externalCurve.ref();
    }

    /** The asset named, from the editor's library, or null — none named, or not found (Unreal's null object pointer). */
    @Nullable
    private CurveFloat externalAsset() {
        String ref = externalName();
        return ref.isEmpty() ? null : AssetLookup.findByRef(CurveResource.INSTANCE, ref);
    }

    /** Unreal's {@code SetCurveOwner} choice: the asset, read-only, when named and found; else the drawn curve. */
    private InlineCurveEditor.Owner owner() {
        return new InlineCurveEditor.Owner() {
            @Nullable
            @Override
            public RichCurve curve() {
                RuntimeFloatCurve held = held();
                if (held == null) {
                    return null;
                }
                CurveFloat asset = externalAsset();
                return asset != null ? asset.floatCurve : held.editorCurveData;
            }

            @Override
            public String curveName() {
                // Unreal names the drawn curve after the property, an asset's after the asset
                return externalAsset() != null ? AssetLookup.displayName(externalName()) : displayName;
            }

            @Override
            public boolean canEdit() {
                return held() != null && externalAsset() == null && isActiveInHierarchy();
            }

            @Override
            public void curveChanged() {
                written();
            }

            @Override
            public void gestureStarted() {
                gesture++;
            }
        };
    }

    /** Each press, key, menu entry or value typed in the curve is its own step, as each is a transaction in Unreal. */
    @Override
    public Object editStep() {
        return new EditStep(this, gesture);
    }

    /** Unreal's {@code OnCurveChanged} → {@code NotifyPostChange}: the value written back and the change heard. */
    private void written() {
        RuntimeFloatCurve held = held();
        if (held != null) {
            setter.accept(held);
        }
        notifyChanges();
    }

    private void setExternalCurve(String ref) {
        RuntimeFloatCurve held = held();
        if (held == null) {
            return;
        }
        held.externalCurve = AssetRef.of(ref);
        written();
    }

    /**
     * Unreal's {@code OnConvertButtonClicked}: the drawn keys replaced by copies of the asset's (its default value and
     * extrapolation not copied, the drawn curve's kept), the name cleared.
     */
    public void convertToInternal() {
        RuntimeFloatCurve held = held();
        CurveFloat asset = externalAsset();
        if (held == null || asset == null) {
            return;
        }
        held.editorCurveData.reset();
        copyCurveData(asset.floatCurve, held.editorCurveData);
        held.externalCurve = AssetRef.EMPTY;
        written();
    }

    /** Unreal's {@code CopyCurveData}: each key added at its time, then made the same as the source's. */
    static void copyCurveData(RichCurve source, RichCurve destination) {
        for (RichCurveKey key : source.keys()) {
            destination.addKey(key.time, key.value).set(key);
        }
    }

    /**
     * Unreal's {@code OnCreateButtonClicked}: where to put it asked ("Choose Location for External Curve Asset", the curve
     * library's folder and "{property}_ExternalCurve" to begin with, a name already taken refused), a new asset made of the
     * drawn keys saved there, the pages listing the folder told, and the asset named; the drawn keys stay.
     */
    public void createExternalCurve() {
        Editor editor = editor();
        RuntimeFloatCurve held = held();
        if (editor == null || held == null || !externalName().isEmpty()) {
            return;
        }
        String suffix = CurveResource.INSTANCE.getFileExtension();
        FileResourceProvider<CurveFloat> library = ResourceFolders.library(CurveResource.INSTANCE);
        File first = new File(library != null ? library.resourceLocation : ResourceFolders.root(),
                displayName.replace(' ', '_') + "_ExternalCurve");
        Dialog.showFileDialog("es.curve.create_external.title", LDLib2.getAssetsDir(), false, first,
                Dialog.suffixFilter(suffix), picked -> {
                    if (picked == null || picked.isDirectory()) {
                        return;
                    }
                    File file = picked.getName().endsWith(suffix) ? picked
                            : new File(picked.getParentFile(), picked.getName() + suffix);
                    if (file.exists()) {
                        Dialog.showNotification("es.curve.create_external.title", "es.curve.create_external.taken",
                                null).show(editor);
                        return;
                    }
                    var listed = ResourceFolders.find(CurveResource.INSTANCE, file.getParentFile());
                    if (listed != null) {
                        writeExternalCurve(editor, listed, file, held);
                        return;
                    }
                    // a folder no page lists: only a listed one's curves can be named, so the folder is listed or nothing
                    // is made — asked first, as a new state tree node is
                    Dialog.showCheckBox("es.curve.create_external.title", "es.curve.create_external.list_folder", list -> {
                        if (list) {
                            writeExternalCurve(editor, ResourceFolders.at(CurveResource.INSTANCE, file.getParentFile()),
                                    file, held);
                        }
                    }).show(editor);
                }).show(editor);
    }

    /** The drawn keys saved as a new asset at {@code file}, the pages listing its folder told, and the asset named. */
    private void writeExternalCurve(Editor editor, FileResourceProvider<CurveFloat> provider, File file,
                                    RuntimeFloatCurve held) {
        CurveFloat asset = new CurveFloat();
        copyCurveData(held.editorCurveData, asset.floatCurve);
        IResourcePath path = new FilePath(file);
        if (!provider.addResource(path, asset)) {
            Dialog.showNotification("es.curve.create_external.title", "es.curve.create_external.write_error", null)
                    .show(editor);
            return;
        }
        ResourcePages.refresh(editor, CurveResource.INSTANCE, provider);
        AssetLookup.invalidate();
        setExternalCurve(path.getPathWithType());
    }

    /**
     * Unreal's {@code OnCurvePreviewDoubleClick}: an asset's editor opened, or — a drawn curve — its pop-out window (re)opened
     * near the mouse: "{property} - Internal Curve Editor", 800 × 500, the same curve.
     */
    private void onCurvePreviewDoubleClick(UIEvent event) {
        // the Fit buttons and the key fields take a double-click as two presses, as Unreal's SButton does
        // (SButton.cpp:391-401)
        if (event.button != 0 || curveEditor.isOverlayEvent(event)) {
            return;
        }
        event.stopPropagation();
        if (externalAsset() != null) {
            openAssetEditor();
            return;
        }
        destroyPopOutWindow();
        var mui = getModularUI();
        if (mui == null) {
            return;
        }
        InlineCurveEditor bigger = new InlineCurveEditor(owner(), 0.0f, 5.0f, false, null, null);
        bigger.setId("es_runtime_curve_popout_editor");
        bigger.layout(layout -> layout.widthPercent(100).flex(1));
        Dialog dialog = new Dialog();
        dialog.setId("es_runtime_curve_popout");
        dialog.setTitle(Component.translatable("es.curve.internal_window", displayName).getString());
        Button close = new Button();
        close.noText().buttonStyle(style -> style.baseTexture(Icons.WINDOW_CLOSE));
        close.layout(layout -> layout.width(10).height(10));
        close.setOnClick(e -> dialog.close());
        dialog.titleBar.addChild(close);
        dialog.setAutoClose(false);
        dialog.allowInteraction();
        dialog.windowMode(event.x, event.y, WINDOW_WIDTH, WINDOW_HEIGHT);
        dialog.setClickOutsideClose(false);
        dialog.addContent(bigger);
        dialog.show(mui);
        popOut = dialog;
    }

    /** The editor this row is shown in — the nearest host up the tree — or null. */
    @Nullable
    private Editor editor() {
        for (UIElement element = getParent(); element != null; element = element.getParent()) {
            if (element instanceof EditorHost host) {
                return host.getHostedEditor();
            }
        }
        return null;
    }

    /** Unreal's {@code DestroyPopOutWindow}. */
    private void destroyPopOutWindow() {
        if (popOut != null) {
            popOut.close();
            popOut = null;
        }
    }

    /** Unreal's {@code OpenEditorForAsset}: the asset opened in its editor, as double-clicking it in the Resources panel does. */
    private void openAssetEditor() {
        Editor editor = editor();
        String ref = externalName();
        if (editor == null || ref.isEmpty()) {
            return;
        }
        for (var entry : CurveResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (ref.equals(entry.path().getPathWithType())) {
                var container = CurveResource.INSTANCE.createResourceProviderContainer(entry.provider());
                container.setEditor(editor);
                container.editResource(entry.path());
                return;
            }
        }
    }
}
