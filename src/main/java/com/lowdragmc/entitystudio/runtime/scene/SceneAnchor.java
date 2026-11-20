package com.lowdragmc.entitystudio.runtime.scene;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;

/**
 * A point of a scene and nothing else (doc 65 §5.3, §10.20): where something starts — the player's spawn, a sequence's
 * origin, where an actor stands — found by its name and its tags. An entity while the scene is edited, so it is saved,
 * undone and moved as every object is; put into a world it is no entity but a point of the placement
 * ({@link ScenePlacement#anchors}). Drawn only for whoever edits a scene; nothing touches it, as nothing touches
 * vanilla's marker — but it is sent to clients, to be drawn and picked.
 */
public class SceneAnchor extends Entity {

    public SceneAnchor(EntityType<? extends SceneAnchor> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    @Override
    public void tick() {}

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeHitByProjectile() {
        return false;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return false;
    }

    @Override
    protected boolean couldAcceptPassenger() {
        return false;
    }

    @Override
    public PushReaction getPistonPushReaction() {
        return PushReaction.IGNORE;
    }

    @Override
    public boolean isIgnoringBlockTriggers() {
        return true;
    }
}
