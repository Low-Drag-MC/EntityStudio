package com.lowdragmc.entitystudio.core.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDataHandle.Source;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings.Look;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings.Member;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings.PasteRefusal;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings.Section;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings.SourceStruct;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Bindings as the editor makes them ({@link StateTreeEditorBindings}) — Unreal's binding extension in Details
 * ({@code 52-research/ue-binding-ui.md}) and the Bindings tab. What the editor says is read through the English the game
 * carries.
 */
class StateTreeEditorBindingsTest {

    private static JsonObject english;
    private static UnaryOperator<String> translate;

    @BeforeAll
    static void setUp() throws IOException {
        try (InputStream in =
                StateTreeEditorBindingsTest.class.getResourceAsStream("/assets/entitystudio/lang/en_us.json")) {
            assertNotNull(in);
            english = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
        translate = key -> english.has(key) ? english.get(key).getAsString() : key;
    }

    private static String say(StateTreeText text) {
        return text.toPlainString(translate);
    }

    public enum Mood {
        CALM,
        ANGRY
    }

    public enum Colour {
        RED,
        GREEN
    }

    /** What the context is: a public field a binding may read, a private one it may not. */
    public static class Hound {
        public int age;

        @SuppressWarnings("unused")
        private int secret;
    }

    /** An event's payload. */
    @StateTreeStruct
    public static class Hit {
        public float damage;
    }

    /** A struct inside a node's data. */
    @StateTreeStruct
    public static class Inner {
        public int x;
        public float y;
    }

    /** A task with one property of each kind. */
    public static class Probe extends StateTreeTaskBase {
        @Configurable(name = "")
        public int setting;

        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public float speed;

            @StateTreeProperty(StateTreeProperty.Usage.CONTEXT)
            public Hound actor;

            @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
            public int result;

            public Inner inner = new Inner();

            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public Inner innerInput = new Inner();

            public List<Integer> counts = new ArrayList<>(List.of(1, 2));
            public String label = "";
            public float duration = 2.5f;
            public Hit hit = new Hit();
            public StateTreeEvent event;

            @SuppressWarnings("unused")
            private int hidden;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }
    }

    /** A schema whose context is a {@link Hound}. */
    private static final class HoundSchema extends StateTreeSchema {
        private final List<ContextDataDesc> context = List.of(new ContextDataDesc("Owner", Hound.class));

        @Override
        public List<ContextDataDesc> contextData() {
            return context;
        }
    }

    /**
     * Root → A ⟨Range; requires an event with a {@link Hit}; a Probe⟩ → B ⟨the Probe the tests bind into⟩; the tree's
     * parameters MaxHealth, Name, Mood, Count; a Hound context.
     */
    private record Tree(
            StateTreeEditorData data,
            StateTreeEditorState root,
            StateTreeEditorState a,
            StateTreeEditorState b,
            StateTreeEditorNode<Probe> inA,
            StateTreeEditorNode<Probe> probe) {}

