package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagLibrary;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.notify.TagWindowNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>Tags on a body, end to end</b>: a montage's {@code Tag Window} holds a tag on the entity's
 * ability system component while it is open, a script reads it with the tag nodes every tick,
 * hears it move with {@code On Tag Changed}, and puts a replicated tag of its own there — all on
 * an entity, through the components that listen, with nothing hand-fired.
 *
 * <p>The window is {@code state.uncancelable} over 0.2–0.6 s of a 1 s montage; the script's own
 * tag is {@code boss.phase}. What the nodes are asked is hierarchical throughout: the entry is on
 * {@code state}, the count is of {@code state}, the query names {@code state}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class TagNodesGameTest {

    private static final String SCRIPT_REF = "file(./ldlib2/assets/entitystudio/scripts/tags.es_script.nbt)";
    private static final String MONTAGE_REF = "file(./ldlib2/assets/entitystudio/montages/tagged.es_montage.nbt)";
    private static final GameplayTag UNCANCELABLE = GameplayTag.of("state.uncancelable");
    private static final GameplayTag PHASE = GameplayTag.of("boss.phase");

    private TagNodesGameTest() {}

    // ---- the script ----

    private static CompoundTag tagScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        // Begin Play -> Add Loose Gameplay Tag(boss.phase, replicated) -> added = its answer -> Play Montage
        //     -> played = instanceId
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel addPhase = GraphAuthoring.addFunction(
                model, AbilitySystemComponent.class, "addLooseGameplayTag", new Vector2f(200, 0));
        setInputConstant(addPhase, "gameplayTag", PHASE.name());
        setInputConstant(addPhase, "shouldReplicate", true);
        wire(model, begin, "next", addPhase, "trigger");
        NodeModel setAdded = setFrom(model, "added", addPhase, MemberNodes.RESULT, 400, 0);
        wire(model, addPhase, "next", setAdded, "trigger");
        NodeModel play = playMontage(model, 600, 0);
        setInputConstant(play, "montageToPlay", MONTAGE_REF);
        wire(model, setAdded, "next", play, "trigger");
        NodeModel setPlayed = setPlayed(model, "played", play, "instanceId", 800, 0);
        wire(model, play, "next", setPlayed, "trigger");

        // Tick -> has = Has Tag(state.uncancelable); stateCount = Get Tag Count(state);
        //         owned = Get Owned Tags; queryOk = Tag Query(allOf(any(state), any(boss.phase)));
        //         matches = Matches Tag(state.uncancelable, state) — the tag library's, Unreal's MatchesTag;
        //         hasAll = Has All Tags(state, boss)
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 300));
        NodeModel has = GraphAuthoring.addFunction(
                model, AbilitySystemComponent.class, "hasMatchingGameplayTag", new Vector2f(200, 450));
        setInputConstant(has, "tagToCheck", UNCANCELABLE.name());
        NodeModel setHas = setFrom(model, "has", has, MemberNodes.RESULT, 300, 300);
        wire(model, tick, "next", setHas, "trigger");
        NodeModel count = GraphAuthoring.addFunction(
                model, AbilitySystemComponent.class, "getGameplayTagCount", new Vector2f(400, 450));
        setInputConstant(count, "gameplayTag", "state");
        NodeModel setCount = setFrom(model, "stateCount", count, MemberNodes.RESULT, 500, 300);
        wire(model, setHas, "next", setCount, "trigger");
        NodeModel owned = GraphAuthoring.addFunction(
                model, AbilitySystemComponent.class, "getOwnedGameplayTags", new Vector2f(600, 450));
        NodeModel setOwned = setFrom(model, "owned", owned, MemberNodes.RESULT, 700, 300);
        wire(model, setCount, "next", setOwned, "trigger");
        NodeModel query = GraphAuthoring.addFunction(
                model, AbilitySystemComponent.class, "matchesGameplayTagQuery", new Vector2f(800, 450));
        setInputConstant(query, "tagQuery", "allOf(any(state), any(boss.phase))");
        NodeModel setQuery = setFrom(model, "queryOk", query, MemberNodes.RESULT, 900, 300);
        wire(model, setOwned, "next", setQuery, "trigger");
        NodeModel matches =
                GraphAuthoring.addFunction(model, GameplayTagLibrary.class, "matchesTag", new Vector2f(1000, 450));
        setInputConstant(matches, "tagOne", UNCANCELABLE.name());
        setInputConstant(matches, "tagTwo", "state");
        NodeModel setMatches = setFrom(model, "matches", matches, MemberNodes.RESULT, 1100, 300);
        wire(model, setQuery, "next", setMatches, "trigger");
        NodeModel hasAll = GraphAuthoring.addFunction(
                model, AbilitySystemComponent.class, "hasAllMatchingGameplayTags", new Vector2f(1200, 450));
        setInputConstant(hasAll, "tagContainer", "state, boss");
        NodeModel setHasAll = setFrom(model, "hasAll", hasAll, MemberNodes.RESULT, 1300, 300);
        wire(model, setMatches, "next", setHasAll, "trigger");

        // On Tag Changed(state) -> changedTag, changedCount, changedHeld
        NodeModel changed = addEvent(
                model,
                com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent.ON_TAG_CHANGED,
                new Vector2f(0, 700));
        setFilter(changed, "tag", "state");
        NodeModel setTag = setFrom(model, "changedTag", changed, "tag", 300, 700);
        wire(model, changed, "next", setTag, "trigger");
        NodeModel setChangedCount = setFrom(model, "changedCount", changed, "count", 500, 700);
        wire(model, setTag, "next", setChangedCount, "trigger");
        NodeModel setHeld = setFrom(model, "changedHeld", changed, "held", 700, 700);
        wire(model, setChangedCount, "next", setHeld, "trigger");
        // and one on a tag that never moves
        NodeModel quiet = addEvent(
                model,
                com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent.ON_TAG_CHANGED,
                new Vector2f(0, 900));
        setFilter(quiet, "tag", "somebody.else");
        wire(model, quiet, "next", setFrom(model, "wrong", quiet, "count", 300, 900), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A 1 s montage with a tag window over 0.2–0.6 s. */
    private static Montage tagged() {
        return ESGameTestHelpers.montageOf(
                "tagged",
                "swing",
                1f,
                List.of(new MontageSection("A", 0f)),
                new MontageBlend(0.1f, AlphaBlendOption.LINEAR, ""),
                true,
                NotifyEvent.state(1, 0.2f, 0.4f, 0, new TagWindowNotify(UNCANCELABLE)));
    }

    private static int frames;

    private static void until(
            GameTestHelper helper,
            net.minecraft.world.entity.Entity pig,
            String what,
            java.util.function.BooleanSupplier done,
            int limit) {
        int deadline = frames + limit;
        while (!done.getAsBoolean() && frames < deadline) {
            frameThenTick(pig);
            frames++;
        }
        assertTrue(helper, what + " (by frame " + frames + ", limit " + deadline + ")", done.getAsBoolean());
    }

    private record Fixture(
            net.minecraft.world.entity.Entity pig,
            AnimationBlueprintComponent blueprint,
            ScriptComponent script,
            AbilitySystemComponent system) {}

    private static Fixture fixture(GameTestHelper helper, Montage montage) {
        CompoundTag script = tagScript();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                montageSlotBlueprint("idle"),
                clipLibrary(
                        ref -> "swing".equals(ref)
                                ? constX("swing", "spine", 7f, 1f, false)
                                : constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    root.addComponent(new AbilitySystemComponent());
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        AbilitySystemComponent system = AbilitySystems.of(pig);
        assertTrue(helper, "the script rides beside the blueprint", scripted != null);
        assertTrue(helper, "the entity's ability system is found from the entity", system != null);
        assertTrue(helper, "and from the animated object", AbilitySystems.of(component.owner()) == system);
        frames = 0;
        return new Fixture(pig, component, scripted, system);
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagWindowIsReadHeardAndCountedByTheScript(GameTestHelper helper) {
        Fixture f = fixture(helper, tagged());
        until(
                helper,
                f.pig,
                "Begin Play played the montage",
                () -> f.script.runner() != null && f.script.runner().variable("played") instanceof Integer id && id > 0,
                3);
        EsScriptRunner runner = f.script.runner();
        assertEq(
                helper, "the server is the authority, so the replicated add was taken", true, runner.variable("added"));
        assertTrue(
                helper,
                "and it is in the replicated layer",
                f.system.replicatedTags().hasTagExact(PHASE));
        assertTrue(
                helper,
                "Matches Tag: state.uncancelable is under state",
                Boolean.TRUE.equals(runner.variable("matches")));
        assertTrue(helper, "an entry on a tag that never moves stayed quiet", runner.variable("wrong") == null);

        // a server entity: the montage advances a twentieth of a second per tick, so 0.2 s is four ticks
        until(
                helper,
                f.pig,
                "the window opened and Has Tag says so",
                () -> Boolean.TRUE.equals(runner.variable("has")),
                8);
        assertTrue(helper, "not before its instant: " + frames, frames >= 4);
        assertTrue(
                helper,
                "the component holds it, locally",
                f.system.hasTag(UNCANCELABLE) && f.system.localTags().hasTagExact(UNCANCELABLE));
        assertEq(helper, "Get Tag Count(state) counts the window", 1, runner.variable("stateCount"));
        assertTrue(
                helper,
                "Get Owned Tags lists both: " + runner.variable("owned"),
                runner.variable("owned") instanceof String owned
                        && owned.contains(UNCANCELABLE.name())
                        && owned.contains(PHASE.name()));
        assertEq(helper, "the query over both layers holds", true, runner.variable("queryOk"));
        assertEq(helper, "Has All Tags(state, boss), hierarchically", true, runner.variable("hasAll"));
        assertEq(
                helper, "On Tag Changed(state) heard the child open, as state", "state", runner.variable("changedTag"));
        assertEq(helper, "with state's count", 1, runner.variable("changedCount"));
        assertEq(helper, "held", true, runner.variable("changedHeld"));

        until(
                helper,
                f.pig,
                "the window closed at 0.6 s and Has Tag says so",
                () -> Boolean.FALSE.equals(runner.variable("has")),
                12);
        assertTrue(helper, "the component let go", !f.system.hasTag(UNCANCELABLE));
        assertEq(helper, "On Tag Changed heard the close", false, runner.variable("changedHeld"));
        assertEq(helper, "with a count of zero", 0, runner.variable("changedCount"));
        assertEq(helper, "the query no longer holds", false, runner.variable("queryOk"));
        assertTrue(helper, "the replicated tag is untouched by the window", f.system.hasTag(PHASE));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    /**
     * A script variable declared as a tag, a tag set or a query is the {@code TAG} kind: stored as
     * its text, saved as a string, read back under the same declaration and refused under another
     * — what lets a prefab expose "which tag this instance blocks on" as an Inspector row.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagVariableIsItsOwnKind(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var tag = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase)
                model.createVariable(
                        "blockedBy",
                        com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles.TAG,
                        "",
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var tags = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase)
                model.createVariable(
                        "blockedByAny",
                        com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles.TAG_CONTAINER,
                        "",
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var query = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase)
                model.createVariable(
                        "gate",
                        com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles.TAG_QUERY,
                        "",
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var number = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase)
                model.createVariable(
                        "count",
                        Float.class,
                        0f,
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var kinds = com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds.class;
        var tagKind = com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds.TAG;
        assertTrue(
                helper,
                "a tag variable is the tag kind",
                com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds.forDeclaration(tag) == tagKind);
        assertTrue(
                helper,
                "a tag set variable too",
                com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds.forDeclaration(tags) == tagKind);
        assertTrue(
                helper,
                "and a query",
                com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds.forDeclaration(query) == tagKind);
        assertTrue(
                helper,
                "a number is not",
                com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds.forDeclaration(number) != tagKind);
        // stored as text, saved as a string, read back under the same declaration
        Object stored = tagKind.stored(UNCANCELABLE.name(), null, tag);
        assertEq(helper, "stored as the name", UNCANCELABLE.name(), stored);
        assertTrue(helper, "an empty value is cleared", tagKind.stored("", null, tag) == null);
        CompoundTag saved = com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds.wrap(tagKind, stored, tag);
        assertEq(
                helper,
                "read back under the tag declaration",
                UNCANCELABLE.name(),
                com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds.unwrap(saved, tag));
        assertTrue(
                helper,
                "and refused under a number's",
                com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds.unwrap(saved, number) == null);
        assertEq(helper, "what the script reads is the text", UNCANCELABLE.name(), tagKind.resolve(stored, null));
        assertTrue(helper, "not a reference into the tree", !tagKind.isReference());
        assertTrue(
                helper,
                kinds.getSimpleName() + " knows the kind by id",
                com.lowdragmc.entitystudio.runtime.script.ScriptVariableKinds.byId("tag") == tagKind);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A montage cut short inside a tag window lets go of the tag</b> — the reason a window
     * is the notify runtime's and not a script variable set on Begin and cleared on End.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageCutShortInsideATagWindowLetsGoOfTheTag(GameTestHelper helper) {
        Montage montage = ESGameTestHelpers.montageOf(
                "tagged",
                "swing",
                1f,
                List.of(new MontageSection("A", 0f)),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                true,
                NotifyEvent.state(1, 0.2f, 0.6f, 0, new TagWindowNotify(UNCANCELABLE)));
        Fixture f = fixture(helper, montage);
        until(
                helper,
                f.pig,
                "Begin Play played the montage",
                () -> f.script.runner() != null && f.script.runner().variable("played") instanceof Integer id && id > 0,
                3);
        until(helper, f.pig, "the window is open", () -> f.system.hasTag(UNCANCELABLE), 8);
        f.blueprint.montages().stop(0f, montage);
        until(helper, f.pig, "the tag went with the montage that held it", () -> !f.system.hasTag(UNCANCELABLE), 4);
        // the script's Tick reads on the next tick, after the frame that ended the window
        until(
                helper,
                f.pig,
                "and the graph saw it go",
                () -> Boolean.FALSE.equals(f.script.runner().variable("has")),
                2);
        helper.succeed();
    }
}
