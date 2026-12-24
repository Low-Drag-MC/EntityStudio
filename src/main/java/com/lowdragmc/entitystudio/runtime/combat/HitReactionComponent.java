package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * What a body plays when it is hit, on its animation blueprint. Two kinds:
 *
 * <ul>
 *   <li>A flinch, for any damage, by the side it came from: played by each client itself as it hears of the damage. It
 *       changes nothing but the look, so nothing about it is sent.
 *   <li>A reaction, for a state the body is in ({@link HitReaction}): while it holds the tag — staggered, knocked down,
 *       thrown — the server plays the row's montage, which every client is told of as of any other. The first row whose
 *       tag the body holds is the one played.
 * </ul>
 *
 * <p>The tag decides, the montage follows: how long a body is down is its effect's duration, never the clip's length. A
 * reaction's montage says what may be stretched by its sections. One that loops into itself is held for as long as the
 * tag is, and the section after it is the ending (getting up), which starts early enough to be over with the tag, or
 * after it ({@link HitReaction#endsAfterTag}). With nothing after the loop the montage blends out; with no loop it plays
 * through once. A body that dies while it is held down, by a montage that has an ending, stays as it is.
 *
 * <p>A body without this component plays nothing of ours when it is hit, and an empty cell plays nothing for that hit:
 * room for an ability of the author's that does.
 *
 * <p>Of several on one entity, the body's is the one that works ({@code ESEntityRuntime.find}); the others lend it
 * their cells. What a weapon worn beside the body fills in is played over the body's own, the last one put on over the
 * others, and what it leaves empty is the body's still. A row for a tag the body has no row for comes before the
 * body's rows. One on a mount that gives way lends nothing.
 *
 * @implNote Unreal ships no such component: a project plays its hit montages from an ability triggered by an event or a
 *     tag, as the ability samples do.
 */
public class HitReactionComponent extends ESComponent {

    public static final String TYPE = "hit_reaction";

    /** Seconds the time left has to go up by for a body getting up to be put down again. */
    private static final float PUT_ON_AGAIN = 0.15f;

    /** Which side of a body a blow came from. */
    public enum Side {
        FRONT,
        BACK,
        LEFT,
        RIGHT;

        /** The side {@link EsDamage#angleFrom} means; the front for damage from nowhere, whose angle is NaN. */
        public static Side of(float angle) {
            float turned = Math.abs(angle);
            if (Float.isNaN(angle) || turned <= 45f) {
                return FRONT;
            }
            if (turned >= 135f) {
                return BACK;
            }
            return angle > 0f ? RIGHT : LEFT;
        }
    }

    @Configurable(name = "es.hit_reaction.flinch_front", tips = "es.hit_reaction.flinch_front.tips")
    @ESAssetRef(ESAssetKinds.MONTAGE_ID)
    private AssetRef flinchFront = AssetRef.EMPTY;

    @Configurable(name = "es.hit_reaction.flinch_back", tips = "es.hit_reaction.flinch_back.tips")
    @ESAssetRef(ESAssetKinds.MONTAGE_ID)
    private AssetRef flinchBack = AssetRef.EMPTY;

    @Configurable(name = "es.hit_reaction.flinch_left", tips = "es.hit_reaction.flinch_left.tips")
    @ESAssetRef(ESAssetKinds.MONTAGE_ID)
    private AssetRef flinchLeft = AssetRef.EMPTY;

    @Configurable(name = "es.hit_reaction.flinch_right", tips = "es.hit_reaction.flinch_right.tips")
    @ESAssetRef(ESAssetKinds.MONTAGE_ID)
    private AssetRef flinchRight = AssetRef.EMPTY;

    @Configurable(name = "es.hit_reaction.reactions", tips = "es.hit_reaction.reactions.tips", collapse = false)
    @ConfigList(configuratorMethod = "reactionRow", addDefaultMethod = "newReaction")
    private List<HitReaction> reactions = new ArrayList<>(List.of(
            new HitReaction(EsGameplayTags.STATE_CC_AIRBORNE, AssetRef.EMPTY, true),
            new HitReaction(EsGameplayTags.STATE_CC_KNOCKED_DOWN, AssetRef.EMPTY, false),
            new HitReaction(EsGameplayTags.STATE_CC_STAGGERED, AssetRef.EMPTY, false)));

    // ---- a client's: the flinch ----

    private transient boolean watching;

    /** The last hit this copy knows of; a new one is a new object ({@code LivingEntity.handleDamageEvent}). */
    @Nullable
    private transient DamageSource lastHit;

    // ---- the server's: the reaction ----

    @Nullable
    private transient HitReaction reacting;

    @Nullable
    private transient MontagePlayer player;

    @Nullable
    private transient AnimationBlueprintComponent blueprint;

    private transient int instanceId;
    private transient boolean ending;

    /** Seconds the tag was held for still, a tick ago. */
    private transient float leftBefore;

    @Override
    public String type() {
        return TYPE;
    }

    /** What a hit from {@code side} plays; empty for nothing. */
    public AssetRef flinch(Side side) {
        return switch (side) {
            case FRONT -> flinchFront;
            case BACK -> flinchBack;
            case LEFT -> flinchLeft;
            case RIGHT -> flinchRight;
        };
    }

    public void setFlinch(Side side, AssetRef montage) {
        AssetRef ref = montage == null ? AssetRef.EMPTY : montage;
        switch (side) {
            case FRONT -> flinchFront = ref;
            case BACK -> flinchBack = ref;
            case LEFT -> flinchLeft = ref;
            case RIGHT -> flinchRight = ref;
        }
    }

    /** The rows, first the one that is played over the others. */
    public List<HitReaction> reactions() {
        return List.copyOf(reactions);
    }

    public void setReactions(List<HitReaction> rows) {
        reactions = new ArrayList<>(rows);
    }

    private Configurator reactionRow(Supplier<HitReaction> getter, Consumer<HitReaction> setter) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.hit_reaction.reaction", false);
        HitReaction row = getter.get();
        if (row != null) {
            ConfiguratorParser.createConfigurators(group, row);
        }
        return group;
    }

    private HitReaction newReaction() {
        return new HitReaction();
    }

    @Override
    public void onDisable() {
        stopWorking();
    }

    private void stopWorking() {
        MontageInstance instance = playing();
        if (instance != null) {
            player.stopInstance(instanceId, -1f);
        }
        reacting = null;
        player = null;
        blueprint = null;
        watching = false;
        lastHit = null;
    }

    @Override
    public void updateTick(float deltaSeconds) {
        Level level = level();
        if (level == null || !(hostEntity() instanceof LivingEntity body)) {
            return;
        }
        ESEntityRuntime entity = ESEntityRuntime.of(body);
        if (entity == null || entity.findCached(HitReactionComponent.class) != this) {
            stopWorking();
        } else if (level.isClientSide()) {
            flinch(body, entity);
        } else {
            react(body, entity);
        }
    }

    // ---- the cells of the others on this entity ----

    /** What a hit from {@code side} plays: the last one put on that has something for it, else this one's. */
    private AssetRef flinch(Side side, ESEntityRuntime entity) {
        List<HitReactionComponent> all = entity.findAllCached(HitReactionComponent.class);
        for (int i = all.size() - 1; i >= 0; i--) {
            AssetRef montage = all.get(i).flinch(side);
            if (!montage.isEmpty() && lends(all.get(i))) {
                return montage;
            }
        }
        return flinch(side);
    }

    /** The row {@code body} is to react by, for the tags it holds; null for none. */
    @Nullable
    private HitReaction held(LivingEntity body, ESEntityRuntime entity) {
        List<HitReactionComponent> all = entity.findAllCached(HitReactionComponent.class);
        if (all.size() == 1) {
            return BodyTags.first(body, reactions, HitReaction::tag);
        }
        for (int i = all.size() - 1; i >= 0; i--) {
            HitReactionComponent other = all.get(i);
            HitReaction row = lends(other)
                    ? BodyTags.first(body, other.reactions, its -> isOnlyTheirs(its) ? its.tag() : GameplayTag.NONE)
                    : null;
            if (row != null) {
                return row;
            }
        }
        HitReaction own = BodyTags.first(body, reactions, HitReaction::tag);
        for (int i = all.size() - 1; own != null && i >= 0; i--) {
            HitReaction row = lends(all.get(i)) ? all.get(i).row(own.tag()) : null;
            if (row != null && !row.montage().isEmpty()) {
                return row;
            }
        }
        return own;
    }

    private boolean isOnlyTheirs(HitReaction theirs) {
        return !theirs.montage().isEmpty() && row(theirs.tag()) == null;
    }

    private boolean lends(HitReactionComponent other) {
        return other != this && other.isActive() && !other.tree().givesWay();
    }

    @Nullable
    private HitReaction row(GameplayTag tag) {
        for (HitReaction row : reactions) {
            if (row.tag() == tag) {
                return row;
            }
        }
        return null;
    }

    // ---- the flinch ----

    private void flinch(LivingEntity body, ESEntityRuntime entity) {
        DamageSource hit = body.getLastDamageSource();
        // what was there before this started watching is no hit of now
        boolean fresh = watching && hit != null && hit != lastHit;
        watching = true;
        lastHit = hit;
        if (!fresh || body.isDeadOrDying()) {
            return;
        }
        AssetRef montage = flinch(Side.of(EsDamage.angleFrom(hit, body)), entity);
        if (!montage.isEmpty()) {
            MontagePlays.Played played = play(montage, entity);
            if (played.played()) {
                played.player().setAside(played.instanceId());
            }
        }
    }

    // ---- the reaction ----

    private void react(LivingEntity body, ESEntityRuntime entity) {
        if (body.isDeadOrDying()) {
            die();
            return;
        }
        HitReaction held = held(body, entity);
        if (held == null) {
            if (reacting != null) {
                reacting = null;
                letGo();
            }
            return;
        }
        float left = BodyTags.secondsLeft(body, held.tag());
        if (left < 0f) {
            left = Float.POSITIVE_INFINITY;
        }
        // by the tag: a weapon put on or away while the body is down does not make it fall again
        if (reacting == null || held.tag() != reacting.tag() || (ending && left > leftBefore + PUT_ON_AGAIN)) {
            reacting = held;
            start(held, entity);
        } else if (!ending && !reacting.endsAfterTag() && left < leftBefore) {
            // null for an empty cell, and once something else has taken the body over
            MontageInstance instance = playing();
            if (instance != null && left <= secondsToEnd(instance)) {
                end(instance);
            }
        }
        leftBefore = left;
    }

    private void start(HitReaction reaction, ESEntityRuntime entity) {
        MontagePlayer before = player;
        int instanceBefore = instanceId;
        ending = false;
        player = null;
        if (!reaction.montage().isEmpty()) {
            MontagePlays.Played played = play(reaction.montage(), entity);
            player = played.played() ? played.player() : null;
            instanceId = played.instanceId();
        }
        // one in its group has ended it already; nothing played, or one in another group, has not
        MontageInstance left = before == null ? null : before.instance(instanceBefore);
        if (left != null && left.isActive()) {
            before.stopInstance(instanceBefore, -1f);
        }
    }

    /** The tag is gone. */
    private void letGo() {
        MontageInstance instance = playing();
        if (instance == null || ending) {
            return;
        }
        Montage montage = instance.montage();
        if (endingSection(montage) < 0 && loopingSection(montage) >= 0) {
            player.stopInstance(instanceId, -1f);
        } else {
            end(instance);
        }
    }

    /**
     * One held down stays as it is. Any other falls over by the death animation of its own, one still in the air too:
     * its pose is none to lie in.
     */
    private void die() {
        MontageInstance instance = playing();
        if (instance == null) {
            return;
        }
        boolean down =
                !ending && reacting != null && !reacting.endsAfterTag() && endingSection(instance.montage()) >= 0;
        if (!down) {
            player.stopInstance(instanceId, -1f);
        }
    }

    /** The play this started, while it is still on and nothing has stopped it. */
    @Nullable
    private MontageInstance playing() {
        MontageInstance instance = player == null ? null : player.instance(instanceId);
        return instance != null && instance.isActive() ? instance : null;
    }

    /** Goes on to the ending: at once from the held section, at the end of any before it. */
    private void end(MontageInstance instance) {
        Montage montage = instance.montage();
        int last = endingSection(montage);
        int now = instance.currentSectionIndex();
        ending = true;
        if (last < 0 || now >= last) {
            return;
        }
        if (now == loopingSection(montage)) {
            player.setPositionOf(instanceId, montage.sectionStart(last), false);
        } else {
            player.setNextSectionOf(instanceId, now, last);
        }
    }

    /** Seconds from ending it now until it is over; -1 for a montage with no ending, or one that is not going on. */
    private float secondsToEnd(MontageInstance instance) {
        Montage montage = instance.montage();
        int last = endingSection(montage);
        float speed = blueprint == null ? 0f : blueprint.playbackSpeed();
        if (last < 0 || speed <= 0f) {
            return -1f;
        }
        int now = instance.currentSectionIndex();
        float seconds = montage.sectionLength(last);
        if (now >= last) {
            seconds = montage.sectionEnd(last) - instance.position();
        } else if (now != loopingSection(montage)) {
            seconds += montage.sectionEnd(now) - instance.position();
        }
        // not by the play's own rate: one set since it started, a hit stop's zero say, is not there to stay
        return seconds / speed;
    }

    /** The section that loops into itself, or -1. */
    private static int loopingSection(Montage montage) {
        for (int i = 0; i < montage.sectionCount(); i++) {
            if (montage.nextSectionIndex(i) == i) {
                return i;
            }
        }
        return -1;
    }

    /** The section after the one held, or -1. */
    private static int endingSection(Montage montage) {
        int held = loopingSection(montage);
        return held >= 0 && held + 1 < montage.sectionCount() ? held + 1 : -1;
    }

    /**
     * On the entity's animation blueprint ({@code ESEntityRuntime.find}), not on that of a weapon this came with. On the
     * tree the entity is drawn as, on the one beside it.
     */
    private MontagePlays.Played play(AssetRef montage, ESEntityRuntime entity) {
        AnimationBlueprintComponent main =
                tree() == entity.bodyTree() ? null : entity.findCached(AnimationBlueprintComponent.class);
        blueprint = main != null ? main : MontagePlays.blueprintOf(owner);
        return MontagePlays.play(
                tree(),
                null,
                false,
                owner.name(),
                blueprint,
                montage.ref(),
                1f,
                0f,
                "",
                true,
                0,
                RootMotionMix.DEFAULT,
                "Hit Reaction");
    }
}
