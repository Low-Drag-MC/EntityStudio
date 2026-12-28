package com.lowdragmc.entitystudio.runtime.far;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.mixin.SynchedEntityDataAccessor;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.mojang.datafixers.util.Pair;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.IEntityWithComplexSpawn;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * What a client is told of a body it does not track, beside its components' state: what Minecraft itself tells of one it
 * does, in Minecraft's own encodings, as bytes the server can compare with what it said before ({@link FarBodies}).
 */
public final class FarBodyWire {

    private static final StreamCodec<RegistryFriendlyByteBuf, EntityType<?>> TYPE =
            ByteBufCodecs.registry(Registries.ENTITY_TYPE);

    private FarBodyWire() {}

    /**
     * What {@link Entity#setPos} is told to have {@code entity} where it is: of what hangs on a block that block, which
     * is not where it is itself, a painting in the middle of all it covers.
     */
    static Vec3 placeOf(Entity entity) {
        return entity instanceof BlockAttachedEntity hanging ? Vec3.atCenterOf(hanging.getPos()) : entity.position();
    }

    /**
     * What a body rides, and where on it. That goes from place to place on its own timeline, and its rider with it.
     *
     * @param vehicleId the server's number for it, for one the client has itself
     * @param x         how far to its left the rider is, and up and ahead of it: as it is turned, not as the level is
     */
    public record Ride(UUID vehicle, int vehicleId, float x, float y, float z) {

        @Nullable
        static Ride of(Entity rider) {
            Entity vehicle = rider.getVehicle();
            if (vehicle == null) {
                return null;
            }
            Vec3 seat = rider.position().subtract(vehicle.position()).yRot((float) Math.toRadians(vehicle.getYRot()));
            return new Ride(vehicle.getUUID(), vehicle.getId(), (float) seat.x, (float) seat.y, (float) seat.z);
        }

        /** Where the rider is, {@code vehicle} being where it is. */
        public Vec3 on(Entity vehicle) {
            return new Vec3(x, y, z)
                    .yRot((float) -Math.toRadians(vehicle.getYRot()))
                    .add(vehicle.position());
        }

        private void write(ESStateBytes out) {
            out.varLong(vehicle.getMostSignificantBits());
            out.varLong(vehicle.getLeastSignificantBits());
            out.varInt(vehicleId);
            out.f32(x);
            out.f32(y);
            out.f32(z);
        }

        private static Ride read(ESStateBytes in) {
            return new Ride(new UUID(in.varLong(), in.varLong()), in.varInt(), in.f32(), in.f32(), in.f32());
        }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("vehicle", vehicle);
            tag.putFloat("x", x);
            tag.putFloat("y", y);
            tag.putFloat("z", z);
            return tag;
        }

