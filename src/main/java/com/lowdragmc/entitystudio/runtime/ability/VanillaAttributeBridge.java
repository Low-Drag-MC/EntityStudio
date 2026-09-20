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
 * <b>Our attributes, seen by Minecraft.</b> One of our numbers drives one of Minecraft's, for each
 * pairing below, with no declaration needed and nothing to switch on.
 *
 * <h2>How, and why that way</h2>
 *
 * <p>By pushing <b>a single {@link AttributeModifier} with a fixed id</b> onto Minecraft's attribute,
 * worth exactly what our modifiers came to. Three things follow from that, and all three are the
 * reason for it:
 *
 * <ul>
 *   <li><b>Everything else still composes.</b> Armour a player is wearing, a Strength potion, another
 *       mod's buff — they are all modifiers on the same attribute, and ours sits among them by the
 *       same rules. Setting the base value instead would silently be overwritten by the next thing
 *       that recalculated it.</li>
 *   <li><b>Ours is visible and removable.</b> {@code entitystudio:gas} is one entry in
 *       {@code getModifiers()}, so "why is this zombie so fast" has an answer.</li>
 *   <li><b>It is transient.</b> {@link AttributeInstance#addOrUpdateTransientModifier} does not go
 *       into the entity's NBT. ⚠️ That is deliberate: our value is saved on our side, and a second
 *       copy in Minecraft's save would be one that could drift — and the way it would drift is
 *       doubling, every reload, forever.</li>
 * </ul>
 *
 * <p>⚠️⚠️ <b>The push is the delta, not the value.</b> Our base is read <i>from</i> Minecraft when
 * the bridge is installed, so the two agree before anything modifies anything; after that what we
 * contribute is {@code current − base}, which is precisely the part Minecraft does not already know.
 * Pushing the whole value would count Minecraft's own base twice.
 *
 * <p>⚠️⚠️⚠️ <b>Minecraft clamps and we do not.</b> {@code RangedAttribute} stops armour at 30,
 * toughness at 20, knockback resistance at 1 and max health at 1024. A body whose {@code es:armor}
 * is 500 still computes with 500 in its own execution and still shows 30 to Minecraft. That is the
 * right way round: the saturation belongs to "how Minecraft sees this body", not to the formula.
 */
public final class VanillaAttributeBridge {

    /** The one modifier we own on any of Minecraft's attributes. */
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "gas");

    /**
     * One of our attributes driving one of Minecraft's.
     *
     * @param scale ours × scale = Minecraft's. ⚠️ Only {@link AttributeSets#MOVE_SPEED} needs it, and
     *              it needs it badly: ours is blocks per <b>second</b> and Minecraft's is blocks per
     *              <b>tick</b>, so a bridge without it makes everything twenty times too fast — which
     *              reads as "the speed attribute is broken" rather than as a unit mistake.
     */
    public record Link(String ours, Holder<Attribute> theirs, float scale) {
    }

    /**
     * ⚠️ Health is <b>not</b> here. It is not an attribute in Minecraft, it is a value on the entity,
     * and which side owns it was settled the other way in M3b-1: Minecraft owns it and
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
     * Seeds our bases from Minecraft's and starts pushing.
     *
     * <p>⚠️ Idempotent and cheap to retry: the body may not be in a world yet when the component
     * loads, and there is no event for "now you are". The caller asks again until this says yes.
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
     * <b>Health and its ceiling, brought in line with the body.</b> Called every tick on the
     * authority, and once when the bridge is installed.
     *
     * <h2>⚠️⚠️⚠️ Why the vitals are not optional</h2>
     *
     * <p>Everything else on this class is a contribution we make, and these two are not, because for
     * a {@link LivingEntity} they are <b>not ours to disagree about</b>. Minecraft owns the health bar
     * (settled in M3b-1), so {@code es:health} is a view of it — and a view whose ceiling says 20
     * while the body's says 10 is not a view of anything. A pig granted {@code es:vitals} used to
     * start life believing it had 20 of a possible 20; every clamp, every reading and every damage
     * assertion downstream inherited that.
     *
     * <p>⚠️ Per tick rather than on an event, because the events do not cover it: damage has one,
     * and regeneration, food, a golden apple, {@code /heal}, potions and other mods do not. A mirror
     * that is right after a hit and stale after a meal is the worst of the three states — right
     * often enough to be trusted. Two float compares buy "always".
     *
     * <p>⚠️⚠️ The ceiling must exclude <b>the modifier we ourselves pushed</b>, or reading it folds
     * our own contribution back into our base, once per tick, for ever: 20, then 30, then 40.
     *
     * <p>⚠️⚠️⚠️ <b>It must exclude ours and nobody else's</b>, and for one commit it did the opposite:
     * it read {@code getBaseValue()}, which drops <i>everybody's</i> modifiers. A player under
     * Health Boost has a base of 20, a real maximum of 28 and 28 health — so {@code es:max_health}
     * became 20 while {@code es:health} was set from the true 28 and then clamped down to 20 by the
     * vitals pair. An effect with a plain {@code es:health −1} modifier then wrote
     * {@code setHealth(19)} and the player lost <b>nine</b>. Any equipment or mod that raises max
     * health does it.
     *
     * <p>⇒ Take ours off, read what everyone else makes of it, and put ours back. Exact whatever
     * operation the other modifiers use — subtracting our amount from the total would be wrong the
     * moment somebody multiplies. {@code push} below reinstalls it a few lines later anyway; the
     * restore here is so that this method is still correct if it is ever called on its own.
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
     * Pushes the links that {@code attributeId} drives, after that attribute of ours moved.
     *
     * <p>⚠️ Per attribute rather than "push everything": this runs on every single change to every
     * attribute of every bridged body, and all but one of the links have nothing to do with any
     * given one of them.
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
            // ⚠️ Removed rather than pushed as zero: a modifier worth nothing still shows up in the
            // tooltip a player reads, and "+0 Armor" from a mod they cannot see is worse than silence.
            instance.removeModifier(ID);
            return;
        }
        instance.addOrUpdateTransientModifier(
                new AttributeModifier(ID, delta * link.scale(), AttributeModifier.Operation.ADD_VALUE));
    }
}
