package com.lowdragmc.entitystudio.client.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.runtime.LeavingWorldEvent;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceEditorView;
import com.lowdragmc.entitystudio.gui.editor.simulation.EditorSimulation;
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
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * This client's side of a scene's preview (doc 65 §10.25): asked for while an open prefab is to be simulated on a
 * scene, so its Game view shows that scene, and given up when none is. The editor is put away for each trip and comes
 * back on its Game view.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ClientScenePreview {

    /** So a server that never answers does not hold every later change back for good. */
    private static final int ANSWER_TICKS = 200;

    /** Asked and not answered yet: nothing else is asked meanwhile. */
    private static boolean asking;

    private static int askedFor;
    private static Optional<ResourceLocation> asked = Optional.empty();
    /** What was refused (a preview, or none), not asked again till something else is wanted; null for nothing. */
    @Nullable
    private static Optional<ResourceLocation> refused;

    /** The editor that wanted {@link #asked}: put away meanwhile, maybe, with another in use ({@link #askedBy}). */
    private static WeakReference<ESEditor> wantedBy = new WeakReference<>(null);

    private static WeakReference<ESEditor> askedBy = new WeakReference<>(null);
    private static int seen;

    private ClientScenePreview() {}

    /**
     * A trip into or out of a preview asked and not answered: the screens it brings would close an editor on screen, so
     * {@code ClientSimulation} puts it away first.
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
        // a scene's own trips (its edit level, its simulation) are made elsewhere, and opening one leaves a preview. A
        // simulation's way back is seen through first, so its editor is back before this puts it away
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
            // an editor on screen or put away for a trip; one hidden otherwise (the game played, another world joined)
            // wants no scene shown
            if (editor.isGone() || !(editor.isInUse() || ClientSimulation.isParked(editor))) {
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
            EditorSimulation.sceneShown();
            return;
        }
        // the trip home would take another editor off the game's screen as soon as it is docked there: it waits
        if (wanted.equals(refused) || (wanted.isEmpty() && ClientSimulation.otherEditorShown() != null)) {
            return;
        }
        asking = true;
        askedFor = 0;
        asked = wanted;
        wantedBy = new WeakReference<>(by);
        ESEditor on = by != null && by.isInUse() ? by : ESEditor.inUse();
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
            if (!doneWithout(wantedBy.get(), state)) {
                refused(editor, state);
            }
            return;
        }
        if (!answered) {
            // a trip not asked here: a login putting the player back, or a simulation's way home
            return;
        }
        if (state.scene().isPresent()) {
            ClientSimulation.arrived(editor);
        } else {
            ClientSimulation.cameHome();
        }
    }

    /** Whether it was only the scene remembered from before, which this world has not: nothing to bother the author with. */
    private static boolean doneWithout(@Nullable ESEditor by, SimulationPayloads.Previewing state) {
        if (by == null
                || asked.isEmpty()
                || !state.refusal().equals(SimulationPayloads.REFUSED_SCENE_MISSING)
                // a sequence's preview scene is in its file, and stays wanted
                || SequenceEditorView.sceneWanted(by).equals(asked)
                || !by.simulation.doesWithout(asked.get())) {
            return false;
        }
        EntityStudio.LOGGER.info(
                "[es] the scene {} last simulated on is not here: prefabs are on the flat stage", asked.get());
        return true;
    }

    private static void refused(@Nullable ESEditor editor, SimulationPayloads.Previewing state) {
        Component why = Component.translatable(state.refusal(), state.refusalArg());
        if (editor != null && editor.isInUse() && editor.getModularUI() != null) {
            Dialog.showNotification("es.simulation.title", why.getString(), null)
                    .show(editor.getModularUI());
        } else if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(why, false);
        }
    }

    @SubscribeEvent
    public static void onLeavingWorld(LeavingWorldEvent event) {
        asking = false;
        asked = Optional.empty();
        refused = null;
        wantedBy = new WeakReference<>(null);
        askedBy = new WeakReference<>(null);
        seen = SimulationState.previewGeneration();
        EditorSimulation.leftWorld();
    }
}
