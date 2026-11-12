package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the whole server shares and a simulation may change — the difficulty, the game's speed, game rules (doc 63
 * §11.20). The original is kept in the player's snapshot the first time it is changed, so a quit or a crash puts it back
 * too, and it is put back when the simulation ends. A mod's own is added with {@link #register}. Server thread.
 */
public final class ServerWideValues {

    public interface Value {

        Tag read(MinecraftServer server);

        void write(MinecraftServer server, Tag value);
    }

    public static final String DIFFICULTY = "difficulty";
    public static final String TICK_RATE = "tick_rate";

    private static final Map<String, Value> VALUES = new ConcurrentHashMap<>();

    static {
        register(DIFFICULTY, new Value() {
            @Override
            public Tag read(MinecraftServer server) {
                return StringTag.valueOf(server.getWorldData().getDifficulty().getKey());
            }

            @Override
            public void write(MinecraftServer server, Tag value) {
                Difficulty difficulty = Difficulty.byName(value.getAsString());
                if (difficulty != null) {
                    server.setDifficulty(difficulty, true);
                }
            }
        });
        register(TICK_RATE, new Value() {
            @Override
            public Tag read(MinecraftServer server) {
                return FloatTag.valueOf(server.tickRateManager().tickrate());
            }

            @Override
            public void write(MinecraftServer server, Tag value) {
                if (value instanceof NumericTag rate) {
                    server.tickRateManager().setTickRate(rate.getAsFloat());
                }
            }
        });
        for (GameRules.Key<GameRules.BooleanValue> rule : SimulationTweaks.RULES) {
            registerGameRule(rule);
        }
        registerGameRule(GameRules.RULE_DAYLIGHT);
        registerGameRule(GameRules.RULE_WEATHER_CYCLE);
    }

    private ServerWideValues() {
    }

    public static void register(String key, Value value) {
        VALUES.put(key, value);
    }

    public static String gameRuleKey(GameRules.Key<?> rule) {
        return "game_rule/" + rule.getId();
    }

    /** A yes / no game rule as a value: the ones the editor offers are registered here, a mod registers more. */
    public static void registerGameRule(GameRules.Key<GameRules.BooleanValue> rule) {
        register(gameRuleKey(rule), new Value() {
            @Override
            public Tag read(MinecraftServer server) {
                return ByteTag.valueOf(server.getGameRules().getBoolean(rule));
            }

            @Override
            public void write(MinecraftServer server, Tag value) {
                if (value instanceof NumericTag on) {
                    server.getGameRules().getRule(rule).set(on.getAsByte() != 0, server);
                }
            }
        });
    }

    /**
     * Before {@code player}'s simulation changes {@code key}: what it is now, kept for the end, the first time.
     *
     * @return whether it will be put back — false when they are not simulating, or nothing registered can put it back:
     *         then it is not to be changed
     */
    public static boolean remember(ServerPlayer player, String key) {
        SimulationSnapshot snapshot = Simulations.snapshot(player);
        Value value = VALUES.get(key);
        if (snapshot == null || value == null || !Simulations.isTheServers(player)) {
            return false;
        }
        if (!snapshot.serverWide().contains(key)) {
            player.setData(ESAttachments.SIMULATION, snapshot.keeping(key, value.read(player.server)));
        }
        return true;
    }

    /** All a simulation changed of the server's own, put back. Again is harmless: a crash's login does it twice. */
    static void restore(MinecraftServer server, SimulationSnapshot snapshot) {
        for (String key : snapshot.serverWide().getAllKeys()) {
            Value value = VALUES.get(key);
            if (value == null) {
                EntityStudio.LOGGER.warn("[es] a simulation changed '{}', which nothing registered can put back", key);
                continue;
            }
            try {
                value.write(server, snapshot.serverWide().get(key));
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.warn("[es] putting '{}' back after a simulation failed", key, e);
            }
        }
    }
}
