package com.lowdragmc.entitystudio.runtime.simulation;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.WorldData;
import net.minecraft.world.level.timers.TimerCallbacks;
import net.minecraft.world.level.timers.TimerQueue;
import net.minecraft.world.phys.Vec3;

/**
 * A sandbox's own clock, day length, weather, spawn and {@code /schedule} queue. {@link DerivedLevelData}, the
 * Nether's, reads them from the overworld and drops the writes — or passes them on to it (the day length) — and its
 * queue is the overworld's, which a second ticking level would run twice. Game rules and the rest stay the world's
 * (doc 63 §4.4).
 */
final class SandboxLevelData extends DerivedLevelData {

    private final SandboxSetup setup;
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

    SandboxLevelData(WorldData worldData, ServerLevelData overworld, SandboxSetup setup) {
        super(worldData, overworld);
        this.setup = setup;
        this.spawn = BlockPos.containing(setup.start());
        this.spawnAngle = setup.startYaw();
        this.gameTime = overworld.getGameTime();
        this.dayTime = setup.dayTime();
        this.dayTimePerTick = overworld.getDayTimePerTick();
        if (setup.source() != null && setup.source().getLevelData() instanceof ServerLevelData weather) {
            this.clearWeatherTime = weather.getClearWeatherTime();
            this.raining = weather.isRaining();
            this.rainTime = weather.getRainTime();
            this.thundering = weather.isThundering();
            this.thunderTime = weather.getThunderTime();
        }
    }

    SandboxSetup setup() {
        return setup;
    }

    Vec3 start() {
        return setup.start();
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
