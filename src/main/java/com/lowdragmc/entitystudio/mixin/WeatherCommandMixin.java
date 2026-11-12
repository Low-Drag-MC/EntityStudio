package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.WeatherCommand;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** {@code /weather} typed in a sandbox is that sandbox's weather (doc 63 §5.1) — vanilla always sets the overworld's. */
@Mixin(WeatherCommand.class)
public abstract class WeatherCommandMixin {

    @WrapOperation(
            method = {"setClear", "setRain", "setThunder"},
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/MinecraftServer;overworld()Lnet/minecraft/server/level/ServerLevel;"))
    private static ServerLevel entitystudio$theSandboxsWeather(
            MinecraftServer server,
            Operation<ServerLevel> original,
            @Local(argsOnly = true) CommandSourceStack source) {
        return source.getLevel() instanceof SandboxLevel sandbox ? sandbox : original.call(server);
    }
}
