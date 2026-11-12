package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * {@link PrefabInstance#hostToWorld}: the tree's place in the level <b>as a frame sees it</b> — the
 * host's position and body angle interpolated between the last tick and this one.
 *
 * <p>Why it exists: an effect attached to a hand was smooth in the editor and stuttered in the game.
 * The pose and the objects' transforms were fine and per frame; the matrix that lifted them into the
 * level read the entity's tick position and tick angle, so the effect sat still for the frames of a
 * tick and jumped on the first frame of the next, while the body it hung from was drawn gliding.
 */
@GameTestHolder(EntityStudio.MODID)
public final class HostToWorldGameTest {

    private HostToWorldGameTest() {}

    /** A pig that moved one block along +x and turned a quarter turn since its last tick. */
    private static Pig pigMidStride(GameTestHelper helper) {
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        // ⚠️ Near the origin, whatever the batch put this structure: the host matrix is floats, and
        // at the fourteen million blocks out where a late batch lands, a float's step is a whole
        // block — half a block back cannot be told from the tick itself. (That is also why this
        // test failed one run in three before this line.) Nothing here needs the pig in bounds.
        pig.setPos(100.5, pig.getY(), 100.5);
        pig.xo = pig.getX() - 1.0;
        pig.yo = pig.getY();
        pig.zo = pig.getZ();
        pig.yBodyRot = 0f;
        pig.yBodyRotO = 90f;
        return pig;
    }

    private static Vector3f at(PrefabInstance tree, float partialTicks) {
        return tree.hostToWorld(new Matrix4f(), partialTicks).getTranslation(new Vector3f());
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHostMatrixIsWhereTheFrameDrawsTheBody(GameTestHelper helper) {
        Pig pig = pigMidStride(helper);
        PrefabInstance tree = MoverPrefabs.giveBody(pig, ESObject::new);
        assertTrue(helper, "the tree rides the pig", tree != null && tree.host() == pig);

        Vector3f atTick = at(tree, 1f);
        Vector3f midFrame = at(tree, 0.5f);
        Vector3f lastTick = at(tree, 0f);
        String seen = " (tick " + atTick + ", mid-frame " + midFrame + ", last tick " + lastTick + ")";
        assertTrue(helper, "1 is the tick itself" + seen, Math.abs(atTick.x - pig.getX()) < 1e-4f);
        assertTrue(helper, "0 is the last tick" + seen, Math.abs(lastTick.x - (pig.getX() - 1.0)) < 1e-4f);
        assertTrue(
                helper,
                "half way through the tick the matrix is half a block back — where the body is drawn" + seen,
                Math.abs(midFrame.x - (pig.getX() - 0.5)) < 1e-4f);

        // the body angle interpolates too: a quarter turn over the tick reads as an eighth mid-frame
        Quaternionf tick = tree.hostToWorld(new Matrix4f(), 1f).getNormalizedRotation(new Quaternionf());
        Quaternionf mid = tree.hostToWorld(new Matrix4f(), 0.5f).getNormalizedRotation(new Quaternionf());
        float turned =
                (float) Math.toDegrees(tick.difference(mid, new Quaternionf()).angle());
        assertTrue(
                helper,
                "the body angle is the frame's, not the tick's (45 degrees expected, " + turned + " seen)",
                Math.abs(turned - 45f) < 1f);
        // ⚠️ pigMidStride moved it to an absolute position, which is outside this structure — the
        // batch's next test would find a stray pig standing in its bounds and take it for its own
        pig.discard();
        helper.succeed();
    }
}
