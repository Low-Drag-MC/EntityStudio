package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Where the side that draws HUDs keeps its answers about them: the client installs one, a dedicated server never does.
 * {@link HUDComponent}'s calls and script nodes ask {@link #current()} and treat null as "nothing here draws".
 *
 * <p>{@link WorldUIWidgets}' arrangement, for its reason: the component is common code, the interfaces live with the
 * client's renderer, and {@code ArchitectureGuardTest} keeps {@code runtime} from naming it. Process-wide likewise, so
 * what is installed asks the component's tree which side it is on before touching anything.
 */
public final class HUDWidgets {

    /** What the drawing side answers. Every method is asked on the thread that owns the tree. */
    public interface Access {

        /** The component's live interface, built now if nothing has drawn it yet — see {@link HUDComponent#userWidget()}. */
        @Nullable
        ModularUI userWidget(HUDComponent component);

        /** Shows {@code widget} in place of what the component names — see {@link HUDComponent#setWidget}. */
        boolean setWidget(HUDComponent component, @Nullable UI widget);

        /** Whether the component was drawn on the last frame — see {@link HUDComponent#isWidgetVisible()}. */
        boolean isWidgetVisible(HUDComponent component);

        /**
         * Every GUI layer this side has drawn, vanilla's first, in the order they are drawn — the choices for
         * {@link HUDComponent}'s hidden layers. A snapshot, safe to read from a search thread.
         */
        List<ResourceLocation> guiLayers();
    }

    @Nullable
    private static volatile Access current;

    private HUDWidgets() {}

    @Nullable
    public static Access current() {
        return current;
    }

    public static void install(@Nullable Access access) {
        current = access;
    }
}
