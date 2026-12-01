package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboLatePress;
import com.lowdragmc.entitystudio.core.combo.ComboLink;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.combo.ComboTiming;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * A combo graph on disk — {@code <name>.es_combo_graph.nbt} (doc 57 §11): its moves and its links, each by its id, in
 * the graph's order; tags by name, as every asset keeps them ({@link TagNbt}).
 *
 * <p>A link to or from a move the file does not have is dropped as it is read: a graph never holds an arrow to nowhere.
 */
public final class ComboGraphCodec {

    /** The file type — what the library's file provider names the file after. */
    public static final String TYPE = "es_combo_graph";

    private ComboGraphCodec() {}

    public static CompoundTag write(@Nullable ComboGraph graph) {
        CompoundTag tag = new CompoundTag();
        if (graph == null) {
            return tag;
        }
        ListTag moves = new ListTag();
        for (ComboMove move : graph.moves()) {
            moves.add(writeMove(move));
        }
        tag.put("moves", moves);
        ListTag links = new ListTag();
        for (ComboLink link : graph.links()) {
            links.add(writeLink(link));
        }
        tag.put("links", links);
        tag.putFloat("entryX", graph.entryX());
        tag.putFloat("entryY", graph.entryY());
        return tag;
    }

    public static ComboGraph read(@Nullable CompoundTag tag) {
        ComboGraph graph = new ComboGraph();
        if (tag == null) {
            return graph;
        }
        ListTag moves = tag.getList("moves", Tag.TAG_COMPOUND);
        for (int i = 0; i < moves.size(); i++) {
            CompoundTag move = moves.getCompound(i);
            if (move.hasUUID("id")) {
                graph.addMove(readMove(move));
            }
        }
        ListTag links = tag.getList("links", Tag.TAG_COMPOUND);
        for (int i = 0; i < links.size(); i++) {
            CompoundTag link = links.getCompound(i);
            if (!link.hasUUID("id") || !link.hasUUID("to")) {
                continue;
            }
            ComboLink read = readLink(link);
            if (graph.move(read.to()) != null && (read.isEntry() || graph.move(read.from()) != null)) {
                graph.addLink(read);
            }
        }
        graph.setEntryPosition(tag.getFloat("entryX"), tag.getFloat("entryY"));
        return graph;
    }

    private static CompoundTag writeMove(ComboMove move) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", move.id());
        tag.putString("name", move.name());
        tag.putString("montage", move.montage());
        tag.putFloat("rate", move.playRate());
        if (!move.cancelPointName().isEmpty()) {
            tag.putString("cancelPoint", move.cancelPointName());
        }
        tag.putString("latePress", move.latePress().name());
        if (!move.cost().isEmpty() || !move.cost().parameters().isEmpty()) {
            tag.put("cost", EffectEntryNbt.write(move.cost()));
        }
        tag.putString("cooldown", move.cooldownEffect());
        if (!move.cooldownTags().isEmpty()) {
            tag.put("cooldownTags", TagNbt.writeTags(move.cooldownTags()));
        }
        if (move.cooldownSeconds() > 0f) {
            tag.putFloat("cooldownSeconds", move.cooldownSeconds());
        }
        tag.put("startEffects", EffectEntryNbt.writeList(move.startEffects()));
        tag.put("cancelTags", TagNbt.writeTags(move.cancelAbilitiesWithTag()));
        tag.put("ownedTags", TagNbt.writeTags(move.ownedTags()));
        tag.put("committedTags", TagNbt.writeTags(move.committedTags()));
        tag.putBoolean("finisher", move.finisher());
        tag.putString("mixMode", move.mixMode().name());
        tag.putString("turn", move.turn().name());
        tag.putFloat("x", move.x());
        tag.putFloat("y", move.y());
        return tag;
    }

    private static ComboMove readMove(CompoundTag tag) {
        ComboMove move = new ComboMove(tag.getUUID("id"));
        move.setName(tag.getString("name"))
                .setMontage(tag.getString("montage"))
                .setPlayRate(tag.contains("rate") ? tag.getFloat("rate") : 1f)
                .setCancelPointName(tag.getString("cancelPoint"))
                .setLatePress(enumOf(ComboLatePress.class, tag.getString("latePress"), ComboLatePress.NOTHING))
                .setCooldownEffect(tag.getString("cooldown"))
                .setCooldownTags(TagNbt.readTags(tag, "cooldownTags"))
                .setCooldownSeconds(tag.getFloat("cooldownSeconds"))
                .setCancelAbilitiesWithTag(TagNbt.readTags(tag, "cancelTags"))
                .setOwnedTags(TagNbt.readTags(tag, "ownedTags"))
                .setCommittedTags(TagNbt.readTags(tag, "committedTags"))
                .setFinisher(tag.getBoolean("finisher"))
                .setMixMode(enumOf(MoveMixMode.class, tag.getString("mixMode"), MoveMixMode.OVERRIDE_ALL))
                .setTurn(enumOf(RootMotionTurn.class, tag.getString("turn"), RootMotionTurn.MOVER_SETTING))
                .setPosition(tag.getFloat("x"), tag.getFloat("y"));
        // absent from files saved before moves had a cost: free
        if (tag.contains("cost", Tag.TAG_COMPOUND)) {
            move.setCost(EffectEntryNbt.read(tag.getCompound("cost")));
        }
        move.setStartEffects(EffectEntryNbt.readList(tag.getList("startEffects", Tag.TAG_COMPOUND)));
        return move;
    }

    private static CompoundTag writeLink(ComboLink link) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", link.id());
        if (link.from() != null) {
            tag.putUUID("from", link.from());
        }
        tag.putUUID("to", link.to());
        tag.putString("input", link.input().name());
        if (link.timing() != ComboTiming.PRESS) {
            tag.putString("timing", link.timing().name());
        }
        if (link.minHeldSeconds() > 0f) {
            tag.putFloat("minHeld", link.minHeldSeconds());
        }
        tag.putString("window", link.window());
        tag.put("requirements", TagNbt.writeRequirements(link.requirements()));
        tag.putBoolean("immediate", link.immediate());
        return tag;
    }

    private static ComboLink readLink(CompoundTag tag) {
        ComboLink link =
                new ComboLink(tag.getUUID("id"), tag.hasUUID("from") ? tag.getUUID("from") : null, tag.getUUID("to"));
        GameplayTag input = GameplayTag.tryOf(tag.getString("input"));
        link.setInput(input == null ? GameplayTag.NONE : input)
                .setTiming(enumOf(ComboTiming.class, tag.getString("timing"), ComboTiming.PRESS))
                .setMinHeldSeconds(tag.getFloat("minHeld"))
                .setWindow(tag.getString("window"))
                .setRequirements(TagNbt.readRequirements(tag.getCompound("requirements")))
                .setImmediate(tag.getBoolean("immediate"));
        return link;
    }

    /** The constant named {@code name}, or {@code fallback} for none or a name this build does not know. */
    private static <E extends Enum<E>> E enumOf(Class<E> type, String name, E fallback) {
        if (name == null || name.isEmpty()) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException unknown) {
            return fallback;
        }
    }
}
