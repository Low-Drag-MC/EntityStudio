package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.entitystudio.runtime.entity.ESStateWire;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ability system component's tag layer: two containers, one answer; the replicated layer's
 * wire form; and the lookup every caller goes through.
 */
class AbilitySystemComponentTagsTest {

    private static final GameplayTag STATE = GameplayTag.of("state");
    private static final GameplayTag STUNNED = GameplayTag.of("state.stunned");
    private static final GameplayTag ARMED = GameplayTag.of("state.armed");
    private static final GameplayTag PHASE2 = GameplayTag.of("boss.phase2");

    @BeforeEach
    void reset() {
        GameplayTags.resetForTests();
    }

    /** A component on an object on no entity: its own authority, as a fixture's tree is. */
    private static AbilitySystemComponent standalone() {
        ESObject object = new ESObject("body");
        return object.addComponent(new AbilitySystemComponent());
    }

    @Test
    void theTwoLayersAnswerAsOne() {
        AbilitySystemComponent system = standalone();
        assertTrue(system.isAuthority(), "no host means this copy decides");
        system.addLooseTag(STUNNED);
        assertTrue(system.addReplicatedTag(PHASE2, 2));
        assertTrue(system.hasTag(STUNNED));
        assertTrue(system.hasTag(STATE), "hierarchical through the local layer");
        assertTrue(system.hasTag(PHASE2));
        assertTrue(system.hasTagExact(PHASE2));
        assertFalse(system.hasTagExact(STATE));
        assertEquals(1, system.tagCount(STUNNED));
        assertEquals(2, system.tagCount(PHASE2));
        assertTrue(system.hasAny(GameplayTagContainer.of(STATE, ARMED)));
        assertTrue(system.hasAll(GameplayTagContainer.of(STATE, PHASE2)), "one from each layer");
        assertFalse(system.hasAll(GameplayTagContainer.of(STATE, ARMED)));
        assertTrue(system.hasAll(new GameplayTagContainer()));
        assertFalse(system.hasAny(new GameplayTagContainer()));
        assertTrue(system.hasAllExact(GameplayTagContainer.of(STUNNED, PHASE2)));
        assertFalse(system.hasAllExact(GameplayTagContainer.of(STATE)));
        assertTrue(system.hasAnyExact(GameplayTagContainer.of(STATE, PHASE2)));
        assertEquals(GameplayTagContainer.of(STUNNED, PHASE2), system.ownedTags());
    }

    @Test
    void theSameTagInBothLayersIsTheSumAndStaysHeldUntilBothLetGo() {
        AbilitySystemComponent system = standalone();
        system.addLooseTag(STUNNED);
        system.addReplicatedTag(STUNNED);
        assertEquals(2, system.tagCount(STUNNED));
        system.removeLooseTag(STUNNED);
        assertTrue(system.hasTag(STUNNED), "the server's copy is still there");
        system.removeReplicatedTag(STUNNED);
        assertFalse(system.hasTag(STUNNED));
        system.removeLooseTag(STUNNED);
        assertEquals(0, system.tagCount(STUNNED), "never below zero");
    }

    @Test
    void looseCountsAndSetCount() {
        AbilitySystemComponent system = standalone();
        system.addLooseTag(STUNNED, 3);
        assertEquals(3, system.tagCount(STUNNED));
        system.removeLooseTag(STUNNED, 2);
        assertEquals(1, system.tagCount(STUNNED));
        system.setLooseTagCount(STUNNED, 5);
        assertEquals(5, system.tagCount(STUNNED));
        system.addLooseTag(GameplayTag.NONE);
        system.addLooseTag(null);
        assertEquals(1, system.localTags().size());
        assertTrue(system.setReplicatedTagCount(PHASE2, 4));
        assertEquals(4, system.tagCount(PHASE2));
    }

