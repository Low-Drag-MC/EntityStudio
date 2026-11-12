package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * NBT form of a {@link GameplayTagTable} — the {@code data} of an {@code es_tags} asset file.
 *
 * <pre>
 *   tags:      [ {name: "state.stunned", comment: "…"}, … ]
 *   redirects: [ {from: "state.stun", to: "state.stunned"}, … ]
 * </pre>
 *
 * <p>Comments are omitted when empty, and the two lists when empty, as every codec here does.
 */
public final class TagTableCodec {

    public static final String TYPE = "es_tags";

    private TagTableCodec() {}

    public static CompoundTag write(GameplayTagTable table) {
        CompoundTag tag = new CompoundTag();
        if (!table.entries().isEmpty()) {
            ListTag tags = new ListTag();
            for (GameplayTagTable.Entry entry : table.entries()) {
                CompoundTag each = new CompoundTag();
                each.putString("name", entry.name());
                if (!entry.comment().isEmpty()) {
                    each.putString("comment", entry.comment());
                }
                tags.add(each);
            }
            tag.put("tags", tags);
        }
        if (!table.redirects().isEmpty()) {
            ListTag redirects = new ListTag();
            for (GameplayTagTable.Redirect redirect : table.redirects()) {
                CompoundTag each = new CompoundTag();
                each.putString("from", redirect.from());
                each.putString("to", redirect.to());
                redirects.add(each);
            }
            tag.put("redirects", redirects);
        }
        return tag;
    }

    public static GameplayTagTable read(CompoundTag tag) {
        ListTag tags = tag.getList("tags", Tag.TAG_COMPOUND);
        List<GameplayTagTable.Entry> entries = new ArrayList<>(tags.size());
        for (int i = 0; i < tags.size(); i++) {
            CompoundTag each = tags.getCompound(i);
            String name = each.getString("name");
            try {
                entries.add(new GameplayTagTable.Entry(name, each.getString("comment")));
            } catch (IllegalArgumentException e) {
                com.lowdragmc.entitystudio.EntityStudio.LOGGER.warn(
                        "[es] tag table names '{}', which is not a tag: {}", name, e.getMessage());
            }
        }
        ListTag redirectsTag = tag.getList("redirects", Tag.TAG_COMPOUND);
        List<GameplayTagTable.Redirect> redirects = new ArrayList<>(redirectsTag.size());
        for (int i = 0; i < redirectsTag.size(); i++) {
            CompoundTag each = redirectsTag.getCompound(i);
            try {
                redirects.add(new GameplayTagTable.Redirect(each.getString("from"), each.getString("to")));
            } catch (IllegalArgumentException e) {
                com.lowdragmc.entitystudio.EntityStudio.LOGGER.warn(
                        "[es] tag table redirect '{}' → '{}' is not well-formed: {}",
                        each.getString("from"),
                        each.getString("to"),
                        e.getMessage());
            }
        }
        return new GameplayTagTable(entries, redirects);
    }
}
