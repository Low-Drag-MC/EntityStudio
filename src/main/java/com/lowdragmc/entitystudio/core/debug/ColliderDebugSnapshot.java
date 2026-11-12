package com.lowdragmc.entitystudio.core.debug;

import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * <b>One collider, as a reading</b> — what the debugger's Collider section draws.
 *
 * <p>Unreal's {@code showdebug collision} prints a primitive's collision and what it is overlapping
 * ({@code Actor.cpp:3603-3634}, off {@code OverlappingComponents}, {@code GetCollisionEnabled} and
 * {@code GetCollisionObjectType}). This carries the same and the three things that answer "why does this
 * blade not hit" here, none of which a volume shows anywhere else: whether it is on <b>because an attack window
 * borrows it</b>, <b>why it is out of the world</b>, and who it is told to ignore.
 *
 * <p>⚠️ <b>Taken on both sides, compared by the debugger.</b> A collider runs on every copy of its body and
 * nothing about it is replicated (Unreal's is not either), so a client's copy is not a stale echo of the
 * server's but a second simulation — and the one the server keeps is the one gameplay listens to. The server's
 * reading travels; the client takes the same reading of its own copy ({@code ColliderReading.of}) and the
 * debugger marks every fact the two disagree on. A joint posed on the client and not on a dedicated server is
 * the common one: "in the world" here, "no pose" there.
 *
 * <p>Already written out — names, not handles — because nothing reasons about it but a reader, and an entity
 * id is all that would survive the wire anyway.
 *
 * @param profile       the profile it follows, or {@code custom} once anything on it was edited
 * @param objectType    what it is — its channel
 * @param bone          the bone it rides, or empty for none
 * @param shape         its shape and size as last placed — scaled by its bone and its body, so not always the
 *                      numbers on it — written out (Unreal's {@code showdebug collision} prints the size too)
 * @param switchedOn    its switch as last written, without the leases {@link #on()} adds
 * @param leases        how many leases are open — attack windows borrowing it
 * @param overridden    whether the switch was written while leases were open, which overrules them
 * @param outOfWorld    why it is out of the world, written out; empty when it is in it
 * @param overlapEvents whether it reports overlaps at all (Unreal's {@code bGenerateOverlapEvents})
 * @param noticing      whether it notices them right now: events on, on, in the world, its body taking part
 * @param overlapCount  how many pairs it holds — every one, where {@link #overlaps} stops at {@link #LISTED}
 * @param overlaps      what it holds them with, in id order, the first {@link #LISTED}
 * @param ignoredCount  how many things it is told to ignore (Ignore Actor / Component When Moving)
 * @param ignored       which, in id order, the first {@link #LISTED}
 * @param beganAgo      ticks since it last began an overlap, or {@code -1} when it never has
 */
public record ColliderDebugSnapshot(
        String profile,
        String objectType,
        String bone,
        String shape,
        boolean switchedOn,
        int leases,
        boolean overridden,
        String outOfWorld,
        boolean overlapEvents,
        boolean noticing,
        int overlapCount,
        List<Other> overlaps,
        int ignoredCount,
        List<Other> ignored,
        int beganAgo) {

    /**
     * How many of each list travel. A trigger in a crowd holds a pair per mob, and a panel of a hundred names
     * says less than sixteen and a count.
     */
    public static final int LISTED = 16;

    /**
     * Something on the other side of a pair, or ignored: a body, or a volume on one.
     *
     * @param entityId the entity's network id — the same on both sides, so it is what two copies are compared
     *                 by; {@code -1} for a volume on a tree that rides no entity
     * @param entity   the entity, named as the debugger names a body; empty with no entity
     * @param part     the volume's object name, or empty for the body itself
     */
    public record Other(int entityId, String entity, String part) {

        public static final StreamCodec<ByteBuf, Other> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,
                Other::entityId,
                ByteBufCodecs.STRING_UTF8,
                Other::entity,
                ByteBufCodecs.STRING_UTF8,
                Other::part,
                Other::new);

        /**
         * ⚠️ On the record, not on the snapshot: a static of the outer class read from here would initialise
         * it from inside this one's initialisation, and see this codec still null ({@code MoverDebugSnapshot}'s
         * {@code Codecs} has the long version).
         */
        // capped where it is decoded as well as where it is built (LISTED is a constant: no initialisation reached)
        static final StreamCodec<ByteBuf, List<Other>> LIST_CODEC = STREAM_CODEC.apply(ByteBufCodecs.list(LISTED));

        /**
         * Whether this is the same thing as {@code other} — by id and part, never by name: a vanilla mob's name
         * is translated, and a dedicated server names it in its language, not the client's.
         */
        public boolean sameAs(Other other) {
            return entityId == other.entityId && part.equals(other.part);
        }
    }

    /**
     * ⚠️ By hand, because {@code StreamCodec.composite} stops at six fields and this has fifteen — the order below
     * is the contract between the two halves, and {@code ColliderDebugGameTest}'s round trip is what checks it.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, ColliderDebugSnapshot> STREAM_CODEC = StreamCodec.of(
            (buffer, value) -> {
                buffer.writeUtf(value.profile());
                buffer.writeUtf(value.objectType());
                buffer.writeUtf(value.bone());
                buffer.writeUtf(value.shape());
                buffer.writeBoolean(value.switchedOn());
                buffer.writeVarInt(value.leases());
                buffer.writeBoolean(value.overridden());
                buffer.writeUtf(value.outOfWorld());
                buffer.writeBoolean(value.overlapEvents());
                buffer.writeBoolean(value.noticing());
                buffer.writeVarInt(value.overlapCount());
                Other.LIST_CODEC.encode(buffer, value.overlaps());
                buffer.writeVarInt(value.ignoredCount());
                Other.LIST_CODEC.encode(buffer, value.ignored());
                buffer.writeVarInt(value.beganAgo());
            },
            buffer -> new ColliderDebugSnapshot(
                    buffer.readUtf(),
                    buffer.readUtf(),
                    buffer.readUtf(),
                    buffer.readUtf(),
                    buffer.readBoolean(),
                    buffer.readVarInt(),
                    buffer.readBoolean(),
                    buffer.readUtf(),
                    buffer.readBoolean(),
                    buffer.readBoolean(),
                    buffer.readVarInt(),
                    Other.LIST_CODEC.decode(buffer),
                    buffer.readVarInt(),
                    Other.LIST_CODEC.decode(buffer),
                    buffer.readVarInt()));

    public ColliderDebugSnapshot {
        overlaps = listed(overlaps);
        ignored = listed(ignored);
    }

    /** At most {@link #LISTED}, whoever built it — the wire is only as bounded as the list handed to it. */
    private static List<Other> listed(List<Other> list) {
        return List.copyOf(list.size() > LISTED ? list.subList(0, LISTED) : list);
    }

    /** Whether it is on — the switch, or open leases nobody overruled: Unreal's {@code GetCollisionEnabled}. */
    public boolean on() {
        return leases > 0 && !overridden || switchedOn;
    }

    /** Whether it is on only because something borrows it — a blade inside an attack window. */
    public boolean borrowed() {
        return on() && !switchedOn;
    }

    /** Whether the last placement put it in the world. */
    public boolean inWorld() {
        return outOfWorld.isEmpty();
    }
}
