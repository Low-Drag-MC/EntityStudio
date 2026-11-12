package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavPathfinder;
import com.lowdragmc.entitystudio.core.navigation.NavRegionHierarchy;
import com.lowdragmc.entitystudio.core.navigation.NavSearchTrace;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * <b>The messages the navigation debug view is made of</b>: {@code /es nav show}'s "here are these sections' cells"
 * and "forget these"; F3+R's "show me" — the one the client sends — "this is what you are shown", "the paths being
 * followed around you" and "what the search of the body you look at went through" (doc 50 §5.6).
 *
 * <p>A section travels as its key and its packed cells ({@link com.lowdragmc.entitystudio.core.navigation.NavCell}),
 * which carry their own positions — the column index is rebuilt by nobody, because nobody on the client
 * looks a cell up; it only draws them all.
 */
public final class NavDebugPayloads {

    /** Cells of one section, at most — a long section of cave is a few thousand. */
    private static final int MAX_CELLS = 4096;

    private static final int MAX_SECTIONS = 256;
    /** Bodies in one {@link Paths}, and points in one path. */
    static final int MAX_BODIES = 256;

    static final int MAX_POINTS = 4096;

    /** F3+R's settings: nothing, */
    public static final int SHOW_NOTHING = 0;
    /** the paths being followed and the search of the body looked at, */
    public static final int SHOW_PATHS = 1;
    /** and those with the cells, as {@code /es nav show} draws them, */
    public static final int SHOW_PATHS_AND_CELLS = 2;
    /** and those with the cells coloured by their region (doc 50 §5.12). */
    public static final int SHOW_PATHS_AND_REGIONS = 3;

    private static final char[] NO_REGIONS = new char[0];

    private NavDebugPayloads() {}

    /**
     * One section's cells, and — when the regions are shown — the region or group of each at the level shown, by the
     * cell's index; empty when they are not, or the section is not under cells of that level made of it.
     */
    public record SectionCells(long key, long[] cells, char[] regions) {}

    /** <b>"Here are these sections."</b> Each replaces what the client had for it. */
    public record Sections(List<SectionCells> sections) implements CustomPacketPayload {

