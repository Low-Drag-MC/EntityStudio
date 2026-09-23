package com.lowdragmc.entitystudio.core.collision;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * <b>What a volume does about every channel</b> — Unreal's {@code FCollisionResponseContainer}
 * (doc 41 §3.2), as an immutable value.
 *
 * <p>A response is looked up in three steps: this table's own row for the channel, then the table's
 * {@linkplain #fallback() fallback} (what "set every channel to X" leaves behind, so a channel a mod
 * registers later is covered too), then the channel's own default ({@link CollisionChannels#defaultResponse}).
 * Only the first two are stored.
 *
 * <p>⚠️ The masks are cached against {@link CollisionChannels#version()}: a newly registered channel
 * renumbers the bits of every other, and a mask computed before that would silently filter on the
 * wrong ones.
 */
public final class ResponseTable {

    /** Every channel at its own default. */
    public static final ResponseTable DEFAULTS = new ResponseTable(Map.of(), null);

    /** The row id that stands for the fallback when a table is written out as rows. */
    public static final String ALL_CHANNELS = "*";

    private final Map<String, ChannelResponse> rows;
    @Nullable
    private final ChannelResponse fallback;

    private transient volatile Masks masks;

    private record Masks(int version, long any, long block) {
    }

    private ResponseTable(Map<String, ChannelResponse> rows, @Nullable ChannelResponse fallback) {
        this.rows = rows;
        this.fallback = fallback;
    }

    /** Every channel answering {@code response}, including channels registered later. */
    public static ResponseTable all(ChannelResponse response) {
        return new ResponseTable(Map.of(), response);
    }

    /** A table with exactly these rows, and every other channel at its own default. */
    public static ResponseTable of(Map<String, ChannelResponse> rows) {
        return DEFAULTS.withRows(rows);
    }

    /** Reads the rows {@link #rows()} wrote; a {@value #ALL_CHANNELS} row is the fallback. */
    public static ResponseTable fromRules(List<ChannelRule> rules) {
        Map<String, ChannelResponse> rows = new LinkedHashMap<>();
        ChannelResponse fallback = null;
        for (ChannelRule rule : rules) {
            if (ALL_CHANNELS.equals(rule.channel)) {
                fallback = rule.response;
            } else {
                rows.put(CollisionChannels.canonical(rule.channel), rule.response);
            }
        }
        return new ResponseTable(Map.copyOf(rows), fallback);
    }

    /** This table's answer to one channel — see the class note for the three steps. */
    public ChannelResponse get(String channel) {
        String id = CollisionChannels.canonical(channel);
        ChannelResponse own = rows.get(id);
        if (own != null) {
            return own;
        }
        return fallback != null ? fallback : CollisionChannels.defaultResponse(id);
    }

    /** This table with one channel's row set. */
    public ResponseTable with(String channel, ChannelResponse response) {
        Map<String, ChannelResponse> next = new LinkedHashMap<>(rows);
        next.put(CollisionChannels.canonical(channel), response);
        return new ResponseTable(Map.copyOf(next), fallback);
    }

    /** This table with several rows set. */
    public ResponseTable withRows(Map<String, ChannelResponse> more) {
        Map<String, ChannelResponse> next = new LinkedHashMap<>(rows);
        more.forEach((channel, response) -> next.put(CollisionChannels.canonical(channel), response));
        return new ResponseTable(Map.copyOf(next), fallback);
    }

    /** The rows this table states, fallback included, as the rules a file stores. */
    public List<ChannelRule> rules() {
        List<ChannelRule> out = new ArrayList<>(rows.size() + 1);
        if (fallback != null) {
            out.add(new ChannelRule(ALL_CHANNELS, fallback));
        }
        rows.forEach((channel, response) -> out.add(new ChannelRule(channel, response)));
        return out;
    }

    @Nullable
    public ChannelResponse fallback() {
        return fallback;
    }

    /** Every channel this table does not ignore — the mask the backend filters on. */
    public long anyMask() {
        return masks().any;
    }

    /** Every channel this table blocks. */
    public long blockMask() {
        return masks().block;
    }

    private Masks masks() {
        Masks cached = masks;
        int version = CollisionChannels.version();
        if (cached != null && cached.version == version) {
            return cached;
        }
        long any = 0L;
        long block = 0L;
        for (String id : CollisionChannels.ids()) {
            ChannelResponse response = get(id);
            long bit = CollisionChannels.bit(id);
            if (response != ChannelResponse.IGNORE) {
                any |= bit;
            }
            if (response == ChannelResponse.BLOCK) {
                block |= bit;
            }
        }
        Masks fresh = new Masks(version, any, block);
        masks = fresh;
        return fresh;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ResponseTable table && table.rows.equals(rows)
                && table.fallback == fallback;
    }

    @Override
    public int hashCode() {
        return Objects.hash(rows, fallback);
    }

    @Override
    public String toString() {
        return "ResponseTable" + rules();
    }
}
