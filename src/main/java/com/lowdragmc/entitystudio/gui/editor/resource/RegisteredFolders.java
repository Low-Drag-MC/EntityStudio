package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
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
 * listed in the Resources panel beside the files and read-only, one rule for every kind.
 *
 * <ul>
 *   <li>Picked or dragged like a file, it stores {@link RegistryRefs#panelRef}, which every registry resolves as it
 *       does the bare id; a field never needs a second way to choose one.
 *   <li>Double-clicked, a value opens as that kind's built-ins open, read-only. What is code rather than a value of
 *       its kind (a blueprint, a move, a formula written in Java) is listed as a stand-in and opens a page saying what
 *       it is ({@link RegisteredAssetDialog}), as does a value whose page cannot open read-only.
 *   <li>Copied, a value becomes an editable file; a stand-in cannot be copied, as it would be an empty asset with a
 *       borrowed name.
 * </ul>
 *
 * <p>Made for every kind by {@link AssetPickers#register}, not by each resource: a kind's folder exists because the
 * kind does. A resource's panel container goes through {@link #decorate} for the double-click.
 *
 * @implNote Unreal's content browser shows C++ classes in the same browser as assets, under their own root
 *     ({@code ContentBrowserClassDataCore.cpp:114-118}); this is that, per kind.
 */
public final class RegisteredFolders {

    /** The key a stand-in's tag holds its id under. */
    private static final String STAND_IN = "registered";

    /**
     * The stand-ins that are not tags (an interface's), by identity; a tag says so itself. Replaced whole on a change,
     * which is rare, so the read every library lookup makes takes no lock.
     */
    private static volatile Set<Object> objectStandIns = Set.of();

    private RegisteredFolders() {}

    /**
     * Whether a library value is a stand-in for code: never an asset, so no lookup hands one over
     * ({@link AssetLookup#findKnown}) — a blueprint written in Java must not be read back as a blueprint file.
     */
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

    /** What the folder lists for one id: the editor's form of the asset, or a stand-in for code. */
    public record Listed<R>(R value, boolean standIn) {

        public static <R> Listed<R> value(R value) {
            return new Listed<>(value, false);
        }

        public static <R> Listed<R> standIn(R value) {
            return new Listed<>(value, true);
        }
    }

    /** The folder: a registry provider that knows which of its entries stand in for code. */
    public static final class Folder<R> extends RegistryBuiltinProvider<R> {
        private final ESAssetKind<?> kind;
        /** Each listed stand-in by its id. */
        private final Map<String, Object> standIns;

        private Folder(
                Resource<R> resource,
                ESAssetKind<?> kind,
                Function<String, Listed<R>> listed,
                Supplier<?> version,
                Map<String, Object> standIns) {
            super(
                    RegistryRefs.PROVIDER_NAME,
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

        /** The id an entry of this folder is registered under. */
        public String idOf(IResourcePath path) {
            return getResourceName(path);
        }

        /** Whether the entry stands in for code, and so has nothing to open or copy. */
        public boolean isStandIn(IResourcePath path) {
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
     * Adds {@code kind}'s folder to {@code resource}'s library; {@code listed} answers null to list nothing for now (it
     * is asked again on the next refresh), and the whole folder is listed again when {@code version} changes.
     */
    static <R> Folder<R> add(
            Resource<R> resource, ESAssetKind<?> kind, Function<String, Listed<R>> listed, Supplier<?> version) {
        // made before the folder, which lists its entries while it is being constructed
        Map<String, Object> standIns = new ConcurrentHashMap<>();
        Folder<R> folder = new Folder<>(resource, kind, listed, version, standIns);
        resource.getResourceInstance().addBuiltinProvider(folder);
        return folder;
    }

    /** A stand-in for {@code id}, for a kind whose library holds tags. */
    public static CompoundTag standInTag(String id) {
        CompoundTag tag = new CompoundTag();
        tag.putString(STAND_IN, id);
        return tag;
    }

    /** The id a stand-in tag names, or null for a tag that is an asset. */
    @Nullable
    public static String standInId(@Nullable Object value) {
        return value instanceof CompoundTag tag && tag.size() == 1 && tag.contains(STAND_IN, Tag.TAG_STRING)
                ? tag.getString(STAND_IN)
                : null;
    }

    /**
     * Gives a resource's panel container the folder's double-click: a value opens as the container opens a built-in, a
     * stand-in or a value it cannot open shows what it is. Nothing for a container of any other provider.
     */
    public static <R, C extends ResourceProviderContainer<R>> C decorate(C container) {
        if (!(container.resourceProvider instanceof Folder<R> folder)) {
            return container;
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
