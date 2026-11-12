package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.mixin.ServerLevelPartsAccessor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A collider, made visible to code that only knows how to look for entities.</b>
 *
 * <p>The escape hatch for {@code exposePartEntity}. Most of what has to reach a collider goes
 * through a hook we control — {@code ProjectileUtilMixin} for anything aimed, the script nodes for
 * anything we author. What cannot is <b>somebody else's code</b>: an explosion asks
 * {@code level.getEntities(source, box)} and hits what it finds there, and so does another mod's
 * area attack, and neither will ever call us. A part entity is the one thing in Minecraft that puts
 * a second hittable box on one body where that scan can see it.
 *
 * <h2>⚠️ Not pickable, and that is the design</h2>
 *
 * <p>{@code isPickable()} is <b>false</b>, which is the opposite of what {@code EnderDragonPart}
 * does — and the reason is ids. A part is never sent over the network
 * ({@code PartEntity.getAddEntityPacket} throws), so each side numbers its own, and the two numbers
 * are different. A melee hit sends the <i>id</i> the client picked and the server looks it up: a
 * pickable part would have the client naming an id the server has never heard of. Vanilla dodges
 * that by deriving part ids from the parent's, which it can do because a dragon knows its parts in
 * its constructor; a prefab's colliders arrive later and no id range can be reserved for them.
 *
 * <p>So aiming stays where it already works — {@code ProjectileUtilMixin} tests the real volume and
 * answers with the <b>host</b> entity — and this exists only for the area effects, which take what
 * the scan gave them and call {@code hurt} on it.
 *
 * <h2>What it does not do</h2>
 *
 * <p>It does not push anything and nothing pushes it, because {@code Entity}'s defaults for
 * {@code isPushable()} and {@code canBeCollidedWith()} are false and this leaves them alone — a
 * collider must never affect walking, and inheriting the default is how that stays true.
 *
 * <p>⚠️ Knockback from an explosion lands on this and goes nowhere: the mover moves the host, and
 * a part has no velocity anybody reads. {@code EnderDragonPart} has the same hole. The damage
 * arrives; the shove does not.
 */
public class ColliderPartEntity extends PartEntity<Entity> {

    private final ColliderComponent collider;
    private EntityDimensions size;

    public ColliderPartEntity(Entity parent, ColliderComponent collider) {
        super(parent);
        this.collider = collider;
        this.size = EntityDimensions.scalable(1f, 1f);
        refreshSize();
    }

    /** The collider this stands for, so a hit can tell a head from a tail. */
    public ColliderComponent collider() {
        return collider;
    }

    /**
     * Sizes the box to contain the volume, whatever it is turned to.
     *
     * <p>⚠️ The bounding radius, not the shape. Minecraft's box is axis-aligned <b>and square in x
     * and z</b> ({@code EntityDimensions.makeBoundingBox} halves one width for both), so an oriented
     * capsule cannot be expressed and the honest approximation is the sphere that contains it. That
     * inaccuracy is the price of this route and the reason the aimed paths do not use it.
     *
     * <p>At the scale the volume is in the world at — a wing on a boss scaled up is a bigger wing.
     *
     * <p>⚠️ Against the box the entity <b>wears</b>, not the size last asked for: a part is born in its
     * host's type's dimensions (a pig's 0.9), and a sphere that happened to want the 1 × 1 it was first
     * given was never refreshed out of them.
     */
    public void refreshSize() {
        float r = collider.placedShape().boundingRadius();
        float wanted = Math.max(0.01f, r * 2f);
        if (Math.abs(wanted - getBbWidth()) > 1.0E-4f || Math.abs(wanted - getBbHeight()) > 1.0E-4f) {
            size = EntityDimensions.scalable(wanted, wanted);
            refreshDimensions();
        }
    }

    /**
     * Follows the volume. Called from the collider's own tick, on the server.
     *
     * <p>⚠️ The <b>absolute</b> position, not {@code worldPosition()}. That one is measured from the
     * collision world's origin — small numbers, which is the point of it — and an entity's position
     * is a level coordinate. Using the wrong one puts the part a million blocks from the body it
     * belongs to, and nothing about it looks wrong until an entity scan comes back empty.
     */
    public void follow() {
        var at = collider.worldPositionAbsolute();
        // centred on the volume: the box is built from the feet, so drop it by half its height
        setPos(at.x, at.y - size.height() / 2f, at.z);
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return size;
    }

    /**
     * ⚠️ <b>False.</b> See the class note — a pickable part would have the client naming an entity id
     * the server does not have.
     */
    @Override
    public boolean isPickable() {
        return false;
    }

    /** Whatever hits this hits the body it belongs to — the whole point of a part. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        return !isInvulnerableTo(source) && getParent().hurt(source, amount);
    }

    @Override
    public boolean is(Entity entity) {
        return this == entity || getParent() == entity;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}

    // ---- the level's table ----

    /**
     * Puts a part where {@code getEntities} will find it, or takes it away again.
     *
     * <p>⚠️ <b>Server only, and deliberately.</b> A hit is the server's to decide, and the one client
     * consumer a part would have had is picking — which this refuses on purpose. Registering on the
     * client would add a table to keep in step for nothing, and would put a {@code ClientLevel} in
     * front of {@code runtime/**}, which is not allowed to name one.
     */
    public static void register(@Nullable Level level, ColliderPartEntity part) {
        if (level instanceof ServerLevel serverLevel) {
            ((ServerLevelPartsAccessor) serverLevel).entitystudio$parts().put(part.getId(), part);
        }
    }

    public static void unregister(@Nullable Level level, ColliderPartEntity part) {
        if (level instanceof ServerLevel serverLevel) {
            ((ServerLevelPartsAccessor) serverLevel).entitystudio$parts().remove(part.getId());
        }
    }
}
