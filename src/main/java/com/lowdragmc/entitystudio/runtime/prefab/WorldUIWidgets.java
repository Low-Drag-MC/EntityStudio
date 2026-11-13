package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Where the side that draws world UIs keeps its answers about their live interfaces: the client
 * installs one, a dedicated server never does. {@link WorldUIComponent#userWidget()} and the script
 * nodes ask {@link #current()} and treat null as "nothing here draws".
 *
 * <p>The same arrangement as {@code FxPlaybacks}, for the same reason: the component is common code, the interfaces
 * live with the client's renderer, and {@code ArchitectureGuardTest} keeps {@code runtime} from naming it.
 *
 * <p>Process-wide, so in a single-player world the integrated server's scripts reach the client's answer too. What is
 * installed must ask the component's tree which side it is on before touching anything, and answer a server tree as a
 * dedicated server would.
 */
public final class WorldUIWidgets {

    /** What the drawing side answers. Every method is asked on the thread that owns the tree. */
    public interface Access {

        /**
         * The component's live interface, built now if nothing has drawn it yet — see
         * {@link WorldUIComponent#userWidget()}.
         */
        @Nullable
        ModularUI userWidget(WorldUIComponent component);

        /** Whether the component was drawn on the last frame — see {@link WorldUIComponent#isWidgetVisible()}. */
        boolean isWidgetVisible(WorldUIComponent component);

        /**
         * The canvas the interface is laid out at, in gui pixels, as {@code {width, height}} — or null
         * when it has none yet. See {@link WorldUIComponent#currentDrawWidth()}.
         */
        int @Nullable [] currentDrawSize(WorldUIComponent component);

        /** Shows {@code widget} in place of what the component names — see {@link WorldUIComponent#setWidget}. */
        boolean setWidget(WorldUIComponent component, @Nullable UI widget);

        /** The picture's texture, counting as a sighting — see {@link WorldUIComponent#renderTarget()}. */
        @Nullable
        ResourceLocation renderTarget(WorldUIComponent component);
    }

    @Nullable
    private static volatile Access current;

    private WorldUIWidgets() {}

    @Nullable
    public static Access current() {
        return current;
    }

    public static void install(@Nullable Access access) {
        current = access;
    }
}
