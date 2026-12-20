package com.lowdragmc.entitystudio.runtime.targeting;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import org.jetbrains.annotations.Nullable;

/**
 * Entity types as a targeting preset names them: a type by its id, {@code minecraft:pig}, or a tag of types as data
 * packs and commands write one, {@code #minecraft:skeletons}.
 */
public final class EntityTypeNames {

    public static final String TAG = "#";

    private static final Map<String, Optional<TagKey<EntityType<?>>>> TAGS = new ConcurrentHashMap<>();

    private EntityTypeNames() {}

    /** Whether {@code type}, whose id is {@code id}, is the type {@code name} names or in the tag it names. */
    public static boolean matches(EntityType<?> type, String id, String name) {
        if (!name.startsWith(TAG)) {
            return name.equals(id);
        }
        TagKey<EntityType<?>> tag = tag(name);
        return tag != null && type.is(tag);
    }

    /** The tag a name starting with {@code #} names; null, said once, for one that is not an id. */
    @Nullable
    public static TagKey<EntityType<?>> tag(String name) {
        return TAGS.computeIfAbsent(name, EntityTypeNames::parse).orElse(null);
    }

    private static Optional<TagKey<EntityType<?>>> parse(String name) {
        ResourceLocation id = name.startsWith(TAG) ? ResourceLocation.tryParse(name.substring(TAG.length())) : null;
        if (id == null) {
            WarnOnce.warn(
                    "entity-type-tag:" + name,
                    "a targeting preset names the entity type tag '{}', which is not an id; it matches nothing",
                    name);
            return Optional.empty();
        }
        return Optional.of(TagKey.create(Registries.ENTITY_TYPE, id));
    }

    /**
     * Every entity type by id, then every tag of entity types the game knows, each run of them sorted. Tags are the
     * data packs' of the world joined last: before any, there are none.
     */
    public static List<String> all() {
        List<String> types = new ArrayList<>();
        for (ResourceLocation id : BuiltInRegistries.ENTITY_TYPE.keySet()) {
            types.add(id.toString());
        }
        types.sort(null);
        List<String> tags = new ArrayList<>();
        BuiltInRegistries.ENTITY_TYPE.getTagNames().forEach(tag -> tags.add(TAG + tag.location()));
        tags.sort(null);
        types.addAll(tags);
        return types;
    }

    /**
     * The names of {@link #all} whose id, or whose type's name in the game's language, holds {@code word}. A tag typed
     * out after {@code #} that no tag listed holds is offered too, written out in full: a mod's tags are not listed
     * before a world has loaded them.
     */
    public static List<String> search(String word) {
        String wanted = word.toLowerCase(Locale.ROOT).trim();
        Language language = Language.getInstance();
        List<String> found = new ArrayList<>();
        boolean tagFound = false;
        for (String name : all()) {
            EntityType<?> type = type(name);
            if (name.contains(wanted)
                    || type != null
                            && language.getOrDefault(type.getDescriptionId())
                                    .toLowerCase(Locale.ROOT)
                                    .contains(wanted)) {
                found.add(name);
                tagFound |= type == null;
            }
        }
        ResourceLocation typed =
                wanted.startsWith(TAG) ? ResourceLocation.tryParse(wanted.substring(TAG.length())) : null;
        if (!tagFound && typed != null && !typed.getPath().isEmpty()) {
            found.add(TAG + typed);
        }
        return found;
    }

    /** The type a name that is no tag names; null for a tag or a type this game does not have. */
    @Nullable
    public static EntityType<?> type(String name) {
        ResourceLocation id = name.startsWith(TAG) ? null : ResourceLocation.tryParse(name);
        return id == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
    }
}
