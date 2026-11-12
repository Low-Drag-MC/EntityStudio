package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import net.minecraft.core.Holder;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A {@link DamageSource} that knows where it came from</b> — which hit, which effect, which blast
 * (doc 41 §8.1). Unreal's {@code FDamageEvent} family carried on the one object Minecraft passes
 * through its whole damage sequence: a point damage's {@code HitInfo} and {@code ShotDirection}
 * ({@code FPointDamageEvent}), a radial one's origin, parameters and component hits
 * ({@code FRadialDamageEvent}, {@code DamageEvents.h:13–156}).
 *
 * <h2>Why a subclass</h2>
 *
 * <p>Minecraft hands the <b>same reference</b> to every step of {@code hurt()} — the damage container,
 * every NeoForge event, the combat tracker, {@code getLastDamageSource()} — and never compares two
 * sources by identity or equality. So a listener anywhere reads this with an {@code instanceof},
 * nesting is right by construction, and nothing global is opened and closed around a call. The
 * {@code HitContext} this replaces was that global: a per-thread "the damage happening now", which
 * every path had to remember to open, and which took any {@code generic()} damage in the level for
 * ours — that source is one shared instance per level.
 *
 * <p>⚠️ <b>Server only.</b> A client rebuilds a plain {@code DamageSource} from
 * {@code ClientboundDamageEventPacket}; what a client may know about a blow it hears through the hit
 * events.
 *
 * <p>Made by {@link EsDamage} and by the ability system's damage; read with {@link EsDamage#hitOf},
 * {@link EsDamage#origin} and friends, which also answer for a vanilla source.
 */
public class EsDamageSource extends DamageSource {

    /** Which of our doors the damage came through. */
    public enum Origin {
        /** Not ours: Minecraft's own, another mod's, a fall, a creeper. */
        VANILLA,
        /** A gameplay effect's damage, instant or a periodic bite. */
        EFFECT,
        /** One of {@link EsDamage}'s apply calls — the Apply Damage nodes, or Java. */
        SCRIPT
    }

    private final Origin origin;

    @Nullable
    private final HitResult hit;

    @Nullable
    private final Vec3 shotDirection;

    @Nullable
    private final AttackInfo attack;

    @Nullable
    private final EffectSpec spec;

    @Nullable
    private final RadialDamage radial;

    private final boolean computed;
    private final boolean shoveSaid;
    private final boolean hitsAllies;
    /** What got through the last time this was dealt — {@link EsDamage#deal} reads it back. */
    private float dealt;

    private EsDamageSource(Builder builder) {
        super(builder.type, builder.causer, builder.instigator, builder.position);
        this.origin = builder.origin;
        this.hit = builder.hit;
        this.shotDirection = builder.shotDirection;
        this.attack = builder.attack;
        this.spec = builder.spec;
        this.radial = builder.radial;
        this.computed = builder.computed;
        this.shoveSaid = builder.shoveSaid;
        this.hitsAllies = builder.hitsAllies;
    }

    /**
     * ⚠️ Reads as {@code minecraft:no_knockback} once an effect has said what this hit's shove is
     * ({@link #shoveSaid()}) — Minecraft's own way of leaving a hurt unshoved ({@code LivingEntity.hurt}).
     */
    @Override
    public boolean is(TagKey<DamageType> tag) {
        return shoveSaid && DamageTypeTags.NO_KNOCKBACK.equals(tag) || super.is(tag);
    }

    public static Builder builder(Holder<DamageType> type) {
        return new Builder(type);
    }

    public Origin origin() {
        return origin;
    }

    /** Where it landed — Unreal's {@code FPointDamageEvent::HitInfo}; null for damage that was not aimed. */
    @Nullable
    public HitResult hit() {
        return hit;
    }

    /** Which way the blow travelled — Unreal's {@code ShotDirection}; null when nobody said. */
    @Nullable
    public Vec3 shotDirection() {
        return shotDirection;
    }

    /** Which attack of ours it was — the window's Name, its actions — when one was behind it. */
    @Nullable
    public AttackInfo attack() {
        return attack;
    }

    /** The effect that dealt it, for an {@link Origin#EFFECT} damage. */
    @Nullable
    public EffectSpec spec() {
        return spec;
    }

    /** The blast, for a radial damage. */
    @Nullable
    public RadialDamage radial() {
        return radial;
    }

    /**
     * <b>Whether the number is already the answer</b>, worked out by an effect formula that has read
     * the victim's own armour — so Minecraft's mitigations must stand aside for it or they come off
     * twice (nine against three armour arrived as 5.856 instead of 6).
     */
    public boolean computed() {
        return computed;
    }

    /**
     * <b>Whether an effect already said what this hit's shove is</b> ({@code AttributeSets.KNOCKBACK}) and
     * pushed the body itself — so Minecraft's own {@code 0.4} does not also happen, and zero is zero. On the
     * source, as {@link #computed()} is, because a body with no ability system has nowhere else to keep it.
     */
    public boolean shoveSaid() {
        return shoveSaid;
    }

    /**
     * <b>Whether this blow was meant to hurt allies too</b> — a damage node's Hit Allies: it gets through to somebody on
     * the instigator's own team even while the team keeps friendly fire off ({@code TeamDamageGate}).
     */
    public boolean hitsAllies() {
        return hitsAllies;
    }

    public float dealt() {
        return dealt;
    }

    void resetDealt() {
        dealt = 0f;
    }

    /** Called when Minecraft has finished with it: what reached the health bar. */
    public void recordDealt(float amount) {
        dealt = amount;
    }

    @Override
    public String toString() {
        return "EsDamageSource[" + getMsgId() + " " + origin
                + (hit == null ? "" : " at " + (hit.partName().isEmpty() ? "body" : hit.partName()))
                + (attack == null ? "" : " by " + attack.name())
                + (radial == null ? "" : " radial") + (computed ? " computed" : "") + "]";
    }

    /** Everything a source can say, set once. */
    public static final class Builder {
        private final Holder<DamageType> type;

        @Nullable
        private Entity instigator;

        @Nullable
        private Entity causer;

        private boolean causerSet;

        @Nullable
        private Vec3 position;

        private Origin origin = Origin.SCRIPT;

        @Nullable
        private HitResult hit;

        @Nullable
        private Vec3 shotDirection;

        @Nullable
        private AttackInfo attack;

        @Nullable
        private EffectSpec spec;

        @Nullable
        private RadialDamage radial;

        private boolean computed;
        private boolean shoveSaid;
        private boolean hitsAllies;

        private Builder(Holder<DamageType> type) {
            this.type = type;
        }

        /**
         * Who is responsible — Minecraft's causing entity, Unreal's {@code EventInstigator}: the kill
         * credit, the death message and the aggro go to them.
         */
        public Builder instigator(@Nullable Entity instigator) {
            this.instigator = instigator;
            return this;
        }

        /**
         * What actually did it — Minecraft's direct entity, Unreal's {@code DamageCauser}: the arrow,
         * the grenade. Left unset it is the instigator, as {@code DamageSource(type, entity)} has it.
         */
        public Builder causer(@Nullable Entity causer) {
            this.causer = causer;
            this.causerSet = true;
            return this;
        }

        /** Where the damage came from when no entity says — what vanilla shoves the victim away from. */
        public Builder at(@Nullable Vec3 position) {
            this.position = position;
            return this;
        }

        public Builder origin(Origin origin) {
            this.origin = origin;
            return this;
        }

        /** Point damage: where it landed and which way it travelled. */
        public Builder hit(@Nullable HitResult hit, @Nullable Vec3 shotDirection) {
            this.hit = hit;
            this.shotDirection = shotDirection;
            return this;
        }

        public Builder attack(@Nullable AttackInfo attack) {
            this.attack = attack;
            return this;
        }

        public Builder spec(@Nullable EffectSpec spec) {
            this.spec = spec;
            return this;
        }

        public Builder radial(@Nullable RadialDamage radial) {
            this.radial = radial;
            return this;
        }

        public Builder computed(boolean computed) {
            this.computed = computed;
            return this;
        }

        /** See {@link EsDamageSource#shoveSaid()}. */
        public Builder shoveSaid(boolean shoveSaid) {
            this.shoveSaid = shoveSaid;
            return this;
        }

        /** See {@link EsDamageSource#hitsAllies()}. */
        public Builder hitsAllies(boolean hitsAllies) {
            this.hitsAllies = hitsAllies;
            return this;
        }

        public EsDamageSource build() {
            if (!causerSet) {
                causer = instigator;
            }
            return new EsDamageSource(this);
        }
    }
}
