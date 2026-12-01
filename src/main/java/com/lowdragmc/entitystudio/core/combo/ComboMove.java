package com.lowdragmc.entitystudio.core.combo;

import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * One move of a combo graph — a box on it (doc 57 §11.3): the montage it plays, and what its play does besides — its
 * cost and cooldown, what it puts on the body as it starts, what it holds while it plays.
 *
 * <p>Everything about the swing itself — its blows, effects, warp, input lock, turn and interrupt windows, its combo
 * windows and its cancel point (a Combo Cancel Point notify, {@code ComboWindows.cancelPoint}) — is on its montage; the
 * move only says what is not about one montage.
 *
 * <p>Ours: Unreal's Gameplay Ability System has no combo system (doc 33 §34).
 */
public final class ComboMove {

    private UUID id;
    private String name = "Move";
    private String montage = "";
    private float playRate = 1f;
    private String cancelPointName = "";
    private ComboLatePress latePress = ComboLatePress.NOTHING;
    private EffectEntry cost = EffectEntry.EMPTY;
    private String cooldownEffect = "";
    private GameplayTagContainer cooldownTags = new GameplayTagContainer();
    private float cooldownSeconds;
    private List<EffectEntry> startEffects = new ArrayList<>();
    private GameplayTagContainer cancelAbilitiesWithTag = new GameplayTagContainer();
    private GameplayTagContainer ownedTags = new GameplayTagContainer();
    private GameplayTagContainer committedTags = new GameplayTagContainer();
    private boolean finisher;
    private MoveMixMode mixMode = MoveMixMode.OVERRIDE_ALL;
    private RootMotionTurn turn = RootMotionTurn.MOVER_SETTING;
    private float x;
    private float y;

    public ComboMove() {
        this(UUID.randomUUID());
    }

    public ComboMove(UUID id) {
        this.id = id;
    }

    /** What links name it by — kept by the file, so renaming the move does not lose its links. */
    public UUID id() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    /**
     * What the author, the ability's graph ({@code On Combo Move Started}) and the AI
     * ({@code AbilitySystemComponent.tryActivateComboAt}) call it.
     */
    public String name() {
        return name;
    }

    public ComboMove setName(@Nullable String name) {
        this.name = name == null ? "" : name;
        return this;
    }

    /** The montage it plays, as the library names it. */
    public String montage() {
        return montage;
    }

    public ComboMove setMontage(@Nullable String montage) {
        this.montage = montage == null ? "" : montage;
        return this;
    }

    public float playRate() {
        return playRate;
    }

    public ComboMove setPlayRate(float playRate) {
        this.playRate = playRate > 0f ? playRate : 1f;
        return this;
    }

    /**
     * Which of its montage's Combo Cancel Points it goes on at, by name — two moves playing one montage each at their own;
     * empty for the earliest ({@code ComboWindows.cancelPoint}).
     */
    public String cancelPointName() {
        return cancelPointName;
    }

    public ComboMove setCancelPointName(@Nullable String name) {
        this.cancelPointName = name == null ? "" : name;
        return this;
    }

    /** What its own key pressed after its windows does: nothing, the chain over from the entry, or it over again. */
    public ComboLatePress latePress() {
        return latePress;
    }

    public ComboMove setLatePress(@Nullable ComboLatePress latePress) {
        this.latePress = latePress == null ? ComboLatePress.NOTHING : latePress;
        return this;
    }

    /**
     * What it costs — an ability's {@code Cost Gameplay Effect}, for one move, with the numbers it is given: no link goes
     * to it while the body could not pay it, and it is paid as the move starts. Empty for none.
     */
    public EffectEntry cost() {
        return cost;
    }

    public ComboMove setCost(@Nullable EffectEntry cost) {
        this.cost = cost == null ? EffectEntry.EMPTY : cost;
        return this;
    }

    /**
     * The effect whose granted tags are its cooldown — an ability's {@code Cooldown Gameplay Effect}, for one move: put on
     * the body as it starts, and while the body holds a tag it grants, or one of {@link #cooldownTags}, no link goes to
     * it. Empty for none, or for the built-in one {@link #cooldownSeconds} and {@link #cooldownTags} put on.
     */
    public String cooldownEffect() {
        return cooldownEffect;
    }

    public ComboMove setCooldownEffect(@Nullable String cooldownEffect) {
        this.cooldownEffect = cooldownEffect == null ? "" : cooldownEffect;
        return this;
    }

    /**
     * What it cools down by, besides what {@link #cooldownEffect} grants — granted by its cooldown's application, so
     * one cooldown effect serves every move, as an ability's {@code cooldownTags} do.
     */
    public GameplayTagContainer cooldownTags() {
        return cooldownTags;
    }

