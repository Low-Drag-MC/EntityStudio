package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.debug.ControllerDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/**
 * What the debugger reads off a controller on the server: its two lock counters (its aim is the body's rotation,
 * which the client has). Unreal's {@code AController::DisplayDebug} prints only the controller's and pawn's names;
 * the counters are ours, because a lock taken on the wrong side shows nowhere else.
 */
public final class ControllerReading implements ComponentReading<ControllerComponent, ControllerDebugSnapshot> {

    public static final ControllerReading INSTANCE = new ControllerReading();

    private ControllerReading() {}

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
