package com.lowdragmc.entitystudio.runtime.navigation.bench;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The navigation bench's body</b> (doc 50 §5.16): a living body with a mover, an AI controller, path following and the
 * nav mover — what an AI that walks to places is, and nothing else. Built in code, from a source every library asks
 * first ({@link ESAssets#registerSource}), so the bench needs no asset in anybody's library.
 */
public final class NavBenchWalker {

    /** What the walker's prefab is named by — the only reference its source answers. */
    public static final ResourceLocation PREFAB =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "nav_bench_walker");
    /** The one that flies: its mover starts in flight, its nav mover finds its ways through the air (doc 59). */
    public static final ResourceLocation FLYER =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "nav_bench_flyer");
    /** What a bench body is tagged with, so one left behind by a bench that stopped half way can be found. */
    public static final String TAG = "es_nav_bench";

    private static final String MOUNT = "body";

    private NavBenchWalker() {}

    /** From common setup, both sides. */
    public static void register() {
        ESAssets.registerSource(AssetSource.of(
                ESAssetKinds.PREFAB,
                ref -> PREFAB.toString().equals(ref)
                        ? build(false)
                        : FLYER.toString().equals(ref) ? build(true) : null));
    }

    private static ESObject build(boolean flies) {
        ESObject root = new ESObject(flies ? "NavBenchFlyer" : "NavBenchWalker");
        CharacterMovementComponent mover = new CharacterMovementComponent();
        if (flies) {
            mover.setStartingMovementMode(MovementModes.FLYING);
        }
        root.addComponent(mover);
        root.addComponent(new AIControllerComponent());
        root.addComponent(new PathFollowingComponent());
        NavMoverComponent nav = new NavMoverComponent();
        nav.setCapability(NavCapabilities.FLY, flies);
        root.addComponent(nav);
        return root;
    }

    /** A body at {@code (x, y, z)} — a walker, or one that flies — or null when the level would not add it. */
    @Nullable
    public static StudioLivingEntity spawn(ServerLevel level, double x, double y, double z, boolean flies) {
        StudioLivingEntity body = ESEntities.STUDIO_LIVING.get().create(level);
        if (body == null) {
            return null;
        }
        body.moveTo(x, y, z, level.random.nextFloat() * 360f, 0f);
        body.addTag(TAG);
        IESEntity.of(body).addESMount(new ESMount(MOUNT, flies ? FLYER : PREFAB, ESMountFlags.CONTROL_ONLY));
        return level.addFreshEntity(body) ? body : null;
    }

    /** The body's AI controller, once its tree is up; null before. */
    @Nullable
    public static AIControllerComponent ai(StudioLivingEntity body) {
        return ESEntityRuntime.find(body, AIControllerComponent.class);
    }

    @Nullable
    public static PathFollowingComponent following(StudioLivingEntity body) {
        return ESEntityRuntime.find(body, PathFollowingComponent.class);
    }
}