    @Test
    void queriesAndRequirementsSeeBothLayers() {
        AbilitySystemComponent system = standalone();
        system.addLooseTag(ARMED);
        system.addReplicatedTag(PHASE2);
        assertTrue(system.matches(GameplayTagQuery.parse("allOf(any(state.armed), any(boss.phase2), none(state.stunned))")));
        assertFalse(system.matches(GameplayTagQuery.EMPTY));
        GameplayTagRequirements gate = new GameplayTagRequirements(
                GameplayTagContainer.of(ARMED), GameplayTagContainer.of(STUNNED), null);
        assertTrue(system.meets(gate));
        assertTrue(system.meets(new GameplayTagRequirements()));
        system.addLooseTag(STUNNED);
        assertFalse(system.meets(gate));
    }

    @Test
    void aListenerHearsTheCombinedCountAndOnlyItsOwnCrossings() {
        AbilitySystemComponent system = standalone();
        List<String> any = new ArrayList<>();
        List<String> crossings = new ArrayList<>();
        system.addTagListener(STUNNED, EventType.ANY_COUNT_CHANGE,
                (tag, now, was) -> any.add(was + "->" + now));
        system.addTagListener(STUNNED, EventType.NEW_OR_REMOVED,
                (tag, now, was) -> crossings.add(was + "->" + now));
        system.addLooseTag(STUNNED);          // 0 -> 1: local
        system.addReplicatedTag(STUNNED);     // 1 -> 2: the other layer, combined not crossing
        system.removeLooseTag(STUNNED);       // 2 -> 1: still held by the server's copy
        system.removeReplicatedTag(STUNNED);  // 1 -> 0
        assertEquals(List.of("0->1", "1->2", "2->1", "1->0"), any);
        assertEquals(List.of("0->1", "1->0"), crossings,
                "a layer letting go while the other still holds is not a removal");
    }

    @Test
    void aParentListenerAndAGenericListener() {
        AbilitySystemComponent system = standalone();
        List<String> parent = new ArrayList<>();
        List<String> everything = new ArrayList<>();
        system.addTagListener(STATE, EventType.ANY_COUNT_CHANGE,
                (tag, now, was) -> parent.add(tag.name() + "=" + now));
        var generic = system.addTagListener(EventType.NEW_OR_REMOVED,
                (tag, now, was) -> everything.add(tag.name()));
        system.addLooseTag(STUNNED);
        system.addReplicatedTag(ARMED);
        assertEquals(List.of("state=1", "state=2"), parent);
        assertEquals(List.of("state.stunned", "state", "state.armed"), everything,
                "state's own crossing was 0->1 on the first add only");
        system.removeTagListener(generic);
        system.removeTagListener(null);
        system.removeLooseTag(STUNNED);
        assertEquals(3, everything.size(), "removed listeners hear nothing");
    }

    @Test
    void aRemovedListenerIsGone() {
        AbilitySystemComponent system = standalone();
        List<Integer> heard = new ArrayList<>();
        var registration = system.addTagListener(STUNNED, EventType.ANY_COUNT_CHANGE,
                (tag, now, was) -> heard.add(now));
        system.removeTagListener(registration);
        system.addLooseTag(STUNNED);
        assertTrue(heard.isEmpty());
    }

