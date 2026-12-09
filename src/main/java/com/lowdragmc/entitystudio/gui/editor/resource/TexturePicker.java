package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import com.lowdragmc.lowdraglib2.utils.FileUtility;
import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/**
 * A material's texture row: every texture the importer wrote into a source model's cache, listed by its name and the
 * model it came from. Picking one stores that file's path, so two models with a texture of the same name stay apart; a
 * name an imported material stores (the model file's own) is still shown and still looked up by name.
 */
final class TexturePicker {

    private TexturePicker() {}

    static SearchComponentConfigurator<String> of(String label, Supplier<String> current, Consumer<String> set) {
        // listed here, on the render thread, before the search asks on a thread of its own
        Map<String, String> textures = listCached();
        SearchComponentConfigurator<String> picker = new SearchComponentConfigurator<>(
                label,
                current,
                set,
                "",
                false,
                (word, results) -> {
                    String needle = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
                    if (needle.isEmpty()) {
                        results.accept("");
                    }
                    for (var texture : textures.entrySet()) {
                        if (needle.isEmpty()
                                || texture.getValue().toLowerCase(Locale.ROOT).contains(needle)) {
                            results.accept(texture.getKey());
                        }
                    }
                },
                ref -> text(ref, textures),
                ref -> new Label()
                        .textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL)
                                .textAlignHorizontal(Horizontal.LEFT)
                                .textAlignVertical(Vertical.CENTER))
                        .setText(Component.literal(text(ref, textures)))
                        .setOverflowVisible(false));
        // a model's worth of textures, more than the stock 50 shows
        picker.searchComponent.getSearchStyle().scrollerViewHeight(120f);
        return picker;
    }

    private static String text(String ref, Map<String, String> textures) {
        if (ref == null || ref.isEmpty()) {
            return Component.translatable("es.material.texture.none").getString();
        }
        String listed = textures.get(ref);
        if (listed != null) {
            return listed;
        }
        return IResourcePath.parse(ref) instanceof FilePath path ? path.file.getName() : ref;
    }

    /** Each cached texture's path reference, to "name (model file)". */
    private static Map<String, String> listCached() {
        Map<String, String> modelOf = new HashMap<>();
        for (var entry : SourceModelResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            SourceModel source = entry.getResource();
            if (source != null) {
                modelOf.put(source.uuid(), source.fileName());
            }
        }
        Map<String, String> textures = new LinkedHashMap<>();
        List<File> caches = new ArrayList<>();
        // through the layers: a mod's jar ships its caches and their textures
        for (File root : SourceCache.cacheRoots()) {
            for (FileUtility.DirEntry entry : AssetFiles.list(root)) {
                if (entry.directory()) {
                    caches.add(entry.file());
                }
            }
        }
        caches.sort(Comparator.comparing(cache -> modelOf.getOrDefault(cache.getName(), cache.getName())));
        for (File cache : caches) {
            List<File> files = new ArrayList<>();
            for (FileUtility.DirEntry entry : AssetFiles.list(new File(cache, "textures"))) {
                if (entry.regularFile()) {
                    files.add(entry.file());
                }
            }
            files.sort(null);
            String model = modelOf.getOrDefault(cache.getName(), cache.getName());
            for (File file : files) {
                String name = file.getName();
                int dot = name.lastIndexOf('.');
                textures.put(
                        new FilePath(file).getPathWithType(),
                        (dot > 0 ? name.substring(0, dot) : name) + " (" + model + ")");
            }
        }
        return textures;
    }
}
