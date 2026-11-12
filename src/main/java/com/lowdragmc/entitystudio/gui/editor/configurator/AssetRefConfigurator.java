package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphResourceProviderContainer;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * A configurator for references to library assets (mesh, material, graph, …): shows the
 * referenced asset's name plus a preview square, click opens the resource type's selector
 * dialog, and tiles dragged from the matching resource panel drop straight onto it. A folder button
 * beside it shows the referenced file in the Assets tab.
 *
 * <p>The stored value is a serialized {@link com.lowdragmc.lowdraglib2.editor.resource.IResourcePath}
 * ({@code "type(path)"}) — provider-backed identity, duplicate-name safe, resolved in O(1)
 * via {@code AssetLookup.findByRef}. Legacy display-name values still resolve through the
 * same entry point (name-scan fallback) and display as-is.
 *
 * @param <T> the asset value type of the backing {@link Resource}
 */
public class AssetRefConfigurator<T> extends ValueConfigurator<String> {
    private final Resource<T> assetResource;
    private final Class<T> assetClass;
    /** Shows the referenced file in the Assets tab — see {@link #showInAssets}. */
    private final Button locate;
    /** The value {@link #locate} was last shown or hidden for. */
    @Nullable
    private String locatedFor;

    public AssetRefConfigurator(
            String name,
            Supplier<String> supplier,
            Consumer<String> onUpdate,
            Resource<T> assetResource,
            Class<T> assetClass,
            Function<String, IGuiTexture> previewOf) {
        // polled: a node's option draws this row twice, on the node and in the Inspector, and a pick
        // in one has to show in the other
        super(name, supplier, value -> onUpdate.accept(value == null ? "" : value), "", true);
        this.assetResource = assetResource;
        this.assetClass = assetClass;
        if (value == null) {
            value = "";
        }

        // IGuiTextureConfigurator styling discipline: defaults live in the DEFAULT pipeline
        // state (overridable by LSS via the shared class), inline writes are restored after —
        // nothing is hard-wired against theming
        inlineContainer.layout(layout -> {
            layout.setPipelineState(StyleOrigin.DEFAULT);
            layout.flexDirection(FlexDirection.ROW);
            layout.gapAll(2);
            layout.setPipelineState(StyleOrigin.INLINE);
        });
        var preview = new UIElement();
        preview.layout(layout -> {
                    layout.setPipelineState(StyleOrigin.DEFAULT);
                    layout.flex(1);
                    layout.height(14);
                    layout.paddingAll(2);
                    layout.flexDirection(FlexDirection.ROW);
                    layout.gapAll(2);
                    layout.setPipelineState(StyleOrigin.INLINE);
                })
                .style(style -> {
                    style.setPipelineState(StyleOrigin.DEFAULT);
                    style.backgroundTexture(Sprites.RECT_RD_SOLID);
                    style.setPipelineState(StyleOrigin.IMPORTANT);
                    style.overlayTexture(DynamicTexture.of(
                            () -> preview.isSelfOrChildHover() ? Sprites.RECT_RD_T_SOLID : IGuiTexture.EMPTY));
                    style.setPipelineState(StyleOrigin.INLINE);
                })
                .addClass("configurator_preview_bg");

        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(() -> shown(getValue())));
        // Asset names are arbitrarily long (imported clip names routinely are) while the row is
        // fixed width, and a Label draws its text at natural width outside its own rect by default
        // — which is how the name ended up painted over the neighbouring widgets. Clip to the row
        // and roll the text on hover so a long name is still readable (same combination the Source
        // Model drawer tiles use).
        label.setOverflowVisible(false);
        label.textStyle(textStyle -> {
            textStyle.setPipelineState(StyleOrigin.DEFAULT);
            textStyle.textWrap(TextWrap.HOVER_ROLL);
            textStyle.setPipelineState(StyleOrigin.INLINE);
        });
        label.layout(layout -> {
            layout.setPipelineState(StyleOrigin.DEFAULT);
            layout.heightPercent(100);
            layout.flex(1);
            // flex-basis of a text child is its content width; without this the label refuses to
            // shrink below the name's natural width and pushes the preview square out of the row
            layout.minWidth(0);
            layout.setPipelineState(StyleOrigin.INLINE);
        });
        preview.addChild(label);
        preview.addChild(new UIElement()
                .layout(layout -> {
                    layout.setPipelineState(StyleOrigin.DEFAULT);
                    layout.heightPercent(100);
                    layout.setAspectRatio(1f);
                    layout.setPipelineState(StyleOrigin.INLINE);
                })
                .style(style -> style.backgroundTexture(DynamicTexture.of(() -> previewOf.apply(getValue())))));
        // the left button only: the right one is the row's menu (copy, paste, none)
        preview.addEventListener(UIEvents.MOUSE_DOWN, event -> {
            // ⚠️ not in a read-only panel (an inactive one, as the debugger's Details are), nor a read-only row
            // (readOnly): the dialog's pick writes the reference — the way LDLib2's own pickers refuse there
            if (event.button == 0 && preview.isActiveInHierarchy()) {
                showSelectorDialog(event);
            }
        });
        // repeated once per reference row, so a test picks one with query("#es_asset_pick").nth(i)
        preview.setId("es_asset_pick");

