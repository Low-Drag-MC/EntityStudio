package com.lowdragmc.entitystudio.core.collision;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.mojang.serialization.Codec;

/**
 * <b>One row of a collider's response table</b>: what this volume does about one channel.
 *
 * <p>Unreal's Collision Responses grid, as a list of the rows an author actually changed rather
 * than a full matrix. The reason it is a list and not a grid is that the channels are a registry —
 * a mod can add one — so a fixed grid would either have to be rebuilt whenever the registry changes
 * or would silently lose the rows of a mod that was uninstalled and put back.
 *
 * <p>A row naming a channel nothing registered is inert rather than an error, the same as
 * {@link CollisionChannels#bit}: an asset outliving the mod whose channel it names should go quiet,
 * not take a body's combat with it.
 *
 * <p>⚠️ {@link #channel} carries no {@code @Configurable}, and that is not an omission: the row's
 * editor picks it from the <i>registered</i> ids with a dropdown ({@code ColliderComponent
 * .responseRow}), so a second free-text field for the same value would be a way to type a channel
 * that does not exist. It still persists — through {@link #CODEC}, which is what the list's accessor
 * uses and has nothing to do with the editor.
 */
public final class ChannelRule {

    /**
     * One string for both NBT and the wire.
     *
     * <p>{@code "es:hurt=BLOCK"}. Split on the <b>last</b> {@code =}, and that is not the same
     * choice as the first: a channel id is an arbitrary string a mod chose, so nothing stops one
     * containing an equals sign, while a response name is one of three words and never does. So the
     * last separator is always the real one and the first may not be — splitting there would take
     * {@code "mymod:a=b=BLOCK"} to the channel {@code "mymod:a"}, which nothing registered, and the
     * row would go quietly inert.
     */
    public static final Codec<ChannelRule> CODEC =
            Codec.STRING.xmap(ChannelRule::parse, ChannelRule::write);

    public String channel = CollisionChannels.ATTACK_ID;

    @Configurable(name = "es.collider.rule_response", tips = "es.collider.rule_response.tips")
    public ChannelResponse response = ChannelResponse.OVERLAP;

    public ChannelRule() {
    }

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
     * A response name, or {@code OVERLAP} for one this version does not know.
     *
     * <p>Not a throw: a file written by a newer build should open, and the safe reading of a row
     * whose meaning is unavailable is the one that reports rather than the one that blocks.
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
}
