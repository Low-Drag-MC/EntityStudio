package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTagLibrary;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>The gameplay tag library in a running script</b> — Unreal's {@code UBlueprintGameplayTagLibrary} as members
 * ({@link GameplayTagLibrary}): what each answers is {@code GameplayTagLibraryTest}'s; this is the crossing — a tag,
 * a container, a list of tags and a query each going onto a wire as its pin carries it and read back on the far side
 * as the value it was, through a chain of calls that only works if every hop does.
 */
@GameTestHolder(EntityStudio.MODID)
public final class GameplayTagLibraryGameTest {

    private GameplayTagLibraryGameTest() {}

    /** Places {@code name} of the library, off the exec line. */
    private static NodeModel call(CustomGraphModelImpl model, String name, float x, float y) {
        return GraphAuthoring.addFunction(model, GameplayTagLibrary.class, name, new Vector2f(x, y));
    }

    /**
     * ⭐ A container made from a tag, added to, taken apart into a list and made again; a query made from it and asked
     * of the remade one — each value crossing a wire between two calls, so a hop that dropped or garbled one shows.
     * And a call given nothing is handed the empty tag and the empty container, not nothing: it answers, not throws.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void tagsCrossWiresBetweenLibraryCalls(GameTestHelper helper) {
        WarnOnce.forget();
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel[] last = {GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f())};
        float[] x = {300};
        BiConsumer<String, NodeModel> keep = (variable, from) -> {
            NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x[0], 0));
            x[0] += 300;
            GraphAuthoring.setOption(set, "varName", variable);
            GraphAuthoring.wire(model, from, MemberNodes.RESULT, set, "value");
            GraphAuthoring.wire(model, last[0], "next", set, "trigger");
            last[0] = set;
        };

        NodeModel matches = call(model, "matchesTag", 0, 300);
        GraphAuthoring.setInputConstant(matches, "tagOne", "state.armed");
        GraphAuthoring.setInputConstant(matches, "tagTwo", "state");
        keep.accept("matches", matches);

        NodeModel fromTag = call(model, "makeGameplayTagContainerFromTag", 0, 500);
        GraphAuthoring.setInputConstant(fromTag, "singleTag", "state.armed");
        NodeModel added = call(model, "addGameplayTag", 300, 500);
        GraphAuthoring.wire(model, fromTag, MemberNodes.RESULT, added, "tagContainer");
        GraphAuthoring.setInputConstant(added, "tag", "ability.attack.heavy");
        NodeModel split = call(model, "breakGameplayTagContainer", 600, 500);
        GraphAuthoring.wire(model, added, MemberNodes.RESULT, split, "gameplayTagContainer");
        keep.accept("list", split);
        NodeModel remade = call(model, "makeGameplayTagContainerFromArray", 900, 500);
        GraphAuthoring.wire(model, split, MemberNodes.RESULT, remade, "gameplayTags");
        NodeModel count = call(model, "getNumGameplayTagsInContainer", 1200, 500);
        GraphAuthoring.wire(model, remade, MemberNodes.RESULT, count, "tagContainer");
        keep.accept("count", count);

        NodeModel query = call(model, "makeGameplayTagQueryMatchAllTags", 600, 700);
        GraphAuthoring.wire(model, added, MemberNodes.RESULT, query, "inTags");
        NodeModel asked = call(model, "doesContainerMatchTagQuery", 900, 700);
        GraphAuthoring.wire(model, remade, MemberNodes.RESULT, asked, "tagContainer");
        GraphAuthoring.wire(model, query, MemberNodes.RESULT, asked, "tagQuery");
        keep.accept("queryOk", asked);
        NodeModel stricter = call(model, "makeGameplayTagQueryMatchAllTags", 600, 900);
        GraphAuthoring.setInputConstant(stricter, "inTags", "state.armed, state.stunned");
        NodeModel refused = call(model, "doesContainerMatchTagQuery", 900, 900);
        GraphAuthoring.wire(model, remade, MemberNodes.RESULT, refused, "tagContainer");
        GraphAuthoring.wire(model, stricter, MemberNodes.RESULT, refused, "tagQuery");
        keep.accept("queryRefused", refused);

        // nothing at all arrives: a wire from a lookup that found nothing
        NodeModel nobody = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f(0, 1300));
        GraphAuthoring.setInputConstant(nobody, "path", "no_such_object");
        NodeModel nothingName = call(model, "getTagName", 300, 1300);
        GraphAuthoring.wire(model, nobody, MemberNodes.RESULT, nothingName, "gameplayTag");
        keep.accept("nothingName", nothingName);
        NodeModel nothingCount = call(model, "getNumGameplayTagsInContainer", 300, 1500);
        GraphAuthoring.wire(model, nobody, MemberNodes.RESULT, nothingCount, "tagContainer");
        keep.accept("nothingCount", nothingCount);
        // what arrives cannot be read as one: a query typed wrong
        NodeModel badQuery = call(model, "isTagQueryEmpty", 300, 1700);
        GraphAuthoring.setInputConstant(badQuery, "tagQuery", "all(");
        keep.accept("badQuery", badQuery);
        CompoundTag script = model.serializeNBT(Platform.getFrozenRegistry());

        ScriptMembersGameTest.Run run = ScriptMembersGameTest.run(helper, script);
        assertEq(helper, "Matches Tag: state.armed is under state", true, run.read("matches"));
        assertEq(
                helper,
                "a container crossed two wires and came apart into the tags' names, in order",
                List.of("state.armed", "ability.attack.heavy"),
                run.read("list"));
        assertEq(helper, "the list of names crossed back and was made a container of both tags", 2, run.read("count"));
        assertEq(
                helper,
                "a query made on one side of a wire held for the container remade on the other",
                true,
                run.read("queryOk"));
        assertEq(helper, "and one it does not satisfy did not", false, run.read("queryRefused"));
        assertEq(helper, "a tag nothing arrived for is the empty tag, named nothing", "", run.read("nothingName"));
        assertEq(helper, "a container nothing arrived for is an empty one", 0, run.read("nothingCount"));
        assertEq(helper, "a query that cannot be read is the empty query", true, run.read("badQuery"));
        // ⚠️ before the tag types had zeros, each of these was handed null and threw — and the first two still came
        // out right, as the zeros of a call not made: the warning is what tells the two apart
        for (String name : List.of("getTagName", "getNumGameplayTagsInContainer", "isTagQueryEmpty")) {
            assertTrue(
                    helper,
                    name + " was handed a value and threw nothing",
                    !WarnOnce.saidAny("member-threw:" + ScriptMembers.ref(GameplayTagLibrary.class, name) + ":"));
        }
        assertTrue(helper, "and the script never gave up", !run.runner().hasFailed());
        helper.succeed();
    }

    /** ⭐ The library is offered in every kind of graph — its functions are static and need no target — under Tags. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theLibraryIsOfferedEverywhere(GameTestHelper helper) {
        Member matches = ScriptMembers.of(GameplayTagLibrary.class).function("matchesTag");
        for (Class<?> graphType : List.of(EsScriptGraph.class, EsAbilityGraph.class)) {
            List<Member> tags =
                    new ArrayList<>(ScriptMembers.byCategory(graphType).getOrDefault("es_tags", List.of()));
            assertTrue(helper, graphType.getSimpleName() + " offers Matches Tag under Tags", tags.contains(matches));
        }
        helper.succeed();
    }
}
