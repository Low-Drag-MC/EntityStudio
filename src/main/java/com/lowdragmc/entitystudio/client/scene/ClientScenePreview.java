package com.lowdragmc.entitystudio.client.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import java.lang.ref.WeakReference;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * This client's side of a scene's preview (doc 65 §10.25): asked for while an editor's prefab is to be simulated on a
 * scene — its Game view showing that scene — and given up when none is: the stage changed, another scene picked, the
 * prefab or its editor closed. The editor put away for each trip, and back on its Game view once the player has
 * arrived.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ClientScenePreview {

    /** A server that never answers does not hold every later change back for good. */
    private static final int ANSWER_TICKS = 200;

    /** Asked, not yet answered: nothing else is asked meanwhile. */
    private static boolean asking;

    private static int askedFor;
    private static Optional<ResourceLocation> asked = Optional.empty();
    /**
     * What was asked and refused — a preview, or none — not asked again till something else is wanted; null when nothing
     * was.
     */
    @Nullable
    private static Optional<ResourceLocation> refused;

    private static WeakReference<ESEditor> askedBy = new WeakReference<>(null);
    private static int seen;

    private ClientScenePreview() {}

    /**
     * A trip into or out of a preview asked and not answered: the screens it brings would close an editor shown, which
     * {@code ClientSimulation} puts away first.
     */
    public static boolean travelling() {
        return asking;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        int now = SimulationState.previewGeneration();
        if (now != seen) {
            seen = now;
            onState(SimulationState.lastPreview());
        }
        if (asking && ++askedFor > ANSWER_TICKS) {
            asking = false;
        }
        // a scene's own trips — its edit level, a simulation of it — are another's to make: its opening leaves a
        // preview. A simulation's way back is seen through first: its editor brought back before this puts it away
        if (asking
                || !ClientSimulation.canRequest()
                || SimulationState.active()
                || !ClientSimulation.settled()
                || SceneEditState.editing()
                || ClientSceneEditing.holder() != null) {
            return;
        }
        ESEditor by = null;
        Optional<ResourceLocation> wanted = Optional.empty();
        for (ESEditor editor : ESEditor.open()) {
            // an editor shown, or put away for a trip: one hidden otherwise — the game played, another world joined —
            // wants no scene shown
            if (editor.isGone() || !(editor.isOnScreen() || ClientSimulation.isParked(editor))) {
                continue;
            }
            Optional<ResourceLocation> scene = editor.simulation.previewWanted();
            if (scene.isPresent()) {
                by = editor;
                wanted = scene;
                break;
            }
        }
        if (wanted.equals(SimulationState.previewing())) {
            refused = null;
            return;
        }
        if (wanted.equals(refused)) {
            return;
        }
        asking = true;
        askedFor = 0;
        asked = wanted;
        ESEditor on = by != null && by.isOnScreen() ? by : ESEditor.current();
        askedBy = new WeakReference<>(on);
        ClientSimulation.parkForTrip(on);
        PacketDistributor.sendToServer(new SimulationPayloads.Preview(wanted));
    }

    private static void onState(SimulationPayloads.Previewing state) {
        boolean answered = asking;
        asking = false;
        ESEditor editor = askedBy.get();
        if (state.refused()) {
            refused = asked;
            // no trip made: the editor back where the player still is
            ClientSimulation.cameHome();
            refused(editor, state);
            return;
        }
        if (!answered) {
            // a trip not asked here: a login putting the player back, a simulation's way home
            return;
        }
        if (state.scene().isPresent()) {
            ClientSimulation.arrived(editor);
        } else {
            ClientSimulation.cameHome();
        }
    }

    private static void refused(@Nullable ESEditor editor, SimulationPayloads.Previewing state) {
        Component why = Component.translatable(state.refusal(), state.refusalArg());
        if (editor != null && editor.isOnScreen() && editor.getModularUI() != null) {
            Dialog.showNotification("es.simulation.title", why.getString(), null)
                    .show(editor.getModularUI());
        } else if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(why, false);
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        asking = false;
        asked = Optional.empty();
        refused = null;
        askedBy = new WeakReference<>(null);
        seen = SimulationState.previewGeneration();
    }
}
