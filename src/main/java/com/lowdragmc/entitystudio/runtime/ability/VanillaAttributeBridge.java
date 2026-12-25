package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.movement.JumpHeights;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;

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
 *   <li>Ours is visible and removable: {@code es:gas} is one entry in {@code getModifiers()}.</li>
 *   <li>It is transient ({@link AttributeInstance#addOrUpdateTransientModifier}, not in the entity's NBT), on
 *       purpose: it is what our effects add, and they are not saved either — a copy in Minecraft's save would outlive
 *       the effects that made it.</li>
 * </ul>
 *
 * <p>The push is the delta, not the value: {@code current − base} on our side, on top of whatever Minecraft's base
 * is. Pushing the whole value would count Minecraft's own base twice. Armour and toughness go further
 * ({@link Unit#TOTAL}): our base takes Minecraft's side in, so the two read one number.
 *
 * <p>Minecraft clamps and we do not: {@code RangedAttribute} stops armour at 30, toughness at 20, knockback resistance
 * at 1 and max health at 1024. A body whose {@code es:armor} is 500 computes with 500 in its own execution and shows 30
 * to Minecraft — the saturation belongs to how Minecraft sees the body, not to the formula.
 */
public final class VanillaAttributeBridge {

    /** The one modifier our attributes push onto any of Minecraft's. */
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "gas");

    /**
     * Super armour's own modifier on Minecraft's knockback resistance ({@link #holdFirm}) — apart from {@link #ID}, so it
     * is no part of {@code es:knockback_resistance}'s push, and {@link #withoutOurs} leaves it out of what a plain body's
     * {@code es:knockback_resistance} is read as.
     */
    public static final ResourceLocation SUPER_ARMOR_ID =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "super_armor");

    /** One of our attributes driving one of Minecraft's, read as {@code unit}. */
    public record Link(String ours, Holder<Attribute> theirs, Unit unit) {}

    /** What one of our numbers is to the Minecraft attribute it drives. */
    public enum Unit {
        /** A number in Minecraft's own unit: the difference from our base is added. */
        VALUE,
        /**
         * The body's whole number, in Minecraft's unit ({@link AttributeSets#ARMOR}, {@link AttributeSets#ARMOR_TOUGHNESS}):
         * our base takes in what everybody but us makes Minecraft's — the kind's own, what the body wears, another
         * mod's — on top of what the sets give it ({@link #reconcileTotals}), and what our modifiers add or take is
         * pushed on top of theirs. A formula reading {@code es:armor}, Minecraft's armour step and the tooltip all see
         * the same armour, and an effect taking armour away takes it from what the body wears too. The authority's
         * alone: a copy is sent its base, and Minecraft sends the attribute.
         */
        TOTAL,
        /**
         * A multiplier on Minecraft's ({@link AttributeSets#MOVE_SPEED}): pushed as Minecraft's own "× total", and the
         * whole of it rather than the difference from our base — a body its sets start at 1.2 moves a fifth faster.
         */
        SCALE,
        /**
         * A multiplier on how high Minecraft's jump rises ({@link AttributeSets#JUMP_HEIGHT_SCALE}), pushed as the
         * "× total" on its jump strength that rises that much higher ({@link JumpHeights}, Minecraft's drag of 0.98).
         */
        JUMP_HEIGHT_SCALE
    }

    /** What Minecraft keeps of a falling body's speed each tick ({@code LivingEntity.travel}). */
    private static final float VANILLA_DRAG = 0.98f;

    /**
     * Health is not here: in Minecraft it is a value on the entity, not an attribute — {@link #reconcileVitals} keeps
     * it and {@code es:health} the same number. And the ceiling's base is not pushed as a modifier but merged
     * ({@link #reconcileVitals} too): what the sets start a body at, and a permanent change of ours, has to be its base.
     */
    public static final List<Link> LINKS = List.of(
            new Link(AttributeSets.MAX_HEALTH, Attributes.MAX_HEALTH, Unit.VALUE),
            new Link(AttributeSets.MOVE_SPEED, Attributes.MOVEMENT_SPEED, Unit.SCALE),
            new Link(AttributeSets.JUMP_HEIGHT_SCALE, Attributes.JUMP_STRENGTH, Unit.JUMP_HEIGHT_SCALE),
            new Link(AttributeSets.ATTACK_POWER, Attributes.ATTACK_DAMAGE, Unit.VALUE),
            new Link(AttributeSets.ARMOR, Attributes.ARMOR, Unit.TOTAL),
            new Link(AttributeSets.ARMOR_TOUGHNESS, Attributes.ARMOR_TOUGHNESS, Unit.TOTAL),
            new Link(AttributeSets.KNOCKBACK_RESISTANCE, Attributes.KNOCKBACK_RESISTANCE, Unit.VALUE),
            new Link(AttributeSets.ATTACK_SPEED, Attributes.ATTACK_SPEED, Unit.VALUE));

    private VanillaAttributeBridge() {}

    /**
     * Per body, Minecraft's side of each {@link Unit#TOTAL} link as our base last took it in — NaN before it first has.
     * Merged by its change, as the ceiling's base is ({@link #reconcileVitals}): armour put on or a mod's buff worn off
     * moves our base by that much, and a permanent change of ours stays ours. And what everybody but us has on each
     * linked attribute of the body ({@link Others}).
     */
    public static final class Totals {

        /**
         * Made the first time a body reconciles, not with the component: sizing it reads {@link #LINKS}, which are
         * Minecraft's attributes, and an ability system is built where there are none (a unit test, a menu).
         */
        @Nullable
        private float[] agreed;

        /** Per link, made as {@link #agreed} is. */
        @Nullable
        private Others[] others;

        float[] agreed() {
            if (agreed == null) {
                agreed = new float[LINKS.size()];
                Arrays.fill(agreed, Float.NaN);
            }
            return agreed;
        }

        Others others(int link) {
            if (others == null) {
                others = new Others[LINKS.size()];
            }
            Others kept = others[link];
            if (kept == null) {
                kept = new Others();
                others[link] = kept;
            }
            return kept;
        }

        /** Our bases of {@code ids} were set afresh — the sets', a level's — and hold none of Minecraft's side now. */
        public void forget(Collection<String> ids) {
            forget(ids, false);
        }

        /** @param gone whether the body has lost them, rather than been given new bases */
        void forget(Collection<String> ids, boolean gone) {
            if (agreed == null) {
                return;
            }
            for (int i = 0; i < agreed.length; i++) {
                // a VALUE link's base is not on top of Minecraft's: the one a level set stands
                if ((gone || LINKS.get(i).unit() == Unit.TOTAL)
                        && ids.contains(LINKS.get(i).ours())) {
                    agreed[i] = Float.NaN;
                }
            }
        }
    }

    /**
     * What everybody but us has on one of Minecraft's attributes, as {@code AttributeInstance.calculateValue} works it
     * out: {@code sum × factor}, the sum the base and every "add", the factor every "× base" and "× total". Kept for one
     * body's one attribute and worked out again only when it may have changed, as reading the modifiers copies them all
     * ({@code getModifiers}) and the bridge reads every bridged body every tick.
     *
     * <p>May have changed: the base, the value or one of our own modifiers is not what it was, or the value sits on one
     * of the attribute's bounds, where a change of theirs need not show. Otherwise it is taken as it was — wrongly only
     * for a multiplier of theirs and an "add" of theirs changing in the same tick by exactly what leaves the value where
     * it was.
     */
    static final class Others {
        @Nullable
        private AttributeInstance instance;

        private double base;
        private double value;

        @Nullable
        private AttributeModifier ours;

        @Nullable
        private AttributeModifier firm;

        /**
         * Whether {@link #sum} and {@link #factor} are theirs as they are now. Not while nothing of ours is on an
         * attribute at its floor: theirs comes to the floor or under it, which is all {@link #theirs} needs, and by how
         * much under is worked out when a push needs it.
         */
        private boolean exact;

        private double sum;
        private double factor = 1.0;

        private Others of(AttributeInstance instance) {
            double base = instance.getBaseValue();
            double value = instance.getValue();
            AttributeModifier ours = instance.getModifier(ID);
            AttributeModifier firm = instance.getModifier(SUPER_ARMOR_ID);
            boolean same = instance == this.instance
                    && base == this.base
                    && value == this.value
                    && ours == this.ours
                    && firm == this.firm;
            if (same && !onABound(instance, value)) {
                return this;
            }
            if (same && ours == null && firm == null && value <= floor(instance)) {
                exact = false;
                return this;
            }
            work(instance);
            this.instance = instance;
            this.base = base;
            this.value = value;
            this.ours = ours;
            this.firm = firm;
            return this;
        }

        private void work(AttributeInstance instance) {
            double sum = instance.getBaseValue();
            double scale = 1.0;
            double product = 1.0;
            for (AttributeModifier modifier : instance.getModifiers()) {
                if (ID.equals(modifier.id()) || SUPER_ARMOR_ID.equals(modifier.id())) {
                    continue;
                }
                switch (modifier.operation()) {
                    case ADD_VALUE -> sum += modifier.amount();
                    case ADD_MULTIPLIED_BASE -> scale += modifier.amount();
                    case ADD_MULTIPLIED_TOTAL -> product *= 1.0 + modifier.amount();
                }
            }
            this.sum = sum;
            this.factor = scale * product;
            exact = true;
        }

        /** Held to the attribute's floor and not its ceiling: armour past Minecraft's 30 still counts in ours. */
        private float theirs(AttributeInstance instance) {
            return (float) Math.max(floor(instance), sum * factor);
        }

        private static double floor(AttributeInstance instance) {
            return instance.getAttribute().value() instanceof RangedAttribute ranged
                    ? ranged.getMinValue()
                    : -Double.MAX_VALUE;
        }

        private static boolean onABound(AttributeInstance instance, double value) {
            return instance.getAttribute().value() instanceof RangedAttribute ranged
                    && (value <= ranged.getMinValue() || value >= ranged.getMaxValue());
        }
    }

    /**
     * Starts a body at its sets' health the first time ({@link #startVitals}), brings health and its ceiling in line
     * with it ({@link #reconcileVitals}), takes Minecraft's armour into ours ({@link #reconcileTotals}) and starts
     * pushing.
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
        if (system.isAuthority()) {
            // what lasting effects made of it before it had a system goes: the pushes below are the system's
            PlainBodyEffects.forget(living);
            startVitals(system, living);
            reconcileTotals(system, living);
            if (living instanceof Player player) {
                reconcileHunger(system, player);
            }
        }
        reconcileVitals(system, living);
        for (int i = 0; i < LINKS.size(); i++) {
            Link link = LINKS.get(i);
            AttributeInstance instance = living.getAttribute(link.theirs());
            if (instance == null
                    || !system.attributes().has(link.ours())
                    || (link.unit() == Unit.TOTAL && !system.isAuthority())) {
                continue;
            }
            push(system.attributes(), living, i, system.totals());
        }
        reconcileFirm(system, living);
        return true;
    }

    /**
     * Super armour on Minecraft's knockback resistance as {@code system} holds it now ({@link #holdFirm}) — on the
     * authority, which is where knockback is worked out; Minecraft does not send knockback resistance to clients.
     */
    public static void reconcileFirm(AbilitySystemComponent system, LivingEntity living) {
        if (system.isAuthority()) {
            holdFirm(living, system.hasTag(EsGameplayTags.STATE_SUPER_ARMOR) && living.isAlive());
        }
    }

    /**
     * Super armour ({@code state.super_armor}) on Minecraft's knockback resistance: while {@code firm} a modifier of its
     * own ({@link #SUPER_ARMOR_ID}) takes the total to Minecraft's whole 1, so nothing that counts knockback resistance
     * moves the body — {@code LivingEntity.knockback} (a blow, an arrow's hit, a script's push, any mod's), a Punch
     * bow's extra push, a warden's sonic boom, an iron golem's toss, a hoglin's throw, a mace's smash — none of which
     * has an event to refuse it by. A push that ignores knockback resistance still moves it: an explosion (its own
     * {@code EXPLOSION_KNOCKBACK_RESISTANCE}, left alone), a ravager's roar.
     *
     * <p>Worth what takes the total to 1 over everything else on the attribute, at least 1 — a mod's negative modifier
     * or our own {@code es:knockback_resistance} taken below its base does not leave the body pushable — and worked out
     * again whenever the total has fallen short of 1, so a caller re-asking every tick follows the others — and only
     * then: it only has to be enough, and working it out reads every modifier. Transient, so never in a save. Taken off
     * at once when not {@code firm}.
     */
    public static void holdFirm(LivingEntity living, boolean firm) {
        AttributeInstance resistance = living.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        if (resistance == null) {
            return;
        }
        if (!firm) {
            resistance.removeModifier(SUPER_ARMOR_ID);
            return;
        }
        AttributeModifier held = resistance.getModifier(SUPER_ARMOR_ID);
        if (held != null
                && resistance.getAttribute().value() instanceof RangedAttribute ranged
                && resistance.getValue() >= ranged.getMaxValue()) {
            return;
        }
        double amount = firmAmount(resistance);
        // the same again is left alone: a change marks the attribute changed, and this is asked every tick
        if (held != null && held.amount() == amount && held.operation() == AttributeModifier.Operation.ADD_VALUE) {
            return;
        }
        resistance.addOrUpdateTransientModifier(
                new AttributeModifier(SUPER_ARMOR_ID, amount, AttributeModifier.Operation.ADD_VALUE));
    }

    /**
     * What, added to the rest, takes {@code resistance} to 1: Minecraft works out {@code (sum) × (1 + Σ base ×) ×
     * Π(1 + total ×)} ({@code AttributeInstance.calculateValue}), so {@code 1 / scale − sum}. A modifier multiplying it
     * by nothing leaves nothing that can; 1 then.
     */
    private static double firmAmount(AttributeInstance resistance) {
        double sum = resistance.getBaseValue();
        double scale = 1.0;
        double product = 1.0;
        for (AttributeModifier modifier : resistance.getModifiers()) {
            if (SUPER_ARMOR_ID.equals(modifier.id())) {
                continue;
            }
            switch (modifier.operation()) {
                case ADD_VALUE -> sum += modifier.amount();
                case ADD_MULTIPLIED_BASE -> scale += modifier.amount();
                case ADD_MULTIPLIED_TOTAL -> product *= 1.0 + modifier.amount();
            }
        }
        double factor = scale * product;
        return factor > 1e-6 ? Math.max(1.0, 1.0 / factor - sum) : 1.0;
    }

    /**
     * Takes ours off every attribute it drives, as the ability system stops: what its effects made of the body goes
     * with them. The ceiling's base stays — that is the body's own number now, as a permanent change of ours is.
     */
    public static void withdraw(AbilitySystemComponent system) {
        if (!(system.hostEntity() instanceof LivingEntity living)) {
            return;
        }
        for (Link link : LINKS) {
            AttributeInstance instance = living.getAttribute(link.theirs());
            // a copy's armour is the authority's push, sent with the attribute
            if (instance != null && (link.unit() != Unit.TOTAL || system.isAuthority())) {
                instance.removeModifier(ID);
            }
        }
        if (system.isAuthority()) {
            holdFirm(living, false);
        }
    }

    /** Ours off what {@code ids} drove, as {@code system} stops having them ({@code removeAttributeSet}). */
    public static void released(AbilitySystemComponent system, Collection<String> ids) {
        if (!(system.hostEntity() instanceof LivingEntity living)) {
            return;
        }
        system.totals().forget(ids, true);
        for (Link link : LINKS) {
            AttributeInstance instance = living.getAttribute(link.theirs());
            if (instance != null && ids.contains(link.ours()) && (link.unit() != Unit.TOTAL || system.isAuthority())) {
                instance.removeModifier(ID);
            }
        }
    }

    /**
     * Pushes every link from {@code attributes} onto {@code living} — the lasting effects on a body with no ability
     * system ({@code PlainBodyTarget}), whose bases are Minecraft's side as it stands ({@link #withoutOurs}).
     *
     * @param totals the body's, kept from one call to the next
     */
    public static void pushAll(AttributeContainer attributes, LivingEntity living, Totals totals) {
        for (int i = 0; i < LINKS.size(); i++) {
            if (attributes.has(LINKS.get(i).ours())) {
                push(attributes, living, i, totals);
            }
        }
    }

    /** Ours off every attribute of {@code living} a link drives — {@link #pushAll}'s undoing — and super armour's. */
    public static void withdraw(LivingEntity living) {
        for (Link link : LINKS) {
            AttributeInstance instance = living.getAttribute(link.theirs());
            if (instance != null) {
                instance.removeModifier(ID);
            }
        }
        holdFirm(living, false);
    }

    /**
     * A body starts at its sets' health (doc 52 §4.18.3 item 4, the user's "有属性集就以属性集为准") — once, the first
     * time an ability system that has {@code es:max_health} or {@code es:health} is on it: Minecraft's ceiling and
     * health are set to the sets' starting numbers, the default set's 20 of 20 included, so a vanilla mob given a
     * prefab with an ability system takes the sets' numbers rather than its kind's. With no {@code es:health}, it
     * starts full, as every new Minecraft body does.
     *
     * <p>Unreal's {@code DefaultStartingData}, applied as the component initialises — every time there, as nothing in
     * Unreal outlives a reload. Here Minecraft saves the health, so only the first time
     * ({@code ESAttachments.VITALS_STARTED}): a body loaded from a save keeps the health it was saved with.
     *
     * <p>The sets' ceiling is Minecraft's base: what is on the body already — Health Boost, a leader zombie's ×2 to ×5,
     * another mod's charm — goes on counting on top of it, as a modifier does over a base in Unreal.
     *
     * <p>Started before, the ceiling still follows the sets: loaded again under sets whose {@code es:max_health} has
     * changed (the set edited, another prefab put on), Minecraft's base moves by that change, and the health stays,
     * kept under the new ceiling. By the change rather than to the sets' number, as Minecraft's base also holds what
     * play did to it, which is the body's to keep: a level gained ({@link AbilitySystemComponent#initAttributeSetDefaults}),
     * a permanent change of ours. The number to compare is kept on the body ({@link ESAttachments#VITALS_SETS_MAX_HEALTH});
     * a body started before it was kept takes its sets' number as it is now, and follows from there.
     *
     * <p>Not for a system that keeps the body's numbers ({@link AbilitySystemComponent#keepsBodyNumbers}): its sets start
     * at the body's.
     */
    private static void startVitals(AbilitySystemComponent system, LivingEntity living) {
        var attributes = system.attributes();
        boolean health = attributes.has(AttributeSets.HEALTH);
        boolean max = attributes.has(AttributeSets.MAX_HEALTH);
        if ((!health && !max) || system.keepsBodyNumbers()) {
            return;
        }
        AttributeInstance ceiling = living.getAttribute(Attributes.MAX_HEALTH);
        float sets = system.setsMaxHealthBase();
        if (Boolean.TRUE.equals(living.getExistingDataOrNull(ESAttachments.VITALS_STARTED))) {
            if (!max || Float.isNaN(sets)) {
                return;
            }
            Float was = living.getExistingDataOrNull(ESAttachments.VITALS_SETS_MAX_HEALTH);
            if (ceiling != null && was != null && !Float.isNaN(was) && was != sets) {
                ceiling.setBaseValue(ceiling.getBaseValue() + (sets - was));
                if (living.getHealth() > living.getMaxHealth()) {
                    living.setHealth(living.getMaxHealth());
                }
            }
            living.setData(ESAttachments.VITALS_SETS_MAX_HEALTH, sets);
            return;
        }
        if (ceiling != null && max) {
            ceiling.setBaseValue(attributes.base(AttributeSets.MAX_HEALTH));
        }
        living.setHealth(health ? attributes.base(AttributeSets.HEALTH) : living.getMaxHealth());
        living.setData(ESAttachments.VITALS_STARTED, true);
        if (max && !Float.isNaN(sets)) {
            living.setData(ESAttachments.VITALS_SETS_MAX_HEALTH, sets);
        }
    }

    /**
     * Sets Minecraft's ceiling base to {@code base} outright — for a number that is meant as the base, as a level's is
     * ({@link AbilitySystemComponent#initAttributeSetDefaults}) — and takes the body's answer back, Minecraft's other
     * modifiers on top of it.
     *
     * <p>Not through {@link #reconcileVitals}'s merge: {@code es:max_health}'s base is the ceiling as everybody but us
     * makes it, so the merge moves Minecraft's base by a change of it — right for "100 more", and for "the base is 500"
     * it would take a Health Boost on at the moment as part of the 500.
     */
    public static void setCeilingBase(AbilitySystemComponent system, LivingEntity living, float base) {
        AttributeInstance ceiling = living.getAttribute(Attributes.MAX_HEALTH);
        if (ceiling == null || !system.isAuthority() || !system.attributes().has(AttributeSets.MAX_HEALTH)) {
            return;
        }
        ceiling.setBaseValue(base);
        // nothing to merge: Minecraft's side is the answer
        system.agreeMaxHealthBase(Float.NaN);
        reconcileVitals(system, living);
    }

    /**
     * Health and its ceiling, brought in line with the body. Called every tick on the authority, and once when the
     * bridge is installed.
     *
     * <p>Not optional: Minecraft keeps a {@link LivingEntity}'s health bar and saves it, so {@code es:health} is what
     * that bar says, and a view whose ceiling disagrees with the body's is a view of nothing. Per tick rather than on an
     * event, as only damage has one — regeneration, food, {@code /heal}, potions and other mods do not. A change of
     * ours goes the other way: {@code es:health} through {@code setHealth} at once, however it was written
     * ({@link AbilitySystemComponent#writeBase}, and its base listener), and the ceiling's base here — whatever moved
     * it, an effect, an execution, a level.
     *
     * <p>The ceiling must exclude the modifier we pushed, or our contribution folds back into our base every tick (20,
     * 30, 40…) — and only ours: {@code getBaseValue()} drops everybody's, so a player under Health Boost (base 20, real
     * max 28) would be clamped to 20. So: take ours off, read what everyone else makes of it, and put ours back — exact
     * whatever operation the others use, where subtracting our amount breaks the moment somebody multiplies.
     *
     * <p>Both sides can move between two calls — a permanent change of ours, Health Boost wearing off on theirs —
     * so the base is merged rather than copied either way: from what the two last agreed on, ours moves Minecraft's base
     * by its change, and then Minecraft's answer, with both changes in it, is taken back. Copying theirs would undo every
     * permanent change of ours the next tick; copying ours would undo theirs.
     */
    public static void reconcileVitals(AbilitySystemComponent system, LivingEntity living) {
        var attributes = system.attributes();
        if (attributes.has(AttributeSets.MAX_HEALTH)) {
            AttributeInstance ceiling = living.getAttribute(Attributes.MAX_HEALTH);
            float theirs = ceiling == null ? living.getMaxHealth() : theirs(ceiling);
            float agreed = system.agreedMaxHealthBase();
            float ours = attributes.base(AttributeSets.MAX_HEALTH);
            if (ceiling != null && system.isAuthority() && !Float.isNaN(agreed) && ours != agreed) {
                ceiling.setBaseValue(ceiling.getBaseValue() + (ours - agreed));
                theirs = theirs(ceiling);
            }
            if (ours != theirs) {
                attributes.setBase(AttributeSets.MAX_HEALTH, theirs);
            }
            system.agreeMaxHealthBase(attributes.base(AttributeSets.MAX_HEALTH));
        }
        if (attributes.has(AttributeSets.HEALTH) && attributes.base(AttributeSets.HEALTH) != living.getHealth()) {
            attributes.setBase(AttributeSets.HEALTH, living.getHealth());
        }
    }

    /**
     * A player's food level and saturation, brought into {@code es:food} and {@code es:saturation} — on the authority,
     * every tick, as health is: eating, running, the Hunger effect and other mods move Minecraft's side with no event. A
     * change of ours goes the other way at once, however it was written ({@link AbilitySystemComponent#writeBase}, and
     * its base listener for a write straight into the base), its fraction kept: only a food level that is not its whole
     * points is taken. Food first: it is saturation's ceiling.
     *
     * <p>Minecraft has no ceiling of its own for food, so what ours holds it to ({@code es:max_food}) is written back:
     * eating past it leaves the food at it, as on our side.
     */
    public static void reconcileHunger(AbilitySystemComponent system, Player player) {
        var attributes = system.attributes();
        FoodData food = player.getFoodData();
        if (attributes.has(AttributeSets.FOOD) && notWhole(attributes.base(AttributeSets.FOOD), food.getFoodLevel())) {
            attributes.setBase(AttributeSets.FOOD, food.getFoodLevel());
            if (system.isAuthority() && notWhole(attributes.base(AttributeSets.FOOD), food.getFoodLevel())) {
                system.writeHunger(player, AttributeSets.FOOD);
            }
        }
        if (attributes.has(AttributeSets.SATURATION)
                && attributes.base(AttributeSets.SATURATION) != food.getSaturationLevel()) {
            attributes.setBase(AttributeSets.SATURATION, food.getSaturationLevel());
            if (system.isAuthority() && attributes.base(AttributeSets.SATURATION) != food.getSaturationLevel()) {
                system.writeHunger(player, AttributeSets.SATURATION);
            }
        }
    }

    /** Whether {@code level} is not the whole points of {@code ours}, which a NaN has none of. */
    private static boolean notWhole(float ours, int level) {
        return Float.isNaN(ours) || (int) Math.floor(ours) != level;
    }

    /** Minecraft's ceiling as everybody but us makes it: ours taken off, read, and put back. */
    private static float theirs(AttributeInstance ceiling) {
        AttributeModifier ours = ceiling.getModifier(ID);
        if (ours != null) {
            ceiling.removeModifier(ID);
        }
        float theirs = (float) ceiling.getValue();
        if (ours != null) {
            ceiling.addOrUpdateTransientModifier(ours);
        }
        return theirs;
    }

    /**
     * Pushes the links that {@code attributeId} drives, after that attribute of ours moved — per attribute, as this runs
     * on every change to every attribute of every bridged body.
     */
    public static void onChanged(AbilitySystemComponent system, String attributeId) {
        if (system.hostEntity() instanceof LivingEntity living) {
            onChanged(system.attributes(), living, attributeId, system.isAuthority(), system.totals());
        }
    }

    /**
     * The same for any numbers over a living body — the lasting effects on one with no ability system too.
     *
     * @param authority whether this side keeps the body's numbers: a copy leaves the {@link Unit#TOTAL} links to the
     *                  authority, whose push reaches it with Minecraft's own attribute sync
     * @param totals    the body's, kept from one call to the next
     */
    public static void onChanged(
            AttributeContainer attributes, LivingEntity living, String attributeId, boolean authority, Totals totals) {
        for (int i = 0; i < LINKS.size(); i++) {
            Link link = LINKS.get(i);
            if (link.ours().equals(attributeId) && (authority || link.unit() != Unit.TOTAL)) {
                push(attributes, living, i, totals);
            }
        }
    }

    private static void push(AttributeContainer attributes, LivingEntity living, int index, Totals totals) {
        Link link = LINKS.get(index);
        AttributeInstance instance = living.getAttribute(link.theirs());
        if (instance == null) {
            return;
        }
        float current = attributes.current(link.ours());
        double delta =
                switch (link.unit()) {
                    case VALUE -> current - attributes.base(link.ours());
                    case TOTAL -> totalPush(instance, current, totals.others(index));
                    // × current on top of Minecraft's total, which "× total" with current − 1 is
                    case SCALE -> current - 1f;
                    case JUMP_HEIGHT_SCALE -> jumpDelta(living, instance, current);
                };
        AttributeModifier pushed = instance.getModifier(ID);
        if (delta == 0.0) {
            // removed rather than pushed as zero: a modifier worth nothing still shows in the tooltip ("+0 Armor")
            if (pushed != null) {
                instance.removeModifier(ID);
            }
            return;
        }
        AttributeModifier.Operation operation = link.unit() == Unit.VALUE || link.unit() == Unit.TOTAL
                ? AttributeModifier.Operation.ADD_VALUE
                : AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
        // the same again is left alone: a push marks the attribute changed, and the armour is reconciled every tick
        if (pushed != null && pushed.amount() == delta && pushed.operation() == operation) {
            return;
        }
        instance.addOrUpdateTransientModifier(new AttributeModifier(ID, delta, operation));
    }

    /**
     * Ours on a {@link Unit#TOTAL} link: what, added to everybody else's, makes Minecraft's number ours — our number is
     * the whole of it, theirs included. Not the difference alone: {@code calculateValue} multiplies every "add" by every
     * multiplier on the attribute, so under another mod's ×1.5 over 10 worn (15), our +4 pushed as 4 would make it 21
     * rather than 19. So {@code current / factor − sum}; nothing while ours is what they make it.
     *
     * <p>When their multipliers come to nothing (another mod's ×0), no "add" moves Minecraft's number off 0: nothing is
     * pushed, and our number and Minecraft's disagree for as long as that lasts.
     */
    private static double totalPush(AttributeInstance instance, float current, Others others) {
        others.of(instance);
        if (current == others.theirs(instance)) {
            return 0.0;
        }
        if (!others.exact) {
            others.work(instance);
        }
        return Math.abs(others.factor) > 1e-6 ? current / others.factor - others.sum : 0.0;
    }

    /**
     * Takes Minecraft's side of every {@link Unit#TOTAL} link into our base — by what it has moved since it was last
     * taken in, the whole of it the first time — and pushes ours again. Every tick on the authority: what the body
     * wears changes with no event of ours.
     *
     * <p>Pushed again even when our number did not move, as nobody is told then: a body an effect holds at 0 armour that
     * puts armour on stays at 0, and the push has to take the new armour back off Minecraft's side.
     *
     * <p>For a system that keeps the body's numbers ({@link AbilitySystemComponent#keepsBodyNumbers}) the
     * {@link Unit#VALUE} links too, where the first time — for one that loaded with no body — takes the place of the
     * sets' number: a zombie strikes for its 3, not for the 3 on top of ours. Those are agreed on within our attribute's
     * bounds, as our base is held to them: what is worn past a knockback resistance of 1 and taken off again took
     * nothing of ours with it.
     */
    public static void reconcileTotals(AbilitySystemComponent system, LivingEntity living) {
        AttributeContainer attributes = system.attributes();
        Totals totals = system.totals();
        float[] agreed = totals.agreed();
        for (int i = 0; i < LINKS.size(); i++) {
            Link link = LINKS.get(i);
            boolean total = link.unit() == Unit.TOTAL;
            boolean kept = system.keepsBodyNumbers() && keeps(link);
            if ((!total && !kept) || !attributes.has(link.ours())) {
                continue;
            }
            AttributeInstance instance = living.getAttribute(link.theirs());
            if (instance == null) {
                continue;
            }
            float theirs = totals.others(i).of(instance).theirs(instance);
            if (kept) {
                theirs = attributes.def(link.ours()).clamp(theirs);
            }
            float was = agreed[i];
            if (theirs == was) {
                continue;
            }
            agreed[i] = theirs;
            boolean first = Float.isNaN(was);
            float ours = first && kept ? 0f : attributes.base(link.ours());
            attributes.setBase(link.ours(), ours + (first ? theirs : theirs - was));
            push(attributes, living, i, totals);
        }
    }

    /**
     * The body's health, its ceiling and its {@link Unit#VALUE} numbers as the bases of a system that keeps them
     * ({@link AbilitySystemComponent#keepsBodyNumbers}), before its sets' effects work on them: 10% more attack is 10%
     * of the body's. Nothing is pushed, as the system may not be the body's ({@link #install} is what makes it so); nor
     * is the ceiling agreed on, or an effect of its sets raising it for good would raise it again with every load.
     */
    static void seedBodyNumbers(AbilitySystemComponent system, LivingEntity living) {
        AttributeContainer attributes = system.attributes();
        AttributeInstance ceiling = living.getAttribute(Attributes.MAX_HEALTH);
        if (ceiling != null && attributes.has(AttributeSets.MAX_HEALTH)) {
            attributes.setBase(AttributeSets.MAX_HEALTH, theirs(ceiling));
        }
        if (attributes.has(AttributeSets.HEALTH)) {
            attributes.setBase(AttributeSets.HEALTH, living.getHealth());
        }
        float[] agreed = system.totals().agreed();
        for (int i = 0; i < LINKS.size(); i++) {
            Link link = LINKS.get(i);
            AttributeInstance instance =
                    keeps(link) && attributes.has(link.ours()) ? living.getAttribute(link.theirs()) : null;
            if (instance != null) {
                float theirs = system.totals().others(i).of(instance).theirs(instance);
                agreed[i] = attributes.def(link.ours()).clamp(theirs);
                attributes.setBase(link.ours(), agreed[i]);
            }
        }
    }

    /** Whether a system that keeps the body's numbers keeps this link's; the ceiling is {@link #reconcileVitals}'s. */
    private static boolean keeps(Link link) {
        return link.unit() == Unit.VALUE && !AttributeSets.MAX_HEALTH.equals(link.ours());
    }

    /**
     * What everybody but us makes the attribute {@code ours} drives on {@code living} — the kind's own base, what the
     * body wears, a potion, another mod — worked out as {@code AttributeInstance.calculateValue} works it out with our
     * modifiers left out ({@link #ID}, and super armour's {@link #SUPER_ARMOR_ID}), rather than by taking ours off and
     * putting it back, which marks the attribute changed twice every call. Held to the attribute's floor and not its
     * ceiling: armour past Minecraft's 30 still counts in our number (see the class).
     *
     * @param ours   one of {@link #LINKS}' attributes
     * @param totals the body's, kept from one call to the next
     * @return 0 when the body has no such attribute
     */
    public static float withoutOurs(LivingEntity living, String ours, Totals totals) {
        for (int i = 0; i < LINKS.size(); i++) {
            Link link = LINKS.get(i);
            if (link.ours().equals(ours)) {
                AttributeInstance instance = living.getAttribute(link.theirs());
                return instance == null ? 0f : totals.others(i).of(instance).theirs(instance);
            }
        }
        throw new IllegalArgumentException(ours + " drives none of Minecraft's attributes");
    }

    /**
     * What ours is on Minecraft's jump strength for a height of {@code heightScale}: against the strength everybody but
     * us makes it, so a change of theirs is not scaled twice, with Jump Boost on top unscaled, as Minecraft adds it
     * ({@code LivingEntity.getJumpPower}).
     */
    private static float jumpDelta(LivingEntity living, AttributeInstance strength, float heightScale) {
        AttributeModifier ours = strength.getModifier(ID);
        double theirs = strength.getValue();
        if (ours != null && 1.0 + ours.amount() > 1e-6) {
            theirs /= 1.0 + ours.amount();
        }
        return JumpHeights.speedScaleFor(
                        Math.max(0f, heightScale),
                        (float) theirs,
                        living.getJumpBoostPower(),
                        (float) living.getGravity(),
                        VANILLA_DRAG)
                - 1f;
    }

    /**
     * Ours on Minecraft's jump strength again, when what it was worked out from has moved since — a Jump Boost put on
     * or worn off, gravity, another mod's strength. Every tick on the authority; touches the attribute only on a change.
     */
    public static void reconcileJump(AbilitySystemComponent system, LivingEntity living) {
        reconcileJump(system.attributes(), living, system.totals());
    }

    /** The same for any numbers over a living body. */
    public static void reconcileJump(AttributeContainer attributes, LivingEntity living, Totals totals) {
        if (!attributes.has(AttributeSets.JUMP_HEIGHT_SCALE)) {
            return;
        }
        AttributeInstance strength = living.getAttribute(Attributes.JUMP_STRENGTH);
        if (strength == null) {
            return;
        }
        float want = jumpDelta(living, strength, attributes.current(AttributeSets.JUMP_HEIGHT_SCALE));
        AttributeModifier ours = strength.getModifier(ID);
        float has = ours == null ? 0f : (float) ours.amount();
        if (Math.abs(want - has) > 1e-6f) {
            onChanged(attributes, living, AttributeSets.JUMP_HEIGHT_SCALE, true, totals);
        }
    }

    /** What has to happen on Minecraft's events rather than on a tick. */
    @EventBusSubscriber(modid = EntityStudio.MODID)
    public static final class Events {

        private Events() {}

        /**
         * A player respawned after a death keeps the mark that it started: Minecraft gives it the old one's attribute
         * bases and a full bar ({@code ServerPlayer.restoreFrom}), and starting it again at its sets' numbers would undo
         * every permanent change of ours. The way back from the End copies everything already.
         */
        @SubscribeEvent
        public static void onClone(PlayerEvent.Clone event) {
            if (event.isWasDeath()
                    && Boolean.TRUE.equals(event.getOriginal().getExistingDataOrNull(ESAttachments.VITALS_STARTED))) {
                event.getEntity().setData(ESAttachments.VITALS_STARTED, true);
                Float sets = event.getOriginal().getExistingDataOrNull(ESAttachments.VITALS_SETS_MAX_HEALTH);
                if (sets != null && !Float.isNaN(sets)) {
                    event.getEntity().setData(ESAttachments.VITALS_SETS_MAX_HEALTH, sets);
                }
            }
        }
    }
}
