package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

/**
 * Interfaces built in code, addressed by the same reference a library asset uses — by a World UI and a HUD alike.
 *
 * <p>A library {@code UITemplate} is deliberately not the only way to say what a component shows: a template is a
 * serialised tree, so it can hold a layout and a stylesheet but not a closure. Anything whose contents depend on what
 * it is attached to — a bar reading an entity's health, a readout bound to a machine — has to be built per instance,
 * in Java, with that instance in scope. So a component needs a {@link UI}, and where it came from is an implementation
 * detail.
 *
 * <p>The lookup {@code BuiltInPrefabs} puts in front of the prefab library, with the same rule: a registered id
 * shadows a file sharing it, because an id in here is one the code relies on.
 *
 * <p>Client only, and that is not a limitation: an interface is drawn by the machine that has a screen. Unreal draws
 * the same line (neither {@code UUserWidget} nor {@code UWidgetComponent} replicates anything); the data an interface
 * shows reaches the client through the entity and component replication, not through the interface.
 */
@OnlyIn(Dist.CLIENT)
public final class UIProviders {

    /**
     * Builds one component's interface. Called once per component, and again only when it is rebuilt (a changed
     * reference, or after the interface was released; a resize only lays it out again) — not per frame, so a fine place
     * to capture the component and wire bindings.
     */
    @FunctionalInterface
    public interface Factory {

        /**
         * @param component the component this interface belongs to — a {@code WorldUIComponent} or a
         *                  {@code HUDComponent}. Its {@code hostEntity()} is the mob or player the tree is mounted
         *                  on, which a bar reads from ({@code VanillaDrawing.hostFor} also covers a preview).
         */
        @Nullable
        UI create(ESComponent component);
    }

    private static final Map<ResourceLocation, Factory> BY_ID = new LinkedHashMap<>();

    private UIProviders() {}

    /**
     * Declares an interface built in code. Registering twice under one id keeps the first, so a class initialiser that
     * runs twice cannot split one interface in two — {@code BuiltInPrefabs.register}'s rule.
     */
    public static synchronized void register(ResourceLocation id, Factory factory) {
        BY_ID.putIfAbsent(id, factory);
    }

    /** Every id registered here, in registration order. */
    public static synchronized List<ResourceLocation> ids() {
        return List.copyOf(BY_ID.keySet());
    }

    /**
     * The factory registered under this reference — the bare id, or the panel's spelling of it — or null: then it is
     * a library asset.
     */
    @Nullable
    public static synchronized Factory find(@Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(RegistryRefs.bareId(ref));
        return id == null ? null : BY_ID.get(id);
    }

    /**
     * The registered ids, for whoever lists what Java registered ({@link ESAssets#registeredRefs}); added from client
     * setup. Code rather than a template, so nothing is handed over: the editor shows each in the UI page's
     * {@code registered} folder as an entry that describes it.
     */
    public static final AssetSource SOURCE = new AssetSource() {
        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            return null;
        }

        @Override
        public List<String> refs(ESAssetKind<?> kind) {
            if (kind != ESAssetKinds.UI) {
                return List.of();
            }
            synchronized (UIProviders.class) {
                return BY_ID.keySet().stream().map(ResourceLocation::toString).toList();
            }
        }
    };
}
