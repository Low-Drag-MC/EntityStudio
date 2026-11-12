package com.lowdragmc.entitystudio.runtime.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.core.statetree.StateTreeAnyEnum;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorDescriptions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeFloatInterval;
import com.lowdragmc.entitystudio.core.statetree.StateTreeGameplayTagConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchema;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>What the built-in nodes say about themselves</b> — each node's {@code GetDescription} as Unreal writes it
 * ({@code ue-builtin-nodes.md} §0.3 and per node), read through the English the game carries; a bound property is said by
 * the name Unreal gives its source. Also a node's title, the icons and colours, and that every built-in has a name and a
 * tooltip in both languages.
 */
class StateTreeNodeDescriptionsTest {

    private static JsonObject english;
    private static UnaryOperator<String> translate;

    @BeforeAll
    static void setUp() throws IOException {
        HeadlessAccessors.registerAll();
        StateTreeBuiltins.bootstrap();
        english = lang("en_us");
        translate = key -> english.has(key) ? english.get(key).getAsString() : key;
    }

    private static JsonObject lang(String name) throws IOException {
        try (InputStream in = StateTreeNodeDescriptionsTest.class.getResourceAsStream(
                "/assets/entitystudio/lang/" + name + ".json")) {
            assertNotNull(in, name);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
    }

    /** Root ⟨Value, Flag⟩ → A; the component schema, so the owner is a context. */
    private static StateTreeEditorData tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        data.rootParameters.add("Value", float.class);
        data.rootParameters.add("Flag", boolean.class);
        data.addSubTree("Root").addChildState("A");
        return data;
    }

    private static StateTreeEditorState a(StateTreeEditorData data) {
        return data.subTrees.getFirst().children.getFirst();
    }

    private static String title(StateTreeEditorData data, StateTreeEditorNode<?> node) {
        StateTreeText title = StateTreeEditorDescriptions.title(data, node);
        return title == null ? null : title.toPlainString(translate);
    }

    private static void bind(StateTreeEditorData data, String parameter, StateTreeEditorNode<?> node, String path) {
        assertTrue(data.addPropertyBinding(data.rootParametersId, parameter, node.id, path));
    }

    // ---- tasks ----

