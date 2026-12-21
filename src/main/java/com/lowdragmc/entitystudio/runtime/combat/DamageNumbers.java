package com.lowdragmc.entitystudio.runtime.combat;

import com.google.common.collect.MapMaker;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Where damage numbers come from (doc 87 §22): the server hears every damage, heal, block and refusal in one place and
 * sends each to the players whose {@link DamageNumbersComponent} wants it, by that component's settings — so a player
 * without one is sent nothing, and the server does no work at all while nobody has one.
 *
 * <ul>
 *   <li>damage to a living body: what the blow dealt after Minecraft's armour and everything else, its absorption
 *       hearts' share as well — the whole of it, past the health the body had left; to a body that is not alive, what
 *       an effect's hit took ({@link DamageEvents#publishDamaged}). Not a removal's: {@code /kill} deals the largest
 *       number there is;
 *   <li>a critical hit or heal: Minecraft's own (a player's jumping blow), or one whose effect carries one of the
 *       viewer's Crit Tags — {@code effect.critical} unless they say otherwise;
 *   <li>a heal: the health it won back, not what was offered past full;
 *   <li>a block, on a living body: a raised shield, or a blow a body holding {@code state.guard.blocking} refused or
 *       took nothing of — {@code state.guard.parry_window} a parry, a shield's too;
 *   <li>immunity, on a living body: a blow refused a body holding {@code state.invulnerable}.
 * </ul>
 *
 * <p>A body that is not alive says no words: Minecraft tells nothing of a blow it refuses, and an effect's hit on one
 * that came to nothing is not told either.
 *
 * <p>Words only for a blow somebody dealt, and once in half a second for each who deals them: a body standing in lava
 * that cannot burn says nothing, and one held invulnerable says it to an attacker once however fast they strike it.
 * Nothing that would be written as 0.
 *
 * <p>Each is sent with the class names its look goes by: its kind ({@link DamageKinds}) for a hit, {@code crit},
 * {@code heal}, {@code blocked}, {@code parried}, {@code immune}, {@code words} for words of any kind, and whose it is
 * to the player shown it — {@code dealt}, {@code taken} on their own body, {@code other}.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
@ScriptClass(category = "es_combat")
public final class DamageNumbers {

    public static final String BLOCKED_TEXT = "es.damage_numbers.blocked";
    public static final String PARRIED_TEXT = "es.damage_numbers.parried";
    public static final String IMMUNE_TEXT = "es.damage_numbers.immune";

    public static final String CRIT = "crit";

    /** Every pop of words rather than a number has it: a font for letters, the digits' having none. */
    public static final String WORDS = "words";

    public static final String HEAL = "heal";
    public static final String BLOCKED = "blocked";
    public static final String PARRIED = "parried";
    public static final String IMMUNE = "immune";
    public static final String DEALT = "dealt";
    public static final String TAKEN = "taken";
    public static final String OTHER = "other";

    /** Where on a body a number with no hit to place it pops: a little above the middle, its chest. */
    static final float CHEST = 0.75f;

    /** Ticks the same words for the same attacker on a body wait before they show again. */
    public static final int WORDS_EVERY = 10;

    /** Past this a number is no blow's but a removal's — {@code /kill} deals the largest float — and is not shown. */
    static final float TOO_BIG = 1.0E9f;

    /** The components showing numbers on this server, while they run. */
    private static final List<DamageNumbersComponent> VIEWERS = new ArrayList<>();

    /** Bodies a player's critical blow is about to land on this tick, and whose. */
    private static final Map<Entity, Entity> CRITS = new IdentityHashMap<>();

    /**
     * Bodies a player's critical blow is landing on, and the damage it lands as: told from the blow it is once Minecraft
     * starts hurting the body, so a later blow the same tick, after this one was refused, is not taken for it.
     */
    private static final Map<Entity, DamageSource> CRITS_LANDING = new IdentityHashMap<>();

