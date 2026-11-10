package com.lowdragmc.entitystudio.client.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.lang.ref.WeakReference;

/**
 * The client's end of a simulation (doc 63 §5.5): the requests, the editor put away while the player plays and back
 * when they stop, and the pause menu's way out.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ClientSimulation {

    private static final int PAUSE_BUTTON_WIDTH = 204;

    private static WeakReference<ESEditor> requester = new WeakReference<>(null);
    private static WeakReference<ESEditor> parked = new WeakReference<>(null);
    /** The UI the parked editor was shown in. */
    @Nullable
    private static ModularUI parkedIn;
    private static int seen;

    private ClientSimulation() {
    }

    /** In a world whose server has simulation, as its singleplayer host or an operator. */
    public static boolean canRequest() {
        var minecraft = Minecraft.getInstance();
        var connection = minecraft.getConnection();
        return connection != null && minecraft.player != null
                && connection.hasChannel(SimulationPayloads.Request.TYPE)
                && (minecraft.hasSingleplayerServer() || minecraft.player.hasPermissions(2));
    }

    public static void requestStart(@Nullable ESEditor from, ResourceLocation prefab, SimulationMode mode,
                                    SimulationStage stage) {
        if (canRequest()) {
            requester = new WeakReference<>(from);
            putAway(from);
            PacketDistributor.sendToServer(SimulationPayloads.Request.start(prefab, mode, stage));
        }
    }

    /** @param from the editor that asked, if one did — put away for the trip home too */
    public static void requestStop(@Nullable ESEditor from) {
        if (canRequest()) {
            putAway(from);
            PacketDistributor.sendToServer(SimulationPayloads.Request.of(SimulationPayloads.Action.STOP));
        }
    }

    public static void requestReload() {
        if (SimulationState.active() && canRequest()) {
            PacketDistributor.sendToServer(SimulationPayloads.Request.of(SimulationPayloads.Action.RELOAD));
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        int now = SimulationState.generation();
        if (now == seen) {
            return;
        }
        seen = now;
        SimulationPayloads.State state = SimulationState.last();
        ESEditor asked = requester.get();
        requester = new WeakReference<>(null);
        if (state.refused()) {
            if (!state.active()) {
                bringBack();
            }
            refused(asked, state);
        } else if (state.active()) {
            EditorWindow window = asked == null ? null : asked.getWindow();
            if (window != null && window.isInOsWindow()) {
                // it stays on its own monitor; the simulation is played in the game window
                GLFW.glfwFocusWindow(Minecraft.getInstance().getWindow().getWindow());
            }
        } else {
            bringBack();
        }
    }

    /**
     * ⚠️ Before the request, not on the answer: the answer comes after the trip, and a trip to another dimension
     * replaces the open screen with the terrain screen — an editor shown as a screen would be closed, not put away.
     */
    private static void putAway(@Nullable ESEditor editor) {
        EditorWindow window = editor == null ? null : editor.getWindow();
        if (window == null || window.isInOsWindow() || !window.canMinimize() || !editor.isOnScreen()) {
            return;
        }
        parked = new WeakReference<>(editor);
        parkedIn = editor.getModularUI();
        window.minimizeWindow();
    }

    /** Unless the author brought it back already — in a new UI, where showing it again would build a second editor. */
    private static void bringBack() {
        ESEditor editor = parked.get();
        ModularUI was = parkedIn;
        parked = new WeakReference<>(null);
        parkedIn = null;
        if (editor != null && was != null && editor.getModularUI() == was && !editor.isOnScreen()) {
            EditorWindow.show(ESEditor.WINDOW_ID, ESEditor::new);
        }
    }

    private static void refused(@Nullable ESEditor editor, SimulationPayloads.State state) {
        Component why = Component.translatable(state.refusal(), state.refusalArg());
        if (editor != null && editor.isOnScreen() && editor.getModularUI() != null) {
            Dialog.showNotification("entitystudio.simulation.title", why.getString(), null)
                    .show(editor.getModularUI());
        } else if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(why, false);
        }
    }

    /** Unreal stops Play In Editor with Esc; here Esc opens the pause menu, so the way out is on it. */
    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen pause) || !pause.showsPauseMenu() || !SimulationState.active()) {
            return;
        }
        int bottom = 0;
        for (var listener : event.getListenersList()) {
            if (listener instanceof AbstractWidget widget) {
                bottom = Math.max(bottom, widget.getY() + widget.getHeight());
            }
        }
        int y = bottom + 12;
        if (y + 20 > pause.height) {
            y = 4;
        }
        event.addListener(Button.builder(Component.translatable("entitystudio.simulation.stop"), button -> {
                    requestStop(null);
                    Minecraft.getInstance().setScreen(null);
                })
                .bounds((pause.width - PAUSE_BUTTON_WIDTH) / 2, y, PAUSE_BUTTON_WIDTH, 20)
                .build());
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        SimulationState.forget();
        seen = SimulationState.generation();
        requester = new WeakReference<>(null);
        parked = new WeakReference<>(null);
        parkedIn = null;
    }
}
