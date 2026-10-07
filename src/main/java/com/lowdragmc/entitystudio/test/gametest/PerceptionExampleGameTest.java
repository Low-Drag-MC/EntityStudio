package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.example.PerceptionExample;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionLibrary;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionSystem;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>The watcher's script</b> ({@link PerceptionExample}, doc 50 §6) on a body with no model: a noise from a pig
 * fourteen blocks off to its side has it go and look; turned that way, it sees the pig and goes to it — and tells its
 * team, so a second watcher that neither heard nor saw the pig comes to it too; a second pig, out of sight behind it,
 * hitting it from fifteen blocks off has it go to that one.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PerceptionExampleGameTest {

    private static final int DECK = 8;
    private static final String SCRIPT_REF = "estest:watcher";
    /** Near enough to the body it went to: a move to a body ends within about a block and a half. */
    private static final double NEAR = 3.0;

    private PerceptionExampleGameTest() {
    }

    @GameTest(template = "nav_area", batch = "perception_example", timeoutTicks = 900)
    @PrefixGameTestTemplate(false)
    public static void theWatcherGoesToWhatItHearsSeesAndFeels(GameTestHelper helper) {
        for (int x = 0; x <= 31; x++) {
            for (int z = 0; z <= 31; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
        StudioLivingEntity watcher = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(4, DECK + 1, 16));
        Vec3 start = helper.absoluteVec(new Vec3(4.5, DECK + 1, 16.5));
        // facing away from the pig — south, then turned by where the noise sends it
        watcher.moveTo(start.x, start.y, start.z, 0f, 0f);
        CompoundTag script = PerceptionExample.script();
        var tree = MoverPrefabs.giveBody(watcher, ESMountFlags.CONTROL_ONLY,
                ESAssets.builder().source(AssetSource.of(ESAssetKinds.SCRIPT,
                        ref -> SCRIPT_REF.equals(ref) ? script : null)).build(),
                () -> {
                    ESObject root = new ESObject("Watcher");
                    PerceptionExample.addBrain(root, SCRIPT_REF);
                    return root;
                });
        helper.assertTrue(tree != null, "the watcher's tree built");
        AIPerceptionComponent perception = tree.root().getComponent(AIPerceptionComponent.class);
        // a teammate out of the pig's earshot, looking away from it: only told
        StudioLivingEntity mate = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(2, DECK + 1, 28));
        Vec3 mateAt = helper.absoluteVec(new Vec3(2.5, DECK + 1, 28.5));
        mate.moveTo(mateAt.x, mateAt.y, mateAt.z, 0f, 0f);
        var mateTree = MoverPrefabs.giveBody(mate, ESMountFlags.CONTROL_ONLY,
                ESAssets.builder().source(AssetSource.of(ESAssetKinds.SCRIPT,
                        ref -> SCRIPT_REF.equals(ref) ? script : null)).build(),
                () -> {
                    ESObject root = new ESObject("Mate");
                    PerceptionExample.addBrain(root, SCRIPT_REF);
                    return root;
                });
        helper.assertTrue(mateTree != null, "the mate's tree built");
        // east of it, and north — behind it, and to its left once it has turned east
        Pig seen = pig(helper, 18, 16);
        Pig hitter = pig(helper, 4, 1);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    PerceptionSystem system = PerceptionSystem.existing(watcher.level());
                    helper.assertTrue(system != null && system.listener(perception) != null, "listening");
                    helper.assertTrue(watcher.onGround(), "standing");
                })
                .thenIdle(10)
                .thenExecute(() -> helper.assertTrue(perception.getCurrentlyPerceivedActors(AISenses.SIGHT).isEmpty(),
                        "facing south, it sees neither pig yet: "
                                + perception.getCurrentlyPerceivedActors(AISenses.SIGHT)))
                .thenExecute(() -> PerceptionLibrary.reportNoiseEvent(helper.getLevel(), seen.position(), 1f, seen,
                        0f, "oink"))
                .thenWaitUntil(() -> helper.assertTrue(perception.getCurrentlyPerceivedActors(AISenses.SIGHT)
                        .contains(seen), "gone to look, it sees the pig: at " + watcher.position()))
                .thenWaitUntil(() -> helper.assertTrue(watcher.distanceTo(seen) < NEAR,
                        "gone to the pig: " + watcher.distanceTo(seen)))
                .thenWaitUntil(() -> helper.assertTrue(mate.distanceTo(seen) < NEAR,
                        "and the mate, told by its team, after it: " + mate.distanceTo(seen)))
                // the first pig gone, or the two would go on telling each other where it is each time one sees it
                // again, and the last thing heard is where a watcher goes
                .thenExecute(() -> {
                    seen.discard();
                    watcher.hurt(helper.getLevel().damageSources().mobAttack(hitter), 1f);
                })
                .thenWaitUntil(() -> helper.assertTrue(watcher.distanceTo(hitter) < NEAR,
                        "gone to the one that hit it: " + watcher.distanceTo(hitter)))
                .thenSucceed();
    }

    private static Pig pig(GameTestHelper helper, int x, int z) {
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(x, DECK + 1, z));
        pig.setNoAi(true);
        pig.setSilent(true);
        return pig;
    }
}