    public ComboMove setCooldownTags(@Nullable GameplayTagContainer tags) {
        this.cooldownTags = tags == null ? new GameplayTagContainer() : tags;
        return this;
    }

    /**
     * How long its cooldown lasts, passed to the cooldown effect as its {@code data.duration}; 0 leaves the effect's
     * own. As an ability's {@code cooldownSeconds}.
     */
    public float cooldownSeconds() {
        return cooldownSeconds;
    }

    public ComboMove setCooldownSeconds(float seconds) {
        this.cooldownSeconds = Math.max(0f, seconds);
        return this;
    }

    /**
     * The cooldown effect it puts on: its own, or with none and seconds or tags set, the built-in
     * {@link AbilitySettings#BUILT_IN_COOLDOWN}; empty when it has no cooldown.
     */
    public String cooldownEffectRef() {
        return AbilitySettings.cooldownEffectRef(cooldownEffect, cooldownSeconds, cooldownTags);
    }

    /** Effects put on the body as it starts — a buff the move leaves behind — each with the numbers it is given. */
    public List<EffectEntry> startEffects() {
        return startEffects;
    }

    public ComboMove setStartEffects(@Nullable List<EffectEntry> startEffects) {
        this.startEffects = startEffects == null ? new ArrayList<>() : new ArrayList<>(startEffects);
        return this;
    }

    /** Running abilities it cancels as it starts — an ability's {@code Cancel Abilities With Tag}, for one move. */
    public GameplayTagContainer cancelAbilitiesWithTag() {
        return cancelAbilitiesWithTag;
    }

    public ComboMove setCancelAbilitiesWithTag(@Nullable GameplayTagContainer tags) {
        this.cancelAbilitiesWithTag = tags == null ? new GameplayTagContainer() : tags;
        return this;
    }

    /** What the body holds while it plays — an ability's {@code Activation Owned Tags}, for one move. */
    public GameplayTagContainer ownedTags() {
        return ownedTags;
    }

    public ComboMove setOwnedTags(@Nullable GameplayTagContainer tags) {
        this.ownedTags = tags == null ? new GameplayTagContainer() : tags;
        return this;
    }

    /**
     * What the body holds through the move's committed part — from the instant it starts to its cancel point: what
     * waits for the swing to be spent (a dodge that waits out a skill, an aimed move that waits out anything) waits on
     * these. Held from the start itself, with no frame between one move's and the next's: a window on the montage only
     * opens on its first update, and a waiter took that gap and cut the new move on its first frame. Let go of at the
     * cancel point before the move waiting there goes on, so what waited goes first; a move cut short before it lets go
     * of them too. Ours (doc 57 §11.13).
     */
    public GameplayTagContainer committedTags() {
        return committedTags;
    }

    public ComboMove setCommittedTags(@Nullable GameplayTagContainer tags) {
        this.committedTags = tags == null ? new GameplayTagContainer() : tags;
        return this;
    }

    /**
     * A finisher: a press its own links do not take starts nothing new until it has ended — the next string waits
     * for the finisher to play out, or to be walked out of.
     */
    public boolean finisher() {
        return finisher;
    }

    public ComboMove setFinisher(boolean finisher) {
        this.finisher = finisher;
        return this;
    }

    /**
     * How its montage's root motion takes the body — Play Montage And Wait's {@code Root Motion Mix Mode} (Mover's
     * {@code EMoveMixMode}), for one move. Unreal's default, {@code OverrideAll}.
     */
    public MoveMixMode mixMode() {
        return mixMode;
    }

    public ComboMove setMixMode(@Nullable MoveMixMode mixMode) {
        this.mixMode = mixMode == null ? MoveMixMode.OVERRIDE_ALL : mixMode;
        return this;
    }

    /**
     * Whether the body may turn while its montage carries it — Play Montage And Wait's {@code Turn During Root Motion},
     * for one move; the ability's code may lock it for one play as the move starts
     * ({@code AbilityActivation.setComboMoveTurn}).
     */
    public RootMotionTurn turn() {
        return turn;
    }

    public ComboMove setTurn(@Nullable RootMotionTurn turn) {
        this.turn = turn == null ? RootMotionTurn.MOVER_SETTING : turn;
        return this;
    }

    /** Where its box is on the editor's canvas. */
    public float x() {
        return x;
    }

    public float y() {
        return y;
    }

    public ComboMove setPosition(float x, float y) {
        this.x = x;
        this.y = y;
        return this;
    }

    @Override
    public String toString() {
        return name;
    }
}
