package com.lowdragmc.entitystudio.core.collision;

import com.mojang.serialization.Codec;

/**
 * One row of a response table as a file stores it: what a volume does about one channel, or — under
 * {@link ResponseTable#ALL_CHANNELS} — about every channel it does not name ({@link ResponseTable#rules()}).
 *
 * <p>The editor draws a full grid over the registered channels; the file keeps only the rows the table states. A list,
 * not a matrix, because channels are a registry a mod can add to: a stored matrix would have to be rewritten whenever
 * the registry changes, or would silently lose the rows of a mod that was uninstalled and put back.
 *
 * <p>A row naming a channel nothing registered is inert rather than an error, as {@link CollisionChannels#bit} is: an
 * asset outliving the mod whose channel it names should go quiet, not take a body's combat with it.
 */
public final class ChannelRule {

    /**
     * One string for both NBT and the wire: {@code "es:hurt=BLOCK"}.
     *
     * <p>Split on the last {@code =}: a channel id is whatever a mod chose and may contain one, a response name never
     * does. Splitting on the first would take {@code "mymod:a=b=BLOCK"} to the channel {@code "mymod:a"}, which nothing
     * registered, and the row would go quietly inert.
     */
    public static final Codec<ChannelRule> CODEC = Codec.STRING.xmap(ChannelRule::parse, ChannelRule::write);

    public String channel = CollisionChannels.ATTACK_ID;

    public ChannelResponse response = ChannelResponse.OVERLAP;

    public ChannelRule() {}

    public ChannelRule(String channel, ChannelResponse response) {
        this.channel = channel;
        this.response = response;
    }

    public static ChannelRule parse(String text) {
        int split = text.lastIndexOf('=');
        if (split < 0) {
            return new ChannelRule(text, ChannelResponse.OVERLAP);
        }
        return new ChannelRule(text.substring(0, split), responseOf(text.substring(split + 1)));
    }

    public static String write(ChannelRule rule) {
        return rule.channel + "=" + rule.response.name();
    }

    /**
     * A response name, or {@code OVERLAP} for one this version does not know. Not a throw: a file written by a newer
     * build should open, and the safe reading of a row whose meaning is unknown is the one that reports rather than
     * blocks.
     */
    private static ChannelResponse responseOf(String name) {
        for (ChannelResponse candidate : ChannelResponse.values()) {
            if (candidate.name().equals(name)) {
                return candidate;
            }
        }
        return ChannelResponse.OVERLAP;
    }

    public ChannelRule copy() {
        return new ChannelRule(channel, response);
    }

    /** By value — two rows saying the same thing are the same row, which a settings table compares by. */
    @Override
    public boolean equals(Object other) {
        return other instanceof ChannelRule rule && rule.channel.equals(channel) && rule.response == response;
    }

    @Override
    public int hashCode() {
        return channel.hashCode() * 31 + response.hashCode();
    }

    @Override
    public String toString() {
        return write(this);
    }
}
