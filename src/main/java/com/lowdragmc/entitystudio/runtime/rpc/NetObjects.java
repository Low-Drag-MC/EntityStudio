package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.core.combo.ComboPress;
import com.lowdragmc.entitystudio.core.combo.ComboStart;
import com.lowdragmc.entitystudio.core.combo.ComboTiming;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Objects that can name themselves across the wire — Unreal's {@code IsSupportedForNetworking}. What a grant came from
 * ({@code FGameplayAbilitySpec::SourceObject}) and an effect's source ({@code FGameplayEffectContext::SourceObject},
 * sent when {@code bReplicateSourceObject}) cross as something the other side finds again: an entity by its id, an
 * item by its name, an object or a component of an entity's tree by the entity, the mount and its ids there
 * ({@link ComponentAddress}: one prefab can be mounted twice, with the same ids in both). Anything no kind knows does
 * not cross and arrives as nothing, as an object Unreal cannot send does — an item stack too (a value with no identity
 * to find again), and an object a script made at runtime, whose id is random on each side.
 *
 * <p>An open registry: a mod whose own objects can be found again on both sides (an equipment instance, a slot)
 * registers a kind, and every place that sends a source object sends it. Kinds registered later are asked first.
 *
 * <p>Found again as it arrives: an entity the client does not have yet is nothing, and stays nothing, where Unreal's
 * {@code NetGUID} resolves a late arrival afterwards.
 */
public final class NetObjects {

    /** One kind of object that can cross. */
    public interface Kind {

        /** What it is written under. */
        String id();

        /** Whether this kind writes {@code object}. */
        boolean handles(Object object);

        /** Writes {@code object} — one {@link #handles} took — into {@code into}. */
        void write(Object object, CompoundTag into);

        /** Finds it again on this side, or nothing. */
        @Nullable
        Object read(CompoundTag from, @Nullable Level level);
    }

    private static final List<Kind> KINDS = new CopyOnWriteArrayList<>();

    private NetObjects() {}

    /** Adds a kind, asked before every kind registered before it. */
    public static void register(Kind kind) {
        KINDS.add(0, kind);
    }

    /** {@code object} as it crosses, or null when nothing can send it. */
    @Nullable
    public static CompoundTag write(@Nullable Object object) {
        if (object == null) {
            return null;
        }
        for (Kind kind : KINDS) {
            if (kind.handles(object)) {
                CompoundTag tag = new CompoundTag();
                tag.putString("kind", kind.id());
                kind.write(object, tag);
                return tag;
            }
        }
        return null;
    }

    /** What {@link #write} wrote, found again on this side; nothing when it is not here, or no kind of it is. */
    @Nullable
    public static Object read(@Nullable CompoundTag tag, @Nullable Level level) {
        if (tag == null || !tag.contains("kind", Tag.TAG_STRING)) {
            return null;
        }
        String id = tag.getString("kind");
        for (Kind kind : KINDS) {
            if (kind.id().equals(id)) {
                return kind.read(tag, level);
            }
        }
        return null;
    }

    // ---- built in ----

