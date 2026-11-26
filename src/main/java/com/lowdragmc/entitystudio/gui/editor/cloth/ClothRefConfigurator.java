package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClothResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A skinned renderer's Cloth row (doc 72 §5): its picker lists only the cloths made for the renderer's mesh — one made
 * for another mesh would be left off when the body is drawn — and offers to make one for it, the new cloth dialog filled
 * in with the mesh, then opens what it made.
 */
public class ClothRefConfigurator extends AssetRefConfigurator<ClothAsset> {

    private final Supplier<String> meshRef;

    public ClothRefConfigurator(
            String name, Supplier<String> meshRef, Supplier<String> getter, Consumer<String> setter) {
        super(name, getter, setter, ClothResource.INSTANCE, ClothAsset.class, ref -> ClothResource.INSTANCE.getIcon());
        this.meshRef = meshRef;
    }

    /** The library's cloths made for {@code meshRef}, by reference — what the picker lists. */
    public static List<ResourceInstance.ResourceEntry<ClothAsset>> madeFor(String meshRef) {
        List<ResourceInstance.ResourceEntry<ClothAsset>> found = new ArrayList<>();
        if (meshRef == null || meshRef.isEmpty()) {
            return found;
        }
        for (var entry : ClothResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            ClothAsset cloth = entry.getResource();
            if (cloth != null && ClothParts.sameMesh(cloth.mesh, meshRef)) {
                found.add(entry);
            }
        }
        return found;
    }

    /**
     * A cloth dragged in is taken by the test the picker lists by: one made for another mesh is left off when the body
     * is drawn, so it is not dropped here either.
     */
    @Override
    protected boolean canDropObject(@Nullable Object object) {
        if (!super.canDropObject(object)) {
            return false;
        }
        ClothAsset cloth = object instanceof DraggedAsset dragged && dragged.value() instanceof ClothAsset value
                ? value
                : object instanceof ClothAsset value ? value : null;
        return cloth != null && ClothParts.sameMesh(cloth.mesh, meshRef.get());
    }

    @Override
    protected void onDropObject(@Nullable Object object) {
        if (canDropObject(object)) {
            super.onDropObject(object);
        }
    }

    @Override
    protected void showSelectorDialog(UIEvent event) {
        String mesh = meshRef.get();
        Dialog dialog = new Dialog().windowMode(event.x, event.y).setTitle("es.cloth.picker.title");
        dialog.setId("es_cloth_picker");
        UIElement content = new UIElement();
        content.layout(l -> l.widthPercent(100).flex(1).gapAll(2));
        Label about = new Label();
        about.setText(
                mesh.isEmpty()
                        ? Component.translatable("es.cloth.picker.no_mesh")
                        : Component.translatable("es.cloth.picker.for_mesh", AssetLookup.displayName(mesh)));
        about.textStyle(style -> style.adaptiveWidth(false)
                .adaptiveHeight(true)
                .textWrap(TextWrap.WRAP)
                .textColor(ColorPattern.LIGHT_GRAY.color));
        about.layout(l -> l.widthPercent(100));
        content.addChild(about);
        ScrollerView list = new ScrollerView();
        list.layout(l -> l.widthPercent(100).flex(1).minHeight(40));
        List<ResourceInstance.ResourceEntry<ClothAsset>> cloths = madeFor(mesh);
        for (var entry : cloths) {
            Button pick = new Button();
            pick.setText(Component.literal(entry.getResourceName())
                    .append(Component.literal("  " + entry.provider().getName()).withColor(ColorPattern.GRAY.color)));
            pick.textStyle(style -> style.textAlignHorizontal(Horizontal.LEFT)
                    .adaptiveWidth(false)
                    .textWrap(TextWrap.HOVER_ROLL));
            // a long name clipped by its words, not by the button, whose face the clip would cut too
            pick.text.setOverflowVisible(false);
            pick.text.layout(l -> {
                l.flex(1);
                l.minWidth(0);
            });
            pick.addPreIcon(ClothResource.INSTANCE.getIcon());
            pick.layout(l -> l.widthPercent(100).height(14));
            pick.setOnClick(e -> {
                updateValueActively(entry.path().getPathWithType());
                dialog.close();
            });
            pick.addClass("es-cloth-picker-entry");
            list.addScrollViewChild(pick);
        }
        if (cloths.isEmpty()) {
            Label none = new Label();
            none.setText("es.cloth.picker.none");
            none.textStyle(
                    style -> style.adaptiveWidth(false).adaptiveHeight(true).textWrap(TextWrap.WRAP));
            none.layout(l -> l.widthPercent(100));
            list.addScrollViewChild(none);
        }
        content.addChild(list);
        dialog.addContent(content);

        Button create = new Button();
        create.setText("es.cloth.picker.create").setId("es_cloth_picker_create");
        create.style(style -> style.tooltips(Component.translatable("es.cloth.picker.create.tips")));
        create.setActive(!mesh.isEmpty());
        create.setOnClick(e -> {
            Editor editor = owningEditor();
            ClothContainer library = editor == null ? null : ClothContainer.library(editor);
            if (library == null) {
                return;
            }
            dialog.close();
            NewClothDialog.show(this, library, mesh, path -> {
                updateValueActively(path.getPathWithType());
                library.openForEdit(path);
            });
        });
        Button none = new Button();
        none.setText("es.asset_ref.none").setId("es_asset_none");
        none.setOnClick(e -> {
            updateValueActively("");
            dialog.close();
        });
        Button cancel = new Button();
        cancel.setText("ldlib.gui.tips.cancel").setOnClick(e -> dialog.close()).addClass("__cancel-button__");
        dialog.addButton(create);
        dialog.addButton(none);
        dialog.addButton(cancel);
        dialog.show(getModularUI());
    }

    @Nullable
    private Editor owningEditor() {
        for (UIElement element = getParent(); element != null; element = element.getParent()) {
            if (element instanceof View view) {
                return view.getEditor();
            }
        }
        return null;
    }

    /** A test's way to the same list the dialog shows. */
    public List<IResourcePath> offered() {
        List<IResourcePath> paths = new ArrayList<>();
        for (var entry : madeFor(meshRef.get())) {
            paths.add(entry.path());
        }
        return paths;
    }
}
