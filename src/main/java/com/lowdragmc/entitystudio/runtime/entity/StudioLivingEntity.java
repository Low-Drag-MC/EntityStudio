package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * <b>A studio entity that is alive</b> — the same thing as {@link StudioEntity} with Minecraft's
 * living machinery underneath it (doc 33 §22).
 *
 * <h2>⚠️⚠️⚠️ Why a second class rather than making the first one live</h2>
 *
 * <p>Because {@code LivingEntity} is not free. It brings an attribute map, health, a hurt animation,
 * fall damage, drowning, potion effects, equipment slots, an armour value, a death sequence and a
 * hand-swing timer — and <b>every entity of that class pays for all of it, every tick</b>. A prop, a
 * moving platform, a decorative creature and the vertical slice's test subject are studio entities
 * that will never fight, and there are meant to be a thousand of them: the renderer's own benchmark
 * runs 1510. Making them all living so that the ones that fight can be would be the wrong way round.
 *
 * <p>⇒ Two types, one shared body ({@link StudioBody}), and an author picks by whether the thing has
 * health. Unreal's split is the same one — {@code AActor} and {@code ACharacter} — and for the same
 * reason.
 *
 * <h2>What being alive buys, concretely</h2>
 *
 * <ul>
 *   <li><b>A health bar.</b> {@code es:health} is a view of it (doc 33 §17), so a studio entity
 *       could not have one at all until now: the whole damage pipeline ended at a number nothing
 *       could see.</li>
 *   <li><b>{@code hurt()} means something.</b> It can be attacked by a player's sword, by a zombie,
 *       by an effect of ours, by another mod — and it can die, drop, and print a death message.</li>
 *   <li><b>An attribute map.</b> Which is what {@code VanillaAttributeBridge} pushes our numbers
 *       onto, and what a damage formula captures off a target.</li>
 *   <li><b>Everything the vanilla takeover dials are about</b> (doc 33 §18) — armour, resistance,
 *       absorption, the hurt cooldown. A body that is not living has none of them to dial.</li>
 * </ul>
 *
 * <p>⚠️ It is <b>not</b> a {@code Mob}: no brain, no goals, no pathfinding. Those belong to the AI
 * layer (doc 33 §5), and a studio entity's behaviour is a script or an ability — bolting vanilla's
 * goal selector on underneath would give it two minds.
 */
public class StudioLivingEntity extends LivingEntity implements StudioBodied {

    private final StudioBody body = new StudioBody(this);

    /**
     * ⚠️ Its own equipment, because {@code LivingEntity} demands the four slots exist and a studio
     * entity has no inventory of its own. Empty is honest — it wears what its prefab draws — and it
     * keeps {@code getArmorValue()} at zero unless something deliberately puts a piece on, which is
     * what a damage formula capturing {@code es:armor} off it will read.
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
     * What it starts with.
     *
     * <p>⚠️ Twenty health and a player's reach of movement speed, because the thing an author is
     * most likely to build with this is a character — and a default that made every one of them a
     * one-hit-kill would be a number everybody overrides and nobody meant.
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
     * <b>Nothing here ticks the mover</b> — the trees are pumped by {@link ESEntityTicker} on
     * {@code EntityTickEvent.Post}, after this. Ticking it here as well is what "moving at twice the
     * speed it animates at" looks like from the outside.
     */
    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) {
            body.applyPendingToTree();
        }
    }

    /**
     * ⚠️⚠️ <b>Vanilla's own walking is off.</b> {@code LivingEntity.travel} applies movement speed,
     * friction and gravity of its own, and a studio entity's movement comes from a
     * {@link CharacterMovementComponent} on its prefab — two movers on one body is the
     * "moving at twice the speed" bug in its other form. Gravity is left to {@code Entity}'s own
     * handling via the mover, as it is for a mounted player.
     *
     * <p>⚠️ A body with <b>no</b> mover falls back to vanilla's, so a studio living entity with a
     * bare prefab still stands on the floor instead of hanging in the air.
     */
    @Override
    public void travel(net.minecraft.world.phys.Vec3 input) {
        if (body.movement() == null) {
            super.travel(input);
        }
    }

    /**
     * Half a block, so it can walk up a slab or a stair.
     *
     * <p>⚠️ {@code LivingEntity} already returns 0.6, so this is here only to say that the number is
     * deliberate and matches {@link StudioEntity}'s — which had to override it because {@code Entity}
     * returns zero.
     */
    @Override
    public float maxUpStep() {
        return 0.6f;
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        body.read(tag);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        body.write(tag);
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
