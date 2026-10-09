package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.List;

/**
 * Our attributes, seen by Minecraft: for each pairing below one of our numbers drives one of Minecraft's, with no
 * declaration needed.
 *
 * <p>By pushing a single {@link AttributeModifier} with a fixed id onto Minecraft's attribute, worth what our
 * modifiers came to:
 *
 * <ul>
 *   <li>Everything else still composes — worn armour, a Strength potion, another mod's buff are modifiers on the same
 *       attribute. Setting the base value instead would be overwritten by the next recalculation.</li>
 *   <li>Ours is visible and removable: {@code entitystudio:gas} is one entry in {@code getModifiers()}.</li>
 *   <li>It is transient ({@link AttributeInstance#addOrUpdateTransientModifier}, not in the entity's NBT). ⚠️
 *       Deliberate: our value is saved on our side, and a second copy in Minecraft's save would double every
 *       reload.</li>
 * </ul>
 *
 * <p>⚠️ The push is the delta, not the value: {@code current − base} on our side, on top of whatever Minecraft's base
 * is. Pushing the whole value would count Minecraft's own base twice.
 *
 * <p>Minecraft clamps and we do not: {@code RangedAttribute} stops armour at 30, toughness at 20, knockback resistance
 * at 1 and max health at 1024. A body whose {@code es:armor} is 500 computes with 500 in its own execution and shows 30
 * to Minecraft — the saturation belongs to how Minecraft sees the body, not to the formula.
 */
public final class VanillaAttributeBridge {

    /** The one modifier we own on any of Minecraft's attributes. */
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "gas");

    /**
     * One of our attributes driving one of Minecraft's.
     *
     * @param scale ours × scale = Minecraft's. ⚠️ Only {@link AttributeSets#MOVE_SPEED} needs it: ours is blocks per
     *              second and Minecraft's blocks per tick.
     */
    public record Link(String ours, Holder<Attribute> theirs, float scale) {
    }

    /**
     * ⚠️ Health is not here: in Minecraft it is a value on the entity, not an attribute, and Minecraft owns it —
     * {@code es:health} mirrors it. See {@code AbilitySystemComponent#damage}.
     */
    public static final List<Link> LINKS = List.of(
            new Link(AttributeSets.MAX_HEALTH, Attributes.MAX_HEALTH, 1f),
            new Link(AttributeSets.MOVE_SPEED, Attributes.MOVEMENT_SPEED, 1f / 20f),
            new Link(AttributeSets.ATTACK_POWER, Attributes.ATTACK_DAMAGE, 1f),
            new Link(AttributeSets.ARMOR, Attributes.ARMOR, 1f),
            new Link(AttributeSets.ARMOR_TOUGHNESS, Attributes.ARMOR_TOUGHNESS, 1f),
            new Link(AttributeSets.KNOCKBACK_RESISTANCE, Attributes.KNOCKBACK_RESISTANCE, 1f),
            new Link(AttributeSets.ATTACK_SPEED, Attributes.ATTACK_SPEED, 1f));

    private VanillaAttributeBridge() {
    }

    /**
     * Brings health and its ceiling in line with the body ({@link #reconcileVitals}) and starts pushing.
     *
     * <p>Idempotent and cheap to retry: the body may not be in a world yet when the component loads, and there is no
     * event for "now you are". The caller asks again until this says yes.
     *
     * @return whether there was a body to bridge to
     */
    public static boolean install(AbilitySystemComponent system) {
        Entity host = system.hostEntity();
        if (!(host instanceof LivingEntity living)) {
            return false;
        }
        reconcileVitals(system, living);
        for (Link link : LINKS) {
            AttributeInstance instance = living.getAttribute(link.theirs());
            if (instance == null || !system.attributes().has(link.ours())) {
                continue;
            }
            push(system, living, link);
        }
        return true;
    }

    /**
     * Health and its ceiling, brought in line with the body. Called every tick on the authority, and once when the
     * bridge is installed.
     *
     * <p>Not optional: Minecraft owns a {@link LivingEntity}'s health bar, so {@code es:health} is a view of it, and a
     * view whose ceiling disagrees with the body's is a view of nothing. Per tick rather than on an event, as only
     * damage has one — regeneration, food, {@code /heal}, potions and other mods do not.
     *
     * <p>⚠️ The ceiling must exclude the modifier we pushed, or our contribution folds back into our base every tick
     * (20, 30, 40…) — and only ours: {@code getBaseValue()} drops everybody's, so a player under Health Boost (base 20,
     * real max 28) would be clamped to 20. So: take ours off, read what everyone else makes of it, and put ours back —
     * exact whatever operation the others use, where subtracting our amount breaks the moment somebody multiplies.
     */
    public static void reconcileVitals(AbilitySystemComponent system, LivingEntity living) {
        var attributes = system.attributes();
        if (attributes.has(AttributeSets.MAX_HEALTH)) {
            AttributeInstance ceiling = living.getAttribute(Attributes.MAX_HEALTH);
            float theirs;
            if (ceiling == null) {
                theirs = living.getMaxHealth();
            } else {
                AttributeModifier ours = ceiling.getModifier(ID);
                if (ours != null) {
                    ceiling.removeModifier(ID);
                }
                theirs = (float) ceiling.getValue();
                if (ours != null) {
                    ceiling.addOrUpdateTransientModifier(ours);
                }
            }
            if (attributes.base(AttributeSets.MAX_HEALTH) != theirs) {
                attributes.setBase(AttributeSets.MAX_HEALTH, theirs);
            }
        }
        if (attributes.has(AttributeSets.HEALTH) && attributes.base(AttributeSets.HEALTH) != living.getHealth()) {
            attributes.setBase(AttributeSets.HEALTH, living.getHealth());
        }
    }

    /**
     * Pushes the links that {@code attributeId} drives, after that attribute of ours moved — per attribute, as this runs
     * on every change to every attribute of every bridged body.
     */
    public static void onChanged(AbilitySystemComponent system, String attributeId) {
        Entity host = system.hostEntity();
        if (!(host instanceof LivingEntity living)) {
            return;
        }
        for (Link link : LINKS) {
            if (link.ours().equals(attributeId)) {
                push(system, living, link);
            }
        }
    }

    private static void push(AbilitySystemComponent system, LivingEntity living, Link link) {
        AttributeInstance instance = living.getAttribute(link.theirs());
        if (instance == null) {
            return;
        }
        float delta = system.attributes().current(link.ours()) - system.attributes().base(link.ours());
        if (delta == 0f) {
            // removed rather than pushed as zero: a modifier worth nothing still shows in the tooltip ("+0 Armor")
            instance.removeModifier(ID);
            return;
        }
        instance.addOrUpdateTransientModifier(
                new AttributeModifier(ID, delta * link.scale(), AttributeModifier.Operation.ADD_VALUE));
    }
}
