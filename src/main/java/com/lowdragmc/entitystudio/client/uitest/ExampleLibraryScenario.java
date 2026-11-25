package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.List;
import net.minecraft.client.gui.screens.ChatScreen;
import net.neoforged.neoforge.client.ClientCommandHandler;

/**
 * <b>Every example, built again into the library it is given</b> — {@code /es example} for each, typed as a
 * person types it. What a change to the examples' generators, or to the nodes they are drawn from, is followed by: the
 * library's copies were written by the old code and go on naming whatever it named.
 *
 * <p>⚠️ <b>It asserts nothing</b> and belongs to no sweep: it writes the examples into the library it is seeded with,
 * {@code -PldTest=es_regen_examples -PldTestJobs=1 -PldTestHeadless -PldMpSeedFrom=<run dir>/ldlib2}, and what it wrote
 * is taken from {@code runs/uiTestShard0/ldlib2} back to wherever it is wanted. The scenarios that test an example
 * build their own copy under their own name.
 *
 * <p>No source is imported again: the command builds from the library's own imports, as it does for a person.
 */
@LDLRegisterClient(
        name = "es_regen_examples",
        group = "entitystudio_tools",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ExampleLibraryScenario implements UIScenario {

    /** Every argument {@code /es example} takes. */
    private static final List<String> EXAMPLES = List.of(
            "character",
            "sword",
            "sword_strafe",
            "ares_wither_queen",
            "ares_wither_queen_boss",
            "snow_sword",
            "ribbon",
            "skirt",
            "knockup",
            "leash",
            "spider",
            "spider_rig",
            "spider_rig_graph",
            "rig_arm",
            "sequence_rig_arm",
            "sequence_wave",
            "gas",
            "java_gas",
            "watcher",
            "physics",
            "sequence",
            "cloth");

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "tools")
                .guiScale(2)
                .scenarioTimeoutMs(900_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        for (String example : EXAMPLES) {
            s.settleMs(500).step("/es example " + example, ctx -> {
                long before = System.currentTimeMillis();
                // ⚠️ through the dispatcher for its answer: Run Command says only whether the command exists, and a
                // generator that threw is caught by the command and answered as 0 — a half-built example otherwise
                // passes, and is what gets copied into a library
                int built;
                try {
                    built = ClientCommandHandler.getDispatcher()
                            .execute("es example " + example, ClientCommandHandler.getSource());
                } catch (CommandSyntaxException e) {
                    throw new IllegalStateException(e.getMessage(), e);
                }
                ctx.require(example + " was built — see the chat line above for what stopped it", built == 1);
                ctx.log(example + " built in " + (System.currentTimeMillis() - before) + " ms");
            });
        }
        s.settleMs(500).step("open the chat, to see the last example's lines", ctx -> ctx.mc()
                .setScreen(new ChatScreen("")));
        s.screenshot("example_lines");
        s.step("close the chat", ctx -> ctx.mc().setScreen(null));
    }
}
