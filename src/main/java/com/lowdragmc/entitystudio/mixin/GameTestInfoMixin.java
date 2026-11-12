package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.EntityStudio;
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
 * <b>Our GameTests wait for their whole scene, not only their structure</b> — test infrastructure.
 *
 * <p>GameTest forces the chunks under a test's structure and starts the test once those tick entities. Ours mostly
 * stand on {@code empty}, one block, and build their scene beside it — a floor and the entities on it, up to a dozen
 * blocks out. A scene that crossed into the next chunk could start before that chunk was ready: an entity spawned
 * there was never tracked, so nothing scanned or ticked it and no {@code EntityLeaveLevelEvent} came when it was
 * discarded, and whichever test the batch's layout put near a chunk's edge failed now and then (2026-10-01..04: the
 * overlap, sweep and targeting tests, then a despawn test). The chunks {@link #SCENE_REACH} blocks round the
 * structure are forced with it and waited for with it here — for a test the batch runner lays out, before its clock
 * starts, so its timeout does not count the wait (a test rerun in place starts its clock first).
 *
 * <p>Only for this mod's tests: another mod's, run in a pack with ours, keeps vanilla's. Like vanilla's own wait for
 * the structure's chunks, this one has no limit — a forced chunk always comes to tick entities.
 *
 * <p>⚠️ Ships, unlike the tests it serves (the jar leaves out {@code test/**}), so it names nothing of theirs:
 * {@code ESGameTestHelpers.SCENE_REACH} is the tests' own statement of the same number, and
 * {@code TestSceneGameTest} fails when this one covers less.
 */
@Mixin(GameTestInfo.class)
public abstract class GameTestInfoMixin {

    /** How far round its structure a test's scene may reach, in blocks. */
    @Unique
    private static final int SCENE_REACH = 12;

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
        return structure.inflatedBy(SCENE_REACH, 0, SCENE_REACH);
    }
}
