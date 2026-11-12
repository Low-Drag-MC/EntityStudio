package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A reference to another object of the same prefab: picked from the prefab's tree, or a row dragged out of the
 * Hierarchy — which hands out the {@link ESObject} itself, so pointing a renderer at a rig is the same gesture as
 * reparenting one.
 */
public class ObjectRefConfigurator extends PrefabRefConfigurator<ESObject> {

    public ObjectRefConfigurator(
            String name,
            Supplier<@Nullable ESObject> supplier,
            Consumer<@Nullable ESObject> onUpdate,
            Supplier<@Nullable ESObject> root) {
        super(name, supplier, onUpdate, root);
        setCanDropPredicate(object -> object instanceof ESObject dropped && inPrefab(dropped));
    }

    @Override
    protected IGuiTexture iconOf(ESObject value) {
        return RefPicker.iconOf(value);
    }

    @Override
    protected Component describe(ESObject value) {
        return Component.literal(value.name());
    }

    @Override
    protected ESObject objectOf(ESObject value) {
        return value;
    }

    @Nullable
    @Override
    protected ESComponent componentOf(ESObject value) {
        return null;
    }

    @Nullable
    @Override
    protected List<Class<? extends ESComponent>> picks() {
        return null;
    }
}