    /** When each attacker last made each body say each of the words, by game time. */
    private static final Map<Entity, Map<Integer, long[]>> SAID =
            new MapMaker().weakKeys().makeMap();

    private enum What {
        HIT,
        HEAL,
        BLOCKED,
        PARRIED,
        IMMUNE,
        NUMBER,
        TEXT
    }

    /**
     * A number or words on a body: its id, where it pops, the number (NaN for words), the words (empty for a number: a
     * translation key or the words themselves), and the class names its look goes by, split by spaces.
     */
    public record Pop(int body, double x, double y, double z, float amount, String text, String classes) {

        /** At {@code at}, or the body's chest; words are given {@link #WORDS}. */
        static Pop on(Entity body, @Nullable Vec3 at, float amount, String text, String classes) {
            Vec3 where = at != null ? at : body.position().add(0, body.getBbHeight() * CHEST, 0);
            String named = classes == null ? "" : classes;
            if (!text.isEmpty()) {
                named = join(WORDS, named);
            }
            return new Pop(body.getId(), where.x, where.y, where.z, amount, text, named);
        }

        public boolean isNumber() {
            return text.isEmpty();
        }

        /** Whether its classes include {@code name}. */
        public boolean has(String name) {
            for (String each : classes.split(" ")) {
                if (each.equals(name)) {
                    return true;
                }
            }
            return false;
        }
    }

    private DamageNumbers() {}

    static void watch(DamageNumbersComponent viewer) {
        if (!VIEWERS.contains(viewer)) {
            VIEWERS.add(viewer);
        }
    }

    static void unwatch(DamageNumbersComponent viewer) {
        VIEWERS.remove(viewer);
    }

    // ---- hearing it ----

    /** Every hit on a living body, the last to hear: what got through, the absorption hearts' share included. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamaged(LivingDamageEvent.Post event) {
        LivingEntity body = event.getEntity();
        if (VIEWERS.isEmpty() || body.level().isClientSide()) {
            return;
        }
        DamageSource source = event.getSource();
        float lost = event.getNewDamage() + event.getReduction(DamageContainer.Reduction.ABSORPTION);
        if (lost > 0f) {
            damaged(body, source, lost, null, true);
        } else if (source.getEntity() != null) {
            // nothing got through: a guard that took it all
            guarded(body, source.getEntity());
        }
    }

    /** An effect's hit on a body that is not alive, from {@link DamageEvents#publishDamaged}. */
    static void damagedUnliving(DamageEvents.Info info) {
        if (!VIEWERS.isEmpty()
                && !(info.victim() instanceof LivingEntity)
                && !info.victim().level().isClientSide()) {
            damaged(info.victim(), info.source(), info.amount(), info.hit(), false);
        }
    }

    /** What a hit is — where it landed, its kind — is worked out once somebody is shown it, not for every hit. */
    private static void damaged(
            Entity body, DamageSource source, float amount, @Nullable HitResult hit, boolean lookUpHit) {
        Entity attacker = source.getEntity();
        boolean crit = CRITS_LANDING.get(body) == source;
        if (crit) {
            CRITS_LANDING.remove(body);
        }
        if (!(amount < TOO_BIG) || !anyoneShown(body, attacker, What.HIT)) {
            return;
        }
        HitResult landed = lookUpHit ? EsDamage.hitOf(source, body) : hit;
        EffectSpec spec = source instanceof EsDamageSource ours ? ours.spec() : null;
        tell(
                body,
                attacker,
                landed == null ? null : landed.impactPoint(),
                What.HIT,
                amount,
                DamageKinds.of(source, body),
                crit,
                spec);
    }