    private static Tree tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new HoundSchema();
        data.rootParameters
                .add("MaxHealth", float.class)
                .add("Name", String.class)
                .add("Mood", Mood.class)
                .add("Count", int.class);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.parameters.add("Range", float.class);
        a.hasRequiredEventToEnter = true;
        a.requiredEventToEnter.payloadStruct = Hit.class;
        StateTreeEditorNode<Probe> inA = a.addTask(new Probe());
        StateTreeEditorState b = a.addChildState("B");
        StateTreeEditorNode<Probe> probe = b.addTask(new Probe());
        return new Tree(data, root, a, b, inA, probe);
    }

    private static PropertyBindingPath path(UUID struct, String text) {
        PropertyBindingPath path = PropertyBindingPath.parse(struct, text);
        assertNotNull(path, text);
        return path;
    }

    private static List<String> labels(List<Member> members) {
        return members.stream().map(Member::label).toList();
    }

    @Nullable
    private static Member member(List<Member> members, String label) {
        for (Member member : members) {
            if (member.label().equals(label)) {
                return member;
            }
        }
        return null;
    }

    @Nullable
    private static SourceStruct struct(List<Section> sections, UUID id) {
        for (Section section : sections) {
            for (SourceStruct struct : section.structs()) {
                if (struct.struct().id().equals(id)) {
                    return struct;
                }
            }
        }
        return null;
    }

    // ---- which rows take a binding ----

    @Test
    void aNodesDataTakesBindingsAnInputOrAContextOnlyAtTheTopAParameterOrAnOutputAtAnyDepth() {
        Tree t = tree();
        UUID probe = t.probe().id;
        assertEquals(
                StateTreeProperty.Usage.INPUT,
                StateTreeEditorBindings.target(t.data(), path(probe, "speed")).usage());
        assertNotNull(StateTreeEditorBindings.target(t.data(), path(probe, "actor")));
        assertTrue(
                StateTreeEditorBindings.target(t.data(), path(probe, "result")).output());
        assertNull(StateTreeEditorBindings.target(t.data(), path(probe, "innerInput.x")), "under an Input: none");
        assertNotNull(StateTreeEditorBindings.target(t.data(), path(probe, "inner.x")), "under a Parameter: yes");
        assertEquals(
                StateTreePropertyType.of(int.class),
                StateTreeEditorBindings.target(t.data(), path(probe, "inner.x")).type());
        assertNull(
                StateTreeEditorBindings.target(t.data(), path(t.probe().nodeId(), "setting")), "a node's own settings");
        assertNull(StateTreeEditorBindings.target(t.data(), path(probe, "nothing")), "a field the data does not have");
        assertNull(StateTreeEditorBindings.target(t.data(), PropertyBindingPath.empty(probe)), "the whole data");
    }

    @Test
    void aStatesParametersTakeBindingsButNotASubtreesNorTheTreesOwnNorAnEvent() {
        Tree t = tree();
        assertNotNull(StateTreeEditorBindings.target(t.data(), path(t.a().parametersId, "Range")));
        assertNull(StateTreeEditorBindings.target(t.data(), path(t.data().rootParametersId, "MaxHealth")));
        assertNull(StateTreeEditorBindings.target(t.data(), path(t.a().eventId(), "tag")));
        StateTreeEditorState subtree = t.root().addChildState("Sub", StateType.SUBTREE);
        subtree.parameters.add("P", int.class);
        assertNull(StateTreeEditorBindings.target(t.data(), path(subtree.parametersId, "P")));
    }

    // ---- the button ----

    @Test
    void theButtonSaysBindTypeThenSourceDotPathByDisplayNamesThenTheErrorWhenTheSourceNoLongerFits() {
        Tree t = tree();
        PropertyBindingPath speed = path(t.probe().id, "speed");
        StateTreeEditorBindings.Shown unbound = StateTreeEditorBindings.shown(t.data(), speed);
        assertEquals(Look.UNBOUND, unbound.look());
        assertEquals("", say(unbound.text()));
        assertEquals("Bind Float to value from another property.", say(unbound.tooltip()));
        StateTreeEditorBindings.bind(t.data(), path(t.data().rootParametersId, "MaxHealth"), speed);
        StateTreeEditorBindings.Shown bound = StateTreeEditorBindings.shown(t.data(), speed);
        assertEquals(Look.BOUND, bound.look());
        assertEquals("Parameters.Max Health", say(bound.text()));
        assertEquals("Property is bound to Parameters property Max Health.", say(bound.tooltip()));
        StateTreeEditorOps.retypeParameter(
                t.data().rootParameters, "MaxHealth", StateTreePropertyType.of(String.class));
        StateTreeEditorBindings.Shown mismatch = StateTreeEditorBindings.shown(t.data(), speed);
        assertEquals(Look.MISMATCH, mismatch.look());
        assertEquals("Parameters.Max Health", say(mismatch.text()), "the text kept");
        assertEquals(
                "Property is bound to Parameters property Max Health, but binding source type 'String' does not "
                        + "match property type 'Float'.",
                say(mismatch.tooltip()));
        t.data().bindings.clear();
        t.data().addPropertyBinding(path(UUID.randomUUID(), "gone.x"), speed);
        StateTreeEditorBindings.Shown missing = StateTreeEditorBindings.shown(t.data(), speed);
        assertEquals(Look.MISSING_SOURCE, missing.look());
        assertEquals("???.gone.x", say(missing.text()));
        assertEquals("Missing binding source for property path 'gone.x'.", say(missing.tooltip()));
    }

    @Test
    void aWholeStructBoundSaysItsNameAlone() {
        Tree t = tree();
        PropertyBindingPath actor = path(t.probe().id, "actor");
        UUID owner = t.data().schema.contextData().getFirst().id();
        StateTreeEditorBindings.bind(t.data(), PropertyBindingPath.empty(owner), actor);
        StateTreeEditorBindings.Shown shown = StateTreeEditorBindings.shown(t.data(), actor);
        assertEquals(Look.BOUND, shown.look());
        assertEquals("Owner", say(shown.text()));
        assertEquals("Property is bound to Owner.", say(shown.tooltip()));
    }

    // ---- the menu ----

    @Test
    void theMenuListsTheStructsTheRowCanReadSectionBySectionAndOnlyMembersThatFit() {
        Tree t = tree();
        List<Section> sections = StateTreeEditorBindings.sources(t.data(), path(t.probe().id, "speed"));
        assertEquals(
                List.of("Global", "Root/A", "Root/A/EnterConditions"),
                sections.stream().map(Section::heading).toList(),
                "Root's and B's parameters are empty, so not shown");
        SourceStruct parameters = struct(sections, t.data().rootParametersId);
        assertEquals(
                List.of("Max Health", "Mood", "Count"),
                labels(parameters.members()),
                "a float takes a float, an enum's number and an int — not a string");
        SourceStruct owner =
                struct(sections, t.data().schema.contextData().getFirst().id());
        assertEquals(List.of("age"), labels(owner.members()), "a public field, not a private one");
        assertFalse(owner.whole(), "a Hound is no float");
        SourceStruct data = struct(sections, t.inA().id);
        List<Member> members = data.members();
        assertTrue(
                labels(members).containsAll(List.of("speed", "result", "inner", "duration", "hit")),
                labels(members).toString());
        assertNull(member(members, "label"), "a string does not fit");
        assertNull(member(members, "hidden"), "a private field is not offered");
        Member inner = member(members, "inner");
        assertFalse(inner.fits(), "a struct is no float");
        assertEquals(List.of("x", "y"), labels(inner.members()));
        assertEquals(path(t.inA().id, "inner.x"), inner.members().getFirst().path());
        Member counts = member(members, "counts");
        assertFalse(counts.fits(), "a list is no float");
        assertTrue(counts.elementFits(), "but an element is");
        assertEquals(path(t.inA().id, "counts[0]"), counts.elementPath());
        assertNull(
                struct(sections, t.inA().nodeId()),
                "the task's node itself is not: its fields are its runtime flags, "
                        + "which the compiler never takes as a source");
        SourceStruct event = struct(sections, t.a().eventId());
        assertEquals(List.of("payload"), labels(event.members()));
        assertEquals(List.of("damage"), labels(event.members().getFirst().members()));
        assertNull(struct(sections, t.probe().id), "not itself");
    }

    @Test
    void anOutputsMenuHasOnlyParametersCheckedTheOtherWayRound() {
        Tree t = tree();
        List<Section> sections = StateTreeEditorBindings.sources(t.data(), path(t.probe().id, "result"));
        List<Source> kinds = new ArrayList<>();
        for (Section section : sections) {
            for (SourceStruct struct : section.structs()) {
                kinds.add(struct.struct().kind());
            }
        }
        assertEquals(List.of(Source.GLOBAL_PARAMETER, Source.STATE_PARAMETER), kinds);
        assertEquals(
                List.of("Max Health", "Count"),
                labels(struct(sections, t.data().rootParametersId).members()),
                "an int goes into a float or an int — not into an enum or a string");
        assertFalse(struct(sections, t.data().rootParametersId).whole());
    }

    @Test
    void aWholeStructIsOfferedForAContextOrAnEventOfTheTypeButNeverANodesDataOrAStatesParameters() {
        Tree t = tree();
        List<Section> forActor = StateTreeEditorBindings.sources(t.data(), path(t.probe().id, "actor"));
        assertTrue(
                struct(forActor, t.data().schema.contextData().getFirst().id()).whole());
        List<Section> forEvent = StateTreeEditorBindings.sources(t.data(), path(t.probe().id, "event"));
        assertTrue(struct(forEvent, t.a().eventId()).whole());
        List<Section> forHit = StateTreeEditorBindings.sources(t.data(), path(t.probe().id, "hit"));
        SourceStruct taskData = struct(forHit, t.inA().id);
        assertFalse(taskData.whole(), "a node's data is never bound whole");
        assertEquals(List.of("hit"), labels(taskData.members()), "its Hit is");
    }

    @Test
    void anAnyEnumTakesAnyEnumWhenItSaysSoElseOnlyItsOwn() {
        Tree t = tree();
        t.data().rootParameters.add("Colour", Colour.class);
        StateTreeEditorNode<StateTreeCommonConditions.CompareEnum> compare =
                t.b().addEnterCondition(new StateTreeCommonConditions.CompareEnum());
        StateTreeEditorBindings.Target left = StateTreeEditorBindings.target(t.data(), path(compare.id, "left"));
        StateTreeEditorBindings.Target right = StateTreeEditorBindings.target(t.data(), path(compare.id, "right"));
        assertTrue(left.allowAnyBinding());
        assertTrue(StateTreeEditorBindings.fits(t.data(), StateTreePropertyType.of(Mood.class), left));
        assertTrue(StateTreeEditorBindings.fits(t.data(), StateTreePropertyType.of(Colour.class), left));
        assertFalse(
                StateTreeEditorBindings.fits(t.data(), StateTreePropertyType.of(Mood.class), right),
                "Right holds no enum yet");
        ((StateTreeCommonConditions.CompareEnum.Data) compare.instanceData()).right.set(Mood.ANGRY);
        assertTrue(StateTreeEditorBindings.fits(t.data(), StateTreePropertyType.of(Mood.class), right));
        assertFalse(StateTreeEditorBindings.fits(t.data(), StateTreePropertyType.of(Colour.class), right));
    }

    // ---- binding ----

    @Test
    void aPickReplacesTheRowsBindingAndRemovingIsExactOrEverythingUnder() {
        Tree t = tree();
        PropertyBindingPath speed = path(t.probe().id, "speed");
        StateTreeEditorBindings.bind(t.data(), path(t.data().rootParametersId, "MaxHealth"), speed);
        StateTreeEditorBindings.bind(t.data(), path(t.data().rootParametersId, "Count"), speed);
        assertEquals(1, t.data().bindings.size(), "the second replaces the first");
        assertEquals(
                path(t.data().rootParametersId, "Count"),
                StateTreeEditorBindings.at(t.data(), speed).sourcePath());
        PropertyBindingPath innerX = path(t.probe().id, "inner.x");
        PropertyBindingPath count1 = path(t.probe().id, "counts[1]");
        StateTreeEditorBindings.bind(t.data(), path(t.data().rootParametersId, "Count"), innerX);
        StateTreeEditorBindings.bind(t.data(), path(t.data().rootParametersId, "Count"), count1);
        assertTrue(StateTreeEditorBindings.boundAtOrUnder(t.data(), path(t.probe().id, "inner")));
        assertTrue(
                StateTreeEditorBindings.boundAtOrUnder(t.data(), path(t.probe().id, "counts")),
                "an element is under its list");
        assertFalse(
                StateTreeEditorBindings.unbind(t.data(), path(t.probe().id, "inner")), "nothing bound to it exactly");
        assertTrue(StateTreeEditorBindings.unbindUnder(t.data(), path(t.probe().id, "inner")));
        assertNull(StateTreeEditorBindings.at(t.data(), innerX));
        assertTrue(StateTreeEditorBindings.unbind(t.data(), count1));
        assertEquals(1, t.data().bindings.size());
    }

    /** Unreal's {@code AddOutputBinding}: each pick on an Output adds a parameter it is copied out to. */
    @Test
    void anOutputsPickAddsAParameterItIsCopiedOutToItsButtonShowsEachAndPasteOrRemoveTakesThemAll() {
        Tree t = tree();
        PropertyBindingPath result = path(t.probe().id, "result");
        StateTreeEditorBindings.bind(t.data(), path(t.data().rootParametersId, "Count"), result);
        StateTreeEditorBindings.bind(t.data(), path(t.a().parametersId, "Range"), result);
        List<StateTreeEditorPropertyBinding> outputs = StateTreeEditorBindings.allAt(t.data(), result);
        assertEquals(
                List.of(path(t.data().rootParametersId, "Count"), path(t.a().parametersId, "Range")),
                outputs.stream().map(StateTreeEditorPropertyBinding::sourcePath).toList(),
                "beside the first, in pick order");
        assertTrue(outputs.stream().allMatch(StateTreeEditorPropertyBinding::output));
        StateTreeEditorBindings.bind(t.data(), path(t.data().rootParametersId, "Count"), result);
        assertEquals(2, t.data().bindings.size(), "the same parameter again is not a second copy");
        StateTreeEditorBindings.Shown both = StateTreeEditorBindings.shown(t.data(), result);
        assertEquals(StateTreeEditorBindings.Look.BOUND, both.look());
        assertEquals("Parameters.Count, Parameters.Range", say(both.text()), "each, not the first alone as Unreal's");
        assertEquals(2, say(both.tooltip()).split("\n").length, "each one's tooltip on its own line");
        t.a().parameters.retype("Range", StateTreePropertyType.of(String.class), "");
        assertEquals(
                StateTreeEditorBindings.Look.MISMATCH,
                StateTreeEditorBindings.shown(t.data(), result).look(),
                "one wrong: the error icon");
        StateTreeEditorBindings.paste(
                t.data(),
                new StateTreeEditorPropertyBinding(
                        path(t.data().rootParametersId, "MaxHealth"), path(t.probe().id, "speed"), false),
                result);
        outputs = StateTreeEditorBindings.allAt(t.data(), result);
        assertEquals(
                List.of(path(t.data().rootParametersId, "MaxHealth")),
                outputs.stream().map(StateTreeEditorPropertyBinding::sourcePath).toList(),
                "a paste replaces them all");
        assertTrue(outputs.getFirst().output(), "as an output binding: the row is an Output");
        StateTreeEditorBindings.bind(t.data(), path(t.data().rootParametersId, "Count"), result);
        assertTrue(StateTreeEditorBindings.unbind(t.data(), result));
        assertTrue(StateTreeEditorBindings.allAt(t.data(), result).isEmpty(), "Remove Binding takes every one");
    }

    @Test
    void enumCompareTakesOnTheEnumItsLeftIsBoundToAndDropsItWhenUnbound() {
        Tree t = tree();
        StateTreeEditorNode<StateTreeCommonConditions.CompareEnum> compare =
                t.b().addEnterCondition(new StateTreeCommonConditions.CompareEnum());
        StateTreeCommonConditions.CompareEnum.Data data =
                (StateTreeCommonConditions.CompareEnum.Data) compare.instanceData();
        PropertyBindingPath left = path(compare.id, "left");
        StateTreeEditorBindings.bind(t.data(), path(t.data().rootParametersId, "Mood"), left);
        assertSame(Mood.CALM, data.left.value, "the enum's first constant");
        assertSame(Mood.CALM, data.right.value, "Right follows");
        data.right.set(Mood.ANGRY);
        StateTreeEditorBindings.bind(t.data(), path(t.data().rootParametersId, "Mood"), left);
        assertSame(Mood.ANGRY, data.right.value, "the same enum again: Right kept");
        StateTreeEditorBindings.unbind(t.data(), left);
        assertNull(data.left.value);
        assertNull(data.right.value);
    }

    // ---- promote to parameter ----

    @Test
    void aPromotedParameterIsNamedAfterThePropertyNumberedAsUnrealsNamesAre() {
        StateTreePropertyBag bag = new StateTreePropertyBag();
        assertEquals("Duration", StateTreeEditorBindings.uniqueName(bag, "Duration"));
        bag.add("duration", float.class);
        assertEquals("Duration_0", StateTreeEditorBindings.uniqueName(bag, "Duration"), "case not minded");
        bag.add("Duration_0", float.class);
        assertEquals("Duration_1", StateTreeEditorBindings.uniqueName(bag, "Duration"));
        bag.add("Value_2", float.class);
        assertEquals("Value_3", StateTreeEditorBindings.uniqueName(bag, "Value_2"));
        bag.add("Item_01", float.class);
        assertEquals("Item_01_0", StateTreeEditorBindings.uniqueName(bag, "Item_01"), "a leading zero is no number");
    }

    @Test
    void promoteGoesToTheTreesOrAStatesOnTheWayParametersCopiesTheValueAndBindsTheProperty() {
        Tree t = tree();
        PropertyBindingPath duration = path(t.probe().id, "duration");
        List<StateTreeEditorBindings.Destination> destinations =
                StateTreeEditorBindings.promoteDestinations(t.data(), duration);
        assertEquals(
                List.of("Global", "Root", "Root/A", "Root/A/B"),
                destinations.stream()
                        .map(StateTreeEditorBindings.Destination::heading)
                        .toList());
        assertTrue(StateTreeEditorBindings.promoteIsSubmenu(t.data(), duration));
        Probe.Data probe = (Probe.Data) t.probe().instanceData();
        probe.duration = 4f;
        String name = StateTreeEditorBindings.promote(t.data(), destinations.get(2), duration);
        assertEquals("duration", name);
        assertEquals(StateTreePropertyType.of(float.class), t.a().parameters.typeOf("duration"));
        assertEquals(4f, t.a().parameters.get("duration"), "the value as edited, not the class's 2.5");
        probe.inner.x = 3;
        assertEquals(
                "inner", StateTreeEditorBindings.promote(t.data(), destinations.get(2), path(t.probe().id, "inner")));
        Inner promoted = (Inner) t.a().parameters.get("inner");
        assertNotSame(probe.inner, promoted, "a struct is copied, not shared with the node");
        assertEquals(3, promoted.x);
        StateTreeEditorPropertyBinding binding = StateTreeEditorBindings.at(t.data(), duration);
        assertEquals(path(t.a().parametersId, "duration"), binding.sourcePath());
        assertFalse(binding.output());
        assertEquals("duration_0", StateTreeEditorBindings.promote(t.data(), destinations.get(2), duration));
        t.a().type = StateType.LINKED;
        assertEquals(
                List.of("Global", "Root", "Root/A/B"),
                StateTreeEditorBindings.promoteDestinations(t.data(), duration).stream()
                        .map(StateTreeEditorBindings.Destination::heading)
                        .toList(),
                "a Linked state's layout is fixed");
    }

    // ---- paste ----

    @Test
    void aPasteIsRefusedFromAStructTheRowCannotReadOrOfATypeThatDoesNotFitAndSilentlyForAPathGoingNowhere() {
        Tree t = tree();
        PropertyBindingPath speed = path(t.probe().id, "speed");
        StateTreeEditorState other = t.root().addChildState("Other");
        StateTreeEditorNode<Probe> elsewhere = other.addTask(new Probe());
        StateTreeEditorBindings.PasteCheck notAccessible = StateTreeEditorBindings.checkPaste(
                t.data(),
                StateTreeEditorPropertyBinding.of(path(elsewhere.id, "speed"), path(UUID.randomUUID(), "x")),
                speed);
        assertEquals(PasteRefusal.NOT_ACCESSIBLE, notAccessible.refusal());
        assertEquals(
                "Source Struct Root/Other/Probe is not accessible from Target Struct Root/A/B/Probe.",
                say(StateTreeText.translatable(
                        "es.state_tree.binding.paste.not_accessible", notAccessible.source(), notAccessible.target())));
        StateTreeEditorBindings.PasteCheck notCompatible = StateTreeEditorBindings.checkPaste(
                t.data(),
                StateTreeEditorPropertyBinding.of(
                        path(t.data().rootParametersId, "Name"), path(UUID.randomUUID(), "x")),
                speed);
        assertEquals(PasteRefusal.NOT_COMPATIBLE, notCompatible.refusal());
        assertEquals("Name", say(notCompatible.source()));
        assertEquals("Speed", say(notCompatible.target()));
        assertEquals(
                PasteRefusal.SILENT,
                StateTreeEditorBindings.checkPaste(
                                t.data(),
                                StateTreeEditorPropertyBinding.of(
                                        path(t.data().rootParametersId, "Gone"), path(UUID.randomUUID(), "x")),
                                speed)
                        .refusal());
        assertEquals(
                PasteRefusal.SILENT,
                StateTreeEditorBindings.checkPaste(
                                t.data(),
                                StateTreeEditorPropertyBinding.of(
                                        path(t.inA().nodeId(), "setting"), path(UUID.randomUUID(), "x")),
                                speed)
                        .refusal(),
                "from a node's own field, an int that would fit: none the compiler takes");
        StateTreeEditorPropertyBinding fine = StateTreeEditorPropertyBinding.of(
                path(t.data().rootParametersId, "Count"), path(UUID.randomUUID(), "elsewhere"));
        assertNull(StateTreeEditorBindings.checkPaste(t.data(), fine, speed));
        StateTreeEditorBindings.paste(t.data(), fine, speed);
        assertEquals(
                path(t.data().rootParametersId, "Count"),
                StateTreeEditorBindings.at(t.data(), speed).sourcePath());
    }

    @Test
    void aContextsMemberPastesWhenItFitsWhereUnrealWouldTestTheWholeContext() {
        Tree t = tree();
        UUID owner = t.data().schema.contextData().getFirst().id();
        assertNull(StateTreeEditorBindings.checkPaste(
                t.data(),
                StateTreeEditorPropertyBinding.of(path(owner, "age"), path(UUID.randomUUID(), "x")),
                path(t.probe().id, "speed")));
    }

    // ---- the reset arrow ----

    @Test
    void theResetArrowKnowsWhenAValueIsNotItsDefaultAndPutsItBack() {
        Tree t = tree();
        PropertyBindingPath duration = path(t.probe().id, "duration");
        assertFalse(StateTreeEditorBindings.differsFromDefault(t.data(), duration));
        ((Probe.Data) t.probe().instanceData()).duration = 7f;
        assertTrue(StateTreeEditorBindings.differsFromDefault(t.data(), duration));
        assertTrue(StateTreeEditorBindings.resetToDefault(t.data(), duration));
        assertEquals(2.5f, ((Probe.Data) t.probe().instanceData()).duration);
        PropertyBindingPath range = path(t.a().parametersId, "Range");
        t.a().parameters.set("Range", 3f);
        assertTrue(StateTreeEditorBindings.differsFromDefault(t.data(), range));
        assertTrue(StateTreeEditorBindings.resetToDefault(t.data(), range));
        assertEquals(0f, t.a().parameters.get("Range"));
        PropertyBindingPath inner = path(t.probe().id, "inner");
        ((Probe.Data) t.probe().instanceData()).inner.x = 4;
        assertTrue(StateTreeEditorBindings.differsFromDefault(t.data(), inner), "a struct compared field by field");
        ((Probe.Data) t.probe().instanceData()).inner.x = 0;
        assertFalse(StateTreeEditorBindings.differsFromDefault(t.data(), inner));
    }

    // ---- an event's payload ----

    /** A payload pointing at one of its own kind, at a struct, at a string — and keeping a secret. */
    public static class Link {
        public int value;
        public Link next;
        public Inner inner;
        public String label;

        @SuppressWarnings("unused")
        private int secret;
    }

    @Test
    void aPayloadListsItsBindableFieldsAndAClassOpenAboveDoesNotOpenAgain() {
        List<StateTreeEditorBindings.PayloadField> fields =
                StateTreeEditorBindings.payloadFields(Link.class, List.of(Link.class));
        assertEquals(
                List.of("value", "next", "inner", "label"),
                fields.stream().map(f -> f.field().getName()).toList(),
                "the private one is not offered");
        assertNull(fields.get(0).opens(), "a number has nothing under it");
        assertNull(fields.get(1).opens(), "a Link is open above it");
        assertSame(Inner.class, fields.get(2).opens());
        assertNull(fields.get(3).opens(), "a string is held whole");
        assertSame(
                Link.class,
                StateTreeEditorBindings.payloadFields(Link.class, List.of())
                        .get(1)
                        .opens(),
                "with nothing open above, a Link opens");
        assertTrue(
                StateTreeEditorBindings.payloadFields(String.class, List.of()).isEmpty());
    }

    // ---- names ----

    @Test
    void namesAreSpacedOutAsUnrealsDisplayNamesAre() {
        assertEquals("Max Health", StateTreeEditorBindings.toDisplayString("MaxHealth", false));
        assertEquals("Run Forever", StateTreeEditorBindings.toDisplayString("bRunForever", true));
        assertEquals("B Run", StateTreeEditorBindings.toDisplayString("bRun", false), "only a bool loses its b");
        assertEquals("Top Speed", StateTreeEditorBindings.toDisplayString("Top_Speed", false));
        assertEquals("Draw Scale 3D", StateTreeEditorBindings.toDisplayString("DrawScale3D", false));
        assertEquals("Duration", StateTreeEditorBindings.toDisplayString("duration", false));
        assertEquals("Time to Live", StateTreeEditorBindings.toDisplayString("timeToLive", false));
        assertEquals("Float", say(StateTreeEditorBindings.typeText(StateTreePropertyType.of(double.class))));
        assertEquals(
                "Integer",
                say(StateTreeEditorBindings.typeText(StateTreePropertyType.listOf(Integer.class))),
                "an array as its element");
        assertEquals("Mood", say(StateTreeEditorBindings.typeText(StateTreePropertyType.of(Mood.class))));
    }

    // ---- the Bindings tab ----

    /**
     * Unreal's {@code SBindingView} cells ({@code SPropertyBindingView.cpp};
     * {@code FStateTreeBindableStructDesc::ToString}).
     */
    @Test
    void theBindingsTabNamesEachSideByItsKindAndPlaceAndFlagsWhatIsGone() {
        Tree t = tree();
        StateTreeEditorBindings.bind(
                t.data(), path(t.data().rootParametersId, "MaxHealth"), path(t.probe().id, "speed"));
        StateTreeEditorNode<StateTreeCommonConditions.CompareInt> compare =
                t.b().addEnterCondition(new StateTreeCommonConditions.CompareInt());
        t.data().addPropertyBinding(path(t.data().rootParametersId, "Count"), path(compare.id, "left"));
        UUID gone = UUID.randomUUID();
        t.data().addPropertyBinding(path(gone, "value"), path(t.probe().id, "label"));
        t.data().addPropertyBinding(path(t.data().rootParametersId, "Nowhere"), path(t.probe().id, "duration"));
        t.data().addPropertyBinding(PropertyBindingPath.empty(t.a().eventId()), path(t.probe().id, "event"));

        List<StateTreeEditorBindings.TableRow> rows = StateTreeEditorBindings.table(t.data());
        assertEquals(5, rows.size(), "every binding, in the order kept");
        StateTreeEditorBindings.TableRow speed = rows.get(0);
        assertEquals("Parameter 'Global/Parameters'", say(speed.sourceStruct().text()));
        assertEquals("Max Health", say(speed.sourcePath().text()), "the names the properties show");
        assertEquals(
                "Task 'Root/A/B/" + say(StateTreeEditorDescriptions.nodeName(t.probe())) + "'",
                say(speed.targetStruct().text()));
        assertEquals("Speed", say(speed.targetPath().text()));
        assertNull(speed.sourcePath().error());
        assertNull(speed.targetPath().error());
        assertEquals(
                "Condition 'Root/A/B/EnterConditions/" + say(StateTreeEditorDescriptions.nodeName(compare)) + "'",
                say(rows.get(1).targetStruct().text()),
                "an enter condition's place ends in /EnterConditions");

        StateTreeEditorBindings.TableRow missing = rows.get(2);
        assertEquals("???", say(missing.sourceStruct().text()));
        assertEquals("Struct is missing!", say(missing.sourceStruct().error()));
        assertEquals("value", say(missing.sourcePath().text()), "as written");
        assertEquals(
                "Could not find a valid property from the binding path.",
                say(missing.sourcePath().error()),
                "its path flagged too");
        assertEquals(
                "Could not find a valid property from the binding path.",
                say(rows.get(3).sourcePath().error()),
                "a path that leads nowhere");
        assertNull(rows.get(3).sourceStruct().error());
        StateTreeEditorBindings.TableRow whole = rows.get(4);
        assertEquals(
                "State Event 'Root/A/EnterConditions/Enter Event'",
                say(whole.sourceStruct().text()));
        assertEquals("", say(whole.sourcePath().text()), "a whole struct: no path");
        assertNull(whole.sourcePath().error(), "and nothing wrong with it");
    }

    /** Unreal's StatePath for a transition's condition and a consideration; its source kinds' display names. */
    @Test
    void theBindingsTabPlacesATransitionsConditionByItsIndexAConsiderationUnderItsStateAndNamesEveryKind() {
        Tree t = tree();
        t.b().addTransition(
                        StateTreeTypes.TransitionTrigger.ON_STATE_COMPLETED,
                        StateTreeTypes.TransitionType.GOTO_STATE,
                        t.a());
        StateTreeEditorTransition second = t.b().addTransition(
                        StateTreeTypes.TransitionTrigger.ON_STATE_COMPLETED,
                        StateTreeTypes.TransitionType.GOTO_STATE,
                        t.a());
        StateTreeEditorNode<StateTreeCommonConditions.CompareInt> gate =
                new StateTreeEditorNode<>(new StateTreeCommonConditions.CompareInt());
        second.conditions.add(gate);
        StateTreeEditorNode<StateTreeCommonConsiderations.Constant> utility =
                t.b().addConsideration(new StateTreeCommonConsiderations.Constant());
        t.data().addPropertyBinding(path(t.data().rootParametersId, "Count"), path(gate.id, "left"));
        t.data().addPropertyBinding(path(t.data().rootParametersId, "MaxHealth"), path(utility.id, "constant"));
        t.data().addPropertyBinding(PropertyBindingPath.empty(UUID.randomUUID()), path(t.probe().id, "event"));

        List<StateTreeEditorBindings.TableRow> rows = StateTreeEditorBindings.table(t.data());
        assertEquals(
                "Condition 'Root/A/B/Transition[1]/" + say(StateTreeEditorDescriptions.nodeName(gate)) + "'",
                say(rows.get(0).targetStruct().text()),
                "a transition's condition: under that transition, by its index");
        assertEquals(
                "Consideration 'Root/A/B/Considerations/" + say(StateTreeEditorDescriptions.nodeName(utility)) + "'",
                say(rows.get(1).targetStruct().text()));
        assertEquals(
                "Could not find a valid property from the binding path.",
                say(rows.get(2).sourcePath().error()),
                "a whole struct the tree does not have: its empty path flagged");

        List<String> names = new ArrayList<>();
        for (Source kind : Source.values()) {
            names.add(say(StateTreeEditorBindings.kindName(kind)));
        }
        List<String> expected = new ArrayList<>();
        for (Source kind : Source.values()) {
            expected.add(
                    switch (kind) {
                        case CONTEXT -> "Context";
                        case GLOBAL_PARAMETER -> "Parameter";
                        case EVALUATOR -> "Evaluator";
                        case GLOBAL_TASK -> "Global Task";
                        case STATE_PARAMETER, SUBTREE_PARAMETER -> "State Parameter";
                        case TASK -> "Task";
                        case CONDITION -> "Condition";
                        case CONSIDERATION -> "Consideration";
                        case TRANSITION_EVENT -> "Transition Event";
                        case STATE_EVENT -> "State Event";
                        case PROPERTY_FUNCTION -> "Property Function";
                        case NONE, EXTERNAL -> "Transition";
                    });
        }
        assertEquals(expected, names, "Unreal's EStateTreeBindableStructSource display names");
    }
}
