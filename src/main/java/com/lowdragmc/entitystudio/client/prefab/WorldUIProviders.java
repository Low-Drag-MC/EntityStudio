package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>Interfaces built in code</b>, addressed by the same reference a library asset uses.
 *
 * <p>A {@code UITemplate} from the library is one way to say what a {@link WorldUIComponent} shows
 * and deliberately not the only one: a template is a <i>serialised tree</i>, so it can hold a
 * layout and a stylesheet but not a closure. Anything whose contents depend on the thing it is
 * attached to — a bar that reads an entity's health, a readout bound to a machine — has to be built
 * per instance, in Java, with that instance in scope. So what a component ultimately needs is a
 * {@link UI}, and where it came from is an implementation detail.
 *
 * <p>This is the lookup {@code BuiltInPrefabs} already puts in front of the prefab library, for the
 * same reason and with the same rule: a registered id <b>shadows</b> a file that happens to share
 * it, because an id in here is one the code relies on.
 *
 * <h2>⚠️ Client only, and that is not a limitation</h2>
 *
 * <p>A world UI is drawn by the machine that has a screen. Unreal draws the same line — neither
 * {@code UUserWidget} nor {@code UWidgetComponent} replicates anything — and the data a UI shows
 * reaches the client through the entity and through component replication, not through the UI.
 */
@OnlyIn(Dist.CLIENT)
public final class WorldUIProviders {

    /**
     * Builds one component's interface.
     *
     * <p>Called once per component, and again only when the component is rebuilt — a resize, a
     * changed reference, a new gui scale. <b>Not</b> per frame, so it is a fine place to capture
     * the component and wire bindings against it.
     */
    @FunctionalInterface
    public interface Factory {

        /**
         * @param component the component this interface belongs to. Its {@code hostEntity()} is the
         *                  mob or player the tree is mounted on, which is what a bar over a head
         *                  reads from.
         */
        @Nullable
        UI create(WorldUIComponent component);
    }

    private static final Map<ResourceLocation, Factory> BY_ID = new LinkedHashMap<>();

    private WorldUIProviders() {
    }

    /**
     * Declares an interface built in code.
     *
     * <p>Registering twice under one id keeps the first, so a class initialiser that runs twice
     * cannot split one interface in two — {@code BuiltInPrefabs.register}'s rule, for its reason.
     */
    public static synchronized void register(ResourceLocation id, Factory factory) {
        BY_ID.putIfAbsent(id, factory);
    }

    /** Every id registered here, in registration order — what the Inspector offers beside the library. */
    public static synchronized List<ResourceLocation> ids() {
        return List.copyOf(BY_ID.keySet());
    }

    /** The factory registered under this reference, or null — then it is a library asset. */
    @Nullable
    public static synchronized Factory find(@Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(ref);
        return id == null ? null : BY_ID.get(id);
    }
}