    /** A player's blow that will land critically, on the body it lands on — heard before it does. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCriticalHit(CriticalHitEvent event) {
        if (!event.isCriticalHit() || event.getEntity().level().isClientSide() || VIEWERS.isEmpty()) {
            return;
        }
        Entity target = event.getTarget();
        CRITS.put(target instanceof PartEntity<?> part ? part.getParent() : target, event.getEntity());
    }

    /** The health won back, after every change to the heal, not what was offered past full. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHeal(LivingHealEvent event) {
        LivingEntity body = event.getEntity();
        if (VIEWERS.isEmpty() || body.level().isClientSide() || body.isDeadOrDying()) {
            return;
        }
        float won = Math.min(event.getAmount(), body.getMaxHealth() - body.getHealth());
        if (won > 0f) {
            // whose effect the heal under way is, when it is an effect's: its instigator heals, its tags say whether it
            // was a critical one
            EffectSpec spec = HealsUnderWay.of(body);
            Entity healer = spec == null ? null : spec.context().instigator(body.level());
            tell(body, healer, null, What.HEAL, won, "", false, spec);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onShieldBlock(LivingShieldBlockEvent event) {
        LivingEntity body = event.getEntity();
        Entity attacker = event.getDamageSource().getEntity();
        if (event.getBlocked()
                && attacker != null
                && !VIEWERS.isEmpty()
                && !body.level().isClientSide()) {
            // the word the guard's tags choose, as for a blow that got nothing through: Minecraft goes on to hurt the
            // body for nothing after a shield takes it all, and that is heard too — the same word, said once
            words(
                    body,
                    attacker,
                    BodyTags.has(body, EsGameplayTags.STATE_GUARD_PARRY_WINDOW) ? What.PARRIED : What.BLOCKED);
        }
    }

    /**
     * Every blow as Minecraft starts hurting a body: a critical one told from the next; one refused, by the body's
     * invulnerability or a guard's script cancelling it, says so.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onIncoming(LivingIncomingDamageEvent event) {
        LivingEntity body = event.getEntity();
        Entity attacker = event.getSource().getEntity();
        if (attacker == null || VIEWERS.isEmpty() || body.level().isClientSide()) {
            return;
        }
        if (CRITS.get(body) == attacker) {
            CRITS.remove(body);
            CRITS_LANDING.put(body, event.getSource());
        }
        if (!event.isCanceled()) {
            return;
        }
        if (BodyTags.has(body, EsGameplayTags.STATE_INVULNERABLE)) {
            words(body, attacker, What.IMMUNE);
        } else {
            guarded(body, attacker);
        }
    }

    private static void guarded(Entity body, Entity attacker) {
        if (BodyTags.has(body, EsGameplayTags.STATE_GUARD_PARRY_WINDOW)) {
            words(body, attacker, What.PARRIED);
        } else if (BodyTags.has(body, EsGameplayTags.STATE_GUARD_BLOCKING)) {
            words(body, attacker, What.BLOCKED);
        }
    }

    /**
     * The words, unless this attacker made this body say them within {@link #WORDS_EVERY} ticks and somebody was shown
     * them: another's blows do not hush them, nor do ones nobody saw.
     */
    private static void words(Entity body, Entity attacker, What what) {
        long now = body.level().getGameTime();
        Map<Integer, long[]> byAttacker = SAID.get(body);
        long[] said = byAttacker == null ? null : byAttacker.get(attacker.getId());
        long last = said == null ? 0 : said[what.ordinal()];
        if (last != 0 && now - last < WORDS_EVERY && now >= last) {
            return;
        }
        if (tell(body, attacker, null, what, Float.NaN, "", false, null)) {
            if (byAttacker == null) {
                // only for a body somebody was shown words on
                byAttacker = new HashMap<>();
                SAID.put(body, byAttacker);
            }
            if (said == null) {
                if (byAttacker.size() >= 16) {
                    byAttacker.values().removeIf(each -> stale(each, now));
                }
                said = new long[What.values().length];
                byAttacker.put(attacker.getId(), said);
            }
            said[what.ordinal()] = now;
        }
    }

