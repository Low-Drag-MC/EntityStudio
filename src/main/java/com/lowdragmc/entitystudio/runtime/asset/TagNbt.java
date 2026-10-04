package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * <b>Tags and tag requirements, as NBT</b> — shared by every asset that carries them.
 *
 * <p>⚠️ <b>By name, never by index.</b> A tag's network index is assigned per session by the tag
 * table and means nothing to a file; writing one would make a saved asset depend on the order the
 * tables happened to load in. The same rule the effect codec follows for enums, for the same
 * reason.
 *
 * <p>⚠️ An unparseable name is <b>dropped</b> rather than kept as a broken tag: a tag that cannot
 * be a tag matches nothing, and keeping it would put an object in the container that every query
 * has to tolerate. The asset says so by having one fewer tag than the author typed, which is
 * visible; a phantom tag is not.
 */
public final class TagNbt {

    private TagNbt() {
    }

    public static ListTag writeTags(GameplayTagContainer tags) {
        ListTag list = new ListTag();
        if (tags != null) {
            for (GameplayTag tag : tags) {
                list.add(StringTag.valueOf(tag.name()));
            }
        }
        return list;
    }

    public static GameplayTagContainer readTags(CompoundTag tag, String key) {
        GameplayTagContainer container = new GameplayTagContainer();
        ListTag list = tag.getList(key, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            GameplayTag parsed = GameplayTag.tryOf(list.getString(i));
            if (parsed != null) {
                container.add(parsed);
            }
        }
        return container;
    }

    public static CompoundTag writeRequirements(GameplayTagRequirements requirements) {
        CompoundTag tag = new CompoundTag();
        // ⚠️ none and an empty one are the same requirement, written the same: none was written as nothing and read back
        // as an empty one, which then wrote three empty fields — a file that changed every time it was saved
        if (requirements == null || requirements.isEmpty()) {
            return tag;
        }
        tag.put("require", writeTags(requirements.require()));
        tag.put("ignore", writeTags(requirements.ignore()));
        tag.putString("query", requirements.query().toString());
        return tag;
    }

    public static GameplayTagRequirements readRequirements(CompoundTag tag) {
        return new GameplayTagRequirements(readTags(tag, "require"), readTags(tag, "ignore"),
                GameplayTagQuery.parse(tag.getString("query")));
    }
}
