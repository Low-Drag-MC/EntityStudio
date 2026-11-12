package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Makes an {@link AssetRef} field render as the asset picker, from the annotation alone.
 *
 * <p>Which library it picks from comes off the field's {@link ESAssetRef}. LDLib2 hands the
 * {@code Field} to the accessor for exactly this — metadata the type itself cannot carry.
 *
 * <p>It builds the row through {@link InspectorFields} rather than constructing the picker widget,
 * so the existing inversion still holds: with no editor installed the row degrades to the plain
 * text box instead of dragging the resource panel into every headless host.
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
        // An unannotated field, or one naming a kind nobody registered, still gets a working row
        // rather than a component that cannot be edited at all. MESH is the stand-in and it is
        // arbitrary — the annotation is what makes the row right, and this only decides which
        // library such a field browses. It used to be PREFAB, which stopped meaning anything when
        // prefabs became the editor's document rather than a browsable resource.
        ESAssetKind<?> kind = field != null && field.isAnnotationPresent(ESAssetRef.class)
                ? ESAssetKinds.byId(field.getAnnotation(ESAssetRef.class).value())
                : null;
        if (kind == null) {
            kind = ESAssetKinds.MESH;
        }
        return InspectorFields.assetRef(
                name,
                kind,
                () -> supplier.get() == null ? "" : supplier.get().ref(),
                ref -> consumer.accept(AssetRef.of(ref)));
    }
}
