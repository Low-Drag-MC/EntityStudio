package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import java.util.IdentityHashMap;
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
 * <p>A registered id shadows a file sharing it, because an id in here is one the code relies on.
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
         * @param component the component this interface belongs to — a {@code WorldUIComponent}, a
         *                  {@code HUDComponent}, or the {@code WorldBarsComponent} of a body whose bars it is over the
         *                  head; null for the bars over a body without one, shown because a player asked for bars over
         *                  every body. Its {@code hostEntity()} is the mob or player the tree is mounted on, which a
         *                  bar reads from ({@code VanillaDrawing.hostFor} also covers a preview); a stat bar element
         *                  over a head is told its body whatever this is.
         */
        @Nullable
        UI create(@Nullable ESComponent component);
    }

    /** A factory is code, not a template: listed in the editor, and asked by a component before the library. */
    private static final AssetRegistry<Factory> REGISTRY = AssetRegistry.listing(ESAssetKinds.UI);

    /** Each live interface a component shows, to its component: identity, the render thread's alone. */
    private static final Map<ModularUI, ESComponent> OWNERS = new IdentityHashMap<>();

    private UIProviders() {}

    /**
     * The component a live interface was built for — a World UI's, a HUD's, from a factory or a template alike — or
     * null for one nobody's component shows: an editor's, a screen's. What an element in it reads from the body it is
     * on starts here.
     */
    @Nullable
    public static ESComponent ownerOf(@Nullable ModularUI ui) {
        return ui == null ? null : OWNERS.get(ui);
    }

    static void own(ModularUI ui, ESComponent component) {
        OWNERS.put(ui, component);
    }

    static void disown(ModularUI ui) {
        OWNERS.remove(ui);
    }

    /** Registering twice under one id keeps the first. */
    public static Factory register(String id, Factory factory) {
        return REGISTRY.register(id, factory);
    }

    public static Factory register(ResourceLocation id, Factory factory) {
        return REGISTRY.register(id, factory);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    /** The factory under this reference, or null: then it is a template file. */
    @Nullable
    public static Factory get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }
}
