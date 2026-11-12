package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeDebugCommands;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Every {@link ComponentCommand} anyone has registered.</b> Global and append-only, as {@link ComponentReadings} is: an id
 * registered twice hands back the first registration, and says so.
 */
public final class ComponentCommands {

    private static final Map<String, ComponentCommand<?, ?>> BY_ID = new LinkedHashMap<>();
    /** {@link #BY_ID}, replaced whole on registration — the network thread decodes while setup is long over. */
    private static volatile Map<String, ComponentCommand<?, ?>> byIdView = Map.of();

    private ComponentCommands() {}

    /**
     * Adds a command. Call it from common setup, on both sides.
     *
     * @return what is registered under that id now — {@code command}, or whatever got there first
     */
    @SuppressWarnings("unchecked")
    public static synchronized <C, A> ComponentCommand<C, A> register(ComponentCommand<C, A> command) {
        ComponentCommand<?, ?> existing = BY_ID.get(command.id());
        if (existing != null) {
            if (existing != command) {
                WarnOnce.warn(
                        "debug-command-id-" + command.id(),
                        "a debugger command '{}' is already registered ({}); {} was not added",
                        command.id(),
                        existing,
                        command);
            }
            return (ComponentCommand<C, A>) existing;
        }
        BY_ID.put(command.id(), command);
        byIdView = Map.copyOf(BY_ID);
        return command;
    }

    /** The shipped ones — called from {@code EntityStudio}'s common setup. */
    public static void bootstrap() {
        StateTreeDebugCommands.register();
    }

    @Nullable
    public static ComponentCommand<?, ?> byId(String id) {
        return byIdView.get(id);
    }

    /**
     * Runs a command on the component it names, in {@code asker}'s own level — an entity id is a number a client can make up,
     * and the answer to one in another dimension is that there is nothing there. A component the command is not for is
     * skipped, as is a command that throws: this is the server thread.
     */
    public static void run(ServerPlayer asker, ComponentAddress address, ComponentCommand<?, ?> command, Object args) {
        ESComponent component = address.resolve(asker.level());
        if (component == null || !command.target().isInstance(component)) {
            return;
        }
        try {
            invoke(command, asker, component, args);
        } catch (Exception | LinkageError e) {
            WarnOnce.warn(
                    "debug-command-" + command.id(),
                    "the debugger's '{}' command failed on {}: {}",
                    command.id(),
                    component,
                    e);
        }
    }

    @SuppressWarnings("unchecked")
    private static <C, A> void invoke(
            ComponentCommand<C, A> command, ServerPlayer asker, Object component, Object args) {
        command.run(asker, (C) component, (A) args);
    }
}
