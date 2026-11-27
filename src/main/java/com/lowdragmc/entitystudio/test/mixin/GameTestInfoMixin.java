package com.lowdragmc.entitystudio.test.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.StructureUtils;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Our GameTests wait for their whole scene, not only their structure.
 *
 * <p>GameTest forces the chunks under a test's structure and starts the test once those tick entities. Ours mostly
 * stand on {@code empty}, one block, and build their scene beside it: a floor and the entities on it, up to a dozen
 * blocks out. A scene that crossed into the next chunk could start before that chunk was ready; an entity spawned
 * there was never tracked, so nothing scanned or ticked it and no {@code EntityLeaveLevelEvent} came when it was
 * discarded, and whichever test the batch's layout put near a chunk's edge failed now and then. The chunks
 * {@link ESGameTestHelpers#SCENE_REACH} blocks round the structure are forced with it and waited for with it here: for
 * a test the batch runner lays out, before its clock starts, so its timeout does not count the wait (a test rerun in
 * place starts its clock first).
 *
 * <p>Only for this mod's tests; another mod's keeps vanilla's. Like vanilla's own wait for the structure's chunks, this
 * one has no limit: a forced chunk always comes to tick entities.
 *
 * <p>Left out of the jar with the tests it serves: {@code es.test.mixins.json} is applied only by the dev runs, which
 * pass it as {@code --fml.mixinConfig} (build.gradle).
 */
@Mixin(GameTestInfo.class)
public abstract class GameTestInfoMixin {

    @Shadow
    @Final
    private TestFunction testFunction;

    @Shadow
    @Final
    private ServerLevel level;

    @Shadow
    private StructureBlockEntity structureBlockEntity;

    @Inject(method = "prepareTestStructure", at = @At("RETURN"))
    private void entitystudio$forceTheScene(CallbackInfoReturnable<GameTestInfo> cir) {
        if (entitystudio$ours()) {
            entitystudio$scene(StructureUtils.getStructureBoundingBox(structureBlockEntity))
                    .intersectingChunks()
                    .forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, true));
        }
    }

    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/gametest/framework/StructureUtils;"
                                    + "getStructureBoundingBox(Lnet/minecraft/world/level/block/entity/StructureBlockEntity;)"
                                    + "Lnet/minecraft/world/level/levelgen/structure/BoundingBox;"))
    private BoundingBox entitystudio$waitForTheScene(StructureBlockEntity structure, Operation<BoundingBox> original) {
        BoundingBox box = original.call(structure);
        return entitystudio$ours() ? entitystudio$scene(box) : box;
    }

    @Unique
    private boolean entitystudio$ours() {
        return testFunction.structureName().startsWith(EntityStudio.MODID + ":");
    }

    @Unique
    private static BoundingBox entitystudio$scene(BoundingBox structure) {
        int reach = ESGameTestHelpers.SCENE_REACH;
        return structure.inflatedBy(reach, 0, reach);
    }
}
