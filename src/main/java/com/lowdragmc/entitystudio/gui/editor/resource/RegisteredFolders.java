package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Each asset kind's {@code registered} folder: what Java registered for the kind ({@link ESAssets#registeredRefs}),
 * read-only, beside the files. Made for every kind by {@link AssetPickers#register}.
 *
 * <ul>
 *   <li>Picked or dragged, an entry stores {@link RegistryRefs#pickerRef}, which every registry resolves as the bare id.
 *   <li>Double-clicked ({@link #decorate}), a value opens read-only. Code that is not a value of its kind (a Java
 *       blueprint, move or formula) is listed as a stand-in and opens its description ({@link RegisteredAssetDialog}),
 *       as does a value whose page cannot open read-only.
 *   <li>A stand-in cannot be copied: the copy would be an empty asset with a borrowed name.
 * </ul>
 *
 * @implNote Unreal's content browser shows C++ classes in the same browser as assets, under their own root
 *     ({@code ContentBrowserClassDataCore.cpp:114-118}); this is that, per kind.
 */
public final class RegisteredFolders {

    private static final String STAND_IN = "registered";

    /**
     * The stand-ins that are not tags (an interface's), by identity. Replaced whole on a change, which is rare, so the
     * read every library lookup makes takes no lock.
     */
    private static volatile Set<Object> objectStandIns = Set.of();

    private RegisteredFolders() {}

    /** Whether a library value stands in for code: never an asset, so no lookup hands one over. */
    public static boolean isStandIn(@Nullable Object value) {
        if (value instanceof CompoundTag) {
            return standInId(value) != null;
        }
        Set<Object> objects = objectStandIns;
        return value != null && !objects.isEmpty() && objects.contains(value);
    }

    private static synchronized void objectStandIn(Object value, boolean held) {
        if (value instanceof CompoundTag) {
            return;
        }
        Set<Object> changed = Collections.newSetFromMap(new IdentityHashMap<>());
        changed.addAll(objectStandIns);
        if (held) {
            changed.add(value);
        } else {
            changed.remove(value);
        }
        objectStandIns = changed;
    }

    public record Listed<R>(R value, boolean standIn) {

        public static <R> Listed<R> value(R value) {
            return new Listed<>(value, false);
        }

        public static <R> Listed<R> standIn(R value) {
            return new Listed<>(value, true);
        }
    }

    public static final class Folder<R> extends RegistryBuiltinProvider<R> {
        private final ESAssetKind<?> kind;
        private final Map<String, Object> standIns;

        private Folder(
                Resource<R> resource,
                ESAssetKind<?> kind,
                Function<String, Listed<R>> listed,
                Supplier<?> version,
                Map<String, Object> standIns) {
            super(
                    RegistryRefs.FOLDER,
                    resource.getResourceInstance(),
                    () -> ESAssets.registeredRefs(kind),
                    id -> {
                        Listed<R> entry = listed.apply(id);
                        if (entry == null) {
                            return null;
                        }
                        if (entry.standIn()) {
                            standIns.put(id, entry.value());
                            objectStandIn(entry.value(), true);
                        }
                        return entry.value();
                    },
                    version);
            this.kind = kind;
            this.standIns = standIns;
        }

        public ESAssetKind<?> kind() {
            return kind;
        }

        public String idOf(IResourcePath path) {
            return getResourceName(path);
        }

        public boolean isStandIn(IResourcePath path) {
            // what an entry is shows once its value is made, which listing it no longer does
            getResource(path);
            return standIns.containsKey(idOf(path));
        }

        @Override
        public boolean canCopy(IResourcePath path) {
            return !isStandIn(path);
        }

        @Override
        protected void forget(String id) {
            // reached from the super constructor too, before this class's fields are set
            Object gone = standIns == null ? null : standIns.remove(id);
            if (gone != null) {
                objectStandIn(gone, false);
            }
        }
    }

    /**
     * Adds {@code kind}'s folder to {@code resource}'s library; {@code listed} answers null to list nothing (asked again
     * once the ids change), and the whole folder is listed again when {@code version} changes.
     */
    static <R> Folder<R> add(
            Resource<R> resource, ESAssetKind<?> kind, Function<String, Listed<R>> listed, Supplier<?> version) {
        // made before the folder, which lists its entries while it is being constructed
        Map<String, Object> standIns = new ConcurrentHashMap<>();
        Folder<R> folder = new Folder<>(resource, kind, listed, version, standIns);
        resource.getResourceInstance().addBuiltinProvider(folder);
        return folder;
    }

    public static CompoundTag standInTag(String id) {
        CompoundTag tag = new CompoundTag();
        tag.putString(STAND_IN, id);
        return tag;
    }

    /**
     * What a reference to one of {@code kind}'s registered entries is shown as: the entry's name in the language
     * ({@link RegisteredAssetDialog#nameOf}). Null for a reference to anything else, and for an entry the language
     * does not name, which is shown by its id.
     */
    @Nullable
    public static String nameOfRef(ESAssetKind<?> kind, @Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        // picked or dragged, an entry is its picker reference; written in code, its bare id
        boolean picked = RegistryRefs.isPickerRef(ref);
        String id = picked ? RegistryRefs.bareId(ref) : IResourcePath.parse(ref) == null ? ref : null;
        if (id == null) {
            return null;
        }
        String name = RegisteredAssetDialog.nameOf(kind, id);
        if (name.equals(id)) {
            return null;
        }
        // a bare name is any asset's name too: only a registered one is named so
        return picked || ESAssets.registeredRefs(kind).contains(id) ? name : null;
    }

    /**
     * What a cell of {@code provider} is called: a registered entry by its name in the language
     * ({@link RegisteredAssetDialog#nameOf}), and anything else as {@code otherwise} calls it. For a container that
     * names its cells itself, which {@link #decorate} cannot reach.
     */
    public static Function<IResourcePath, String> names(
            IResourceProvider<?> provider, Function<IResourcePath, String> otherwise) {
        return provider instanceof Folder<?> folder
                ? path -> RegisteredAssetDialog.nameOf(folder.kind(), folder.idOf(path))
                : otherwise;
    }

    /** The id a stand-in tag names, or null for a tag that is an asset. */
    @Nullable
    public static String standInId(@Nullable Object value) {
        return value instanceof CompoundTag tag && tag.size() == 1 && tag.contains(STAND_IN, Tag.TAG_STRING)
                ? tag.getString(STAND_IN)
                : null;
    }

    /**
     * Gives a resource's panel container the folder's double-click and copy rule, and its entries' names where the
     * container takes names; a container of any other provider is returned as it is.
     */
    public static <R, C extends ResourceProviderContainer<R>> C decorate(C container) {
        if (!(container.resourceProvider instanceof Folder<R> folder)) {
            return container;
        }
        if (container instanceof InputAssetContainer<?> named) {
            // under the name its page is titled with, where the language has one; else its id, as before
            named.setNames(path -> RegisteredAssetDialog.nameOf(folder.kind(), folder.idOf(path)));
        }
        Predicate<IResourcePath> opens = container.getCanOpen();
        var open = container.getOnEdit();
        container.setCanOpen(path -> true);
        container.setOnEdit((self, path) -> {
            if (open != null && !folder.isStandIn(path) && opens.test(path)) {
                open.accept(self, path);
            } else {
                // the editor's, for a container that is only a behaviour (the Asset Browser's) and so on no screen
                var ui = self.getModularUI() != null || self.getEditor() == null
                        ? self.getModularUI()
                        : self.getEditor().getModularUI();
                RegisteredAssetDialog.show(ui, folder.kind(), folder.idOf(path));
            }
        });
        container.setCanCopy(folder::canCopy);
        return container;
    }
}
