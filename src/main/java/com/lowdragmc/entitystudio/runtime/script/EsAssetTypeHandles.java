package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;

/**
 * <b>One graph type per kind of asset</b>: a {@code Montage} pin, a {@code Clip} variable, an
 * {@code Input Action} constant — each a reference into that kind's library.
 *
 * <p>The value behind every one of them is a plain {@code String}, the asset's library path, which
 * is what {@code AssetRef} holds and what {@code ESAssets.get} takes; the handle only says
 * <i>which</i> library, so the pin draws that library's picker and a blackboard variable of the type
 * is edited with it (the handle's custom configurable, the same picker {@link InspectorFields#assetRef}
 * gives a component's field). Unreal's {@code UAnimMontage} object-reference pin, minus the pointer.
 *
 * <p>Made on demand from {@link ESAssetKinds}, so an add-on's kind gets a handle the first time
 * anything asks for it; the registered ones are made at {@link #init}.
 */
public final class EsAssetTypeHandles {

    private static final String ID_PREFIX = "ES_ASSET_";
    private static final Map<ESAssetKind<?>, TypeHandle> HANDLES = new LinkedHashMap<>();
    private static final Map<TypeHandle, ESAssetKind<?>> KINDS = new LinkedHashMap<>();

    private EsAssetTypeHandles() {
    }

    /** Makes the built-in kinds' handles, so the graph editor's type lists have them from the start. */
    public static void init() {
        for (ESAssetKind<?> kind : ESAssetKinds.all()) {
            of(kind);
        }
        // ⚠️ And a prefab's, which no library lists — nothing named one in a graph until a target actor's
        // reticle did. Made on first use, it was made too late: a saved graph's constants are read by their
        // type's id before the node that would have made it runs, so the reticle came back empty on every
        // machine but the one that had just written the graph.
        of(ESAssetKinds.PREFAB);
    }

    /** The handle for a kind, made on first use. */
    public static synchronized TypeHandle of(ESAssetKind<?> kind) {
        TypeHandle handle = HANDLES.get(kind);
        if (handle != null) {
            return handle;
        }
        handle = TypeHandleHelpers.customType(String.class, ID_PREFIX + kind.id().toUpperCase(Locale.ROOT),
                kind.displayName());
        TypeHandleHelpers.setCustomColor(handle, 0xFFD9A55B);
        TypeHandleHelpers.setCustomDefaultValue(handle, () -> "");
        // The library picker, on every pin and blackboard variable of this type.
        //
        // ⚠️ Unlabelled, and that is not an omission. This configurable is only ever built as the
        // inline editor of a port or an option, and the thing it edits is already named right beside
        // it — the port draws its own id, an option its display name. LDLib2's own fallback path
        // says the same thing by construction: it creates the row with accessor.create("", …)
        // (IFieldConstantConfigurable#buildConfigurator), and NodeElement records the assumption in
        // as many words. Passing kind.nameKey() here drew the name twice on every montage pin.
        TypeHandleHelpers.setCustomConfigurable(handle, (value, type) -> IConfigurable.create(group ->
                group.addConfigurator(InspectorFields.assetRef("", kind,
                        () -> value.getValue() instanceof String ref ? ref : "",
                        value::setValue))));
        HANDLES.put(kind, handle);
        KINDS.put(handle, kind);
        return handle;
    }

    /** The kind a handle stands for, or null for a handle that is not an asset reference. */
    @Nullable
    public static synchronized ESAssetKind<?> kindOf(@Nullable TypeHandle handle) {
        return handle == null ? null : KINDS.get(handle);
    }

    /** Every asset handle made so far — what the blackboard offers as variable types. */
    public static synchronized List<TypeHandle> all() {
        return new ArrayList<>(HANDLES.values());
    }
}
