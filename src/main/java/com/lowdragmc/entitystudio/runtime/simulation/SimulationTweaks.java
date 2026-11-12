package com.lowdragmc.entitystudio.runtime.simulation;

import java.util.List;
import java.util.Locale;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.ServerLevelData;

/**
 * What the editor's runtime tools do to a simulation (doc 63 §11.20): the player in it, its sandbox, and what the whole
 * server shares — that kept first ({@link ServerWideValues}) and put back when it ends. The player's own is put back by
 * the snapshot, the sandbox's goes with it. Server thread.
 */
public final class SimulationTweaks {

    /** Vanilla's {@code /time set} names. */
    public enum TimeOfDay {
        DAY(1000),
        NOON(6000),
        NIGHT(13000),
        MIDNIGHT(18000);

        public final int time;

        TimeOfDay(int time) {
            this.time = time;
        }

        public String translationKey() {
            return "entitystudio.simulation.time." + name().toLowerCase(Locale.ROOT);
        }

        /** The one nearest {@code time}, round the clock. */
        public static TimeOfDay nearest(long time) {
            TimeOfDay best = DAY;
            long bestOff = Long.MAX_VALUE;
            for (TimeOfDay each : values()) {
                long off = Math.floorMod(time - each.time, DAY_LENGTH);
                off = Math.min(off, DAY_LENGTH - off);
                if (off < bestOff) {
                    bestOff = off;
                    best = each;
                }
            }
            return best;
        }
    }

    public enum Weather {
        CLEAR,
        RAIN,
        THUNDER;

        public String translationKey() {
            return "entitystudio.simulation.weather." + name().toLowerCase(Locale.ROOT);
        }
    }

    /** The game's speed, as a factor of 20 ticks a second. */
    public static final List<Float> SPEEDS = List.of(0.25f, 0.5f, 1f, 2f);

    /** The yes / no game rules the editor offers besides the day's and the weather's cycles. */
    public static final List<GameRules.Key<GameRules.BooleanValue>> RULES = List.of(
            GameRules.RULE_DOMOBSPAWNING,
            GameRules.RULE_KEEPINVENTORY,
            GameRules.RULE_MOBGRIEFING,
            GameRules.RULE_NATURAL_REGENERATION,
            GameRules.RULE_FALL_DAMAGE);

    private static final int DAY_LENGTH = 24000;

    private SimulationTweaks() {}

    // ---- the player

    public static void setGameMode(ServerPlayer player, GameType mode) {
        player.setGameMode(mode);
    }

    /** ⚠️ Not a dead one: alive again on the death screen, vanilla refuses its Respawn. */
    public static void heal(ServerPlayer player) {
        if (player.isDeadOrDying()) {
            return;
        }
        player.setHealth(player.getMaxHealth());
        feed(player);
    }

    /** Never to nothing from here: a body killed from a row would go to the death screen. Not a dead one, as heal. */
    public static void setHealth(ServerPlayer player, float health) {
        if (!player.isDeadOrDying()) {
            player.setHealth(Mth.clamp(health, 1f, player.getMaxHealth()));
        }
    }

    public static void feed(ServerPlayer player) {
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5f);
    }

    public static void setFood(ServerPlayer player, int food) {
        player.getFoodData().setFoodLevel(Mth.clamp(food, 0, 20));
    }

    /** ⚠️ A game mode sets it as it wants on the next change: creative and spectator are invulnerable whatever this says. */
    public static void setInvulnerable(ServerPlayer player, boolean invulnerable) {
        player.getAbilities().invulnerable = invulnerable;
        player.onUpdateAbilities();
    }

    public static void clearEffects(ServerPlayer player) {
        player.removeAllEffects();
    }

    // ---- the sandbox's own

    public static long timeOfDay(ServerLevel level) {
        return Math.floorMod(level.getDayTime(), DAY_LENGTH);
    }

    /** The day it is on kept; every client told at once rather than at the next second. */
    public static void setTimeOfDay(ServerLevel level, long time) {
        long day = level.getDayTime() - timeOfDay(level);
        level.setDayTime(day + Math.floorMod(time, DAY_LENGTH));
        level.getServer().forceTimeSynchronization();
    }

    /** What the weather is turning to, as {@code /weather} says it: the sky eases there over a few seconds. */
    public static Weather weather(ServerLevel level) {
        ServerLevelData data = (ServerLevelData) level.getLevelData();
        return data.isThundering() ? Weather.THUNDER : data.isRaining() ? Weather.RAIN : Weather.CLEAR;
    }

    /** As {@code /weather} without a duration — which, typed in a sandbox, would change the overworld's. */
    public static void setWeather(ServerLevel level, Weather weather) {
        var random = level.getRandom();
        switch (weather) {
            case CLEAR -> level.setWeatherParameters(ServerLevel.RAIN_DELAY.sample(random), 0, false, false);
            case RAIN -> level.setWeatherParameters(0, ServerLevel.RAIN_DURATION.sample(random), true, false);
            case THUNDER -> level.setWeatherParameters(0, ServerLevel.THUNDER_DURATION.sample(random), true, true);
        }
    }

    // ---- the server's own, kept first

    /** Only in a simulation, which puts it back: done for one that has ended, it would stay in the world for good. */
    public static void setGameRule(ServerPlayer player, GameRules.Key<GameRules.BooleanValue> rule, boolean on) {
        if (ServerWideValues.remember(player, ServerWideValues.gameRuleKey(rule))) {
            player.server.getGameRules().getRule(rule).set(on, player.server);
        }
    }

    /** Only in a simulation, as {@link #setGameRule}. */
    public static void setDifficulty(ServerPlayer player, Difficulty difficulty) {
        if (ServerWideValues.remember(player, ServerWideValues.DIFFICULTY)) {
            player.server.setDifficulty(difficulty, true);
        }
    }

    public static float speed(MinecraftServer server) {
        return server.tickRateManager().tickrate() / 20f;
    }

    /** Only in a simulation, as {@link #setGameRule}. */
    public static void setSpeed(ServerPlayer player, float factor) {
        if (ServerWideValues.remember(player, ServerWideValues.TICK_RATE)) {
            player.server.tickRateManager().setTickRate(20f * factor);
        }
    }
}
