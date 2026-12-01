package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboLatePress;
import com.lowdragmc.entitystudio.core.combo.ComboLink;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.combo.ComboTiming;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

/** A combo graph on disk: every field back as it was written, and no link left pointing at nothing. */
class ComboGraphCodecTest {

    @Test
    void aGraphComesBackAsItWasWritten() {
        ComboGraph graph = new ComboGraph();
        ComboMove a = graph.addMove(new ComboMove()
                .setName("A")
                .setMontage("ns:a")
                .setPlayRate(1.5f)
                .setCancelPointName("late")
                .setLatePress(ComboLatePress.SELF)
                .setCost(EffectEntry.of("ns:cost").with(GameplayTag.of("es_test.codec.amount"), 12f))
                .setCooldownEffect("ns:cd")
                .setCooldownSeconds(4.5f)
                .setCooldownTags(GameplayTagContainer.ofNames(List.of("es_test.codec.cooling")))
                .setStartEffects(List.of(
                        EffectEntry.of("ns:buff").with(GameplayTag.of("es_test.codec.seconds"), 0.8f),
                        EffectEntry.of("ns:plain")))
                .setCancelAbilitiesWithTag(GameplayTagContainer.ofNames(List.of("es_test.codec.cut")))
                .setOwnedTags(GameplayTagContainer.ofNames(List.of("es_test.codec.held")))
                .setCommittedTags(GameplayTagContainer.ofNames(List.of("es_test.codec.committed")))
                .setFinisher(true)
                .setMixMode(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY)
                .setTurn(RootMotionTurn.LOCKED)
                .setPosition(10f, 20f));
        ComboMove b = graph.addMove(new ComboMove().setName("B").setMontage("ns:b"));
        graph.addLink(new ComboLink(null, a.id())
                .setInput(GameplayTag.of("es_test.codec.press"))
                .setImmediate(true));
        graph.addLink(new ComboLink(a.id(), b.id())
                .setInput(GameplayTag.of("es_test.codec.press"))
                .setWindow("next")
                .setRequirements(new GameplayTagRequirements(
                        GameplayTagContainer.ofNames(List.of("es_test.codec.hot")),
                        GameplayTagContainer.ofNames(List.of("es_test.codec.cold")),
                        null)));
        graph.setEntryPosition(-5f, 3f);

        ComboGraph back = ComboGraphCodec.read(ComboGraphCodec.write(graph));
        assertEquals(2, back.moves().size());
        ComboMove readA = back.move(a.id());
        assertEquals("A", readA.name());
        assertEquals("ns:a", readA.montage());
        assertEquals(1.5f, readA.playRate());
        assertEquals("late", readA.cancelPointName());
        assertEquals("", back.move(b.id()).cancelPointName(), "unset: the earliest");
        assertEquals(ComboLatePress.SELF, readA.latePress());
        assertEquals(ComboLatePress.NOTHING, back.move(b.id()).latePress(), "unset: nothing");
        assertEquals(
                graph.selfLink(a.id()).id(),
                back.selfLink(a.id()).id(),
                "a move's way over again is named alike by every copy of the graph");
        assertEquals(a.id(), back.link(graph.selfLink(a.id()).id()).to());
        assertEquals(
                EffectEntry.of("ns:cost").with(GameplayTag.of("es_test.codec.amount"), 12f),
                readA.cost(),
                "its cost with the numbers it is given");
        assertEquals(EffectEntry.EMPTY, back.move(b.id()).cost(), "unset, as in a file from before costs: free");
        assertTrue(!ComboGraphCodec.write(graph)
                .getList("moves", 10)
                .getCompound(1)
                .contains("cost"));
        assertEquals("ns:cd", readA.cooldownEffect());
        assertEquals(4.5f, readA.cooldownSeconds());
        assertTrue(readA.cooldownTags().hasTagExact(GameplayTag.of("es_test.codec.cooling")));
        assertEquals(0f, back.move(b.id()).cooldownSeconds(), "unset: the effect's own");
        assertTrue(back.move(b.id()).cooldownTags().isEmpty(), "unset: none");
        assertEquals(
                List.of(
                        EffectEntry.of("ns:buff").with(GameplayTag.of("es_test.codec.seconds"), 0.8f),
                        EffectEntry.of("ns:plain")),
                readA.startEffects(),
                "each start effect with the numbers it is given");
        assertTrue(readA.cancelAbilitiesWithTag().hasTagExact(GameplayTag.of("es_test.codec.cut")));
        assertTrue(readA.ownedTags().hasTagExact(GameplayTag.of("es_test.codec.held")));
        assertTrue(readA.committedTags().hasTagExact(GameplayTag.of("es_test.codec.committed")));
        assertTrue(back.move(b.id()).committedTags().isEmpty(), "unset: none");
        assertTrue(readA.finisher());
        assertEquals(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, readA.mixMode());
        assertEquals(RootMotionTurn.LOCKED, readA.turn());
        assertEquals(MoveMixMode.OVERRIDE_ALL, back.move(b.id()).mixMode(), "unset: Unreal's default");
        assertEquals(RootMotionTurn.MOVER_SETTING, back.move(b.id()).turn());
        assertEquals(10f, readA.x());
        assertEquals(20f, readA.y());
        assertEquals(2, back.links().size());
        ComboLink entry = back.links().get(0);
        assertNull(entry.from());
        assertEquals(a.id(), entry.to());
        assertTrue(entry.immediate());
        ComboLink next = back.links().get(1);
        assertEquals(a.id(), next.from());
        assertEquals("next", next.window());
        assertEquals(false, next.immediate());
        assertEquals(graph.links().get(1).requirements(), next.requirements());
        assertEquals(-5f, back.entryX());
        assertEquals(3f, back.entryY());
    }

