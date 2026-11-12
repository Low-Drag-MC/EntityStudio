package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A boss bar on the screens of those who see this body</b> — Minecraft's own, the wither's and the ender dragon's
 * ({@link ServerBossEvent}), as a component any body can carry (doc 52 §4.18.7). Unreal has none; a game draws its own.
 *
 * <ul>
 *   <li><b>What it says</b>: its title — the body's name when it has none — its colour and its look, and Minecraft's three
 *       switches (darken the sky, play the boss music, make fog).</li>
 *   <li><b>How full it is</b>: one attribute over another, read off the body's ability system — its health over its ceiling
 *       unless set otherwise; the body's own health over its own ceiling, for a living body with no ability system.</li>
 *   <li><b>Who sees it</b> ({@link Audience}): the players the body is sent to, as the wither's; those within a radius; or
 *       none of its own accord — and, whichever, every player a script added.</li>
 * </ul>
 *
 * <p>The server's: the bar is Minecraft's server-side boss event, which tells each player's client what to draw. A client's
 * copy of the component does nothing.
 *
 * <p>⚠️ Brought up to date once a server tick, after it ({@link #refreshAll}), rather than on its body's tick: a body
 * nothing ticks — beyond simulation distance, frozen — is still seen, and the wither's bar still leaves the screen of a
 * player who walks away from one, as its tracking says ({@code WitherBoss.stopSeenByPlayer}).
 */
@ScriptClass(category = "es_combat")
@EventBusSubscriber(modid = EntityStudio.MODID)
public class BossBarComponent extends ESComponent {

    public static final String TYPE = "boss_bar";

    /** Who sees the bar, of its own accord — a script can add anybody besides. */
    public enum Audience {
        /** The players the body is sent to — the ones near enough to see it, as the wither's bar. */
        TRACKING,
        /** The players within {@link #radius} blocks of it, in its level. */
        RADIUS,
        /** Nobody but those a script added. */
        SCRIPT
    }

    /** What it says; empty for the body's name. A language key is translated. */
    @Configurable(name = "es.boss_bar.title", tips = "es.boss_bar.title.tips")
    @ScriptProperty(getter = "title", setter = "setTitle")
    private String title = "";

    /** One of Minecraft's seven. */
    @Configurable(name = "es.boss_bar.color", tips = "es.boss_bar.color.tips")
    @ScriptProperty(getter = "color", setter = "setColor")
    private BossEvent.BossBarColor color = BossEvent.BossBarColor.PURPLE;

    /** Whole, or cut into 6, 10, 12 or 20 notches — what {@code /bossbar} calls its style. */
    @Configurable(name = "es.boss_bar.overlay", tips = "es.boss_bar.overlay.tips")
    @ScriptProperty(getter = "overlay", setter = "setOverlay")
    private BossEvent.BossBarOverlay overlay = BossEvent.BossBarOverlay.PROGRESS;

    /** Darkens the sky and the light for those who see it, as the wither's. */
    @Configurable(name = "es.boss_bar.darken_screen", tips = "es.boss_bar.darken_screen.tips")
    @ScriptProperty(getter = "darkenScreen", setter = "setDarkenScreen")
    private boolean darkenScreen;

    /** In the End, the dragon fight's music for those who see it, as the ender dragon's; Minecraft has none elsewhere. */
    @Configurable(name = "es.boss_bar.play_boss_music", tips = "es.boss_bar.play_boss_music.tips")
    @ScriptProperty(getter = "playBossMusic", setter = "setPlayBossMusic")
    private boolean playBossMusic;

    /** Thick fog for those who see it, as the ender dragon's. */
    @Configurable(name = "es.boss_bar.create_world_fog", tips = "es.boss_bar.create_world_fog.tips")
    @ScriptProperty(getter = "createWorldFog", setter = "setCreateWorldFog")
    private boolean createWorldFog;

    /** What fills it, over Max Attribute. */
    @Configurable(name = "es.boss_bar.progress_attribute", tips = "es.boss_bar.progress_attribute.tips")
    @ScriptProperty(getter = "progressAttribute", setter = "setProgressAttribute")
    private AttributeRef progressAttribute = AttributeRef.of(AttributeSets.HEALTH);

    /** What full is. */
    @Configurable(name = "es.boss_bar.max_attribute", tips = "es.boss_bar.max_attribute.tips")
    @ScriptProperty(getter = "maxAttribute", setter = "setMaxAttribute")
    private AttributeRef maxAttribute = AttributeRef.of(AttributeSets.MAX_HEALTH);

    /** Who sees it of its own accord; a script can add anybody besides. */
    @Configurable(name = "es.boss_bar.audience", tips = "es.boss_bar.audience.tips")
    @ScriptProperty(getter = "audience", setter = "setAudience")
    private Audience audience = Audience.TRACKING;

    /** How far the bar reaches in blocks, when its audience is those within a radius. */
    @Configurable(name = "es.boss_bar.radius", tips = "es.boss_bar.radius.tips")
    @ConfigNumber(
            range = {1f, 512f},
            wheel = 8f)
    @ScriptProperty(getter = "radius", setter = "setRadius")
    private float radius = 32f;

    /** Every bar switched on on the server, which {@link #refreshAll} brings up to date. */
    private static final Set<BossBarComponent> ON_THE_SERVER = new LinkedHashSet<>();

    /** The bar, on the server, from the first refresh after it is switched on until it is switched off. */
    @Nullable
    private transient ServerBossEvent bar;

    private transient boolean visible = true;
    /**
     * Who a script added, seen besides the audience until taken off — by who they are rather than by the player object, as
     * Minecraft's {@code /bossbar} keeps its players: a respawn makes a player a new object, and one who leaves and comes
     * back sees it again.
     */
    private final transient Set<UUID> added = new LinkedHashSet<>();
    /**
     * The player objects it should show to, by identity: Minecraft's entities are equal by id and a respawn hands the new
     * player the old one's, so by equality the bar would keep the old, removed object and never take the new one.
     */
    private final transient Set<ServerPlayer> wanted = Collections.newSetFromMap(new IdentityHashMap<>());

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        if (level() instanceof ServerLevel) {
            ON_THE_SERVER.add(this);
        }
    }

    @Override
    public void onDisable() {
        ON_THE_SERVER.remove(this);
        if (bar != null) {
            bar.removeAllPlayers();
            bar = null;
        }
        super.onDisable();
    }

    /** Every bar on the server brought up to date — what it says, how full it is and who sees it. */
    public static void refreshAll() {
        for (BossBarComponent switchedOn : ON_THE_SERVER) {
            switchedOn.refresh();
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        refreshAll();
    }

    private void refresh() {
        Entity host = hostEntity();
        if (host == null || !(host.level() instanceof ServerLevel level)) {
            return;
        }
        ServerBossEvent shown = bar;
        if (shown == null) {
            shown = bar = new ServerBossEvent(name(host), color, overlay);
            shown.setDarkenScreen(darkenScreen);
            shown.setPlayBossMusic(playBossMusic);
            shown.setCreateWorldFog(createWorldFog);
            shown.setVisible(visible);
        } else if (title.isEmpty() && !shown.getName().equals(host.getDisplayName())) {
            // the body renamed — a name tag
            shown.setName(host.getDisplayName());
        }
        float progress = progressOf(host);
        if (!Float.isNaN(progress) && progress != shown.getProgress()) {
            shown.setProgress(progress);
        }
        seeTo(shown, host, level);
    }

    /** {@link #seeTo} at once, for a change a script made — when there is a bar yet. */
    private void seeToNow() {
        Entity host = hostEntity();
        if (bar != null && host != null && host.level() instanceof ServerLevel level) {
            seeTo(bar, host, level);
        }
    }

    /** The players it should show to now, and only those — the old object of a respawned one taken off first. */
    private void seeTo(ServerBossEvent shown, Entity host, ServerLevel level) {
        wanted.clear();
        for (UUID id : added) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
            if (player != null) {
                wanted.add(player);
            }
        }
        switch (audience) {
            case TRACKING -> wanted.addAll(level.getChunkSource().chunkMap.getPlayersWatching(host));
            case RADIUS -> {
                double reach = (double) radius * radius;
                for (ServerPlayer player : level.players()) {
                    if (player.distanceToSqr(host) <= reach) {
                        wanted.add(player);
                    }
                }
            }
            case SCRIPT -> {}
        }
        for (ServerPlayer player : List.copyOf(shown.getPlayers())) {
            if (!wanted.contains(player)) {
                shown.removePlayer(player);
            }
        }
        for (ServerPlayer player : wanted) {
            if (!shown.getPlayers().contains(player)) {
                shown.addPlayer(player);
            }
        }
        wanted.clear();
    }

    /**
     * {@link #progressAttribute} over {@link #maxAttribute}, from 0 to 1 — the body's own health over its own ceiling when
     * those are the health pair and it has no ability system to read; NaN, left as it is, when there is nothing to read.
     */
    private float progressOf(Entity host) {
        AbilitySystemComponent system = AbilitySystems.of(host);
        if (system != null
                && system.attributes().has(progressAttribute.id())
                && system.attributes().has(maxAttribute.id())) {
            return fraction(system.attribute(progressAttribute.id()), system.attribute(maxAttribute.id()));
        }
        if (host instanceof LivingEntity living
                && AttributeSets.HEALTH.equals(progressAttribute.id())
                && AttributeSets.MAX_HEALTH.equals(maxAttribute.id())) {
            return fraction(living.getHealth(), living.getMaxHealth());
        }
        return Float.NaN;
    }

    private static float fraction(float value, float max) {
        return max > 0f ? Math.clamp(value / max, 0f, 1f) : 0f;
    }

    private Component name(Entity host) {
        return title.isEmpty() ? host.getDisplayName() : Component.translatable(title);
    }

    // ---- from a script ----

    /**
     * Shows the bar to {@code player} besides its audience, until taken off — Minecraft's {@code ServerBossEvent.addPlayer}.
     *
     * @param player who; nothing for anything but a player
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addPlayer(@Nullable Entity player) {
        if (player instanceof ServerPlayer serverPlayer && added.add(serverPlayer.getUUID())) {
            seeToNow();
        }
    }

    /**
     * Takes back what {@link #addPlayer} gave {@code player}: the bar goes from their screen unless its audience still
     * holds them.
     *
     * @param player who
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void removePlayer(@Nullable Entity player) {
        if (player instanceof ServerPlayer serverPlayer && added.remove(serverPlayer.getUUID())) {
            seeToNow();
        }
    }

    /** Takes back every player a script added; its audience still sees it. */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void removeAllPlayers() {
        added.clear();
        seeToNow();
    }

    /** Every player the bar is on the screen of now. */
    @ScriptCallable(pure = true)
    public List<Entity> getPlayers() {
        return bar == null ? List.of() : new ArrayList<>(bar.getPlayers());
    }

    /**
     * Hides or shows the bar to everybody it is on, without losing them — Minecraft's {@code setVisible}.
     *
     * @param visible shown; off, hidden
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void setVisible(boolean visible) {
        this.visible = visible;
        if (bar != null) {
            bar.setVisible(visible);
        }
    }

    /** Whether it is shown; hidden, it still keeps who it is on. */
    @ScriptCallable(pure = true)
    public boolean isVisible() {
        return visible;
    }

    /** How full it is now, 0 to 1. */
    @ScriptCallable(pure = true)
    public float getProgress() {
        return bar == null ? 1f : bar.getProgress();
    }

    // ---- what an author sets ----

    public String title() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title == null ? "" : title;
        Entity host = hostEntity();
        if (bar != null && host != null) {
            bar.setName(name(host));
        }
    }

    public BossEvent.BossBarColor color() {
        return color;
    }

    public void setColor(BossEvent.BossBarColor color) {
        this.color = color == null ? BossEvent.BossBarColor.PURPLE : color;
        if (bar != null) {
            bar.setColor(this.color);
        }
    }

    public BossEvent.BossBarOverlay overlay() {
        return overlay;
    }

    public void setOverlay(BossEvent.BossBarOverlay overlay) {
        this.overlay = overlay == null ? BossEvent.BossBarOverlay.PROGRESS : overlay;
        if (bar != null) {
            bar.setOverlay(this.overlay);
        }
    }

    public boolean darkenScreen() {
        return darkenScreen;
    }

    public void setDarkenScreen(boolean darkenScreen) {
        this.darkenScreen = darkenScreen;
        if (bar != null) {
            bar.setDarkenScreen(darkenScreen);
        }
    }

    public boolean playBossMusic() {
        return playBossMusic;
    }

    public void setPlayBossMusic(boolean playBossMusic) {
        this.playBossMusic = playBossMusic;
        if (bar != null) {
            bar.setPlayBossMusic(playBossMusic);
        }
    }

    public boolean createWorldFog() {
        return createWorldFog;
    }

    public void setCreateWorldFog(boolean createWorldFog) {
        this.createWorldFog = createWorldFog;
        if (bar != null) {
            bar.setCreateWorldFog(createWorldFog);
        }
    }

    public AttributeRef progressAttribute() {
        return progressAttribute;
    }

    public void setProgressAttribute(AttributeRef progressAttribute) {
        this.progressAttribute = progressAttribute == null ? AttributeRef.EMPTY : progressAttribute;
    }

    public AttributeRef maxAttribute() {
        return maxAttribute;
    }

    public void setMaxAttribute(AttributeRef maxAttribute) {
        this.maxAttribute = maxAttribute == null ? AttributeRef.EMPTY : maxAttribute;
    }

    public Audience audience() {
        return audience;
    }

    public void setAudience(Audience audience) {
        this.audience = audience == null ? Audience.TRACKING : audience;
    }

    public float radius() {
        return radius;
    }

    public void setRadius(float radius) {
        if (Float.isFinite(radius)) {
            this.radius = Math.clamp(radius, 1f, 512f);
        }
    }
}
