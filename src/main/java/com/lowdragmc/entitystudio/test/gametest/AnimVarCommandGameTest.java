package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.blueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** {@code /es param} and {@code /es flag}: which bodies they reach, and what they say about replication. */
@GameTestHolder(EntityStudio.MODID)
public final class AnimVarCommandGameTest {

    private AnimVarCommandGameTest() {}

    /**
     * Any entity playing an animation blueprint is a target — named by a selector, or the nearest when none is — and a
     * variable nobody ticked Replicate is reported as changed on the server only. Both commands once searched studio
     * bodies alone: a pig, a player or a living body wearing a prefab was "no studio_entity nearby".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void paramAndFlagReachAnyEntityPlayingABlueprint(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(2, 2, 2));
        AnimationBlueprintComponent component = giveBlueprint(pig, blueprint(new AnimGraph()), clipLibrary());
        List<String> said = new ArrayList<>();
        var server = helper.getLevel().getServer();
        CommandSourceStack source = server.createCommandSourceStack()
                .withSource(listener(said))
                .withLevel(helper.getLevel())
                .withPosition(pig.position());

        server.getCommands().performPrefixedCommand(source, "es param Speed 2.5 " + pig.getStringUUID());
        assertEq(helper, "set on the pig named", 2.5f, component.animContext().getFloat("Speed", -1f), 1e-6f);
        assertTrue(
                helper,
                "and said so, with the variable staying on the server: " + said,
                said.stream()
                        .anyMatch(line ->
                                line.startsWith("Speed = 2.5 on #" + pig.getId()) && line.contains("not replicated")));

        server.getCommands().performPrefixedCommand(source, "es flag Armed true " + pig.getStringUUID());
        assertTrue(helper, "a flag too", component.animContext().getBool("Armed", false));

        server.getCommands().performPrefixedCommand(source, "es param Speed 4");
        assertEq(
                helper,
                "with no target, the nearest",
                4f,
                component.animContext().getFloat("Speed", -1f),
                1e-6f);
        helper.succeed();
    }

    private static CommandSource listener(List<String> said) {
        return new CommandSource() {
            @Override
            public void sendSystemMessage(Component component) {
                said.add(component.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
    }
}