        public static final Type<Sections> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "nav_debug_sections"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Sections> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.sections.size());
                    for (SectionCells section : payload.sections) {
                        buf.writeLong(section.key);
                        buf.writeLongArray(section.cells);
                        buf.writeVarInt(section.regions.length);
                        for (char region : section.regions) {
                            buf.writeVarInt(region);
                        }
                    }
                },
                buf -> {
                    int count = buf.readVarInt();
                    if (count < 0 || count > MAX_SECTIONS) {
                        // ⚠️ not clamped: reading fewer than were written leaves the rest unread, and the
                        // connection drops on a message it cannot make sense of anyway
                        throw new DecoderException("navigation debug: " + count + " sections in one message");
                    }
                    List<SectionCells> sections = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        long key = buf.readLong();
                        long[] cells = buf.readLongArray(null, MAX_CELLS);
                        int regionCount = buf.readVarInt();
                        if (regionCount != 0 && regionCount != cells.length) {
                            throw new DecoderException(
                                    "navigation debug: " + regionCount + " regions for " + cells.length + " cells");
                        }
                        char[] regions = regionCount == 0 ? NO_REGIONS : new char[regionCount];
                        for (int c = 0; c < regionCount; c++) {
                            regions[c] = (char) buf.readVarInt();
                        }
                        sections.add(new SectionCells(key, cells, regions));
                    }
                    return new Sections(sections);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** <b>"Forget these"</b> — or everything, when {@code all}: hidden, or moved to another level. */
    public record Forget(long[] keys, boolean all) implements CustomPacketPayload {

        public static final Type<Forget> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "nav_debug_forget"));

        public static final StreamCodec<FriendlyByteBuf, Forget> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeBoolean(payload.all);
                    buf.writeLongArray(payload.keys);
                },
                buf -> {
                    boolean all = buf.readBoolean();
                    return new Forget(buf.readLongArray(null, MAX_SECTIONS * 64), all);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** <b>"Show me"</b> — the client's F3+R: one of {@link #SHOW_NOTHING} and the three after it. */
    public record Show(int what) implements CustomPacketPayload {

        public static final Type<Show> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "nav_debug_show"));

        public static final StreamCodec<FriendlyByteBuf, Show> STREAM_CODEC =
                StreamCodec.of((buf, payload) -> buf.writeVarInt(payload.what), buf -> new Show(buf.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * <b>"This is what you are shown"</b> — the server's answer to every change, F3+R's or a command's, so the
     * client's next F3+R goes on from where the view really is.
     *
     * @param paths   whether the paths and the search are shown
     * @param cells   how far the cells are shown; 0 when they are not
     * @param regions which level of the region graph the cells are coloured by (doc 50 §5.12), 1 its first; 0 when they
     *                are coloured by their ground
     */
    public record Showing(boolean paths, int cells, int regions) implements CustomPacketPayload {

        public static final Type<Showing> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "nav_debug_showing"));

        public static final StreamCodec<FriendlyByteBuf, Showing> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeBoolean(payload.paths);
                    buf.writeVarInt(payload.cells);
                    buf.writeVarInt(payload.regions);
                },
                buf -> new Showing(
                        buf.readBoolean(), buf.readVarInt(), Math.clamp(buf.readVarInt(), 0, NavRegionHierarchy.TOP)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * <b>One body's path following</b>, as the debug view draws it.
     *
     * @param status         {@link PathFollowingStatus} ordinal
     * @param ownPath        whether the path is the move's own, not the one it replaced, carried on along while its
     *                       own is found
     * @param direct         whether the move finds no path — a straight line to the goal (Unreal's "direct")
     * @param onSearchedPath whether the path is the one the body's last kept search gave
     * @param pathSize       how many points the path has — {@code points} may carry fewer, or none
     * @param points         the path, x y z a point; empty with none, or past what one message carries
     * @param kinds          how each of those points is reached
     *                       ({@link com.lowdragmc.entitystudio.core.navigation.NavPath#WALK} …)
     * @param segmentEnd     the point being walked to
     * @param aim            where the body is steered now, x y z — the point walked to as it is really aimed for;
     *                       empty with none
     * @param goal           where the move goes, x y z; empty with none
     * @param reach          how near the goal the body has to be, across the ground, to be there
     * @param lastCode       how the last move ended — a {@code PathFollowingResult.Code} ordinal — or −1 before any
     * @param lastFlags      and its flags
     * @param lastTick       the game time it ended at
     */
    public record BodyPath(
            int entityId,
            int status,
            long requestId,
            boolean ownPath,
            boolean partial,
            boolean direct,
            boolean onSearchedPath,
            int pathSize,
            double[] points,
            byte[] kinds,
            int segmentEnd,
            double[] aim,
            double[] goal,
            float reach,
            int lastCode,
            int lastFlags,
            long lastTick) {

        /**
         * Unreal's path following debug line ({@code GetDebugStringTokens}): the status, and the segment it is on —
         * {@code Moving (2..3/7)}, Unreal's {@code MoveSegmentStartIndex + 1 .. MoveSegmentEndIndex + 1 / points}, or
         * {@code (direct)} for a move that finds no path; then ours — the move's id, a partial path, the replaced one
         * carried on along — and the segment while waiting or paused too.
         */
        public String statusLine() {
            PathFollowingStatus[] statuses = PathFollowingStatus.values();
            String name = status >= 0 && status < statuses.length ? statuses[status].name() : "UNKNOWN";
            StringBuilder text =
                    new StringBuilder(name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT));
            if (pathSize > 0 && status != PathFollowingStatus.IDLE.ordinal()) {
                if (direct) {
                    text.append(" (direct)");
                } else {
                    text.append(" (")
                            .append(ownPath ? "" : "old path ")
                            .append(Math.max(0, segmentEnd - 1) + 1)
                            .append("..")
                            .append(segmentEnd + 1)
                            .append('/')
                            .append(pathSize)
                            .append(')');
                }
            }
            if (requestId >= 0) {
                text.append(" #").append(requestId);
            }
            if (partial) {
                text.append(" partial");
            }
            return text.toString();
        }

        /** How the last move ended — {@code last Aborted[UserAbort NewRequest]} — or empty before any has. */
        public String lastResult() {
            PathFollowingResult.Code[] codes = PathFollowingResult.Code.values();
            if (lastCode < 0 || lastCode >= codes.length) {
                return "";
            }
            return "last " + new PathFollowingResult(codes[lastCode], lastFlags);
        }

        /** {@link #lastResult()} and when, at game time {@code now} — {@code ... 0.4 s ago} — or empty. */
        public String lastLine(long now) {
            String result = lastResult();
            return result.isEmpty()
                    ? result
                    : result + " " + String.format(Locale.ROOT, "%.1f", Math.max(0L, now - lastTick) / 20.0) + " s ago";
        }
    }

    /** <b>"The paths being followed around you"</b> — all of them, replacing what the client had. */
    public record Paths(List<BodyPath> bodies) implements CustomPacketPayload {

        public static final Type<Paths> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "nav_debug_paths"));

        public static final StreamCodec<FriendlyByteBuf, Paths> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.bodies.size());
                    for (BodyPath body : payload.bodies) {
                        buf.writeVarInt(body.entityId);
                        buf.writeVarInt(body.status);
                        buf.writeLong(body.requestId);
                        buf.writeBoolean(body.ownPath);
                        buf.writeBoolean(body.partial);
                        buf.writeBoolean(body.direct);
                        buf.writeBoolean(body.onSearchedPath);
                        buf.writeVarInt(body.pathSize);
                        writeDoubles(buf, body.points);
                        buf.writeByteArray(body.kinds);
                        buf.writeVarInt(body.segmentEnd);
                        writeDoubles(buf, body.aim);
                        writeDoubles(buf, body.goal);
                        buf.writeFloat(body.reach);
                        buf.writeVarInt(body.lastCode + 1);
                        buf.writeVarInt(body.lastFlags);
                        buf.writeVarLong(body.lastTick);
                    }
                },
                buf -> {
                    int count = buf.readVarInt();
                    if (count < 0 || count > MAX_BODIES) {
                        throw new DecoderException("navigation debug: " + count + " bodies in one message");
                    }
                    List<BodyPath> bodies = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        int entityId = buf.readVarInt();
                        int status = buf.readVarInt();
                        long requestId = buf.readLong();
                        boolean ownPath = buf.readBoolean();
                        boolean partial = buf.readBoolean();
                        boolean direct = buf.readBoolean();
                        boolean onSearchedPath = buf.readBoolean();
                        int pathSize = buf.readVarInt();
                        double[] points = readDoubles(buf, MAX_POINTS * 3);
                        byte[] kinds = buf.readByteArray(MAX_POINTS);
                        int segmentEnd = buf.readVarInt();
                        double[] aim = readDoubles(buf, 3);
                        double[] goal = readDoubles(buf, 3);
                        float reach = buf.readFloat();
                        int lastCode = buf.readVarInt() - 1;
                        int lastFlags = buf.readVarInt();
                        long lastTick = buf.readVarLong();
                        if (kinds.length * 3 != points.length) {
                            throw new DecoderException("navigation debug: a path's points and kinds do not line up");
                        }
                        bodies.add(new BodyPath(
                                entityId,
                                status,
                                requestId,
                                ownPath,
                                partial,
                                direct,
                                onSearchedPath,
                                pathSize,
                                points,
                                kinds,
                                segmentEnd,
                                aim,
                                goal,
                                reach,
                                lastCode,
                                lastFlags,
                                lastTick));
                    }
                    return new Paths(bodies);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * <b>"What the search of the body you look at went through"</b> — the nodes it kept ({@link NavSearchTrace}): where,
     * what reaching each cost, which were expanded — and the path it gave; {@code entityId} −1 to forget the last.
     *
     * @param status    {@link NavPathfinder.Status} ordinal
     * @param footprint the side of the square of columns the body stood over: a node's middle is {@code x + footprint / 2}
     * @param reached   how many nodes the search reached in all — more than are here when it was cut short
     * @param expanded  how many of those it expanded
     * @param path      the path it gave, x y z a point; empty with none
     * @param ends      where it was asked from and to, x y z each; empty with none
     */
    public record Trace(
            int entityId,
            int status,
            int footprint,
            int reached,
            int expanded,
            int[] x,
            int[] z,
            int[] stand16,
            float[] cost,
            BitSet closed,
            double[] path,
            double[] ends)
            implements CustomPacketPayload {

        public static final Type<Trace> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "nav_debug_trace"));

        public static final StreamCodec<FriendlyByteBuf, Trace> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.entityId + 1);
                    buf.writeVarInt(payload.status);
                    buf.writeVarInt(payload.footprint);
                    buf.writeVarInt(payload.reached);
                    buf.writeVarInt(payload.expanded);
                    buf.writeVarIntArray(payload.x);
                    buf.writeVarIntArray(payload.z);
                    buf.writeVarIntArray(payload.stand16);
                    buf.writeVarInt(payload.cost.length);
                    for (float each : payload.cost) {
                        buf.writeFloat(each);
                    }
                    buf.writeBitSet(payload.closed);
                    writeDoubles(buf, payload.path);
                    writeDoubles(buf, payload.ends);
                },
                buf -> {
                    int entityId = buf.readVarInt() - 1;
                    int status = buf.readVarInt();
                    int footprint = buf.readVarInt();
                    int reached = buf.readVarInt();
                    int expanded = buf.readVarInt();
                    int[] x = buf.readVarIntArray(NavSearchTrace.MAX_NODES);
                    int[] z = buf.readVarIntArray(NavSearchTrace.MAX_NODES);
                    int[] stand16 = buf.readVarIntArray(NavSearchTrace.MAX_NODES);
                    int costs = buf.readVarInt();
                    if (costs < 0 || costs > NavSearchTrace.MAX_NODES) {
                        throw new DecoderException("navigation debug: " + costs + " nodes in one search");
                    }
                    float[] cost = new float[costs];
                    for (int i = 0; i < costs; i++) {
                        cost[i] = buf.readFloat();
                    }
                    BitSet closed = buf.readBitSet();
                    double[] path = readDoubles(buf, MAX_POINTS * 3);
                    double[] ends = readDoubles(buf, 6);
                    if (z.length != x.length || stand16.length != x.length || cost.length != x.length) {
                        throw new DecoderException("navigation debug: a search's nodes do not line up");
                    }
                    return new Trace(
                            entityId, status, footprint, reached, expanded, x, z, stand16, cost, closed, path, ends);
                });

        /** Forgets the search the client has. */
        public static Trace none() {
            return new Trace(
                    -1,
                    0,
                    1,
                    0,
                    0,
                    new int[0],
                    new int[0],
                    new int[0],
                    new float[0],
                    new BitSet(),
                    new double[0],
                    new double[0]);
        }

        /** Whether the search went through more nodes than are here. */
        public boolean truncated() {
            return reached > x.length;
        }

        /** How it ended and how far it went — {@code search Success: 812 nodes, 640 expanded}. */
        public String summary() {
            NavPathfinder.Status[] statuses = NavPathfinder.Status.values();
            String name = status >= 0 && status < statuses.length ? statuses[status].name() : "UNKNOWN";
            return "search " + name.charAt(0)
                    + name.substring(1).toLowerCase(Locale.ROOT).replace('_', ' ') + ": " + reached + " nodes, "
                    + expanded + " expanded" + (truncated() ? ", " + x.length + " kept" : "");
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void writeDoubles(FriendlyByteBuf buf, double[] values) {
        buf.writeVarInt(values.length);
        for (double value : values) {
            buf.writeDouble(value);
        }
    }

    private static double[] readDoubles(FriendlyByteBuf buf, int limit) {
        int count = buf.readVarInt();
        if (count < 0 || count > limit) {
            throw new DecoderException("navigation debug: " + count + " numbers where at most " + limit + " fit");
        }
        double[] values = new double[count];
        for (int i = 0; i < count; i++) {
            values[i] = buf.readDouble();
        }
        return values;
    }
}