    @Test
    void aLinkToAMoveTheFileDoesNotHaveIsDropped() {
        ComboGraph graph = new ComboGraph();
        ComboMove a = graph.addMove(new ComboMove().setName("A"));
        CompoundTag written = ComboGraphCodec.write(graph);
        CompoundTag dangling = new CompoundTag();
        dangling.putUUID("id", UUID.randomUUID());
        dangling.putUUID("from", a.id());
        dangling.putUUID("to", UUID.randomUUID());
        ListTag links = new ListTag();
        links.add(dangling);
        written.put("links", links);
        assertEquals(0, ComboGraphCodec.read(written).links().size());
    }

    /** A link's timing and the hold it asks for survive; a press link, the default, writes neither. */
    @Test
    void aLinksTimingAndItsHoldSurvive() {
        ComboGraph graph = new ComboGraph();
        ComboMove a = graph.addMove(new ComboMove().setName("A"));
        ComboMove b = graph.addMove(new ComboMove().setName("B"));
        GameplayTag charge = GameplayTag.of("input.estest_codec.charge");
        graph.addLink(new ComboLink(a.id(), b.id())
                .setInput(charge)
                .setTiming(ComboTiming.RELEASE)
                .setMinHeldSeconds(1.25f));
        graph.addLink(new ComboLink(a.id(), b.id()).setInput(charge).setTiming(ComboTiming.HOLD));
        graph.addLink(new ComboLink(null, a.id()).setInput(charge));

        ComboGraph back = ComboGraphCodec.read(ComboGraphCodec.write(graph));
        assertEquals(ComboTiming.RELEASE, back.links().get(0).timing());
        assertEquals(1.25f, back.links().get(0).minHeldSeconds());
        assertEquals(ComboTiming.HOLD, back.links().get(1).timing());
        assertEquals(ComboTiming.PRESS, back.links().get(2).timing());
        CompoundTag press = ComboGraphCodec.write(graph).getList("links", 10).getCompound(2);
        assertTrue(!press.contains("timing") && !press.contains("minHeld"));
    }
}
