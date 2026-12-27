package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * One component on one body, named the same way on both sides — what the debugger subscribes to and what a reading
 * says it is a reading of. Each part is the narrowest thing that is the same on the server and on every client:
 *
 * <ul>
 *   <li>{@code entityId}: the network id;
 *   <li>{@code mountId}: unique on its entity and travels with the entity's mounts. The prefab is not enough: one
 *       prefab can be mounted twice;
 *   <li>{@code object}: the object's uuid, unique in its tree and kept through instantiation
 *       ({@code CopyPlan.SAME_IDS}), nested prefabs included (instance id XOR source id);
 *   <li>{@code component}: unique on its object.
 * </ul>
 *
 * <p>Not a replication slot: slots number only what replicates, are positional, and can disagree for a tick while a
 * tree is rebuilt; this has to name a mover nobody replicates as well.
 *
 * <p>An object a script built at runtime with {@code new ESObject()}, and a component a script added at runtime
 * ({@code addComponent} gives it a fresh id), have a random id on each side, so they cannot be addressed across them —
 * the server answers "not found", which the debugger says rather than guessing.
 */
public record ComponentAddress(int entityId, String mountId, UUID object, UUID component) {

    public static final StreamCodec<ByteBuf, ComponentAddress> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT,
            ComponentAddress::entityId,
            ByteBufCodecs.STRING_UTF8,
            ComponentAddress::mountId,
            UUIDUtil.STREAM_CODEC,
            ComponentAddress::object,
            UUIDUtil.STREAM_CODEC,
            ComponentAddress::component,
            ComponentAddress::new);

    /**
     * Where a live component is.
     *
     * @return null when it is on no body's mount — an editor document, a preview, a tree nobody owns
     */
    @Nullable
    public static ComponentAddress of(ESComponent component) {
        ESObject owner = component.owner();
        PrefabInstance tree = owner == null ? null : owner.tree();
        Entity host = tree == null ? null : tree.host();
        if (host == null) {
            return null;
        }
        String mount = owner.mountId();
        if (mount.isEmpty()) {
            return null;
        }
        return new ComponentAddress(ESLevelRuntime.serverIdOf(host), mount, owner.uuid(), component.id());
    }

    /** The component this names in {@code level}, or null when there is no such thing there. */
    @Nullable
    public ESComponent resolve(Level level) {
        Entity entity = ESLevelRuntime.bodyOf(level, entityId);
        return entity == null ? null : resolveOn(entity);
    }

    /** The component this names on {@code entity}, ignoring {@link #entityId}. */
    @Nullable
    public ESComponent resolveOn(Entity entity) {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        PrefabInstance tree = runtime == null ? null : runtime.instance(mountId);
        ESObject root = tree == null ? null : tree.root();
        ESObject owner = root == null ? null : root.findByUuid(object);
        return owner == null ? null : owner.componentById(component);
    }
}
