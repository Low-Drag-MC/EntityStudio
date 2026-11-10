package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.ComponentCommand;
import com.lowdragmc.entitystudio.runtime.debug.DebugPayloads;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The client's side of the debug subscription</b>: tells the server what the open debug surfaces
 * are looking at.
 *
 * <p>⚠️ Here rather than next to {@link DebugReceiver}, which holds the state: {@code runtime} may not
 * reference {@code net.minecraft.client} and {@code ArchitectureGuardTest} enforces it — the first
 * version of this lived in {@code runtime.debug} and the guard failed the build, which is the guard
 * doing its job. The receiver decides <i>what</i> to send; this sends it.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class DebugClient {

    private DebugClient() {
    }

    /**
     * Drains what the surfaces asked for, once a tick.
     *
     * <p>⚠️ On the tick and not per frame: the surfaces declare what they want while they draw,
     * which happens more often than a tick, so draining per frame would consider the same unchanged
     * set three times for every one that could matter. The set is a subscription, not a reading — it
     * does not need to be fresher than the readings it asks for.
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        DebugPanels.quietTheUnseen();
        if (!LETTING_GO.isEmpty()) {
            List<Held> gone = List.copyOf(LETTING_GO);
            LETTING_GO.clear();
            for (Held held : gone) {
                if (held.letGo != null) {
                    held.letGo.run();
                }
            }
        }
        for (Held held : List.copyOf(HELD)) {
            if (--held.dueIn <= 0) {
                held.dueIn = held.everyTicks;
                held.send.run();
            }
        }
        List<ComponentAddress> watch = DebugReceiver.drainWanted();
        if (watch == null) {
            return;
        }
        // ⚠️ Not while disconnecting: the tick after a world closes still runs, and a send on a dead
        // connection is an exception in the client thread rather than a dropped message.
        if (Minecraft.getInstance().getConnection() == null) {
            return;
        }
        PacketDistributor.sendToServer(new DebugPayloads.Watch(watch));
    }

    /**
     * Asks the server to do {@code command} with the component at {@code address} — a debugger's control (doc 55: a state
     * tree's breakpoints, Resume, Step). Nothing while there is no connection.
     */
    public static <A> void command(ComponentAddress address,
                                   ComponentCommand<?, A> command, A args) {
        if (Minecraft.getInstance().getConnection() == null) {
            return;
        }
        PacketDistributor.sendToServer(new DebugPayloads.Command(address, command.id(), args));
    }

    /** The commands sent again and again while something holds them ({@link #hold}). Client thread. */
    private static final List<Held> HELD = new ArrayList<>();
    /** Holds let go of this tick, what letting go sends waiting for the next — see {@link Held#release}. Client thread. */
    private static final List<Held> LETTING_GO = new ArrayList<>();

    /** A command held — see {@link #hold}. */
    public static final class Held {
        private final ComponentAddress address;
        private final String command;
        private final Object args;
        private final Runnable send;
        private final int everyTicks;
        private int dueIn;
        @Nullable
        private Runnable letGo;

        private Held(ComponentAddress address, String command, Object args, Runnable send, int everyTicks) {
            this.address = address;
            this.command = command;
            this.args = args;
            this.send = send;
            this.everyTicks = everyTicks;
            this.dueIn = everyTicks;
        }

        /**
         * No more of it — and {@code letGo} on the next tick, unless the same is held again before then. ⚠️ A tab
         * rebuilding its sections lets go and takes hold again within one call: told to let go, the server would drop
         * what the tab is still looking at.
         */
        public void release(Runnable letGo) {
            if (HELD.remove(this)) {
                this.letGo = letGo;
                LETTING_GO.add(this);
            }
        }

        private boolean same(ComponentAddress address, String command, Object args) {
            return this.address.equals(address) && this.command.equals(command) && this.args.equals(args);
        }
    }

    /**
     * Sends {@code command} now and every {@code everyTicks} client ticks until {@link Held#release} — what keeps a server-side
     * hold alive for as long as something here wants it, whether or not it is drawn (doc 55: a state tree's recording, held
     * while its tab is open). ⚠️ Released with everything else on leaving the world.
     */
    public static <A> Held hold(ComponentAddress address, ComponentCommand<?, A> command,
                                A args, int everyTicks) {
        // the same let go of this tick and held again: a hand-over, and the letting go never happens
        LETTING_GO.removeIf(held -> held.same(address, command.id(), args));
        Held held = new Held(address, command.id(), args, () -> command(address, command, args), Math.max(1, everyTicks));
        HELD.add(held);
        held.send.run();
        return held;
    }

    /**
     * ⚠️ Leaving a world must not leave a subscription, a stale reading, or a window describing a
     * body that no longer exists.
     */
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        HELD.clear();
        LETTING_GO.clear();
        DebugReceiver.reset();
        DebuggerWindow.closeAll();
        // the editor's, which outlive the world
        DebugPanels.closeEveryTab();
        com.lowdragmc.entitystudio.runtime.navigation.NavDebugView.reset();
    }
}
