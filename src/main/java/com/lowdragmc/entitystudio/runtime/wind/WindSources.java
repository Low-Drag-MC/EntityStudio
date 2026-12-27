package com.lowdragmc.entitystudio.runtime.wind;

import com.lowdragmc.entitystudio.core.wind.WindQuery;
import com.lowdragmc.entitystudio.core.wind.WindSample;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * The wind sources switched on in one level, and what the wind is at a point of it (doc 72 §4.8): every source's
 * place worked out where it stands this frame, then their average weighted by how strongly each reaches the point
 * ({@link WindSample}).
 *
 * <p>Kept on the level's {@link ESLevelRuntime}, so it goes with the level. A source puts itself in while it is
 * switched on in a level and takes itself out when it stops; a tree in no level (an editor's) has none. Kept on either
 * side, so a server's test can blow on what it runs, but only a client asks: the cloth and the physics chains it blows
 * run in a client's frame.
 *
 * <p>Asked on the thread that owns the level's frame (the render thread on a client), before the frame's work leaves
 * it: a source's place is read off its tree. Allocates nothing.
 *
 * @implNote Unreal's {@code FScene::WindComponents_GameThread} with {@code GetWindParameters_GameThread}
 *     ({@code RendererScene.cpp:3759-3905}): the sources' components read where they are when asked, not a proxy a
 *     frame behind.
 */
public final class WindSources implements WindQuery {

    @Nullable
    private final Level level;

    private final List<WindSource> sources = new ArrayList<>(0);

    /** @param level the level it is for; null for one standing by itself (a test's) */
    public WindSources(@Nullable Level level) {
        this.level = level;
    }

    /** The level's, made if it has none: for a source switching on. */
    public static WindSources of(Level level) {
        return ESLevelRuntime.of(level).winds();
    }

    /** What to ask about the wind in {@code level}: its sources, or still air where it has none or is no level. */
    public static WindQuery query(@Nullable Level level) {
        ESLevelRuntime runtime = level == null ? null : ESLevelRuntime.existing(level);
        WindSources winds = runtime == null ? null : runtime.existingWinds();
        return winds == null ? WindQuery.NONE : winds;
    }

    /** The wind at a point of {@code level}, blocks, into {@code out}; still air in no level. */
    public static void windAt(@Nullable Level level, double x, double y, double z, WindSample out) {
        query(level).windAt(x, y, z, out);
    }

    /** How many sources {@code level} holds now — for a test. */
    public static int count(Level level) {
        ESLevelRuntime runtime = ESLevelRuntime.existing(level);
        WindSources winds = runtime == null ? null : runtime.existingWinds();
        return winds == null ? 0 : winds.sources.size();
    }

    /** A source begins to blow here, until it is taken out ({@link #remove}). */
    public void add(WindSource source) {
        if (!sources.contains(source)) {
            sources.add(source);
        }
    }

    public void remove(WindSource source) {
        sources.remove(source);
    }

    /** Lets go of every source: the level is going. */
    public void clear() {
        sources.clear();
    }

    /** The sources held, in the order they switched on. Do not change. */
    public List<WindSource> sources() {
        return sources;
    }

    @Override
    public void windAt(double x, double y, double z, WindSample out) {
        out.begin();
        float partialTicks = FrameTime.partialTicks();
        for (int i = 0; i < sources.size(); i++) {
            WindSource source = sources.get(i);
            if (source.blowsIn(level)) {
                source.addTo(out, x, y, z, partialTicks);
            }
        }
        out.finish();
    }
}
