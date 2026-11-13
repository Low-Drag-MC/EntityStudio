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
 * A collider made visible to code that only knows how to look for entities — the escape hatch for
 * {@code exposePartEntity}.
 *
 * <p>Most of what has to reach a collider goes through a hook we control: {@code ProjectileUtilMixin} for anything
 * aimed, the script nodes for anything we author. Somebody else's code cannot: an explosion asks
 * {@code level.getEntities(source, box)} and hits what it finds, as does another mod's area attack, and neither will
 * ever call us. A part entity is the one thing in Minecraft that puts a second hittable box on one body where that
 * scan can see it.
 *
 * <p>Not pickable, by design — the opposite of {@code EnderDragonPart}, because of ids. A part is never sent over the
 * network ({@code PartEntity.getAddEntityPacket} throws), so each side numbers its own and the numbers differ. A melee
 * hit sends the id the client picked for the server to look up, so a pickable part would have the client naming an id
 * the server has never heard of. Vanilla derives part ids from the parent's, which works because a dragon knows its
 * parts in its constructor; a prefab's colliders arrive later and no id range can be reserved for them. So aiming stays
 * where it works — {@code ProjectileUtilMixin} tests the real volume and answers with the host entity — and this
 * exists only for area effects, which call {@code hurt} on what the scan gave them.
 *
 * <p>It pushes nothing and nothing pushes it: {@code Entity}'s defaults for {@code isPushable()} and
 * {@code canBeCollidedWith()} are false and this leaves them alone. Keep it so: a collider must never affect walking,
 * and inheriting those defaults is how that stays true.
 *
 * <p>Knockback from an explosion lands on this and goes nowhere: the mover moves the host, and a part has no velocity
 * anybody reads ({@code EnderDragonPart} has the same hole). The damage arrives; the shove does not.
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
     * Sizes the box to contain the volume, whatever it is turned to, at the scale the volume is in the world at.
     *
     * <p>The bounding radius, not the shape: Minecraft's box is axis-aligned and square in x and z
     * ({@code EntityDimensions.makeBoundingBox} uses one width for both), so an oriented capsule cannot be expressed
     * and the honest approximation is the sphere containing it. That inaccuracy is why the aimed paths do not use
     * parts.
     *
     * <p>Compared against the box the entity wears, not the size last asked for: a part is born in its host type's
     * dimensions (a pig's 0.9), and a sphere that happened to want the 1 × 1 it was first given was never refreshed
     * out of them.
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
     * <p>The absolute position, not {@code worldPosition()}, which is measured from the collision world's origin; an
     * entity's position is a level coordinate. The wrong one puts the part a million blocks from its body, and nothing
     * looks wrong until an entity scan comes back empty.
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

    /** False: a pickable part would have the client naming an entity id the server does not have (class note). */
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
     * <p>Server only, deliberately: a hit is the server's to decide, and the one client consumer a part would have had
     * is picking, which this refuses. Registering on the client would add a table to keep in step for nothing, and put
     * a {@code ClientLevel} in front of {@code runtime/**}, which is not allowed to name one.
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
