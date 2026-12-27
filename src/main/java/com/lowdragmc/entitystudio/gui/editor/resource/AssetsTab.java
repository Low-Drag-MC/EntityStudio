package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import com.lowdragmc.lowdraglib2.utils.AssetMounts;
import java.io.File;
import java.nio.file.Path;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** The Assets tab, for what goes to a file in it: a row's Show in Assets. */
public final class AssetsTab {

    private AssetsTab() {}

    /** The editor {@code element} is in, by the view it is in, which a floated view still knows; null in a plain dialog. */
    @Nullable
    public static Editor editorOf(UIElement element) {
        for (UIElement at = element; at != null; at = at.getParent()) {
            if (at instanceof View view) {
                return view.getEditor();
            }
        }
        return null;
    }

    /** Whether {@code file} exists and {@code editor}'s Assets tab can show it: under its root, or in a mounted folder. */
    public static boolean shows(@Nullable Editor editor, File file) {
        if (editor == null || editor.resourceView == null || !AssetFiles.isFile(file)) {
            return false;
        }
        // normalized only to ask whether it is inside: the browser compares by path, and the file as a reference
        // resolves is spelled from the game directory, as its root is
        Path root = editor.resourceView
                .getAssetBrowser()
                .getRoot()
                .toPath()
                .toAbsolutePath()
                .normalize();
        return file.toPath().toAbsolutePath().normalize().startsWith(root) || AssetMounts.containing(file) != null;
    }

    /** The folder button a row shows for a file the tab can reach (Unreal's "Browse to Asset"); hidden until told. */
    public static Button locateButton(Runnable onClick) {
        Button locate = new Button();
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
        locate.setOnClick(e -> onClick.run());
        locate.setId("es_asset_locate");
        locate.setDisplay(false);
        return locate;
    }

    /** Opens the tab at {@code file}'s folder with the file selected. */
    public static void reveal(Editor editor, File file) {
        editor.resourceView.tabView.selectTab(editor.resourceView.getAssetBrowserTab());
        editor.resourceView.getAssetBrowser().revealFile(file);
    }
}
