package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.debug.ControllerDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/**
 * <b>What the server reads off a controller</b>: its own two lock counters. The rest of a controller —
 * where it aims — is the body's rotation, which the client already has.
 *
 * <p>Unreal's {@code AController::DisplayDebug} prints only {@code CONTROLLER <name> Pawn <name>}
 * ({@code Controller.cpp:720-738}); the counters are ours to add, because a lock taken on the wrong side is
 * the one controller fault nothing else shows — see {@link ControllerDebugSnapshot}.
 */
public final class ControllerReading implements ComponentReading<ControllerComponent, ControllerDebugSnapshot> {

    public static final ControllerReading INSTANCE = new ControllerReading();

    private ControllerReading() {
    }

    @Override
    public String id() {
        return "es:controller";
    }

    @Override
    public Class<ControllerComponent> target() {
        return ControllerComponent.class;
    }

    @Override
    public StreamCodec<? super RegistryFriendlyByteBuf, ControllerDebugSnapshot> codec() {
        return ControllerDebugSnapshot.STREAM_CODEC;
    }

    @Override
    public ControllerDebugSnapshot read(ControllerComponent controller) {
        return new ControllerDebugSnapshot(controller.ignoreMoveInputCount(), controller.ignoreLookInputCount());
    }
}