    private static boolean stale(long[] said, long now) {
        for (long each : said) {
            if (each != 0 && now - each < WORDS_EVERY && now >= each) {
                return false;
            }
        }
        return true;
    }

    @SubscribeEvent
    public static void onServerTickEnd(ServerTickEvent.Post event) {
        CRITS.clear();
        CRITS_LANDING.clear();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        VIEWERS.clear();
        CRITS.clear();
        CRITS_LANDING.clear();
        SAID.clear();
    }

    // ---- telling ----

    /** Whether any player would be shown {@code what} on {@code body} by {@code instigator}. */
    private static boolean anyoneShown(Entity body, @Nullable Entity instigator, What what) {
        for (int i = 0; i < VIEWERS.size(); i++) {
            DamageNumbersComponent viewer = VIEWERS.get(i);
            Entity host = viewer.hostEntity();
            if (host != null && viewer.isActive() && shows(viewer, what) && viewer.wants(host, body, instigator)) {
                return true;
            }
        }
        return false;
    }

    private static boolean tell(
            Entity body,
            @Nullable Entity instigator,
            @Nullable Vec3 at,
            What what,
            float amount,
            String kind,
            boolean crit,
            @Nullable EffectSpec spec) {
        return tell(body, instigator, at, what, amount, kind, crit, spec, "", "");
    }

    /** Sends it to every player whose settings show it; whether anybody was. */
    private static boolean tell(
            Entity body,
            @Nullable Entity instigator,
            @Nullable Vec3 at,
            What what,
            float amount,
            String kind,
            boolean crit,
            @Nullable EffectSpec spec,
            String text,
            String classes) {
        boolean told = false;
        // a player with two of the component is shown it once, by the one put on last
        Entity toldFirst = null;
        List<Entity> toldMore = null;
        // the spec's tags, asked by each viewer's Crit Tags: made once, and only when somebody asks
        GameplayTagContainer specTags = null;
        // by index: a viewer told may switch itself off in a script hearing it, and none is added while this runs
        for (int i = VIEWERS.size() - 1; i >= 0; i--) {
            if (i >= VIEWERS.size()) {
                continue;
            }
            DamageNumbersComponent viewer = VIEWERS.get(i);
            Entity host = viewer.hostEntity();
            if (host == null || !viewer.isActive() || !shows(viewer, what) || !viewer.wants(host, body, instigator)) {
                continue;
            }
            // what would be written as nothing: a saturation heal of a hundredth
            if (Float.isFinite(amount) && writesNothing(amount, viewer.decimals())) {
                continue;
            }
            String words =
                    switch (what) {
                        case BLOCKED -> viewer.blockedText();
                        case PARRIED -> viewer.parriedText();
                        case IMMUNE -> viewer.immuneText();
                        case TEXT -> text;
                        default -> "";
                    };
            if (words.isEmpty() && (what == What.BLOCKED || what == What.PARRIED || what == What.IMMUNE)) {
                continue;
            }
            if (host == toldFirst || toldMore != null && toldMore.contains(host)) {
                continue;
            }
            if (toldFirst == null) {
                toldFirst = host;
            } else {
                if (toldMore == null) {
                    toldMore = new ArrayList<>(2);
                }
                toldMore.add(host);
            }
            String side = body == host ? TAKEN : instigator == host ? DEALT : OTHER;
            boolean critical = crit;
            if (!critical && spec != null) {
                if (specTags == null) {
                    specTags = spec.allAssetTags();
                }
                critical = specTags.hasAny(viewer.critTags());
            }
            String crits = critical ? CRIT : "";
            String named =
                    switch (what) {
                        case HIT -> join(kind, crits, side);
                        case HEAL -> join(HEAL, crits, side);
                        case BLOCKED -> join(BLOCKED, side);
                        case PARRIED -> join(PARRIED, side);
                        case IMMUNE -> join(IMMUNE, side);
                        case NUMBER, TEXT -> join(classes, side);
                    };
            viewer.show(Pop.on(body, at, amount, words, named));
            told = true;
        }
        return told;
    }