    static {
        register(new Kind() {
            @Override
            public String id() {
                return "item";
            }

            @Override
            public boolean handles(Object object) {
                return object instanceof Item;
            }

            @Override
            public void write(Object object, CompoundTag into) {
                into.putString(
                        "item", BuiltInRegistries.ITEM.getKey((Item) object).toString());
            }

            @Nullable
            @Override
            public Object read(CompoundTag from, @Nullable Level level) {
                ResourceLocation id = ResourceLocation.tryParse(from.getString("item"));
                return id == null
                        ? null
                        : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
            }
        });
        register(new Kind() {
            @Override
            public String id() {
                return "entity";
            }

            @Override
            public boolean handles(Object object) {
                return object instanceof Entity;
            }

            @Override
            public void write(Object object, CompoundTag into) {
                into.putInt("entity", ESLevelRuntime.serverIdOf((Entity) object));
            }

            @Nullable
            @Override
            public Object read(CompoundTag from, @Nullable Level level) {
                return level == null ? null : Body.byId(level, from.getInt("entity"));
            }
        });
        register(new Kind() {
            @Override
            public String id() {
                return "object";
            }

            @Override
            public boolean handles(Object object) {
                return object instanceof ESObject found
                        && carrier(found) != null
                        && !found.mountId().isEmpty();
            }

            @Override
            public void write(Object object, CompoundTag into) {
                ESObject found = (ESObject) object;
                into.putInt("entity", ESLevelRuntime.serverIdOf(carrier(found)));
                into.putString("mount", found.mountId());
                into.putUUID("object", found.uuid());
            }

            @Nullable
            @Override
            public Object read(CompoundTag from, @Nullable Level level) {
                return objectOf(
                        level,
                        from.getInt("entity"),
                        from.getString("mount"),
                        from.hasUUID("object") ? from.getUUID("object") : null);
            }
        });
        register(new Kind() {
            @Override
            public String id() {
                return "component";
            }

            @Override
            public boolean handles(Object object) {
                return object instanceof ESComponent component && ComponentAddress.of(component) != null;
            }

            @Override
            public void write(Object object, CompoundTag into) {
                ComponentAddress address = ComponentAddress.of((ESComponent) object);
                into.putInt("entity", address.entityId());
                into.putString("mount", address.mountId());
                into.putUUID("object", address.object());
                into.putUUID("component", address.component());
            }

            @Nullable
            @Override
            public Object read(CompoundTag from, @Nullable Level level) {
                if (level == null || !from.hasUUID("object") || !from.hasUUID("component")) {
                    return null;
                }
                return new ComponentAddress(
                                from.getInt("entity"),
                                from.getString("mount"),
                                from.getUUID("object"),
                                from.getUUID("component"))
                        .resolve(level);
            }
        });
        // a value, not an identity: the move a combo is asked to start at (doc 57 §11.4), by its name, the same on both
        // sides, so an activation sent to the other side starts where it was asked to
        register(new Kind() {
            @Override
            public String id() {
                return "combo_start";
            }

            @Override
            public boolean handles(Object object) {
                return object instanceof ComboStart;
            }

            @Override
            public void write(Object object, CompoundTag into) {
                into.putString("move", ((ComboStart) object).move());
            }

            @Override
            public Object read(CompoundTag from, @Nullable Level level) {
                return new ComboStart(from.getString("move"));
            }
        });
        // and the input a combo is started by when it is more than a press — the release of a charge, held this long —
        // so the other side starts it at the same entry link
        register(new Kind() {
            @Override
            public String id() {
                return "combo_press";
            }

            @Override
            public boolean handles(Object object) {
                return object instanceof ComboPress;
            }

            @Override
            public void write(Object object, CompoundTag into) {
                ComboPress press = (ComboPress) object;
                into.putString("input", press.input().name());
                into.putString("timing", press.timing().name());
                into.putFloat("held", press.heldSeconds());
                into.putBoolean("exact", press.exact());
            }

            @Override
            public Object read(CompoundTag from, @Nullable Level level) {
                GameplayTag input = GameplayTag.tryOf(from.getString("input"));
                ComboTiming timing;
                try {
                    timing = ComboTiming.valueOf(from.getString("timing"));
                } catch (IllegalArgumentException unknown) {
                    timing = ComboTiming.PRESS;
                }
                return new ComboPress(input, timing, from.getFloat("held"), from.getBoolean("exact"));
            }
        });
    }

    /** The entity whose tree {@code object} is in, or null for a tree on no entity — which nothing else can find. */
    @Nullable
    private static Entity carrier(ESObject object) {
        PrefabInstance tree = object.tree();
        return tree == null ? null : tree.host();
    }

    /**
     * The object of that uuid in that mount of that entity, on this side. The mount as well as the uuid: an object's
     * uuid is its prefab's, the same in every mount of one prefab ({@link ComponentAddress}).
     */
    @Nullable
    private static ESObject objectOf(@Nullable Level level, int entityId, String mountId, @Nullable UUID uuid) {
        Entity entity = level == null || uuid == null ? null : ESLevelRuntime.bodyOf(level, entityId);
        ESEntityRuntime runtime = entity == null ? null : ESEntityRuntime.of(entity);
        PrefabInstance tree = runtime == null ? null : runtime.instance(mountId);
        return tree == null ? null : tree.root().findByUuid(uuid);
    }
}