    @Test
    void delaySaysHowLongWithItsDeviationOrForever() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeDelayTask> delay = a(data).addTask(new StateTreeDelayTask());
        StateTreeDelayTask.Data d = delay.getInstanceData();
        assertEquals("Delay 1.0", title(data, delay), "one fraction digit at least");
        d.duration = 2.5f;
        d.randomDeviation = 0.5f;
        assertEquals("Delay 2.5 ±0.5", title(data, delay));
        d.randomDeviation = 1.0e-9f;
        assertEquals("Delay 2.5", title(data, delay), "a deviation nearly nothing is not said");
        d.duration = 1.23456f;
        assertEquals("Delay 1.235", title(data, delay), "three at most");
        bind(data, "Value", delay, "randomDeviation");
        assertEquals("Delay 1.235 ±Parameters.Value", title(data, delay));
        bind(data, "Value", delay, "duration");
        assertEquals("Delay Parameters.Value ±Parameters.Value", title(data, delay));
        d.runForever = true;
        assertEquals("Delay Forever", title(data, delay), "forever: the time is not said");
        d.runForever = false;
        bind(data, "Flag", delay, "runForever");
        assertEquals("Delay Forever=Parameters.Flag", title(data, delay), "bound: it may be forever");
        StateTreeText text = StateTreeEditorDescriptions.title(data, delay);
        assertEquals(StateTreeText.Style.BOLD, text.parts().getFirst().style(), "what it does in bold");
    }

    @Test
    void debugTextSaysItsOwnTextNotTheBoundOne() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeDebugTextTask> debug = a(data).addTask(new StateTreeDebugTextTask());
        assertEquals("Debug Text \"\"", title(data, debug));
        debug.getNode().text = "Hello";
        StateTreeDebugTextTask.Data d = debug.getInstanceData();
        d.bindableText = "Bound";
        assertEquals("Debug Text \"Hello\"", title(data, debug));
    }

    @Test
    void moveToSaysWhereItGoesOnlyWhenThatIsBound() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeMoveToTask> move = a(data).addTask(new StateTreeMoveToTask());
        assertEquals("Move To ", title(data, move), "nothing bound: nothing after it, the space as Unreal leaves it");
        bind(data, "Value", move, "destination");
        assertEquals("Move To Parameters.Value", title(data, move));
        bind(data, "Flag", move, "targetActor");
        assertEquals("Move To Parameters.Flag", title(data, move), "the target actor before the destination");
    }

    // ---- common conditions ----

    @Test
    void anIntegerComparisonSaysBothSidesAndTheOperator() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeCommonConditions.CompareInt> compare =
                a(data).addEnterCondition(new StateTreeCommonConditions.CompareInt());
        assertEquals("0 == 0", title(data, compare));
        compare.getNode().operator = ComparisonOperator.LESS;
        compare.getNode().invert = true;
        compare.<StateTreeCommonConditions.CompareInt.Data>getInstanceData().right = 1234;
        assertEquals("Not 0 < 1,234", title(data, compare), "⚠️ one space after Not, where Unreal has two");
        bind(data, "Value", compare, "left");
        assertEquals("Not Parameters.Value < 1,234", title(data, compare));
        StateTreeText text = StateTreeEditorDescriptions.title(data, compare);
        assertEquals(StateTreeText.Style.SUBDUED, findStyle(text, "<"), "the operator subdued");
        assertEquals(StateTreeText.Style.SUBDUED, findKeyStyle(text, "es.state_tree.desc.not"));
    }

    @Test
    void eachOperatorIsWrittenAsItsSymbol() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeCommonConditions.CompareInt> compare =
                a(data).addEnterCondition(new StateTreeCommonConditions.CompareInt());
        List<String> said = new ArrayList<>();
        for (ComparisonOperator operator : ComparisonOperator.values()) {
            compare.getNode().operator = operator;
            said.add(title(data, compare));
        }
        assertEquals(List.of("0 < 0", "0 <= 0", "0 == 0", "0 != 0", "0 >= 0", "0 > 0"), said);
    }

    @Test
    void aFloatComparisonGivesItsNumbersOneFractionDigitAtLeast() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeCommonConditions.CompareFloat> compare =
                a(data).addEnterCondition(new StateTreeCommonConditions.CompareFloat());
        compare.getNode().operator = ComparisonOperator.GREATER_OR_EQUAL;
        StateTreeCommonConditions.CompareFloat.Data d = compare.getInstanceData();
        d.left = 1.5;
        d.right = 2;
        assertEquals("1.5 >= 2.0", title(data, compare));
        d.right = 0.12345;
        assertEquals("1.5 >= 0.123", title(data, compare));
    }

    @Test
    void theBoolEnumAndNameComparisonsSayOneSideIsTheOther() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeCommonConditions.CompareBool> bool =
                a(data).addEnterCondition(new StateTreeCommonConditions.CompareBool());
        assertEquals("False is False", title(data, bool));
        bool.<StateTreeCommonConditions.CompareBool.Data>getInstanceData().right = true;
        bind(data, "Flag", bool, "left");
        bool.getNode().invert = true;
        assertEquals("Not Parameters.Flag is True", title(data, bool));

        StateTreeEditorNode<StateTreeCommonConditions.CompareEnum> enumCompare =
                a(data).addEnterCondition(new StateTreeCommonConditions.CompareEnum());
        assertEquals("None is None", title(data, enumCompare), "no enum: None");
        enumCompare.<StateTreeCommonConditions.CompareEnum.Data>getInstanceData().right =
                StateTreeAnyEnum.of(DayOfWeek.FRIDAY);
        assertEquals("None is FRIDAY", title(data, enumCompare));

        StateTreeEditorNode<StateTreeCommonConditions.CompareName> name =
                a(data).addEnterCondition(new StateTreeCommonConditions.CompareName());
        assertEquals("None is None", title(data, name), "an empty name is None");
        name.<StateTreeCommonConditions.CompareName.Data>getInstanceData().left = "Foo";
        assertEquals("Foo is None", title(data, name));
    }

    @Test
    void aDistanceComparisonSaysBothPlacesAndTheDistance() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeCommonConditions.CompareDistance> distance =
                a(data).addEnterCondition(new StateTreeCommonConditions.CompareDistance());
        assertEquals("Distance from X=0 Y=0 Z=0 to X=0 Y=0 Z=0 == 0.0", title(data, distance));
        StateTreeCommonConditions.CompareDistance.Data d = distance.getInstanceData();
        d.source = new Vec3(1.5, 2, -3);
        d.distance = 1200;
        distance.getNode().operator = ComparisonOperator.LESS;
        bind(data, "Value", distance, "target");
        assertEquals("Distance from X=1.5 Y=2 Z=-3 to Parameters.Value < 1,200.0", title(data, distance));
    }

    @Test
    void randomSaysItsThreshold() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeCommonConditions.Random> random =
                a(data).addEnterCondition(new StateTreeCommonConditions.Random());
        assertEquals("Random [0..1] < 0.5", title(data, random), "⚠️ <, where Unreal's plain text has &lt;");
        bind(data, "Value", random, "threshold");
        assertEquals("Random [0..1] < Parameters.Value", title(data, random));
    }

    // ---- gameplay tag conditions ----

    @Test
    void theTagConditionsSayTheirTagsContainersAndQueries() {
        StateTreeEditorData data = tree();
        GameplayTag ab = GameplayTag.of("Test.StateTree.Desc.A");
        GameplayTag cd = GameplayTag.of("Test.StateTree.Desc.B");
        StateTreeEditorNode<StateTreeGameplayTagConditions.MatchesTag> matches =
                a(data).addEnterCondition(new StateTreeGameplayTagConditions.MatchesTag());
        assertEquals("None matches None", title(data, matches));
        matches.<StateTreeGameplayTagConditions.MatchesTag.Data>getInstanceData().left = ab;
        matches.<StateTreeGameplayTagConditions.MatchesTag.Data>getInstanceData().right = cd;
        matches.getNode().exactMatch = true;
        matches.getNode().invert = true;
        assertEquals("Not " + ab.name() + " matches exactly " + cd.name(), title(data, matches));

        StateTreeEditorNode<StateTreeGameplayTagConditions.HasTag> hasTag =
                a(data).addEnterCondition(new StateTreeGameplayTagConditions.HasTag());
        assertEquals("Empty contains None", title(data, hasTag));
        hasTag.<StateTreeGameplayTagConditions.HasTag.Data>getInstanceData().tagContainer =
                GameplayTagContainer.of(ab, cd);
        hasTag.<StateTreeGameplayTagConditions.HasTag.Data>getInstanceData().tag = ab;
        assertEquals(ab.name() + ", " + cd.name() + " contains " + ab.name(), title(data, hasTag));
        bind(data, "Value", hasTag, "tagContainer");
        assertEquals("Parameters.Value contains " + ab.name(), title(data, hasTag));

        StateTreeEditorNode<StateTreeGameplayTagConditions.HasTags> hasTags =
                a(data).addEnterCondition(new StateTreeGameplayTagConditions.HasTags());
        assertEquals("Empty contains Any Empty", title(data, hasTags));
        hasTags.getNode().matchType = StateTreeGameplayTagConditions.ContainerMatchType.ALL;
        hasTags.getNode().exactMatch = true;
        assertEquals("Empty contains All exactly Empty", title(data, hasTags));

        StateTreeEditorNode<StateTreeGameplayTagConditions.MatchesQuery> query =
                a(data).addEnterCondition(new StateTreeGameplayTagConditions.MatchesQuery());
        assertEquals("Empty matches Empty", title(data, query));
        query.getNode().tagQuery = GameplayTagQuery.matchingTag(ab);
        assertEquals("Empty matches " + query.getNode().tagQuery.write(), title(data, query), "the query as written");
    }

    @Test
    void aTagContainerIsCutShortAfterSixtyCharactersAQueryAfterAHundredAndTwenty() {
        StateTreeEditorData data = tree();
        List<GameplayTag> tags = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            tags.add(GameplayTag.of("Test.StateTree.Desc.Long" + i));
        }
        StateTreeEditorNode<StateTreeGameplayTagConditions.HasTag> hasTag =
                a(data).addEnterCondition(new StateTreeGameplayTagConditions.HasTag());
        hasTag.<StateTreeGameplayTagConditions.HasTag.Data>getInstanceData().tagContainer =
                GameplayTagContainer.of(tags.toArray(GameplayTag[]::new));
        // 25 characters a tag: two fit in 60 with the ", " between, the third's ", " is written before the test
        assertEquals(25, tags.getFirst().name().length());
        assertEquals(tags.get(0).name() + ", " + tags.get(1).name() + ", ... contains None", title(data, hasTag));

        GameplayTag long70 = GameplayTag.of("Test.StateTree.Desc." + "X".repeat(50));
        hasTag.<StateTreeGameplayTagConditions.HasTag.Data>getInstanceData().tagContainer =
                GameplayTagContainer.of(long70);
        assertEquals(
                long70.name().substring(0, 60) + "... contains None",
                title(data, hasTag),
                "a first tag longer than the limit: cut");

        StateTreeEditorNode<StateTreeGameplayTagConditions.MatchesQuery> query =
                a(data).addEnterCondition(new StateTreeGameplayTagConditions.MatchesQuery());
        query.getNode().tagQuery =
                GameplayTagQuery.matchingAny(GameplayTagContainer.of(tags.toArray(GameplayTag[]::new)));
        String written = query.getNode().tagQuery.write();
        assertTrue(written.length() > 120, written);
        assertEquals("Empty matches " + written.substring(0, 120) + "...", title(data, query));
    }

    // ---- object conditions, the constant ----

    @Test
    void theObjectConditionsSayWhatTheyAskNotOfWhat() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeObjectConditions.IsValid> valid =
                a(data).addEnterCondition(new StateTreeObjectConditions.IsValid());
        assertEquals("Is Object Valid", title(data, valid));
        valid.getNode().invert = true;
        assertEquals("Not Is Object Valid", title(data, valid));
        bind(data, "Value", valid, "object");
        assertEquals("Not Is Object Valid", title(data, valid), "the operand is not said, bound or not");
        assertEquals(
                "Is Object Equals", title(data, a(data).addEnterCondition(new StateTreeObjectConditions.Equals())));
        assertEquals(
                "Is Child Of Class", title(data, a(data).addEnterCondition(new StateTreeObjectConditions.ClassIs())));
    }

    @Test
    void theConstantSaysItsScoreWithTwoFractionDigitsAtMost() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeCommonConsiderations.Constant> constant =
                a(data).addConsideration(new StateTreeCommonConsiderations.Constant());
        assertEquals("0.0", title(data, constant));
        constant.<StateTreeCommonConsiderations.Constant.Data>getInstanceData().constant = 1f / 3f;
        assertEquals("0.33", title(data, constant));
    }

    /** Unreal's {@code "{Input} in {Interval}"}: each where it is bound from, else the input and {@code [Min, Max]}. */
    @Test
    void aFloatInputSaysItsInputInItsRange() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeCommonConsiderations.FloatInput> input =
                a(data).addConsideration(new StateTreeCommonConsiderations.FloatInput());
        assertEquals("0.0 in [0.0, 1.0]", title(data, input), "one or two fraction digits");
        StateTreeCommonConsiderations.FloatInput.Data d = input.getInstanceData();
        d.input = 1f / 3f;
        d.interval = new StateTreeFloatInterval(0.25f, 2.0f);
        assertEquals("0.33 in [0.25, 2.0]", title(data, input));
        bind(data, "Value", input, "input");
        assertEquals("Parameters.Value in [0.25, 2.0]", title(data, input));
        assertEquals(
                StateTreeText.Style.SUBDUED,
                findKeyStyle(StateTreeEditorDescriptions.title(data, input), "es.state_tree.desc.in"),
                "\"in\" subdued");
    }

    /** Unreal's {@code "{Input}"}: where the input is bound from, else nothing — the type's name shows. */
    @Test
    void anEnumInputSaysWhereItsInputIsFrom() {
        StateTreeEditorData data = tree();
        data.rootParameters.add("Mode", DayOfWeek.class);
        StateTreeEditorNode<StateTreeCommonConsiderations.EnumInput> input =
                a(data).addConsideration(new StateTreeCommonConsiderations.EnumInput());
        assertNull(title(data, input));
        bind(data, "Mode", input, "input");
        assertEquals("Parameters.Mode", title(data, input));
    }

    // ---- the title ----

    /** A task that says nothing — the editor shows its type's name. */
    public static class Quiet extends StateTreeTaskBase {}

    /** A task whose description throws. */
    public static class Broken extends StateTreeTaskBase {
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            throw new IllegalStateException("broken");
        }
    }

    @Test
    void aNodesTitleIsItsNameThenWhatItSaysThenNothing() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeDelayTask> delay = a(data).addTask(new StateTreeDelayTask());
        delay.getNode().name = "Wait a bit";
        assertEquals("Wait a bit", title(data, delay), "its own name first");
        assertEquals(
                "Delay 1.0",
                StateTreeEditorDescriptions.description(data, delay).toPlainString(translate),
                "its description is what it says, whatever its name");
        assertNull(title(data, a(data).addTask(new Quiet())), "nothing to say: the editor shows the type's name");
        assertNull(title(data, a(data).addTask(new Broken())), "a description that throws says nothing");
    }

    // ---- where a property is bound from ----

    @Test
    void aBoundPropertyIsSaidAsItsSourcesNameAndPath() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = a(data);
        StateTreeEditorNode<StateTreeDelayTask> delay = a.addTask(new StateTreeDelayTask());
        UUID target = delay.id;
        assertNull(boundTo(data, target, "duration"), "nothing bound");

        data.addPropertyBinding(a.parametersId, "Speed", target, "duration");
        assertEquals("Parameters.Speed", boundTo(data, target, "duration"), "a state's parameters too");

        StateTreeSchema.ContextDataDesc owner = data.schema.contextData().getFirst();
        data.addPropertyBinding(owner.id(), "", target, "duration");
        assertEquals(StateTreeComponentSchema.OWNER, boundTo(data, target, "duration"), "the whole context: its name");
        data.addPropertyBinding(owner.id(), "health", target, "duration");
        assertEquals(StateTreeComponentSchema.OWNER + ".health", boundTo(data, target, "duration"));

        a.hasRequiredEventToEnter = true;
        data.addPropertyBinding(a.eventId(), "payload", target, "duration");
        assertEquals(
                "Enter Event.Payload",
                boundTo(data, target, "duration"),
                "a path it can follow by the names its properties show (Unreal's segment display names)");

        StateTreeEditorTransition transition = a.addTransition(
                TransitionTrigger.ON_EVENT,
                GameplayTag.of("Test.StateTree.Desc.Event"),
                TransitionType.SUCCEEDED,
                null);
        data.addPropertyBinding(transition.eventId(), "payload", target, "duration");
        assertEquals("Transition Event.Payload", boundTo(data, target, "duration"));
        data.addPropertyBinding(transition.id, "x", target, "duration");
        assertEquals("Transition.x", boundTo(data, target, "duration"));

        StateTreeEditorNode<StateTreeDelayTask> other = a.addTask(new StateTreeDelayTask());
        data.addPropertyBinding(other.id, "duration", target, "duration");
        assertEquals("Delay Task.Duration", boundTo(data, target, "duration"), "another node: its type's name");
        other.getNode().name = "Pause";
        assertEquals("Pause.Duration", boundTo(data, target, "duration"), "its own name when it has one");

        data.addPropertyBinding(UUID.randomUUID(), "gone", target, "duration");
        assertEquals("???.gone", boundTo(data, target, "duration"), "a source that is gone");
    }

    @Nullable
    private static String boundTo(StateTreeEditorData data, UUID target, String path) {
        StateTreeText text = StateTreeEditorDescriptions.boundTo(data, target, path);
        return text == null ? null : text.toPlainString(translate);
    }

    // ---- icons, names, tooltips ----

    @Test
    void theIconsAndColoursAreUnrealsForEachBuiltIn() {
        assertIcon(new StateTreeDelayTask(), StateTreeNodeBase.ICON_TIME, StateTreeNodeBase.GREY);
        assertIcon(new StateTreeDebugTextTask(), StateTreeNodeBase.ICON_TEXT, StateTreeNodeBase.GREY);
        assertIcon(new StateTreeMoveToTask(), StateTreeNodeBase.ICON_MOVEMENT, StateTreeNodeBase.GREY);
        assertIcon(new Quiet(), StateTreeNodeBase.ICON_TASK, StateTreeNodeBase.GREY);
        assertIcon(
                new StateTreeGameplayTagConditions.HasTag(), StateTreeNodeBase.ICON_TAG, StateTreeNodeBase.DARK_GREY);
        assertIcon(
                new StateTreeGameplayTagConditions.MatchesQuery(),
                StateTreeNodeBase.ICON_TAG,
                StateTreeNodeBase.DARK_GREY);
        assertIcon(new StateTreeCommonConditions.CompareInt(), "", StateTreeNodeBase.DARK_GREY);
        assertIcon(new StateTreeObjectConditions.IsValid(), "", StateTreeNodeBase.DARK_GREY);
        assertIcon(new StateTreeCommonConsiderations.Constant(), "", StateTreeNodeBase.DARK_GREY);
        assertIcon(new StateTreeCommonConsiderations.FloatInput(), "", StateTreeNodeBase.DARK_GREY);
        assertIcon(new StateTreeCommonConsiderations.EnumInput(), "", StateTreeNodeBase.DARK_GREY);
    }

    private static void assertIcon(StateTreeNodeBase node, String icon, int color) {
        assertEquals(icon, node.getIconName(), node.getClass().getSimpleName());
        assertEquals(color, node.getIconColor(), node.getClass().getSimpleName());
    }

    @Test
    void everyBuiltInHasANameAndATooltipInBothLanguages() throws IOException {
        JsonObject chinese = lang("zh_cn");
        int builtIns = 0;
        for (StateTreeNodeTypes.Type type : StateTreeNodeTypes.all()) {
            if (!type.id().startsWith("es:")) {
                continue;
            }
            builtIns++;
            for (String key : List.of(type.nameKey(), type.tipsKey())) {
                assertTrue(english.has(key), "en_us: " + key);
                assertTrue(chinese.has(key), "zh_cn: " + key);
            }
            for (String level : type.categoryPath()) {
                assertTrue(english.has(level) && chinese.has(level), "category " + level);
            }
        }
        assertEquals(
                44,
                builtIns,
                "Unreal's twenty nodes, its twenty property functions and the four nodes written as " + "graphs");
    }

    @Test
    void debugTextIsNeverConsideredForCompletionAndItCannotBeChanged() {
        StateTreeDebugTextTask debug = new StateTreeDebugTextTask();
        assertTrue(!debug.consideredForCompletion && !debug.canEditConsideredForCompletion);
        StateTreeDelayTask delay = new StateTreeDelayTask();
        assertTrue(delay.consideredForCompletion && delay.canEditConsideredForCompletion);
    }

    // ---- helpers ----

    @Nullable
    private static StateTreeText.Style findStyle(StateTreeText text, String literal) {
        if (literal.equals(text.literal())) {
            return text.style();
        }
        for (StateTreeText part : text.parts()) {
            StateTreeText.Style found = findStyle(part, literal);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Nullable
    private static StateTreeText.Style findKeyStyle(StateTreeText text, String key) {
        if (key.equals(text.key())) {
            return text.style();
        }
        for (StateTreeText part : text.parts()) {
            StateTreeText.Style found = findKeyStyle(part, key);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
