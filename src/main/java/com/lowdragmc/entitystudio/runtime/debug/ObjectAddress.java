package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** One object of one body's tree, named the same on both sides — as {@link ComponentAddress}, less the component. */
public record ObjectAddress(int entityId, String mountId, UUID object) {

    public static final StreamCodec<ByteBuf, ObjectAddress> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ObjectAddress::entityId,
            ByteBufCodecs.STRING_UTF8, ObjectAddress::mountId,
            UUIDUtil.STREAM_CODEC, ObjectAddress::object,
            ObjectAddress::new);

    /** Null when the object is on no body's mount. */
    @Nullable
    public static ObjectAddress of(ESObject object) {
        PrefabInstance tree = object.tree();
        Entity host = tree == null ? null : tree.host();
        return host == null ? null : new ObjectAddress(host.getId(), object.mountId(), object.uuid());
    }

    @Nullable
    public ESObject resolve(Level level) {
        Entity entity = level.getEntity(entityId);
        ESEntityRuntime runtime = entity == null ? null : ESEntityRuntime.of(entity);
        PrefabInstance tree = runtime == null ? null : runtime.instance(mountId);
        ESObject root = tree == null ? null : tree.root();
        return root == null ? null : root.findByUuid(object);
    }
}
