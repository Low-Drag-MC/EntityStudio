package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReadings;
import com.lowdragmc.entitystudio.runtime.debug.DebugReadings;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a {@link ComponentDebugger} is looking at</b>: one component on one body, this client's copy
 * of it, and the newest reading the server took of it.
 *
 * <p>A window's tab keeps one for as long as it is open and {@link #retarget retargets} it when it
 * follows the crosshair to another body; {@code F3 + E} makes one per component per frame. Both are
 * cheap — the client copy is found once and kept while it is still on its tree.
 *
 * @param <C> the component class — or interface — the debugger was registered for
 */
public final class DebugContext<C> {

    /** Where the server's side of the answer stands. */
    public enum ServerState {
        /** Nothing the server could read applies to this component — it is a client-only answer. */
        NOT_ASKED,
        /** Asked, and nothing has come back yet. */
        WAITING,
        /** The server read it. */
        FOUND,
        /** The server has no such component — see {@link ComponentAddress} for when that happens. */
        NOT_FOUND,
        /** The server will not say: debugging needs a singleplayer world or operator permission. */
        REFUSED
    }

    private Entity entity;
    private ComponentAddress address;
    @Nullable
    private ESComponent local;
    /** Whether any server reading applies — fixed by the component's class. */
    private final boolean asksServer;

    private DebugContext(Entity entity, ComponentAddress address, ESComponent local) {
        this.entity = entity;
        this.address = address;
        this.local = local;
        this.asksServer = !ComponentReadings.forClass(local.getClass()).isEmpty();
    }

    /**
     * A context for a component this client has.
     *
     * @return null when it is on no body's mount, so nothing could name it to the server
     */
    @Nullable
    public static <C> DebugContext<C> of(ESComponent component) {
        ComponentAddress address = ComponentAddress.of(component);
        Entity host = address == null ? null : component.owner().tree().host();
        return host == null ? null : new DebugContext<>(host, address, component);
    }

    /** The component, as this debugger's type — for a debugger in the component's chain. */
    @SuppressWarnings("unchecked")
    <D> DebugContext<D> as() {
        return (DebugContext<D>) this;
    }

    // ---------------------------------------------------------------------------------- reading

    /** Which component this is. */
    public ComponentAddress address() {
        return address;
    }

    /** This client's copy of the body. */
    public Entity entity() {
        return entity;
    }

    /**
     * <b>This client's own copy</b> of the component — what this machine predicts, plays and draws.
     *
     * @return null when this client's copy of the body no longer has it
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public C local() {
        ESComponent component = local;
        if (component == null || component.owner() == null || component.owner().tree() == null
                || component.owner().tree().host() != entity) {
            // ⚠️ A body that is gone — removed, or left behind in a level this client has left (a new
            // LocalPlayer replaces the old one on respawn and on changing dimension, with the same id) —
            // is not looked through: resolving goes via its level's runtime, and asking for an unloaded
            // level's runtime puts one back for it, holding the whole world.
            if (entity.isRemoved() || entity.level() != net.minecraft.client.Minecraft.getInstance().level) {
                local = null;
                return null;
            }
            // gone from its tree — the mount was rebuilt: look again
            component = address.resolveOn(entity);
            local = component;
        }
        return (C) component;
    }

    /**
     * <b>The newest reading the server took</b> of this component, of one kind.
     *
     * @return null while none has arrived, or when the server had nothing of that kind to say
     */
    @Nullable
    public <R> R reading(ComponentReading<? super C, R> reading) {
        DebugReadings readings = DebugReceiver.latest(address);
        return readings == null ? null : readings.get(reading);
    }

    /** Where the server's answer stands. */
    public ServerState serverState() {
        if (!asksServer) {
            return ServerState.NOT_ASKED;
        }
        if (DebugReceiver.refused()) {
            return ServerState.REFUSED;
        }
        DebugReadings readings = DebugReceiver.latest(address);
        if (readings == null) {
            return ServerState.WAITING;
        }
        return readings.found() ? ServerState.FOUND : ServerState.NOT_FOUND;
    }

    // --------------------------------------------------------------------------- for the surfaces

    /**
     * Asks the server for readings of this component for another frame — what a surface calls each
     * frame it shows it. Nothing is asked for a component no server reading applies to.
     */
    public void want() {
        if (asksServer) {
            DebugReceiver.want(address);
        }
    }

    /**
     * Points it at the same place on another body.
     *
     * @return false when that body has no component there, and nothing changed
     */
    boolean retarget(Entity other) {
        if (other == entity) {
            return true;
        }
        ComponentAddress moved = address.onEntity(other.getId());
        ESComponent found = moved.resolveOn(other);
        if (found == null || local == null || found.getClass() != local.getClass()) {
            return false;
        }
        entity = other;
        address = moved;
        local = found;
        return true;
    }
}
