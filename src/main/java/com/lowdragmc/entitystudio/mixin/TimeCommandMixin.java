package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.TimeCommand;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.List;

/**
 * A sandbox keeps a clock of its own (doc 63 §5.1): {@code /time} typed inside sets only it, and typed anywhere else
 * leaves the sandboxes be — vanilla sets every level.
 */
@Mixin(TimeCommand.class)
public abstract class TimeCommandMixin {

    @WrapOperation(method = {"setTime", "addTime"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;getAllLevels()Ljava/lang/Iterable;"))
    private static Iterable<ServerLevel> entitystudio$sandboxesKeepTheirClocks(MinecraftServer server,
                                                                              Operation<Iterable<ServerLevel>> original,
                                                                              @Local(argsOnly = true)
                                                                              CommandSourceStack source) {
        if (source.getLevel() instanceof SandboxLevel sandbox) {
            return List.of(sandbox);
        }
        List<ServerLevel> levels = new ArrayList<>();
        for (ServerLevel level : original.call(server)) {
            if (!(level instanceof SandboxLevel)) {
                levels.add(level);
            }
        }
        return levels;
    }
}
