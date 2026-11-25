package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Makes an {@link AssetRef} field render as the asset picker, from the annotation alone: the library comes off the
 * field's {@link ESAssetRef} (LDLib2 hands the accessor the {@code Field} for metadata the type cannot carry).
 *
 * <p>Built through {@link InspectorFields} rather than as the picker widget, so with no editor installed the row
 * degrades to a plain text box instead of dragging the resource panel into every headless host.
 */
@LDLRegisterClient(name = "es_asset_ref", registry = "ldlib2:configurator_accessor")
public class AssetRefAccessor extends TypesAccessor<AssetRef> {

    public AssetRefAccessor() {
        super(AssetRef.class);
    }

    @Override
    public AssetRef defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return AssetRef.EMPTY;
    }

    @Override
    public Configurator create(
            String name,
            Supplier<AssetRef> supplier,
            Consumer<AssetRef> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        // an unannotated field, or one naming an unregistered kind, still gets a working row. MESH is an arbitrary
        // stand-in (it was PREFAB, which stopped meaning anything once prefabs became the editor's document rather
        // than a browsable resource)
        ESAssetKind<?> kind = field != null && field.isAnnotationPresent(ESAssetRef.class)
                ? ESAssetKinds.byId(field.getAnnotation(ESAssetRef.class).value())
                : null;
        if (kind == null) {
            kind = ESAssetKinds.MESH;
        }
        // a renderer's cloth is picked among the cloths made for its own mesh (doc 72 §5)
        if (kind == ESAssetKinds.CLOTH && owner instanceof SkinnedMeshRendererComponent renderer) {
            return InspectorFields.clothRef(
                    name,
                    renderer::meshName,
                    () -> supplier.get() == null ? "" : supplier.get().ref(),
                    ref -> consumer.accept(AssetRef.of(ref)));
        }
        return InspectorFields.assetRef(
                name,
                kind,
                () -> supplier.get() == null ? "" : supplier.get().ref(),
                ref -> consumer.accept(AssetRef.of(ref)));
    }
}
