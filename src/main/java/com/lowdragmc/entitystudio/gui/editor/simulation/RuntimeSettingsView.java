package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.lang.ref.WeakReference;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The simulation's runtime settings (doc 63 §11.20), beside the Runtime pane: every {@link SimulationSettings} group, on
 * the server's own player and sandbox, while simulating. Looked for again now and then — a respawn is a new player — and
 * let go of when the simulation ends, shown or not.
 */
public final class RuntimeSettingsView extends View {

    public static final String ID = "es_runtime_settings";
    private static final int CHECK_TICKS = 10;

    private final Inspector inspector = new Inspector();
    private final Label idle = new Label();

    @Nullable
    private String idleKey;

    @Nullable
    private SimulationSettings.Context shown;

    private int check;
    /** This client's player when last looked, weakly: a respawn is a new one, of the same id. */
    private WeakReference<LocalPlayer> lookedAs = new WeakReference<>(null);

    public RuntimeSettingsView() {
        super("entitystudio.view.runtime_settings", Icons.SETTINGS);
        setId(ID);
        layout(l -> l.flexDirection(FlexDirection.COLUMN));
        idleAs("entitystudio.simulation.settings.idle");
        idle.textStyle(
                style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true).adaptiveWidth(false));
        idle.layout(l -> {
            l.widthPercent(100);
            l.paddingAll(4);
        });
        idle.setId(ID + "_idle");
        inspector.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
        });
        addChildren(idle, inspector);
        addEventListener(UIEvents.TICK, e -> follow());
    }

    @Nullable
    public SimulationSettings.Context shown() {
        return shown;
    }

    /** ⚠️ Looked for again at once after a respawn, not on the server's player being removed: dead, it is, till then. */
    private void follow() {
        if (!SimulationState.active()) {
            letGo();
            return;
        }
        LocalPlayer self = Minecraft.getInstance().player;
        if (--check > 0 && lookedAs.get() == self) {
            return;
        }
        check = CHECK_TICKS;
        lookedAs = new WeakReference<>(self);
        Optional<SimulationSettings.Context> now = ServerSide.ownSimulation();
        if (now == null) {
            return;
        }
        SimulationSettings.Context found = now.orElse(null);
        if (found == null) {
            letGo();
        } else if (shown == null || shown.player() != found.player() || shown.sandbox() != found.sandbox()) {
            shown = found;
            idle.setDisplay(false);
            inspector.inspect(SimulationSettings.of(found));
        }
    }

    /** ⚠️ Not only when shown: held, the server's player and sandbox keep a closed sandbox's whole level alive. */
    public void letGo() {
        idleAs(
                SimulationState.active() && !Minecraft.getInstance().hasSingleplayerServer()
                        ? "entitystudio.simulation.settings.remote"
                        : "entitystudio.simulation.settings.idle");
        idle.setDisplay(true);
        if (shown != null) {
            shown = null;
            inspector.clear();
        }
    }

    private void idleAs(String key) {
        if (!key.equals(idleKey)) {
            idleKey = key;
            idle.setText(Component.translatable(key));
        }
    }
}
