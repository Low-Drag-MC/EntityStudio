package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A studio entity that is alive: {@link StudioEntity} with Minecraft's living machinery underneath (doc 33 §22).
 *
 * <p>A second class rather than making the first live, because {@code LivingEntity} is not free: attributes, health,
 * hurt animation, fall damage, drowning, potion effects, equipment, armour, death and swing timers, paid by every entity
 * of the class every tick. Props, platforms and decorations never fight and are meant to number in the thousands (the
 * renderer's benchmark runs 1510). So two types share one body ({@link StudioBody}) and an author picks by whether the
 * thing has health — Unreal's {@code AActor} / {@code ACharacter} split, for the same reason.
 *
 * <p>What being alive buys: a health bar ({@code es:health} is a view of it, doc 33 §17); a {@code hurt()} that means
 * something, from any attacker, with death, drops and a death message; an attribute map for
 * {@code VanillaAttributeBridge} to push onto and a damage formula to capture from; and the vanilla takeover dials
 * (armour, resistance, absorption, the hurt cooldown, doc 33 §18).
 *
 * <p>Not a {@code Mob}: no brain, goals or pathfinding. Behaviour is a script or an ability, and vanilla's goal selector
 * underneath would give it two minds.
 */
public class StudioLivingEntity extends LivingEntity implements StudioBodied {

    private final StudioBody body = new StudioBody(this);

    /**
     * Its own equipment, because {@code LivingEntity} demands the slots exist and a studio entity has no inventory.
     * Empty: it wears what its prefab draws, and what it wears adds nothing to its armour ({@code es:armor}, which takes
     * Minecraft's in) unless something deliberately puts a piece on.
     */
    private final Map<EquipmentSlot, ItemStack> equipment = new EnumMap<>(EquipmentSlot.class);

    public StudioLivingEntity(EntityType<? extends StudioLivingEntity> type, Level level) {
        super(type, level);
        this.noPhysics = false;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            equipment.put(slot, ItemStack.EMPTY);
        }
    }

    /**
     * What it starts with: twenty health and a player's movement speed, because what an author most likely builds with
     * this is a character, and a one-hit-kill default would be a number everybody overrides.
     */
    public static AttributeSupplier.Builder createAttributes() {
        return LivingEntity.createLivingAttributes()
                .add(Attributes.MAX_HEALTH, 20d)
                .add(Attributes.MOVEMENT_SPEED, 0.1d)
                .add(Attributes.ATTACK_DAMAGE, 1d)
                .add(Attributes.FOLLOW_RANGE, 16d);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
    }

    /**
     * Nothing here ticks the mover — see {@link StudioEntity#tick}. Nor does this class turn vanilla's {@code travel}
     * off: {@code LivingEntityMixin} does, for a driven body only, so a body whose only mover is on an observing mount
     * still falls.
     */
    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) {
            body.applyPendingBlueprint();
        }
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    // ---- riding, as StudioEntity's (doc 80 §4.1) ----

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        Boolean answer = body.canAddPassenger(passenger);
        return answer != null ? answer : super.canAddPassenger(passenger);
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        body.passengerAdded(passenger);
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        body.passengerRemoved(passenger);
    }

    @Override
    @Nullable
    public LivingEntity getControllingPassenger() {
        return body.controllingPassenger();
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction place) {
        if (!body.positionRider(passenger, place)) {
            super.positionRider(passenger, place);
        }
    }

    @Override
    public void onPassengerTurned(Entity passenger) {
        body.passengerTurned(passenger);
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        Vec3 answer = body.dismountLocation(passenger);
        return answer != null ? answer : super.getDismountLocationForPassenger(passenger);
    }

    /** As {@link StudioEntity#hasExactlyOnePlayerPassenger}. */
    @Override
    public boolean hasExactlyOnePlayerPassenger() {
        return super.hasExactlyOnePlayerPassenger() && body.savedWithPlayer();
    }

    @Override
    public boolean shouldRiderSit() {
        return body.ridersSit();
    }

    // ---- what a spawn says about it, as StudioEntity's ----

    /** Sent to no player — see {@link StudioEntity#setServerOnly}. */
    private boolean serverOnly;
    /** Written with its chunk — see {@link StudioEntity#setSaved}. */
    private boolean saved = true;

    public boolean isServerOnly() {
        return serverOnly;
    }

    /** Keeps it on the server; set before it is added to the level. */
    public void setServerOnly(boolean serverOnly) {
        this.serverOnly = serverOnly;
    }

    public boolean isSaved() {
        return saved;
    }

    public void setSaved(boolean saved) {
        this.saved = saved;
    }

    @Override
    public boolean broadcastToPlayer(ServerPlayer player) {
        return !serverOnly && super.broadcastToPlayer(player);
    }

    @Override
    public boolean shouldBeSaved() {
        return saved && super.shouldBeSaved();
    }

    // ---- LivingEntity's four ----

    @Override
    public Iterable<ItemStack> getArmorSlots() {
        List<ItemStack> worn = new ArrayList<>(4);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() == EquipmentSlot.Type.HUMANOID_ARMOR) {
                worn.add(equipment.get(slot));
            }
        }
        return worn;
    }

    @Override
    public ItemStack getItemBySlot(EquipmentSlot slot) {
        return equipment.getOrDefault(slot, ItemStack.EMPTY);
    }

    @Override
    public void setItemSlot(EquipmentSlot slot, ItemStack stack) {
        verifyEquippedItem(stack);
        equipment.put(slot, stack == null ? ItemStack.EMPTY : stack);
    }

    @Override
    public HumanoidArm getMainArm() {
        return HumanoidArm.RIGHT;
    }

    // ---- the studio body, in one line each ----

    @Nullable
    public ResourceLocation prefabRef() {
        return body.prefabRef();
    }

    public void setPrefabRef(@Nullable ResourceLocation prefabRef) {
        body.setPrefabRef(prefabRef);
    }

    @Override
    protected Component getTypeName() {
        // null while a superclass's constructor is still telling others of it, who may ask what it is called
        Component name = body == null ? null : body.typeName();
        return name != null ? name : super.getTypeName();
    }

    @Nullable
    public CharacterMovementComponent movement() {
        return body.movement();
    }

    public MovementRole movementRole() {
        return body.movementRole();
    }

    public void setBlueprintOverride(String blueprintRef) {
        body.setBlueprintOverride(blueprintRef);
    }

    public String blueprintOverride() {
        return body.blueprintOverride();
    }

    public boolean setAnimVar(Consumer<AnimContext> edit) {
        return body.setAnimVar(edit);
    }
}
