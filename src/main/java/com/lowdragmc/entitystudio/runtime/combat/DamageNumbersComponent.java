package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.entitystudio.runtime.targeting.EntityTypeNames;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.ActorClassFilter;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * Damage numbers on the screen of the player whose body this is on: what they deal, what they take, what bodies near
 * them take from each other — as each says — and heals, blocks and immunity, popping where the hit landed.
 *
 * <p>The server hears every damage and heal in one place ({@link DamageNumbers}) and sends each number to the players
 * whose component wants it, and to nobody else: a player without one is sent nothing. Their machine draws it, with the
 * interface {@link #ui} names, moving as {@link #motion} says. A script may show a number or words of its own, to this
 * player ({@link #showNumber}) or to whoever would see a hit on a body ({@link DamageNumbers#showDamageNumber}).
 *
 * <p>What is shown is decided on the server, by the settings there; how it looks and moves, on the player's machine,
 * which the server sends those settings to.
 *
 * <p>For a player's own body. On one a player owns and is not — a pet, a vehicle — it is shown nothing, and nothing is
 * sent; on one no player owns, what it is shown stays on the server, read back by {@link #recentPops} alone. Two on
 * one player show each number once.
 */
@ScriptClass(category = "es_combat")
public class DamageNumbersComponent extends ESComponent {

    public static final String TYPE = "damage_numbers";

    /** How many shown numbers a copy keeps to be read back ({@link #recentPops}). */
    private static final int KEPT = 16;

    /** Each kind's id, as Hidden Types names it: asked of every body hit near a viewer who hides some. */
    private static final Map<EntityType<?>, String> TYPE_IDS = new ConcurrentHashMap<>();

    /** The player's machine's half: puts a number on their screen. Installed by the client; the default draws none. */
    public interface View {
        void show(DamageNumbersComponent viewer, DamageNumbers.Pop pop);
    }

    private static volatile View view = (viewer, pop) -> {};

    // ---- what is shown: read on the server ----

    /** Whether this player is shown what they deal: what their blows, shots and effects take off other bodies. */
    @Configurable(name = "es.damage_numbers.show_dealt", tips = "es.damage_numbers.show_dealt.tips")
    @ScriptProperty(getter = "showDealt", setter = "setShowDealt", keywords = "damage numbers")
    private boolean showDealt = true;

    /** Whether this player is shown what they take, whoever or whatever deals it. */
    @Configurable(name = "es.damage_numbers.show_taken", tips = "es.damage_numbers.show_taken.tips")
    @ScriptProperty(getter = "showTaken", setter = "setShowTaken", keywords = "damage numbers")
    private boolean showTaken;

    /** Whether this player is shown what bodies near them take that they did not deal. */
    @Configurable(name = "es.damage_numbers.show_others", tips = "es.damage_numbers.show_others.tips")
    @ScriptProperty(getter = "showOthers", setter = "setShowOthers", keywords = "damage numbers")
    private boolean showOthers;

    /** Whether heals are shown, as a + and the health won back, on the bodies whose hits are shown. */
    @Configurable(name = "es.damage_numbers.show_heals", tips = "es.damage_numbers.show_heals.tips")
    @ScriptProperty(getter = "showHeals", setter = "setShowHeals", keywords = "damage numbers")
    private boolean showHeals = true;

    /** Whether a blow a shield or a guard stopped shows the Blocked Text, or the Parried Text for a parry. */
    @Configurable(name = "es.damage_numbers.show_blocked", tips = "es.damage_numbers.show_blocked.tips")
    @ScriptProperty(getter = "showBlocked", setter = "setShowBlocked", keywords = "damage numbers")
    private boolean showBlocked = true;

    /** Whether a blow refused a body that cannot be hurt shows the Immune Text. */
    @Configurable(name = "es.damage_numbers.show_immune", tips = "es.damage_numbers.show_immune.tips")
    @ScriptProperty(getter = "showImmune", setter = "setShowImmune", keywords = "damage numbers")
    private boolean showImmune = true;

    /** Blocks from this player past which a body's numbers are not shown. */
    @Configurable(name = "es.damage_numbers.max_distance", tips = "es.damage_numbers.max_distance.tips")
    @ConfigNumber(range = {1, 128})
    @ScriptProperty(getter = "maxDistance", setter = "setMaxDistance", keywords = "damage numbers")
    private float maxDistance = 32f;

    /** Entity types, {@code minecraft:armor_stand}, and tags of them, {@code #minecraft:undead}, shown no numbers. */
    @Configurable(
            name = "es.damage_numbers.hidden_types",
            tips = "es.damage_numbers.hidden_types.tips",
            collapse = false)
    @ConfigList(configuratorMethod = "typeRow", addDefaultMethod = "newType")
    private List<String> hiddenTypes = new ArrayList<>();

    /** Bodies holding any of these are shown no numbers. */
    @Configurable(name = "es.damage_numbers.hidden_tags", tips = "es.damage_numbers.hidden_tags.tips")
    private GameplayTagContainer hiddenTags = new GameplayTagContainer();

    /**
     * A hit or heal whose effect carries any of these is a critical one, as Minecraft's own jumping blow is: the standard
     * {@code effect.critical} unless a project says otherwise.
     */
    @Configurable(name = "es.damage_numbers.crit_tags", tips = "es.damage_numbers.crit_tags.tips")
    private GameplayTagContainer critTags = GameplayTagContainer.of(EsGameplayTags.EFFECT_CRITICAL);

    /** The words a blocked blow shows: a translation key, or the words themselves. */
    @Configurable(name = "es.damage_numbers.blocked_text", tips = "es.damage_numbers.blocked_text.tips")
    @ScriptProperty(getter = "blockedText", setter = "setBlockedText", keywords = "damage numbers")
    private String blockedText = DamageNumbers.BLOCKED_TEXT;

    /** The words a parried blow shows: a translation key, or the words themselves. */
    @Configurable(name = "es.damage_numbers.parried_text", tips = "es.damage_numbers.parried_text.tips")
    @ScriptProperty(getter = "parriedText", setter = "setParriedText", keywords = "damage numbers")
    private String parriedText = DamageNumbers.PARRIED_TEXT;

    /** The words a blow refused an invulnerable body shows: a translation key, or the words themselves. */
    @Configurable(name = "es.damage_numbers.immune_text", tips = "es.damage_numbers.immune_text.tips")
    @ScriptProperty(getter = "immuneText", setter = "setImmuneText", keywords = "damage numbers")
    private String immuneText = DamageNumbers.IMMUNE_TEXT;

    // ---- how it looks and moves: sent to the player, whose machine draws it ----

    @Configurable(name = "es.damage_numbers.ui", tips = "es.damage_numbers.ui.tips")
    @ESAssetRef(ESAssetKinds.UI_ID)
    private AssetRef ui = AssetRef.of(DamageNumberPresets.DIGITS);

    @Configurable(name = "es.damage_numbers.motion", tips = "es.damage_numbers.motion.tips")
    private DamageNumberMotion motion = DamageNumberMotion.POP;

    /** How big numbers are drawn, times the size their interface gives them. */
    @Configurable(name = "es.damage_numbers.scale", tips = "es.damage_numbers.scale.tips")
    @ConfigNumber(range = {0.25, 4})
    @ScriptProperty(getter = "scale", setter = "setScale", keywords = "damage numbers size")
    private float scale = 1f;

    /** Seconds a number is shown, fading over the end. */
    @Configurable(name = "es.damage_numbers.duration", tips = "es.damage_numbers.duration.tips")
    @ConfigNumber(range = {0.1, 5})
    @ScriptProperty(getter = "duration", setter = "setDuration", keywords = "damage numbers")
    private float duration = 0.8f;

    /** GUI pixels a number travels over its life. */
    @Configurable(name = "es.damage_numbers.travel", tips = "es.damage_numbers.travel.tips")
    @ConfigNumber(range = {0, 200})
    @ScriptProperty(getter = "travel", setter = "setTravel", keywords = "damage numbers")
    private float travel = 22f;

    /** GUI pixels a number pops up to either side of where the hit landed, at random, so a flurry does not overlap. */
    @Configurable(name = "es.damage_numbers.spread", tips = "es.damage_numbers.spread.tips")
    @ConfigNumber(range = {0, 64})
    @ScriptProperty(getter = "spread", setter = "setSpread", keywords = "damage numbers")
    private float spread = 8f;

    /**
     * Seconds within which another hit of the same kind on the same body adds to the number already up rather than
     * showing its own; 0 shows each on its own.
     */
    @Configurable(name = "es.damage_numbers.merge_seconds", tips = "es.damage_numbers.merge_seconds.tips")
    @ConfigNumber(range = {0, 5})
    @ScriptProperty(getter = "mergeSeconds", setter = "setMergeSeconds", keywords = "damage numbers")
    private float mergeSeconds;

    /** Places after the point a number is written to; a whole number is written without. */
    @Configurable(name = "es.damage_numbers.decimals", tips = "es.damage_numbers.decimals.tips")
    @ConfigNumber(range = {0, 2})
    @ScriptProperty(getter = "decimals", setter = "setDecimals", keywords = "damage numbers")
    private int decimals = 1;

    /** Whether a number further than a few blocks off is drawn smaller, down to half its size. */
    @Configurable(name = "es.damage_numbers.shrink_with_distance", tips = "es.damage_numbers.shrink_with_distance.tips")
    @ScriptProperty(getter = "shrinksWithDistance", setter = "setShrinkWithDistance", keywords = "damage numbers")
    private boolean shrinkWithDistance = true;

    /** The most numbers on the screen at once; past it the oldest goes. */
    @Configurable(name = "es.damage_numbers.max_shown", tips = "es.damage_numbers.max_shown.tips")
    @ConfigNumber(range = {1, 200})
    @ScriptProperty(getter = "maxShown", setter = "setMaxShown", keywords = "damage numbers")
    private int maxShown = 40;

    // ---- state ----

    private final transient Deque<DamageNumbers.Pop> recent = new ArrayDeque<>(KEPT);

    /** Whether this is the server's copy, hearing hits: the client's never is. */
    private transient boolean watching;

    /**
     * How many were sent this game tick: no more than Max Shown a tick go, which is all the screen could show — a
     * crowd of burning mobs near a player watching others' hits sends a packet a number.
     */
    private transient long sentTick = Long.MIN_VALUE;

    private transient int sentThisTick;

    @Override
    public String type() {
        return TYPE;
    }

    public static void installView(View client) {
        view = client;
    }

    @Override
    public void onBeginPlay() {
        Entity host = hostEntity();
        if (host != null && !host.level().isClientSide()) {
            DamageNumbers.watch(this);
            watching = true;
        }
    }

    @Override
    public void onDisable() {
        // the client's copy never watched: and in a single player game the list is the server thread's
        if (watching) {
            watching = false;
            DamageNumbers.unwatch(this);
        }
    }

    // ---- showing ----

    /**
     * Shows a number on a body to this player, in the look of a hit: from the server it is sent to them, on their
     * machine it shows there.
     *
     * @param body    the body it pops on, where its chest is
     * @param amount  the number
     * @param classes the style's class names it is drawn with, split by spaces — a kind such as {@code fire}, and
     *                {@code crit}, {@code heal}, {@code taken} — or none for a plain number
     */
    @ScriptCallable(keywords = {"damage numbers", "floating text", "popup"})
    public void showNumber(@Nullable Entity body, float amount, String classes) {
        if (body != null && Math.abs(amount) < DamageNumbers.TOO_BIG && isActive()) {
            show(DamageNumbers.Pop.on(body, null, amount, "", classes));
        }
    }

    /**
     * Shows words on a body to this player — "Blocked", "Weak Point" — in the look of a hit's.
     *
     * @param body    the body they pop on, where its chest is
     * @param text    a translation key, or the words themselves
     * @param classes the style's class names they are drawn with, split by spaces; none for the look of a plain
     *                number's words
     */
    @ScriptCallable(keywords = {"damage numbers", "floating text", "popup"})
    public void showText(@Nullable Entity body, String text, String classes) {
        if (body != null && text != null && !text.isEmpty() && isActive()) {
            show(DamageNumbers.Pop.on(body, null, Float.NaN, text, classes));
        }
    }

    /** Sends {@code pop} to the player from the server; shows it on their machine. */
    void show(DamageNumbers.Pop pop) {
        Entity host = hostEntity();
        if (host == null) {
            return;
        }
        if (host.level().isClientSide()) {
            shown(pop);
            return;
        }
        long now = host.level().getGameTime();
        if (now != sentTick) {
            sentTick = now;
            sentThisTick = 0;
        }
        if (sentThisTick < maxShown) {
            sentThisTick++;
            rpc(POP, pop.body(), new Vector3d(pop.x(), pop.y(), pop.z()), pop.amount(), pop.text(), pop.classes());
        }
    }

    private void shown(DamageNumbers.Pop pop) {
        if (recent.size() >= KEPT) {
            recent.removeFirst();
        }
        recent.addLast(pop);
        Entity host = hostEntity();
        if (host != null && host.level().isClientSide()) {
            view.show(this, pop);
        }
    }

    /** What this copy was last told to show, oldest first, up to 16 — for tests. */
    public List<DamageNumbers.Pop> recentPops() {
        return List.copyOf(recent);
    }

    // ---- what is shown, on the server ----

    /**
     * Whether a hit by {@code instigator} on {@code body} is shown to this player at all, by who dealt it and took it,
     * how far it is and what it is.
     */
    boolean wants(Entity viewer, Entity body, @Nullable Entity instigator) {
        // a body a player owns and is not — a pet, a vehicle — has no screen: what it would be sent, their machine
        // drops
        if (!(viewer instanceof Player) && ESEntityRuntime.owningPlayer(viewer) != null) {
            return false;
        }
        boolean taken = body == viewer;
        boolean dealt = !taken && instigator == viewer;
        if (taken ? !showTaken : dealt ? !showDealt : !showOthers) {
            return false;
        }
        if (body.level() != viewer.level() || body.distanceToSqr(viewer) > maxDistance * maxDistance) {
            return false;
        }
        if (!taken && !dealt && viewer instanceof Player player && body.isInvisibleTo(player)) {
            return false;
        }
        return !hides(body);
    }

    /** Whether {@code body} is one of the kinds, or holds one of the tags, shown no numbers. */
    public boolean hides(Entity body) {
        if (!hiddenTypes.isEmpty()) {
            EntityType<?> type = body.getType();
            String id = TYPE_IDS.computeIfAbsent(
                    type, each -> BuiltInRegistries.ENTITY_TYPE.getKey(each).toString());
            for (String name : hiddenTypes) {
                if (EntityTypeNames.matches(type, id, name)) {
                    return true;
                }
            }
        }
        for (GameplayTag tag : hiddenTags) {
            if (BodyTags.has(body, tag)) {
                return true;
            }
        }
        return false;
    }

    // ---- the wire ----

    /** The server to the player: a number or words on a body — its id, where, the number, the words, the classes. */
    static final String POP = "pop";

    @Override
    protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
        super.defineRpcs(builder);
        builder.as(DamageNumbersComponent.class)
                .client(
                        POP,
                        RpcArgs.of(
                                RpcArgTypes.INT,
                                RpcArgTypes.VEC3D,
                                RpcArgTypes.FLOAT,
                                RpcArgTypes.STRING,
                                RpcArgTypes.STRING),
                        (self, args, call) -> {
                            // the player's own copy switched off — by a script or a setting of theirs the server
                            // never heard — shows nothing, as its own Show Number does not
                            if (!self.isActive()) {
                                return;
                            }
                            Vector3d at = (Vector3d) args[1];
                            self.shown(new DamageNumbers.Pop(
                                    (Integer) args[0], at.x, at.y, at.z, (Float) args[2], (String) args[3], (String)
                                            args[4]));
                        });
    }

    /**
     * How a number looks and moves goes to the player whose body this is, and only to them: their machine draws by it,
     * so one a script changes on the server takes effect there. What is shown is the server's alone. Not saved: a world
     * loaded again has the prefab's.
     */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(DamageNumbersComponent.class)
                .utf("ui", ESStateField.OWNER, c -> c.ui.ref(), DamageNumbersComponent::setNumberUI)
                .varInt("motion", ESStateField.OWNER, c -> c.motion.ordinal(), (c, v) -> c.setMotion(motionOf(v)))
                .f32("scale", ESStateField.OWNER, c -> c.scale, DamageNumbersComponent::setScale)
                .f32("duration", ESStateField.OWNER, c -> c.duration, DamageNumbersComponent::setDuration)
                .f32("travel", ESStateField.OWNER, c -> c.travel, DamageNumbersComponent::setTravel)
                .f32("spread", ESStateField.OWNER, c -> c.spread, DamageNumbersComponent::setSpread)
                .f32("merge", ESStateField.OWNER, c -> c.mergeSeconds, DamageNumbersComponent::setMergeSeconds)
                .varInt("decimals", ESStateField.OWNER, c -> c.decimals, DamageNumbersComponent::setDecimals)
                .bool(
                        "shrink",
                        ESStateField.OWNER,
                        c -> c.shrinkWithDistance,
                        DamageNumbersComponent::setShrinkWithDistance)
                .varInt("max_shown", ESStateField.OWNER, c -> c.maxShown, DamageNumbersComponent::setMaxShown);
    }

    private static DamageNumberMotion motionOf(int ordinal) {
        DamageNumberMotion[] all = DamageNumberMotion.values();
        return ordinal >= 0 && ordinal < all.length ? all[ordinal] : DamageNumberMotion.POP;
    }

    private Configurator typeRow(Supplier<String> getter, Consumer<String> setter) {
        return new SearchComponentConfigurator<>("", getter, setter, new ActorClassFilter.TypeSearch(), true);
    }

    private String newType() {
        return ActorClassFilter.TypeSearch.PIG;
    }

    // ---- settings ----

    public boolean showDealt() {
        return showDealt;
    }

    public void setShowDealt(boolean show) {
        showDealt = show;
    }

    public boolean showTaken() {
        return showTaken;
    }

    public void setShowTaken(boolean show) {
        showTaken = show;
    }

    public boolean showOthers() {
        return showOthers;
    }

    public void setShowOthers(boolean show) {
        showOthers = show;
    }

    public boolean showHeals() {
        return showHeals;
    }

    public void setShowHeals(boolean show) {
        showHeals = show;
    }

    public boolean showBlocked() {
        return showBlocked;
    }

    public void setShowBlocked(boolean show) {
        showBlocked = show;
    }

    public boolean showImmune() {
        return showImmune;
    }

    public void setShowImmune(boolean show) {
        showImmune = show;
    }

    public float maxDistance() {
        return maxDistance;
    }

    public void setMaxDistance(float maxDistance) {
        if (Float.isFinite(maxDistance)) {
            this.maxDistance = Mth.clamp(maxDistance, 1f, 128f);
        }
    }

    /** Entity types and {@code #}tags of them shown no numbers; the list itself, to change. */
    public List<String> hiddenTypes() {
        return hiddenTypes;
    }

    /** Tags a body holding any of is shown no numbers; the container itself, to change. */
    public GameplayTagContainer hiddenTags() {
        return hiddenTags;
    }

    /** Tags an effect carrying any of makes its hit a critical one; the container itself, to change. */
    public GameplayTagContainer critTags() {
        return critTags;
    }

    public String blockedText() {
        return blockedText;
    }

    public void setBlockedText(String text) {
        blockedText = text == null ? "" : text;
    }

    public String parriedText() {
        return parriedText;
    }

    public void setParriedText(String text) {
        parriedText = text == null ? "" : text;
    }

    public String immuneText() {
        return immuneText;
    }

    public void setImmuneText(String text) {
        immuneText = text == null ? "" : text;
    }

    public AssetRef ui() {
        return ui;
    }

    public void setUi(AssetRef ui) {
        setNumberUI(ui == null ? "" : ui.ref());
    }

    /** The interface a number is drawn with. */
    @ScriptCallable(pure = true, keywords = "damage numbers")
    @ScriptPin(kind = "asset:" + ESAssetKinds.UI_ID)
    public String getNumberUI() {
        return ui.ref();
    }

    /**
     * Draws numbers with another interface from the next one shown.
     *
     * @param numberUI the interface; none, or one nobody has, draws the built-in
     */
    @ScriptCallable(keywords = "damage numbers")
    public void setNumberUI(@ScriptPin(kind = "asset:" + ESAssetKinds.UI_ID) String numberUI) {
        String next = numberUI == null ? "" : numberUI;
        if (!next.equals(this.ui.ref())) {
            this.ui = AssetRef.of(next);
            markStateDirty();
        }
    }

    /** How a number moves. */
    @ScriptCallable(pure = true, keywords = "damage numbers")
    public DamageNumberMotion getMotion() {
        return motion;
    }

    /**
     * Moves numbers another way from the next one shown.
     *
     * @param motion how they move; none pops
     */
    @ScriptCallable(keywords = "damage numbers")
    public void setMotion(@Nullable DamageNumberMotion motion) {
        DamageNumberMotion next = motion == null ? DamageNumberMotion.POP : motion;
        if (next != this.motion) {
            this.motion = next;
            markStateDirty();
        }
    }

    public float scale() {
        return scale;
    }

    public void setScale(float scale) {
        float next = Mth.clamp(scale, 0.25f, 4f);
        if (Float.isFinite(scale) && Float.compare(next, this.scale) != 0) {
            this.scale = next;
            markStateDirty();
        }
    }

    public float duration() {
        return duration;
    }

    public void setDuration(float duration) {
        float next = Mth.clamp(duration, 0.1f, 5f);
        if (Float.isFinite(duration) && Float.compare(next, this.duration) != 0) {
            this.duration = next;
            markStateDirty();
        }
    }

    public float travel() {
        return travel;
    }

    public void setTravel(float travel) {
        float next = Mth.clamp(travel, 0f, 200f);
        if (Float.isFinite(travel) && Float.compare(next, this.travel) != 0) {
            this.travel = next;
            markStateDirty();
        }
    }

    public float spread() {
        return spread;
    }

    public void setSpread(float spread) {
        float next = Mth.clamp(spread, 0f, 64f);
        if (Float.isFinite(spread) && Float.compare(next, this.spread) != 0) {
            this.spread = next;
            markStateDirty();
        }
    }

    public float mergeSeconds() {
        return mergeSeconds;
    }

    public void setMergeSeconds(float seconds) {
        float next = Mth.clamp(seconds, 0f, 5f);
        if (Float.isFinite(seconds) && Float.compare(next, this.mergeSeconds) != 0) {
            this.mergeSeconds = next;
            markStateDirty();
        }
    }

    public int decimals() {
        return decimals;
    }

    public void setDecimals(int decimals) {
        int next = Mth.clamp(decimals, 0, 2);
        if (next != this.decimals) {
            this.decimals = next;
            markStateDirty();
        }
    }

    public boolean shrinksWithDistance() {
        return shrinkWithDistance;
    }

    public void setShrinkWithDistance(boolean shrink) {
        if (shrink != shrinkWithDistance) {
            shrinkWithDistance = shrink;
            markStateDirty();
        }
    }

    public int maxShown() {
        return maxShown;
    }

    public void setMaxShown(int maxShown) {
        int next = Mth.clamp(maxShown, 1, 200);
        if (next != this.maxShown) {
            this.maxShown = next;
            markStateDirty();
        }
    }
}