    /** Whether {@code amount} written to {@code decimals} places is 0. */
    static boolean writesNothing(float amount, int decimals) {
        int places = Math.max(0, Math.min(2, decimals));
        double scale = places == 2 ? 100 : places == 1 ? 10 : 1;
        return Math.round(Math.abs((double) amount) * scale) == 0;
    }

    private static boolean shows(DamageNumbersComponent viewer, What what) {
        return switch (what) {
            case HEAL -> viewer.showHeals();
            case BLOCKED, PARRIED -> viewer.showBlocked();
            case IMMUNE -> viewer.showImmune();
            default -> true;
        };
    }

    private static String join(String... names) {
        StringBuilder joined = new StringBuilder();
        for (String name : names) {
            if (name != null && !name.isBlank()) {
                if (!joined.isEmpty()) {
                    joined.append(' ');
                }
                joined.append(name.trim());
            }
        }
        return joined.toString();
    }

    // ---- for scripts ----

    /**
     * Shows a number on a body to every player who would be shown a hit on it by the instigator — each by their own
     * Damage Numbers' settings: on the server only.
     *
     * @param body       the body it pops on, where its chest is
     * @param instigator who it is from, deciding who sees it as theirs; none for nobody
     * @param amount     the number
     * @param classes    the style's class names it is drawn with, split by spaces — a kind such as {@code fire}, and
     *                   {@code crit}, {@code heal}; none for a plain number
     */
    @ScriptCallable(keywords = {"damage numbers", "floating text", "popup"})
    public static void showDamageNumber(
            @Nullable Entity body, @Nullable Entity instigator, float amount, String classes) {
        if (body != null && Math.abs(amount) < TOO_BIG && !body.level().isClientSide()) {
            tell(body, instigator, null, What.NUMBER, amount, "", false, null, "", classes);
        }
    }

    /**
     * Shows words on a body — "Weak Point", "Resisted" — to every player who would be shown a hit on it by the
     * instigator, each by their own Damage Numbers' settings: on the server only.
     *
     * @param body       the body they pop on, where its chest is
     * @param instigator who they are from, deciding who sees them as theirs; none for nobody
     * @param text       a translation key, or the words themselves
     * @param classes    the style's class names they are drawn with, split by spaces
     */
    @ScriptCallable(keywords = {"damage numbers", "floating text", "popup"})
    public static void showDamageText(@Nullable Entity body, @Nullable Entity instigator, String text, String classes) {
        if (body != null && text != null && !text.isEmpty() && !body.level().isClientSide()) {
            tell(body, instigator, null, What.TEXT, Float.NaN, "", false, null, text, classes);
        }
    }

    // ---- writing a number ----

    /**
     * {@code amount} written with up to {@code decimals} places after the point, none for a whole number, and a +
     * before a heal's: 12, 4.5, +3.
     */
    public static String format(float amount, int decimals, boolean heal) {
        if (!Float.isFinite(amount)) {
            return "";
        }
        int places = Math.max(0, Math.min(2, decimals));
        long scale = places == 2 ? 100 : places == 1 ? 10 : 1;
        long units = Math.round(Math.abs((double) amount) * scale);
        long whole = units / scale;
        long part = units % scale;
        StringBuilder written = new StringBuilder();
        if (heal) {
            written.append('+');
        } else if (amount < 0f && units > 0) {
            written.append('-');
        }
        written.append(whole);
        if (part != 0) {
            String digits = String.format(Locale.ROOT, places == 2 ? "%02d" : "%d", part);
            while (digits.endsWith("0")) {
                digits = digits.substring(0, digits.length() - 1);
            }
            written.append('.').append(digits);
        }
        return written.toString();
    }
}