        // Unreal's "Browse to Asset", with the Assets tab's own icon. Only for a file the tab can reach — not an
        // id registered in Java, nor a resource inside a mod's jar
        locate = new Button();
        locate.noText().buttonStyle(style -> {
            style.baseTexture(Icons.FOLDER);
            style.hoverTexture(Icons.FOLDER.copy().setColor(ColorPattern.LIGHT_GRAY.color));
            style.pressedTexture(Icons.FOLDER.copy().setColor(ColorPattern.LIGHT_GRAY.color));
        });
        locate.layout(layout -> {
            layout.setPipelineState(StyleOrigin.DEFAULT);
            layout.width(14);
            layout.height(14);
            layout.setPipelineState(StyleOrigin.INLINE);
        });
        locate.style(style -> style.tooltips(Component.translatable("es.asset_ref.show_in_assets")));
        locate.setOnClick(e -> showInAssets());
        locate.setId("es_asset_locate");
        locate.setDisplay(false);
        inlineContainer.addChildren(preview, locate);

        // besides raw asset values: graph panels drag a DraggingGraph, Source Model drawer
        // tiles drag a DraggedAsset (fresh copy + its cache path)
        setCanDropPredicate(object -> assetClass.isInstance(object)
                || (object instanceof GraphResourceProviderContainer.DraggingGraph dragging
                        && dragging.graphResource() == assetResource)
                || (object instanceof com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset dragged
                        && assetClass.isInstance(dragged.value())));
        // the reference itself is what is copied; pasting one is ValueConfigurator's, for the String it is
        setCopiable(ref -> ref == null ? "" : ref);
        addMenuContributor((clicked, menu) -> {
            String ref = getValue();
            if (clicked == this && ref != null && !ref.isEmpty() && isActiveInHierarchy()) {
                menu.leaf(Icons.REMOVE, Component.translatable("es.asset_ref.none"), () -> updateValueActively(""));
            }
        });
    }

    @Override
    public void screenTick() {
        super.screenTick();
        // asked again only when the value moves: a file-system check per row per tick is not free
        if (!Objects.equals(locatedFor, getValue())) {
            locatedFor = getValue();
            locate.setDisplay(reachableFile() != null);
        }
    }

    /**
     * Read only — a reference in an asset that cannot be written: nothing picked onto it, while what only goes to the asset
     * still does — Show in Assets, and a subclass's own such buttons ({@link #onlyOpens}).
     */
    public void readOnly() {
        for (UIElement child : inlineContainer.getChildren()) {
            child.setActive(child == locate || onlyOpens(child));
        }
    }

    /** Whether an inline element a subclass added only goes to the asset, and so still works read only. */
    protected boolean onlyOpens(UIElement child) {
        return false;
    }

    /** The Assets tab opened at the referenced file, with the file selected. */
    private void showInAssets() {
        File file = reachableFile();
        Editor editor = owningEditor();
        if (file == null || editor == null) {
            return;
        }
        editor.resourceView.tabView.selectTab(editor.resourceView.getAssetBrowserTab());
        editor.resourceView.getAssetBrowser().revealFile(file);
    }

    /** The file the value names, when it exists and the Assets tab of this row's editor can show it. */
    @Nullable
    private File reachableFile() {
        String ref = getValue();
        Editor editor = owningEditor();
        if (ref == null || ref.isEmpty() || editor == null || editor.resourceView == null) {
            return null;
        }
        if (!(IResourcePath.parse(ref) instanceof FilePath path) || !path.file.isFile()) {
            return null;
        }
        // normalized only to ask whether it is inside: the browser compares by path, and the file as the reference
        // resolves is spelled from the game directory, as its root is
        Path root = editor.resourceView
                .getAssetBrowser()
                .getRoot()
                .toPath()
                .toAbsolutePath()
                .normalize();
        return path.file.toPath().toAbsolutePath().normalize().startsWith(root) ? path.file : null;
    }

    /** Found through the view the row is in, which a floated view still knows; null in a plain dialog. */
    @Nullable
    private Editor owningEditor() {
        for (UIElement element = getParent(); element != null; element = element.getParent()) {
            if (element instanceof View view) {
                return view.getEditor();
            }
        }
        return null;
    }

    /**
     * A pasted reference is taken only when it is one of this kind's — an entry of this library, an id {@link #builtIns}
     * names, or none. Copy hands over any row's text as a String, and a tag or a material pasted here would otherwise
     * be saved as a reference nothing resolves.
     */
    @Override
    protected void onPaste(String pasted) {
        if (pasted != null && accepts(pasted)) {
            super.onPaste(pasted);
        }
    }

    private boolean accepts(String ref) {
        if (ref.isEmpty()) {
            return true;
        }
        IResourcePath path = IResourcePath.parse(ref);
        if (path != null) {
            for (var entry : assetResource.getResourceInstance().listAllResourceEntries()) {
                if (entry.path().equals(path)) {
                    return true;
                }
            }
            return false;
        }
        ResourceLocation id = ResourceLocation.tryParse(ref);
        return id != null && builtIns().contains(id);
    }

    /** The ids registered in Java this row also takes, beside the library's entries — none, unless a kind has some. */
    protected List<ResourceLocation> builtIns() {
        return List.of();
    }

    /**
     * Opens the library's selector.
     *
     * <p>Protected so a kind whose values do not all come from the library can offer the others
     * first — see {@code BlueprintRefConfigurator}, where a blueprint may also be one the engine or
     * a mod registered in Java and which therefore has no file to browse to.
     */
    /** What the row says for {@code ref}: the asset's name, or a dash for none. */
    protected Component shown(String ref) {
        String display = com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup.displayName(ref);
        return Component.literal(display.isEmpty() ? "—" : display);
    }

    protected void showSelectorDialog(UIEvent event) {
        showLibraryDialog(event);
    }

    private void showLibraryDialog(UIEvent event) {
        String previous = getValue();
        Dialog dialog = assetResource
                .getResourceInstance()
                .createSelectorDialog(
                        event.x,
                        event.y,
                        selectedValue -> {
                            String ref = refOf(selectedValue);
                            if (ref != null) {
                                updateValueActively(ref);
                            }
                        },
                        () -> updateValueActively(previous));
        // Unity's object picker opens on None; here it is a button before Confirm and Cancel
        Button none = new Button();
        none.setText("es.asset_ref.none");
        none.setOnClick(e -> {
            updateValueActively("");
            dialog.close();
        });
        none.setId("es_asset_none");
        dialog.buttonContainer.addChildAt(none, 0);
        dialog.show(getModularUI());
    }

    /**
     * ⚠️⚠️ <b>A drop this row took is a drop nothing behind it should also act on.</b> LDLib2's
     * {@code ValueConfigurator} lets the event keep bubbling, which was harmless while these rows
     * only ever sat in a panel — and stopped being so the moment a node could have an asset PORT:
     * dropping a clip on a Sequence Player's pinned Clip pin set the pin <i>and</i> left a stray
     * Sequence Player behind, because the canvas underneath handled the same gesture.
     */
    @Override
    protected void onDragPerform(UIEvent event) {
        boolean mine = event.dragHandler.draggingObject != null
                && canDropObject(event.dragHandler.draggingObject)
                && event.dragHandler.dragSource != this;
        super.onDragPerform(event);
        if (mine) {
            event.stopPropagation();
        }
    }

    /**
     * The library <b>and</b> a list of ids registered in Java, as one small menu — or just the
     * library dialog when nothing is registered, so the row behaves exactly as before where it has
     * nothing extra to say.
     *
     * <p>For a kind whose values do not all come from files: {@code BlueprintRefConfigurator} and
     * {@code UIRefConfigurator}. A registered id has no file and no library value to map back to a
     * path, so it is a second source of choices for the field rather than a library entry.
     */
    protected final void showLibraryOrBuiltIns(
            UIEvent event, List<ResourceLocation> builtIns, IGuiTexture icon, Component browse, Component builtIn) {
        if (builtIns.isEmpty()) {
            showLibraryDialog(event);
            return;
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.leaf(icon, browse, () -> showLibraryDialog(event));
        menu.crossLine();
        menu.branch(builtIn, branch -> {
            for (ResourceLocation id : builtIns) {
                String ref = id.toString();
                // literal, not a lang key: the id belongs to whoever registered it
                branch.leaf(IGuiTexture.EMPTY, Component.literal(ref), () -> updateValueActively(ref));
            }
        });
        var mui = getModularUI();
        if (mui == null) {
            return;
        }
        var offset = mui.ui.rootElement.worldToLocalLayoutOffset(new Vector2f(event.x, event.y));
        var contextMenu = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle);
        contextMenu.addClass("__node-graph-view_context-menu__");
        Style.importantPipeline(contextMenu.getLayout(), l -> l.left(offset.x).top(offset.y));
        mui.ui.rootElement.addChild(contextMenu);
    }

    @Override
    protected void onDropObject(@Nullable Object object) {
        if (object instanceof GraphResourceProviderContainer.DraggingGraph dragging) {
            if (dragging.graphResource() == assetResource) {
                updateValueActively(dragging.path().getPathWithType());
            }
            return;
        }
        if (object instanceof com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset dragged) {
            if (assetClass.isInstance(dragged.value())) {
                updateValueActively(dragged.path().getPathWithType());
            }
            return;
        }
        if (canDropObject(object)) {
            String ref = refOf(assetClass.cast(object));
            if (ref != null) {
                updateValueActively(ref);
            }
        }
    }

    /**
     * Resolves an asset value back to its provider path — the stored reference form — or null when nothing
     * knows where it came from, in which case the field keeps what it had: a drop that cannot be referenced
     * used to clear it.
     */
    @Nullable
    private String refOf(@Nullable T assetValue) {
        if (assetValue == null) return "";
        ResourceInstance<T> instance = assetResource.getResourceInstance();
        var path = instance.findResourcePath(assetValue);
        if (path == null) {
            EntityStudio.LOGGER.warn(
                    "Asset value has no library entry in '{}' — reference left as it was", assetResource.getName());
            return null;
        }
        return path.getPathWithType();
    }
}
