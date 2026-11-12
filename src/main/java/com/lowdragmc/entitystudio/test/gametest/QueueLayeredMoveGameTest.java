package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileReport;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.LayeredMoveClass;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphAssets;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Queue Layered Move finds the graph where the body's mover runs it, and a queued move can be ended by its tag</b>
 * (doc 52 §4.19.21): a body whose tree carries a library of its own — a test's, a preview's — queued a move this side's
 * library had and its own did not, or failed one its own had; and a move a script queued carried no tag to be cancelled
 * by.
 */
@GameTestHolder(EntityStudio.MODID)
public final class QueueLayeredMoveGameTest {

    private static final String REF = "estest:queue/body_only";

    private QueueLayeredMoveGameTest() {}

    /**
     * ⭐ A movement graph only the body's own library has: this side's library has not got it, the body's queue makes it;
     * tagged, the move is ended by its tag (Cancel Features With Tag), and the body no longer carries it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoveIsMadeFromTheBodysLibraryAndEndedByItsTag(GameTestHelper helper) {
        CompileReport report = new CompileReport();
        CompiledMoveGraph graph = AresWitherQueenBoss.rotateToLook().compile(REF, report);
        assertTrue(helper, "it compiled: " + report.errors(), graph != null);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        ESAssets library = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.COMPILED_MOVE_GRAPH, ref -> REF.equals(ref) ? graph : null))
                .build();
        MoverPrefabs.giveBody(pig, ESMountFlags.CONTROL_ONLY, library, () -> {
            ESObject root = new ESObject("Mover");
            root.addComponent(new CharacterMovementComponent());
            return root;
        });
        MovementComponent mover = ESEntityRuntime.drivingMover(pig);
        if (mover == null) {
            helper.fail("no mover on the pig");
            return;
        }
        // ⚠️ the fixture installs the body's library as this side's too; taken away for the asking, and put back in the
        // same tick, so that only the body's own can answer
        ESAssets installed = ESAssets.server();
        LayeredMove made;
        try {
            ESAssets.installServer(ESAssets.NONE);
            assertTrue(helper, "this side's library has not got it", MoveGraphAssets.compiled(REF) == null);
            made = LayeredMoveClass.of(REF).create(pig);
        } finally {
            ESAssets.installServer(installed);
        }
        assertTrue(helper, "⭐ made from the body's own library", made != null);

        GameplayTag tag = GameplayTag.of("move.test.queued");
        made.tagged(tag);
        assertTrue(helper, "queued", mover.queueLayeredMove(made));
        assertTrue(helper, "⭐ ended by its tag", mover.cancelFeaturesWithTag(tag, true));
        assertTrue(helper, "and nothing left to end", !mover.cancelFeaturesWithTag(tag, true));
        helper.succeed();
    }
}
