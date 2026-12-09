package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinPath;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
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
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphResourceProviderContainer;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.io.File;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A reference to a library asset (mesh, material, graph, …): the asset's name and a preview square; a click opens the
 * resource type's selector, tiles dragged from the matching resource panel drop onto it, and a folder button shows the
 * file in the Assets tab.
 *
 * <p>The stored value is a serialized {@link com.lowdragmc.lowdraglib2.editor.resource.IResourcePath}
 * ({@code "type(path)"}), safe against duplicate names and resolved through {@code AssetLookup.findByRef}. A name (a
 * built-in's, such as {@code es_player}) resolves there by scanning names and is shown as-is.
 *
 * @param <T> the asset value type of the backing {@link Resource}
 */
public class AssetRefConfigurator<T> extends ValueConfigurator<String> implements ReadOnlyRows.Row {
    private final Resource<T> assetResource;
    private final Class<T> assetClass;
    /** Shows the referenced file in the Assets tab — see {@link #showInAssets}. */
    private final Button locate;
    /** The value {@link #locate} was last shown or hidden for. */
    @Nullable
    private String locatedFor;
    /** See {@link #setNames}. */
    private Function<String, @Nullable String> names = ref -> null;
    /** What the row says ({@link #shown}); refreshed by its tick, which an inactive (read-only) row does not get. */
    private final Label label;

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

        // as IGuiTextureConfigurator styles: defaults in the DEFAULT pipeline state (overridable by LSS via the
        // shared class), then back to INLINE, so nothing is hard-wired against theming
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

        label = new Label();
        label.bindDataSource(SupplierDataSource.of(() -> labelFor(getValue())));
        // a Label draws its text at natural width, outside its own rect, by default: a long asset name painted over
        // the neighbouring widgets. Clipped, and rolled on hover so it is still readable (as the Source Model drawer
        // tiles do)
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
            // not in a read-only panel (an inactive one, as the debugger's Details are), nor a read-only row
            // (readOnly): the dialog's pick writes the reference. LDLib2's own pickers refuse there too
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
                || (object instanceof DraggedAsset dragged && takes(dragged)));
        // the reference itself is what is copied; pasting one is ValueConfigurator's, for the String it is
        setCopiable(ref -> ref == null ? "" : ref);
        addMenuContributor((clicked, menu) -> {
            String ref = getValue();
            // the picker's own test: a read-only row (readOnly) is active itself, only its picker is not
            if (clicked == this && ref != null && !ref.isEmpty() && preview.isActiveInHierarchy()) {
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
    @Override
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
        if (!(IResourcePath.parse(ref) instanceof FilePath path) || !AssetFiles.isFile(path.file)) {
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
     * A pasted reference is taken only when it is one of this kind's: an entry's path, a built-in's id, or none. Copy
     * hands over any row's text as a String, and a tag pasted here would otherwise be saved as a reference nothing
     * resolves.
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
        for (var entry : assetResource.getResourceInstance().listAllResourceEntries()) {
            // a bare name only for a built-in: a file's display name may be shared by several files
            if (path != null
                    ? entry.path().equals(path)
                    : entry.provider() instanceof BuiltinResourceProvider<?> && ref.equals(entry.getResourceName())) {
                return true;
            }
        }
        return false;
    }

    /** Frames between looks at a reference that has not changed: enough to see the asset come back or go. */
    private static final int RECHECK_FRAMES = 40;

    /** The value {@link #missing} was worked out for. */
    @Nullable
    private String checkedRef;

    private boolean missing;
    private int framesSinceCheck;

    /** {@link #shown}, in red while the reference finds nothing — the asset renamed, moved or deleted. */
    private Component labelFor(String ref) {
        Component text = shown(ref);
        return isMissing(ref) ? text.copy().withStyle(ChatFormatting.RED) : text;
    }

    /**
     * Whether {@code ref} names something that is not there: looked up when the value changes and every
     * {@link #RECHECK_FRAMES} after, not every frame the label is drawn; said in the log once per reference.
     * Nothing is rewritten — a reference left behind by a rename stays what it was until somebody picks again.
     */
    private boolean isMissing(@Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return false;
        }
        if (!ref.equals(checkedRef) || ++framesSinceCheck >= RECHECK_FRAMES) {
            checkedRef = ref;
            framesSinceCheck = 0;
            missing = !AssetLookup.resolves(assetResource, ref);
            if (missing) {
                WarnOnce.warn(
                        "missing-asset-ref:" + assetResource.getName() + "/" + ref,
                        "asset reference '{}' ({}) finds nothing - renamed, moved or deleted? It shows in red where "
                                + "it is set",
                        ref,
                        assetResource.getName());
            }
        }
        return missing;
    }

    /** What the row says for {@code ref}: the asset's name, or a dash for none. */
    protected Component shown(String ref) {
        return Component.literal(nameOf(ref, names.apply(ref), assetResource));
    }

    /**
     * What a row of {@code resource} says for {@code ref}: {@code named} when its picker names it (a registered entry),
     * else the file's name, or a dash for none.
     */
    public static String nameOf(String ref, @Nullable String named, Resource<?> resource) {
        if (named != null) {
            return named;
        }
        String display = AssetLookup.displayName(ref);
        // a file is <name>.<resource>.nbt. AssetLookup drops the resource's part for the es_ ones; a move graph's is
        // move_graph, and the row said my_hop.move_graph where the panel says my_hop
        String type = "." + resource.getName();
        if (display.length() > type.length() && display.endsWith(type)) {
            display = display.substring(0, display.length() - type.length());
        }
        return display.isEmpty() ? "—" : display;
    }

    /**
     * Shows a reference {@code names} answers for by that name rather than by the name its text spells: a registered
     * entry's, in the player's language. Asked every frame.
     */
    public AssetRefConfigurator<T> setNames(Function<String, @Nullable String> names) {
        this.names = names;
        // said now: the label was first written before there were names, and a read-only row's never ticks again,
        // so a registered entry written by its bare id (Default Controls' es_move) kept showing the id
        label.setText(labelFor(getValue()));
        return this;
    }

    protected void showSelectorDialog(UIEvent event) {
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
     * A drop this row took must not also be acted on by anything behind it. LDLib2's {@code ValueConfigurator} lets
     * the event keep bubbling, which became a bug once a node could have an asset pin: dropping a clip on a Sequence
     * Player's Clip pin set the pin and also left a stray Sequence Player, made by the canvas underneath.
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

    @Override
    protected void onDropObject(@Nullable Object object) {
        if (object instanceof GraphResourceProviderContainer.DraggingGraph dragging) {
            if (dragging.graphResource() == assetResource) {
                updateValueActively(dragging.path().getPathWithType());
            }
            return;
        }
        if (object instanceof DraggedAsset dragged) {
            if (takes(dragged)) {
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
     * A value of this row's class, and for a built-in, this kind's own entry: every registered folder spells its
     * entries alike, so a Java rig must not land on a blueprint row.
     */
    private boolean takes(DraggedAsset dragged) {
        return assetClass.isInstance(dragged.value())
                && (!(dragged.path() instanceof BuiltinPath)
                        || AssetLookup.holdsBuiltin(assetResource, dragged.path(), dragged.value()));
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
