package com.lowdragmc.entitystudio.runtime.simulation;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.WorldData;
import net.minecraft.world.level.timers.TimerCallbacks;
import net.minecraft.world.level.timers.TimerQueue;

/**
 * A sandbox's own clock, day length, weather, spawn and {@code /schedule} queue. {@link DerivedLevelData}, the
 * Nether's, reads them from the overworld and drops the writes — or passes them on to it (the day length) — and its
 * queue is the overworld's, which a second ticking level would run twice. Game rules and the rest stay the world's
 * (doc 63 §4.4).
 */
final class SandboxLevelData extends DerivedLevelData {

    private final SimulationStage stage;
    private final TimerQueue<MinecraftServer> events = new TimerQueue<>(TimerCallbacks.SERVER_CALLBACKS);
    private BlockPos spawn;
    private float spawnAngle;
    private long gameTime;
    private long dayTime;
    private float dayTimeFraction;
    private float dayTimePerTick;
    private int clearWeatherTime;
    private boolean raining;
    private int rainTime;
    private boolean thundering;
    private int thunderTime;

    SandboxLevelData(WorldData worldData, ServerLevelData overworld, SimulationStage stage, long dayTime) {
        super(worldData, overworld);
        this.stage = stage;
        this.spawn = BlockPos.containing(stage.start());
        this.spawnAngle = stage.startYaw();
        this.gameTime = overworld.getGameTime();
        this.dayTime = dayTime;
        this.dayTimePerTick = overworld.getDayTimePerTick();
    }

    SimulationStage stage() {
        return stage;
    }

    @Override
    public BlockPos getSpawnPos() {
        return spawn;
    }

    @Override
    public float getSpawnAngle() {
        return spawnAngle;
    }

    @Override
    public void setSpawn(BlockPos spawnPoint, float angle) {
        this.spawn = spawnPoint.immutable();
        this.spawnAngle = angle;
    }

    @Override
    public long getGameTime() {
        return gameTime;
    }

    @Override
    public void setGameTime(long time) {
        this.gameTime = time;
    }

    @Override
    public long getDayTime() {
        return dayTime;
    }

    @Override
    public void setDayTime(long time) {
        this.dayTime = time;
    }

    @Override
    public float getDayTimeFraction() {
        return dayTimeFraction;
    }

    @Override
    public void setDayTimeFraction(float dayTimeFraction) {
        this.dayTimeFraction = dayTimeFraction;
    }

    @Override
    public float getDayTimePerTick() {
        return dayTimePerTick;
    }

    @Override
    public void setDayTimePerTick(float dayTimePerTick) {
        this.dayTimePerTick = dayTimePerTick;
    }

    @Override
    public int getClearWeatherTime() {
        return clearWeatherTime;
    }

    @Override
    public void setClearWeatherTime(int time) {
        this.clearWeatherTime = time;
    }

    @Override
    public boolean isRaining() {
        return raining;
    }

    @Override
    public void setRaining(boolean isRaining) {
        this.raining = isRaining;
    }

    @Override
    public int getRainTime() {
        return rainTime;
    }

    @Override
    public void setRainTime(int time) {
        this.rainTime = time;
    }

    @Override
    public boolean isThundering() {
        return thundering;
    }

    @Override
    public void setThundering(boolean thundering) {
        this.thundering = thundering;
    }

    @Override
    public int getThunderTime() {
        return thunderTime;
    }

    @Override
    public void setThunderTime(int time) {
        this.thunderTime = time;
    }

    @Override
    public TimerQueue<MinecraftServer> getScheduledEvents() {
        return events;
    }
}
