package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import java.io.IOException;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A sandbox's entities are saved before it closes ({@code Sandboxes.finish}, {@code stopServer}), and not once more as
 * it does. Its chunks' storage is closed by then, and saving waits for entity chunks to load: one that needs a chunk
 * task to, or a task that reads the closed storage, would hold the server for good.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelSandboxMixin {

    @WrapOperation(
            method = "close",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/level/entity/PersistentEntitySectionManager;close()V"))
    private void entitystudio$closeWithoutSaving(
            PersistentEntitySectionManager<Entity> entities, Operation<Void> original) throws IOException {
        if ((Object) this instanceof SandboxLevel) {
            ((PersistentEntitySectionManagerAccessor) entities)
                    .entitystudio$permanentStorage()
                    .close();
        } else {
            original.call(entities);
        }
    }
}