        /** Of a vehicle that is away as its rider is, and has no number. */
        @Nullable
        static Ride load(CompoundTag tag) {
            return tag.hasUUID("vehicle")
                    ? new Ride(
                            tag.getUUID("vehicle"),
                            FarBodiesPayload.Body.NOT_LOADED,
                            tag.getFloat("x"),
                            tag.getFloat("y"),
                            tag.getFloat("z"))
                    : null;
        }
    }

    /**
     * Where a body is ({@link #placeOf}) and how it is turned.
     *
     * @param sky   the sky light where it is, as its own level has it: the chunk it is in is not on the client
     * @param block the light of blocks there
     * @param turn  how the physics has turned it, while that moves it ({@link RigidBodyComponent#turnOf})
     * @param ride  what it rides, null for nothing
     */
    public record Motion(
            double x,
            double y,
            double z,
            float yRot,
            float xRot,
            float headYaw,
            float bodyYaw,
            int sky,
            int block,
            @Nullable Quaternionf turn,
            @Nullable Ride ride) {

        static Motion of(Entity entity) {
            BlockPos at = BlockPos.containing(entity.getLightProbePosition(1f));
            return of(
                    entity,
                    entity.level().getBrightness(LightLayer.SKY, at),
                    entity.level().getBrightness(LightLayer.BLOCK, at),
                    Ride.of(entity));
        }

        static Motion of(Entity entity, int sky, int block, @Nullable Ride ride) {
            ESEntityRuntime trees = ESEntityRuntime.of(entity);
            Vec3 at = placeOf(entity);
            return new Motion(
                    at.x,
                    at.y,
                    at.z,
                    entity.getYRot(),
                    entity.getXRot(),
                    entity.getYHeadRot(),
                    entity instanceof LivingEntity living ? living.yBodyRot : entity.getYRot(),
                    sky,
                    block,
                    trees == null ? null : RigidBodyComponent.turnOf(trees),
                    ride);
        }

        byte[] write() {
            ESStateBytes out = new ESStateBytes(64);
            out.f64(x);
            out.f64(y);
            out.f64(z);
            out.f32(yRot);
            out.f32(xRot);
            out.f32(headYaw);
            out.f32(bodyYaw);
            out.i8(sky << 4 | block);
            out.bool(turn != null);
            if (turn != null) {
                out.f32(turn.x);
                out.f32(turn.y);
                out.f32(turn.z);
                out.f32(turn.w);
            }
            out.bool(ride != null);
            if (ride != null) {
                ride.write(out);
            }
            return out.toByteArray();
        }

        public static Motion read(byte[] bytes) {
            ESStateBytes in = ESStateBytes.reading(bytes);
            double x = in.f64(), y = in.f64(), z = in.f64();
            float yRot = in.f32(), xRot = in.f32(), headYaw = in.f32(), bodyYaw = in.f32();
            int light = in.i8() & 0xFF;
            Quaternionf turn = in.bool() ? new Quaternionf(in.f32(), in.f32(), in.f32(), in.f32()) : null;
            Ride ride = in.bool() ? Ride.read(in) : null;
            return new Motion(x, y, z, yRot, xRot, headYaw, bodyYaw, light >> 4, light & 15, turn, ride);
        }
    }

    /** What {@code entity} is and what it looks like, for {@link Look#read}. */
    static byte[] look(ServerLevel level, Entity entity) {
        RegistryFriendlyByteBuf out =
                new RegistryFriendlyByteBuf(Unpooled.buffer(256), level.registryAccess(), ConnectionType.NEOFORGE);
        try {
            TYPE.encode(out, entity.getType());
            // the number some kinds are made with, a falling block's block or a painting's side: their own packet says
            // it
            var spawn = entity.getAddEntityPacket(new ServerEntity(level, entity, 0, false, packet -> {}));
            out.writeVarInt(spawn instanceof ClientboundAddEntityPacket add ? add.getData() : 0);
            List<SynchedEntityData.DataValue<?>> values = new ArrayList<>();
            for (var item : ((SynchedEntityDataAccessor) entity.getEntityData()).entitystudio$items()) {
                values.add(item.value());
            }
            ClientboundSetEntityDataPacket.STREAM_CODEC.encode(out, new ClientboundSetEntityDataPacket(0, values));
            out.writeBoolean(entity instanceof LivingEntity);
            if (entity instanceof LivingEntity living) {
                ClientboundUpdateAttributesPacket.STREAM_CODEC.encode(
                        out,
                        new ClientboundUpdateAttributesPacket(
                                0, living.getAttributes().getSyncableAttributes()));
                List<Pair<EquipmentSlot, ItemStack>> worn = new ArrayList<>();
                for (EquipmentSlot slot : EquipmentSlot.values()) {
                    worn.add(Pair.of(slot, living.getItemBySlot(slot).copy()));
                }
                ClientboundSetEquipmentPacket.STREAM_CODEC.encode(out, new ClientboundSetEquipmentPacket(0, worn));
            }
            ESMounts.STREAM_CODEC.encode(out, ESMounts.of(entity));
            if (entity instanceof IEntityWithComplexSpawn complex) {
                complex.writeSpawnData(out);
            }
            byte[] bytes = new byte[out.readableBytes()];
            out.readBytes(bytes);
            return bytes;
        } finally {
            out.release();
        }
    }

    /** {@link #look} read again. Its last part is read by the entity it is applied to, so it is applied once. */
    public static final class Look {

        private final RegistryFriendlyByteBuf in;
        private final EntityType<?> type;
        private final int data;
        private final List<SynchedEntityData.DataValue<?>> values;
        private final List<ClientboundUpdateAttributesPacket.AttributeSnapshot> attributes;
        private final List<Pair<EquipmentSlot, ItemStack>> worn;
        private final ESMounts mounts;

        private Look(RegistryFriendlyByteBuf in) {
            this.in = in;
            type = TYPE.decode(in);
            data = in.readVarInt();
            values = ClientboundSetEntityDataPacket.STREAM_CODEC.decode(in).packedItems();
            boolean living = in.readBoolean();
            attributes = living
                    ? ClientboundUpdateAttributesPacket.STREAM_CODEC.decode(in).getValues()
                    : List.of();
            worn = living
                    ? ClientboundSetEquipmentPacket.STREAM_CODEC.decode(in).getSlots()
                    : List.of();
            mounts = ESMounts.STREAM_CODEC.decode(in);
        }

        public static Look read(byte[] bytes, RegistryAccess registries) {
            return new Look(
                    new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(bytes), registries, ConnectionType.NEOFORGE));
        }

        public EntityType<?> type() {
            return type;
        }

        public int data() {
            return data;
        }

        /** @param made whether {@code entity} was made for this just now, to be told what its kind is spawned with */
        public void applyTo(Entity entity, boolean made) {
            entity.getEntityData().assignValues(values);
            if (entity instanceof LivingEntity living) {
                for (var each : attributes) {
                    AttributeInstance instance = living.getAttributes().getInstance(each.attribute());
                    if (instance != null) {
                        instance.setBaseValue(each.base());
                        instance.removeModifiers();
                        for (AttributeModifier modifier : each.modifiers()) {
                            instance.addTransientModifier(modifier);
                        }
                    }
                }
                for (var each : worn) {
                    if (!ItemStack.matches(living.getItemBySlot(each.getFirst()), each.getSecond())) {
                        living.setItemSlot(each.getFirst(), each.getSecond());
                    }
                }
            }
            if (!mounts.equals(ESMounts.of(entity))) {
                entity.setData(ESAttachments.MOUNTS, mounts);
            }
            if (made && entity instanceof IEntityWithComplexSpawn complex) {
                complex.readSpawnData(in);
            }
        }
    }
}
