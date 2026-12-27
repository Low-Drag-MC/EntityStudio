package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.gui.editor.configurator.ReadOnlyRows;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetsTab;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedFiles;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeWidgets;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.gui.editor.FXDocuments;
import com.lowdragmc.photon.gui.editor.FXInstanceEditing;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.io.File;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * An FX's id: searched, or dragged on as its file from the asset browser, with a button that shows the file there and
 * one that opens it in the FX editor.
 */
final class FxAssetRow extends SearchComponentConfigurator<String> implements ReadOnlyRows.Row {

    private final Button locate;
    private final Button open;
    /** The id the buttons were last shown or hidden for, and {@link FXHelper#generation} then. */
    @Nullable
    private String shownFor;

    private int shownAt;

    FxAssetRow(
            String name,
            Supplier<String> current,
            Consumer<String> chosen,
            BiConsumer<String, Consumer<String>> search) {
        super(
                name,
                current,
                value -> chosen.accept(value == null ? "" : value),
                "",
                true,
                search,
                value -> value,
                UIElementProvider.text(value -> Component.literal(value == null || value.isEmpty() ? "---" : value)));
        inlineContainer.layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.gapAll(2);
        });
        searchComponent.layout(layout -> {
            layout.flex(1);
            layout.minWidth(0);
        });
        locate = AssetsTab.locateButton(() -> {
            Editor editor = AssetsTab.editorOf(this);
            File file = file();
            if (file != null && AssetsTab.shows(editor, file)) {
                AssetsTab.reveal(editor, file);
            }
        });
        open = StateTreeWidgets.iconButton(Icons.EDIT_FILE, "es.fx_asset.open", 14, event -> {
            Editor editor = AssetsTab.editorOf(this);
            File file = file();
            if (editor != null && file != null) {
                FXDocuments.open(editor, file);
            }
        });
        open.setId("es_fx_open");
        open.setDisplay(false);
        inlineContainer.addChildren(locate, open);
        setCanDropPredicate(object -> object instanceof String || dropped(object) != null);
    }

    @Override
    public void screenTick() {
        super.screenTick();
        // asked again only when the id or an FX changes: a file-system check per row per tick is not free
        int now = FXHelper.generation();
        if (shownAt == now && Objects.equals(shownFor, getValue())) {
            return;
        }
        shownAt = now;
        shownFor = getValue();
        Editor editor = AssetsTab.editorOf(this);
        File file = editor == null ? null : file();
        open.setDisplay(file != null);
        locate.setDisplay(file != null && AssetsTab.shows(editor, file));
    }

    /** The file of the id chosen, in a pack or a mod's jar too; null when nothing has it. */
    @Nullable
    private File file() {
        ResourceLocation id = getValue() == null || getValue().isEmpty() ? null : ResourceLocation.tryParse(getValue());
        File file = id == null ? null : FXHelper.fileOf(id);
        return file != null && AssetFiles.isFile(file) ? file : null;
    }

    @Nullable
    private static String dropped(@Nullable Object object) {
        ResourceLocation id = DraggedFiles.single(object, FXInstanceEditing::idOf);
        return id == null ? null : id.toString();
    }

    @Override
    protected void onDropObject(@Nullable Object object) {
        String id = dropped(object);
        if (id != null) {
            setValue(id, true);
        } else {
            super.onDropObject(object);
        }
    }

    /** Taken here only: a pin's row is on a graph's canvas, which takes a dropped file itself. */
    @Override
    protected void onDragPerform(UIEvent event) {
        boolean mine = event.dragHandler.draggingObject != null && canDropObject(event.dragHandler.draggingObject);
        super.onDragPerform(event);
        if (mine) {
            event.stopPropagation();
        }
    }

    /** The buttons change nothing here: an FX of a prefab that cannot be written is still opened and found. */
    @Override
    public void readOnly() {
        searchComponent.setActive(false);
    }
}
