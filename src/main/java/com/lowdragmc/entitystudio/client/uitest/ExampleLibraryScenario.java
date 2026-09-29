package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.neoforged.neoforge.client.ClientCommandHandler;

import java.util.List;

/**
 * <b>Every example, built again into the library it is given</b> — {@code /entitystudio_example} for each, typed as a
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
@LDLRegisterClient(name = "es_regen_examples", group = "entitystudio_tools", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ExampleLibraryScenario implements UIScenario {

    /** Every argument {@code /entitystudio_example} takes. */
    private static final List<String> EXAMPLES = List.of("character", "sword", "sword_strafe", "withered",
            "ares_wither_queen", "ribbon", "skirt", "knockup", "leash", "spider", "gas", "java_gas", "withered_gas");

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "tools").guiScale(2).scenarioTimeoutMs(900_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        for (String example : EXAMPLES) {
            s.settleMs(500).step("/entitystudio_example " + example, ctx -> {
                long before = System.currentTimeMillis();
                ctx.require("the command ran", ClientCommandHandler.runCommand("entitystudio_example " + example));
                ctx.log(example + " built in " + (System.currentTimeMillis() - before) + " ms");
            });
        }
    }
}