    /**
     * <b>The replicated layer crosses the wire; the local one does not.</b> What the authority put
     * there arrives on the watcher's replicated layer, through the container, so the watcher's
     * listeners hear it as the change it is — and what the watcher held locally is untouched.
     */
    @Test
    void theReplicatedLayerRoundTripsAndTheLocalOneStaysHome() {
        GameplayTags.define("boss.phase2");
        GameplayTags.buildNetTable();
        AbilitySystemComponent server = standalone();
        server.addReplicatedTag(PHASE2, 2);
        server.addReplicatedTag(STUNNED);
        server.addLooseTag(ARMED);

        AbilitySystemComponent client = standalone();
        client.addLooseTag(ARMED);   // its own window, open
        List<String> heard = new ArrayList<>();
        client.addTagListener(EventType.ANY_COUNT_CHANGE, (tag, now, was) -> heard.add(tag.name() + "=" + now));

        ESStateWire.apply(List.of(client), ESStateBytes.reading(full(List.of(server))));

        assertEquals(2, client.tagCount(PHASE2));
        assertEquals(1, client.tagCount(STUNNED));
        assertEquals(1, client.tagCount(ARMED), "the server's loose tag did not travel; the client's own is still one");
        assertTrue(client.replicatedTags().hasTagExact(PHASE2));
        assertFalse(client.replicatedTags().hasTag(ARMED));
        assertTrue(heard.contains("boss.phase2=2"));
        assertTrue(heard.contains("state.stunned=1"));
        assertTrue(heard.contains("state=2"), "state counts the local armed and the replicated stunned");

        // the server lets go of one: the next message drops it on the client, with an event
        server.removeReplicatedTag(STUNNED);
        heard.clear();
        ESStateWire.apply(List.of(client), ESStateBytes.reading(full(List.of(server))));
        assertFalse(client.hasTag(STUNNED));
        assertEquals(2, client.tagCount(PHASE2), "what did not change is not re-added");
        assertTrue(heard.contains("state.stunned=0"));
        assertFalse(heard.contains("boss.phase2=2"), "an unchanged count is not an event");
    }

    @Test
    void theReplicatedLayerIsNetOnly() {
        AbilitySystemComponent system = standalone();
        assertTrue(system.replicatesState());
        assertFalse(system.persistsState(), "a tag is a decision the world made now, not one it reloads");
    }

    @Test
    void theLookupWalksUpThenAcrossThenDown() {
        ESObject root = new ESObject("root");
        ESObject hand = new ESObject("hand");
        root.addChild(hand);
        assertNull(AbilitySystems.of(hand), "nothing anywhere");
        AbilitySystemComponent onRoot = root.addComponent(new AbilitySystemComponent());
        assertSame(onRoot, AbilitySystems.of(hand), "up the tree");
        assertSame(onRoot, AbilitySystems.of(root));
        assertSame(onRoot, AbilitySystems.of(onRoot), "a component is a target of its own object");
        assertNull(AbilitySystems.of((Object) null));
        assertNull(AbilitySystems.of("not an object"));

        ESObject other = new ESObject("other");
        ESObject deep = new ESObject("deep");
        other.addChild(deep);
        AbilitySystemComponent below = deep.addComponent(new AbilitySystemComponent());
        assertSame(below, AbilitySystems.of(other), "down, for a tree whose component sits below the asker");

        // up means the NEAREST ancestor's, not the first one a search from the root would meet:
        // a body whose left arm and right arm each carry one answers a hand with its own arm's
        ESObject body = new ESObject("body");
        ESObject leftArm = new ESObject("arm.L");
        ESObject rightArm = new ESObject("arm.R");
        ESObject rightHand = new ESObject("hand.R");
        body.addChild(leftArm);
        body.addChild(rightArm);
        rightArm.addChild(rightHand);
        AbilitySystemComponent onLeft = leftArm.addComponent(new AbilitySystemComponent());
        AbilitySystemComponent onRight = rightArm.addComponent(new AbilitySystemComponent());
        assertSame(onRight, AbilitySystems.of(rightHand), "the ancestor's, not the first below the root");
        assertSame(onLeft, AbilitySystems.of(body), "nothing above the root: the first below it");
    }

    @Test
    void toStringShowsEachLayer() {
        AbilitySystemComponent system = standalone();
        system.addLooseTag(STUNNED);
        system.addReplicatedTag(PHASE2);
        String text = system.toString();
        assertTrue(text.contains("NONE={state.stunned=1}"), text);
        assertTrue(text.contains("TAG_AND_COUNT_TO_ALL={boss.phase2=1}"), text);
        assertNotNull(system.type());
        assertEquals(AbilitySystemComponent.TYPE, system.type());
    }

    private static byte[] full(List<ESComponent> slots) {
        long[] masks = new long[slots.size()];
        for (int i = 0; i < slots.size(); i++) {
            masks[i] = slots.get(i).stateSchema().netMask();
        }
        ESStateBytes out = new ESStateBytes();
        ESStateWire.write(slots, masks, true, out);
        return out.toByteArray();
    }
}
