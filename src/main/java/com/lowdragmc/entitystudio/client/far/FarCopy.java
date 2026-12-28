package com.lowdragmc.entitystudio.client.far;

import com.lowdragmc.entitystudio.mixin.EntityInvoker;
import com.lowdragmc.entitystudio.mixin.ItemEntityAccessor;
import com.lowdragmc.entitystudio.mixin.client.EntityRendererInvoker;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityTicker;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESStateReceiver;
import com.lowdragmc.entitystudio.runtime.far.FarBodiesPayload;
import com.lowdragmc.entitystudio.runtime.far.FarBodyWire;
import com.lowdragmc.entitystudio.runtime.far.VisibleDistance;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * What stands for one body the server tells of from afar and does not send: an entity of its kind that is in no level,
 * so nothing meets it, and whose trees run as those of any body this client watches, on the same state
 * ({@link ESLevelRuntime#standIn}). Of a body that is not loaded they run on what it was when it went.
 */
final class FarCopy {

    /** Ticks a body moves over to where it was last said to be: a little more than between two of those. */
    private static final int MOTION_STEPS = 3;

    /** Further than this in one go is a teleport, and not drawn sliding there. */
    private static final double TELEPORT_BLOCKS = 32;

    /** How many ticks the body itself is here before it is drawn: its first pose blended in, its state here. */
    private static final int READY_TICKS = 3;

    /** After this many it is drawn whatever it has: its prefab may be one this client does not have. */
    private static final int WAIT_TICKS = 40;

    /** Their entities' ids: far from the server's, which count up from 1, and from what else counts down from there. */
    private static int nextId = Integer.MIN_VALUE / 2;

    private final ClientLevel level;
    private final UUID id;
    private int serverId = FarBodiesPayload.Body.NOT_LOADED;

    /** What it looks like, until there is an entity that does: a player's needs their profile, which may come later. */
    private byte @Nullable [] look;

    @Nullable
    private FarBodyWire.Motion motion;

    private int motionSteps;

    private int lastTick;

    /** How the physics has turned it by now, on its way to what {@link #motion} says; null while that does not move it. */
    @Nullable
    private Quaternionf turn;

    /** Its whole state while it is not loaded, for trees that do not have it yet, and for those built after them. */
    private byte @Nullable [] state;

    private List<PrefabInstance> stateGivenTo = List.of();

    @Nullable
    private Entity entity;

    /** The body itself, sent now, for as long as this is drawn in its place. */
    @Nullable
    private Entity real;

    /** For how many ticks {@link #real} has been here. Its own count stands still in a frozen level. */
    private int realTicks;

    /** The server tells of it from afar no longer. */
    private boolean ended;

    FarCopy(ClientLevel level, UUID id) {
        this.level = level;
        this.id = id;
    }

    @Nullable
    Entity entity() {
        return entity;
    }

    UUID id() {
        return id;
    }

    @Nullable
    FarBodyWire.Ride ride() {
        return motion == null ? null : motion.ride();
    }

    /** @return false when it had this one already */
    boolean beginsTick(int tick) {
        boolean begins = tick != lastTick;
        lastTick = tick;
        return begins;
    }

    boolean standsInFor(Entity body) {
        return real == body && isDrawn();
    }

    /** Not while there is nothing to draw it by, nor once the player rides the body itself, which the level then draws. */
    boolean isDrawn() {
        Player player = Minecraft.getInstance().player;
        return entity != null
                && VisibleDistance.allowed(entity) > 0
                && (real == null || player == null || !real.hasIndirectPassenger(player));
    }

    /** The light where the body is, the chunk of which this client may not have, and what its kind gives off itself. */
    int packedLight() {
        if (motion == null || entity == null) {
            return LightTexture.FULL_SKY;
        }
        EntityRenderer<?> renderer =
                Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
        int own = ((EntityRendererInvoker) renderer)
                .entitystudio$blockLightLevel(entity, BlockPos.containing(entity.getLightProbePosition(1f)));
        return LightTexture.pack(Math.max(motion.block(), own), motion.sky());
    }

    void told(FarBodiesPayload.Body body) {
        ended = false;
        if (body.look() != null) {
            look = body.look();
        }
        if (body.motion() != null) {
            motion = FarBodyWire.Motion.read(body.motion());
            motionSteps = MOTION_STEPS;
        }
        serverId = body.entityId();
        if (entity != null) {
            ESLevelRuntime.standIn(entity, serverId);
        }
        if (serverId != FarBodiesPayload.Body.NOT_LOADED) {
            state = null;
        } else if (body.state() != null) {
            state = body.state();
            stateGivenTo = List.of();
        }
        if (look != null) {
            takeLook();
        }
        giveState();
    }

    /** The server tells of it no longer. The body itself may have come in its place, and then this goes when that is ready. */
    void ended() {
        ended = true;
    }

    void joined(Entity body) {
        real = body;
        realTicks = 0;
    }

    /** @return false once it is done with */
    boolean tick() {
        if (real != null) {
            realTicks++;
            if (real.isRemoved()) {
                real = null;
            } else if (isReady(real)) {
                return false;
            }
        }
        if (ended && real == null) {
            return false;
        }
        if (entity == null) {
            if (look != null) {
                takeLook();
            }
            giveState();
            return true;
        }
        setOld(entity);
        if (level.tickRateManager().isEntityFrozen(entity)) {
            if (motionSteps > 0) {
                motionSteps = 1;
                move(entity);
                setOld(entity);
            }
            if (sit(entity)) {
                setOld(entity);
            }
            if (ESEntityRuntime.waitsToBeBuilt(entity)) {
                ESEntityTicker.tickTrees(entity);
            }
            giveState();
            applyTurn();
            return true;
        }
        entity.tickCount++;
        move(entity);
        sit(entity);
        ESEntityTicker.tickTrees(entity);
        giveState();
        applyTurn();
        animate(entity);
        return true;
    }

    private boolean isReady(Entity body) {
        if (realTicks >= WAIT_TICKS) {
            return true;
        }
        ESEntityRuntime trees = ESEntityRuntime.of(body);
        return realTicks >= READY_TICKS && trees != null && !trees.isEmpty();
    }

    /** What the kinds whose own model would not be drawn right without it keep in their own tick, which this one gets not. */
    private static void animate(Entity entity) {
        if (entity instanceof LivingEntity living) {
            living.calculateEntityAnimation(living instanceof FlyingAnimal);
        }
        if (entity instanceof EnderDragon dragon) {
            flap(dragon);
        } else if (entity instanceof Display) {
            entity.tick(); // what it draws is made there, and nothing else
        } else if (entity instanceof ItemEntity item) {
            ((ItemEntityAccessor) item).entitystudio$setAge(item.getAge() + 1);
        }
    }

    /** As {@code EnderDragon.aiStep} has its wings beat, and its neck and tail go where it went. */
    private static void flap(EnderDragon dragon) {
        double x = dragon.getX() - dragon.xOld, y = dragon.getY() - dragon.yOld, z = dragon.getZ() - dragon.zOld;
        dragon.oFlapTime = dragon.flapTime;
        if (dragon.isNoAi()) {
            dragon.flapTime = 0.5f;
            return;
        }
        dragon.flapTime += dragon.getPhaseManager().getCurrentPhase().isSitting()
                ? 0.1f
                : 0.2f / ((float) Math.hypot(x, z) * 10f + 1f) * (float) Math.pow(2, y);
        if (dragon.posPointer < 0) {
            for (double[] each : dragon.positions) {
                each[0] = dragon.getYRot();
                each[1] = dragon.getY();
            }
        }
        dragon.posPointer = (dragon.posPointer + 1) % dragon.positions.length;
        dragon.positions[dragon.posPointer][0] = dragon.getYRot();
        dragon.positions[dragon.posPointer][1] = dragon.getY();
    }

    void remove() {
        if (entity != null) {
            ESLevelRuntime.standInGone(entity);
            ((EntityInvoker) entity).entitystudio$setVehicle(null);
            // its trees go as those of any body whose chunk went, by the level's next sweep
            entity.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            entity = null;
        }
    }

    private void takeLook() {
        FarBodyWire.Look read = FarBodyWire.Look.read(look, level.registryAccess());
        if (entity != null) {
            read.applyTo(entity, false);
            look = null;
            return;
        }
        Entity made = make(read);
        if (made == null && read.type() == EntityType.PLAYER) {
            return;
        }
        look = null;
        if (made == null || made.isRemoved()) {
            return; // it ends as it is made: a fishing hook whose owner is not here
        }
        read.applyTo(made, true);
        Body.of(made).setCollisionEnabled(false);
        entity = made;
        motionSteps = 0;
        turn = motion.turn();
        ESLevelRuntime.standIn(made, serverId);
        // now, not with the level's next tick: the body itself may have gone just before this, and its state comes next
        sit(made);
        setOld(made);
        ESEntityTicker.tickTrees(made);
        applyTurn();
        animate(made);
    }

    @Nullable
    private Entity make(FarBodyWire.Look read) {
        if (motion == null) {
            return null;
        }
        Entity made;
        if (read.type() == EntityType.PLAYER) {
            var connection = Minecraft.getInstance().getConnection();
            PlayerInfo info = connection == null ? null : connection.getPlayerInfo(id);
            made = info == null ? null : new RemotePlayer(level, info.getProfile());
        } else {
            made = read.type().create(level);
        }
        if (made == null) {
            return null;
        }
        made.recreateFromPacket(new ClientboundAddEntityPacket(
                nextId++,
                id,
                motion.x(),
                motion.y(),
                motion.z(),
                motion.xRot(),
                motion.yRot(),
                read.type(),
                read.data(),
                Vec3.ZERO,
                motion.headYaw()));
        if (made instanceof LivingEntity living) {
            living.yBodyRot = motion.bodyYaw();
        }
        return made;
    }

    private void giveState() {
        ESEntityRuntime trees = state == null || entity == null ? null : ESEntityRuntime.of(entity);
        if (trees == null || trees.isEmpty()) {
            return;
        }
        List<PrefabInstance> now = trees.all();
        long frame = ESLevelRuntime.of(level).timeline().latest();
        if (now.equals(stateGivenTo) || !ESStateReceiver.applyWhole(trees, state, frame)) {
            return;
        }
        stateGivenTo = now;
        MovementComponent mover = trees.drivingMover();
        if (mover != null) {
            mover.standWhereTold();
        }
    }

    /** After every tick of its trees: those just built have it nowhere yet. */
    private void applyTurn() {
        ESEntityRuntime trees = turn == null || entity == null ? null : ESEntityRuntime.of(entity);
        if (trees != null) {
            RigidBodyComponent.turn(trees, turn);
        }
    }

    private static void setOld(Entity entity) {
        entity.setOldPosAndRot();
        if (entity instanceof LivingEntity living) {
            living.yBodyRotO = living.yBodyRot;
            living.yHeadRotO = living.yHeadRot;
        }
    }

    /**
     * Where its seat is on what it rides, the body itself or what stands for it: no one the client is told nothing of.
     *
     * @return false when it rides nothing here
     */
    private boolean sit(Entity entity) {
        FarBodyWire.Ride ride = ride();
        Entity vehicle = ride == null ? null : FarCopies.of(ride.vehicle());
        if (ride != null && vehicle == null) {
            vehicle = level.getEntity(ride.vehicleId());
        }
        ((EntityInvoker) entity).entitystudio$setVehicle(vehicle);
        if (vehicle == null) {
            return false;
        }
        entity.setPos(ride.on(vehicle));
        return true;
    }

    /**
     * On towards where the body was last said to be. One a mover drives is where its state has it, turned as it says;
     * only where it looks is taken from here, as from Minecraft's own packets of one nearby.
     */
    private void move(Entity entity) {
        if (motion == null || motionSteps <= 0) {
            return;
        }
        boolean driven = !entity.isPassenger() && ESEntityRuntime.drivingMover(entity) != null;
        Vec3 to = new Vec3(motion.x(), motion.y(), motion.z());
        boolean teleported = !driven && entity.position().distanceToSqr(to) > TELEPORT_BLOCKS * TELEPORT_BLOCKS;
        if (teleported) {
            motionSteps = 1;
        }
        float part = 1f / motionSteps--;
        if (!driven) {
            entity.setPos(entity.position().lerp(to, part));
        }
        turn = turn == null || motion.turn() == null ? motion.turn() : new Quaternionf(turn).slerp(motion.turn(), part);
        entity.setYRot(Mth.rotLerp(part, entity.getYRot(), motion.yRot()));
        entity.setXRot(Mth.lerp(part, entity.getXRot(), motion.xRot()));
        if (entity instanceof LivingEntity living) {
            living.yHeadRot = Mth.rotLerp(part, living.yHeadRot, motion.headYaw());
            if (!driven) {
                living.yBodyRot = Mth.rotLerp(part, living.yBodyRot, motion.bodyYaw());
            }
        }
        if (teleported) {
            setOld(entity);
        }
    }
}
