package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.registries.datamaps.AdvancedDataMapType;
import net.neoforged.neoforge.registries.datamaps.DataMapType;
import net.neoforged.neoforge.registries.datamaps.DataMapsUpdatedEvent;
import net.neoforged.neoforge.registries.datamaps.RegisterDataMapTypesEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * What every entity of a kind wears without anybody mounting it: the data map {@code es:default_mounts}, by entity type
 * or entity type tag. In a data pack or a mod's own data, {@code data/es/data_maps/entity_type/default_mounts.json}:
 *
 * <pre>{@code
 * {
 *   "values": {
 *     "#c:bosses": [{ "prefab": "es:cc_immune_body" }],
 *     "minecraft:iron_golem": [{ "prefab": "es:poise_body" }]
 *   }
 * }
 * }</pre>
 *
 * <ul>
 *   <li>{@code id}: the mount id, {@value #DEFAULT_ID} unsaid. A type given several by several packs or tags wears them
 *       all; of two under one id, the one read later.
 *   <li>{@code flags}: how it is worn, as {@code /es mount} is told; unsaid, as the prefab's root says.
 *   <li>{@code "remove": ["#c:bosses"]} beside {@code values}, in a pack read later, takes everything given so far away.
 * </ul>
 *
 * <p>Each always gives way to the entity's other mounts ({@link ESMountFlags#FALLBACK}): a character given to a whole
 * type to another worn as the body, anything else to a mount that has the same component.
 *
 * <p>Put on as an entity comes into a level, and brought in line then and at {@code /reload} with what its type gives
 * now. What the entity was given is kept on it ({@link ESAttachments#DEFAULT_MOUNTS_GIVEN}): one taken off by hand, or
 * put on otherwise, stays as it was left.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class DefaultMounts {

    public static final String DEFAULT_ID = "by_type";

    /** One prefab a type wears. A class, as how it is worn unsaid is found out as it is put on, and kept if it can be. */
    public static final class Entry {

        private static final Codec<Integer> FLAGS = Codec.STRING.comapFlatMap(
                text -> {
                    int flags = ESMountFlags.parse(text);
                    return flags < 0
                            ? DataResult.error(() -> "'" + text + "' is no way to wear a prefab: one of "
                                    + String.join(", ", ESMountFlags.names()) + ", or several joined by +")
                            : DataResult.success(flags);
                },
                ESMountFlags::describe);

        public static final Codec<Entry> CODEC = RecordCodecBuilder.create(entry -> entry.group(
                        Codec.string(1, Integer.MAX_VALUE)
                                .optionalFieldOf("id", DEFAULT_ID)
                                .forGetter(Entry::id),
                        ResourceLocation.CODEC.fieldOf("prefab").forGetter(Entry::prefab),
                        FLAGS.optionalFieldOf("flags").forGetter(its -> Optional.ofNullable(its.flags)))
                .apply(entry, (id, prefab, flags) -> new Entry(id, prefab, flags.orElse(null))));

        private final String id;
        private final ResourceLocation prefab;
        private final Integer flags;
        private ESMount mount;

        /** @param flags how it is worn ({@link ESMountFlags}), or null for as the prefab's root says */
        public Entry(String id, ResourceLocation prefab, Integer flags) {
            this.id = id;
            this.prefab = prefab;
            this.flags = flags;
        }

        public String id() {
            return id;
        }

        public ResourceLocation prefab() {
            return prefab;
        }

        private ESMount mount() {
            if (mount != null) {
                return mount;
            }
            ESMount made = new ESMount(id, prefab, (flags == null ? unasked() : flags) | ESMountFlags.FALLBACK);
            // not for an asset, which is read as it is saved now
            if (flags != null || Prefabs.has(prefab)) {
                mount = made;
            }
            return made;
        }

        private int unasked() {
            ESObject root = Prefabs.has(prefab)
                    ? Prefabs.instantiate(prefab)
                    : ESAssets.server().get(ESAssetKinds.PREFAB, prefab.toString());
            if (root == null) {
                WarnOnce.warn(
                        "default-mounts-" + prefab,
                        "es:default_mounts gives prefab '{}', which this server cannot read; it is mounted all the same",
                        prefab);
            }
            return ESMountFlags.unasked(root);
        }
    }

    private static final Codec<List<Entry>> ENTRIES = Entry.CODEC.listOf().validate(entries -> {
        Set<String> ids = new HashSet<>();
        for (Entry entry : entries) {
            if (!ids.add(entry.id())) {
                return DataResult.error(() -> "two mounts with the id '" + entry.id() + "' on one type");
            }
        }
        return DataResult.success(entries);
    });

    public static final DataMapType<EntityType<?>, List<Entry>> DATA = AdvancedDataMapType.builder(
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "default_mounts"),
                    Registries.ENTITY_TYPE,
                    ENTRIES)
            .merger(DefaultMounts::merge)
            .build();

    private DefaultMounts() {}

    /** Mod bus. */
    public static void register(RegisterDataMapTypesEvent event) {
        event.register(DATA);
    }

    private static List<Entry> merge(
            Registry<EntityType<?>> types,
            Either<TagKey<EntityType<?>>, ResourceKey<EntityType<?>>> first,
            List<Entry> older,
            Either<TagKey<EntityType<?>>, ResourceKey<EntityType<?>>> second,
            List<Entry> newer) {
        Map<String, Entry> byId = new LinkedHashMap<>();
        older.forEach(entry -> byId.put(entry.id(), entry));
        newer.forEach(entry -> byId.put(entry.id(), entry));
        return List.copyOf(byId.values());
    }

    /** What an entity of {@code type} wears, as the data packs say now. */
    public static List<Entry> of(EntityType<?> type) {
        List<Entry> entries = type.builtInRegistryHolder().getData(DATA);
        return entries == null ? List.of() : entries;
    }

    /**
     * Brings what {@code entity} wears in line with what its type gives: what it was not given before is put on, unless
     * something is worn under that id; what its type no longer gives is taken off; what is given otherwise is changed —
     * the last two only while it still wears the prefab it was given. Server side.
     */
    public static void settle(Entity entity) {
        settle(entity, of(entity.getType()));
    }

    /** {@link #settle(Entity)} for one whose kind gives {@code gives}, whatever the packs say. */
    public static void settle(Entity entity, List<Entry> gives) {
        ESMounts given = entity.getExistingDataOrNull(ESAttachments.DEFAULT_MOUNTS_GIVEN);
        if (given == null) {
            given = ESMounts.EMPTY;
        }
        if (gives.isEmpty() && given.isEmpty()) {
            return;
        }
        IESEntity body = IESEntity.of(entity);
        List<ESMount> next = new ArrayList<>(gives.size());
        for (Entry entry : gives) {
            ESMount mount = entry.mount();
            next.add(mount);
            ESMount was = given.find(entry.id());
            ESMount worn = body.esMount(entry.id());
            if (was == null) {
                if (worn == null) {
                    body.addESMount(mount);
                }
            } else if (!was.equals(mount) && isAsGiven(worn, was)) {
                body.updateESMount(
                        mount.prefab().equals(worn.prefab()) ? mount.withOverrides(worn.overrides()) : mount);
            }
        }
        ESMounts gave = new ESMounts(next);
        for (ESMount was : given.mounts()) {
            if (gave.find(was.id()) == null && isAsGiven(body.esMount(was.id()), was)) {
                body.removeESMount(was.id());
            }
        }
        if (!gave.equals(given)) {
            entity.setData(ESAttachments.DEFAULT_MOUNTS_GIVEN, gave);
        }
    }

    private static boolean isAsGiven(ESMount worn, ESMount given) {
        return worn != null && worn.prefab().equals(given.prefab());
    }

    private static boolean gives(Level level) {
        // a scene's objects are kept as their author put them; they are given theirs where the scene is played
        return level instanceof ServerLevel server && !SceneEditing.isEditLevel(server);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onJoin(EntityJoinLevelEvent event) {
        if (gives(event.getLevel())) {
            settle(event.getEntity());
        }
    }

    /**
     * A mob turned into another (a zombie into a drowned) wears what the old one did, which NeoForge copies onto it
     * after it is in the level, over what its own type gave it there — so what that was is settled again, from what the
     * old one had been given. Told to those who see it, as the copy is to nobody.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onConverted(LivingConversionEvent.Post event) {
        Entity turned = event.getOutcome();
        if (!gives(turned.level())) {
            return;
        }
        ESMounts given = event.getEntity().getExistingDataOrNull(ESAttachments.DEFAULT_MOUNTS_GIVEN);
        if (given != null) {
            // taken off by hand, it stays off: one who wears nothing has nothing copied over what this was given
            ESMounts wore = ESMounts.of(event.getEntity());
            for (ESMount was : given.mounts()) {
                if (wore.find(was.id()) == null) {
                    IESEntity.of(turned).removeESMount(was.id());
                }
            }
        }
        if (given != null || turned.hasData(ESAttachments.DEFAULT_MOUNTS_GIVEN)) {
            turned.setData(ESAttachments.DEFAULT_MOUNTS_GIVEN, given == null ? ESMounts.EMPTY : given);
            settle(turned);
        }
        if (turned.hasData(ESAttachments.MOUNTS)) {
            turned.syncData(ESAttachments.MOUNTS);
        }
        if (turned.hasData(ESAttachments.TEAM)) {
            turned.syncData(ESAttachments.TEAM);
        }
    }

    /** {@code /reload}: whoever is in a level is brought in line with the packs as they are now. */
    @SubscribeEvent
    public static void onDataMapsUpdated(DataMapsUpdatedEvent event) {
        // read once before there is a server, for the one starting
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null
                || event.getCause() != DataMapsUpdatedEvent.UpdateCause.SERVER_RELOAD
                || event.getRegistryKey() != Registries.ENTITY_TYPE) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            if (gives(level)) {
                List<Entity> entities = new ArrayList<>();
                level.getAllEntities().forEach(entities::add);
                entities.forEach(DefaultMounts::settle);
            }
        }
    }
}
