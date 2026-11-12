package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.BossBarComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A boss bar</b> (doc 52 §4.18.7): Minecraft's own, on the screens of the players a body's {@link BossBarComponent}
 * shows it to — how full it is, what it says, and who sees it.
 *
 * <p>Read where a player reads it. Each player here is a real one in the level, over a connection whose packets the test
 * reads back, and what its screen draws is what those packets say: the client's half, {@code BossHealthOverlay.update},
 * replayed ({@link Screen}). The bodies are pigs with the bar on a prefab.
 *
 * <p>⚠️ Every test but one does its whole work inside its first tick — the body's tree ticked by hand, then the server's
 * pass over the bars ({@link #tick}) — and takes its players and its pig out of the level before it ends, passed or
 * failed: GameTest lays these one-block tests a few blocks apart, so a player left standing would be within a neighbour's
 * radius. The one that needs the server's own ticks — the players a body is sent to — has a batch to itself.
 */
@GameTestHolder(EntityStudio.MODID)
public class BossBarGameTest {

    private static final String BATCH = "boss_bar";
    private static final String TRACKING_BATCH = "boss_bar_tracking";
    private static final float EPS = 1e-4f;

    /** The players made here, until they are taken out of the level. */
    private static final List<ServerPlayer> MADE = new ArrayList<>();

    private static int made;
    /** The tracking test's pig, taken away after its batch whatever happened. */
    @Nullable
    private static Pig trackingPig;

    // ---- a player's screen ----

    /** One bar as a client draws it. */
    private static final class Drawn {
        Component name;
        float progress;
        BossEvent.BossBarColor color;
        BossEvent.BossBarOverlay overlay;
        boolean darkenScreen;
        boolean playMusic;
        boolean createWorldFog;
    }

    /**
     * <b>One player's screen</b>: the bars its client draws, from the boss bar packets its connection was handed — the
     * client's {@code BossHealthOverlay.update}, which keeps one bar per id an add gave it and takes it away on a remove.
     *
     * <p>An update for a bar the client was never given is a crash there ({@code events.get(id)} is null), so it is a
     * failure here, and so is a remove of one it does not have.
     */
    private static final class Screen implements ClientboundBossEventPacket.Handler {
        ServerPlayer player;
        private final EmbeddedChannel channel;
        private final Map<UUID, Drawn> bars = new LinkedHashMap<>();
        private final List<String> wrong = new ArrayList<>();
        /** Every boss bar packet it was sent, and every add among them. */
        private int packets;

        private int adds;

        Screen(ServerPlayer player, EmbeddedChannel channel) {
            this.player = player;
            this.channel = channel;
        }

        /** The bars drawn after everything sent so far; a chunk batch is acknowledged as a client does. */
        Collection<Drawn> bars() {
            channel.flushOutbound();
            for (Object sent; (sent = channel.readOutbound()) != null; ) {
                if (sent instanceof ClientboundBossEventPacket packet) {
                    packets++;
                    packet.dispatch(this);
                } else if (sent instanceof ClientboundChunkBatchFinishedPacket) {
                    player.connection.handleChunkBatchReceived(new ServerboundChunkBatchReceivedPacket(64f));
                }
            }
            if (!wrong.isEmpty()) {
                throw new GameTestAssertException(player.getGameProfile().getName() + " was told " + wrong);
            }
            return bars.values();
        }

        /** The one bar drawn; a failure when there is none or there are several. */
        Drawn bar(String when) {
            Collection<Drawn> drawn = bars();
            if (drawn.size() != 1) {
                throw new GameTestAssertException(when + ": " + drawn.size() + " bars drawn, not one");
            }
            return drawn.iterator().next();
        }

        boolean drawsNone() {
            return bars().isEmpty();
        }

        /** The boss bar packets it has been sent so far. */
        int packets() {
            bars();
            return packets;
        }

        int adds() {
            bars();
            return adds;
        }

        @Override
        public void add(
                UUID id,
                Component name,
                float progress,
                BossEvent.BossBarColor color,
                BossEvent.BossBarOverlay overlay,
                boolean darkenScreen,
                boolean playMusic,
                boolean createWorldFog) {
            adds++;
            Drawn drawn = new Drawn();
            drawn.name = name;
            drawn.progress = progress;
            drawn.color = color;
            drawn.overlay = overlay;
            drawn.darkenScreen = darkenScreen;
            drawn.playMusic = playMusic;
            drawn.createWorldFog = createWorldFog;
            bars.put(id, drawn);
        }

        @Override
        public void remove(UUID id) {
            if (bars.remove(id) == null) {
                wrong.add("to remove a bar it did not have");
            }
        }

        @Override
        public void updateProgress(UUID id, float progress) {
            Drawn drawn = drawn(id, "progress");
            if (drawn != null) {
                drawn.progress = progress;
            }
        }

        @Override
        public void updateName(UUID id, Component name) {
            Drawn drawn = drawn(id, "name");
            if (drawn != null) {
                drawn.name = name;
            }
        }

        @Override
        public void updateStyle(UUID id, BossEvent.BossBarColor color, BossEvent.BossBarOverlay overlay) {
            Drawn drawn = drawn(id, "style");
            if (drawn != null) {
                drawn.color = color;
                drawn.overlay = overlay;
            }
        }

        @Override
        public void updateProperties(UUID id, boolean darkenScreen, boolean playMusic, boolean createWorldFog) {
            Drawn drawn = drawn(id, "properties");
            if (drawn != null) {
                drawn.darkenScreen = darkenScreen;
                drawn.playMusic = playMusic;
                drawn.createWorldFog = createWorldFog;
            }
        }

        private Drawn drawn(UUID id, String what) {
            Drawn drawn = bars.get(id);
            if (drawn == null) {
                wrong.add("the " + what + " of a bar it did not have");
            }
            return drawn;
        }
    }

    /**
     * A player in the level at ({@code x}, 2, {@code z}) of the test, in creative so that nothing there hurts it —
     * {@code makeMockServerPlayerInLevel}, keeping the channel its packets go down.
     */
    private static Screen player(GameTestHelper helper, double x, double z) {
        return join(helper, new GameProfile(UUID.randomUUID(), "esbar" + made++), x, z);
    }

    /** {@code profile} joining the server over a new connection, at ({@code x}, 2, {@code z}) of the test. */
    private static Screen join(GameTestHelper helper, GameProfile profile, double x, double z) {
        ServerLevel level = helper.getLevel();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        ServerPlayer player =
                new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        MADE.add(player);
        player.setGameMode(GameType.CREATIVE);
        Screen screen = new Screen(player, channel);
        moveTo(helper, screen, x, z);
        return screen;
    }

    /** Puts the player at ({@code x}, 2, {@code z}) of the test, and tells the level so, as its client's move would. */
    private static void moveTo(GameTestHelper helper, Screen screen, double x, double z) {
        Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
        screen.player.teleportTo(helper.getLevel(), at.x, at.y, at.z, 0f, 0f);
        helper.getLevel().getChunkSource().move(screen.player);
    }

    /** Out of the level — every player this class made that still is. */
    private static void leave(ServerLevel level) {
        for (ServerPlayer player : MADE) {
            ServerPlayer now = level.getServer().getPlayerList().getPlayer(player.getUUID());
            if (now != null) {
                level.getServer().getPlayerList().remove(now);
            }
        }
        MADE.clear();
    }

    @AfterBatch(batch = BATCH)
    public static void leaveAfterTheBatch(ServerLevel level) {
        leave(level);
    }

    @AfterBatch(batch = TRACKING_BATCH)
    public static void leaveAfterTheTrackingBatch(ServerLevel level) {
        if (trackingPig != null) {
            trackingPig.discard();
            trackingPig = null;
        }
        leave(level);
    }

    // ---- the body ----

    /** A pig of twenty health at (1, 2, 1) carrying the bar {@code setUp} sets, and an ability system with {@code system}. */
    private static BossBarComponent body(
            GameTestHelper helper, Pig pig, boolean system, Consumer<BossBarComponent> setUp) {
        var instance = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("boss");
            if (system) {
                root.addComponent(new AbilitySystemComponent());
            }
            BossBarComponent bar = new BossBarComponent();
            setUp.accept(bar);
            root.addComponent(bar);
            return root;
        });
        assertTrue(helper, "the tree built", instance != null);
        return instance.root().getComponent(BossBarComponent.class);
    }

    private static Pig pig(GameTestHelper helper) {
        return withPlayerHealth(ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1)));
    }

    /** The body's tree ticked, then the server's pass over the bars that follows it every tick. */
    private static void tick(Entity body) {
        ESLevelRuntime.tick(body);
        BossBarComponent.refreshAll();
    }

    /** The test's work, then its pig and its players out of the level whatever happened. */
    private static void inOneTick(GameTestHelper helper, Pig pig, Runnable work) {
        try {
            work.run();
        } finally {
            pig.discard();
            leave(helper.getLevel());
        }
        helper.succeed();
    }

    // ---- how full ----

    /**
     * ⭐ <b>A body's health over its ceiling</b>, read off its ability system: three quarters at fifteen of twenty, to the
     * players who see it — and a tick in which nothing changed tells them nothing.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void itShowsTheBodysHealthOverItsCeiling(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper);
        inOneTick(helper, pig, () -> {
            Screen near = player(helper, 2.5, 1.5);
            BossBarComponent bar = body(helper, pig, true, b -> {
                b.setAudience(BossBarComponent.Audience.RADIUS);
                b.setRadius(4f);
            });
            pig.setHealth(15f);
            tick(pig);
            assertEq(helper, "⭐ three quarters at fifteen", 0.75f, near.bar("at fifteen").progress, EPS);
            assertEq(helper, "and the component says so", 0.75f, bar.getProgress(), EPS);

            pig.setHealth(5f);
            tick(pig);
            assertEq(helper, "⭐ a quarter at five", 0.25f, near.bar("at five").progress, EPS);

            int sent = near.packets();
            tick(pig);
            tick(pig);
            assertEq(helper, "⭐ two ticks with nothing changed: nothing sent", sent, near.packets());
        });
    }

    /** <b>Any two attributes</b>: stamina over its ceiling, for a bar that is not health. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void itShowsAnyPairOfAttributes(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper);
        inOneTick(helper, pig, () -> {
            Screen near = player(helper, 2.5, 1.5);
            BossBarComponent bar = body(helper, pig, true, b -> {
                b.setAudience(BossBarComponent.Audience.RADIUS);
                b.setRadius(4f);
                b.setProgressAttribute(AttributeRef.of(AttributeSets.STAMINA));
                b.setMaxAttribute(AttributeRef.of(AttributeSets.MAX_STAMINA));
            });
            AbilitySystems.of(pig).attributes().setBase(AttributeSets.STAMINA, 5f);
            pig.setHealth(15f);
            tick(pig);
            assertEq(helper, "⭐ five stamina of twenty, whatever the health", 0.25f, near.bar("stamina").progress, EPS);
            assertEq(helper, "and the component says so", 0.25f, bar.getProgress(), EPS);
        });
    }

    /**
     * <b>No ability system: the body's own health over its own ceiling</b>, which a living body has of itself — and a
     * pair there is nothing to read for leaves the bar where it was rather than emptying it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void withNoAbilitySystemItShowsTheBodysOwnHealth(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper);
        inOneTick(helper, pig, () -> {
            Screen near = player(helper, 2.5, 1.5);
            BossBarComponent bar = body(helper, pig, false, b -> {
                b.setAudience(BossBarComponent.Audience.RADIUS);
                b.setRadius(4f);
            });
            assertTrue(helper, "no ability system on it", AbilitySystems.of(pig) == null);
            pig.setHealth(4f);
            tick(pig);
            assertEq(helper, "⭐ its own four of twenty", 0.2f, near.bar("its own health").progress, EPS);

            bar.setProgressAttribute(AttributeRef.of(AttributeSets.STAMINA));
            pig.setHealth(10f);
            tick(pig);
            assertEq(helper, "⭐ nothing to read: left where it was", 0.2f, near.bar("nothing to read").progress, EPS);
        });
    }

    // ---- who sees it ----

    /**
     * ⭐ <b>Those within the radius</b>, and only those — 3.6 blocks off is in a radius of four, 4.5 is not: one stepping
     * in sees it at the next tick, one stepping out stops — the server's pass alone, with the body not ticked at all, as
     * one beyond simulation distance is not.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theRadiusAudienceIsThosePlayersWithinIt(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper);
        inOneTick(helper, pig, () -> {
            // the pig stands at (1.5, 1.5): (4.5, 3.5) is √13 ≈ 3.61 off, (5.5, 3.5) is √20 ≈ 4.47
            Screen in = player(helper, 4.5, 3.5);
            Screen out = player(helper, 5.5, 3.5);
            BossBarComponent bar = body(helper, pig, true, b -> {
                b.setAudience(BossBarComponent.Audience.RADIUS);
                b.setRadius(4f);
            });
            tick(pig);
            in.bar("3.6 blocks off, within four");
            assertTrue(helper, "⭐ 4.5 blocks off, not", out.drawsNone());
            assertTrue(
                    helper,
                    "the component says the same",
                    bar.getPlayers().size() == 1 && bar.getPlayers().get(0) == in.player);

            moveTo(helper, out, 1.5, 3.5);
            moveTo(helper, in, 5.5, 3.5);
            BossBarComponent.refreshAll();
            out.bar("⭐ stepped in, the body not ticked");
            assertTrue(helper, "⭐ and the one that stepped out stopped seeing it", in.drawsNone());
        });
    }

    /**
     * ⭐ <b>Those a script added</b>, whichever the audience — a script-only bar shows to nobody else — at once, until
     * taken back; taking back one the audience holds anyway leaves it on their screen, untouched. Anything that is not a
     * player is no-one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptAddsAndTakesBackPlayersBesidesTheAudience(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper);
        inOneTick(helper, pig, () -> {
            Screen near = player(helper, 2.5, 1.5);
            Screen far = player(helper, 6.5, 5.5);
            Screen other = player(helper, 6.5, 1.5);
            BossBarComponent bar = body(helper, pig, true, b -> b.setAudience(BossBarComponent.Audience.SCRIPT));
            tick(pig);
            assertTrue(helper, "⭐ script only: nobody, near or not", near.drawsNone() && far.drawsNone());

            bar.addPlayer(far.player);
            bar.addPlayer(other.player);
            bar.addPlayer(pig);
            far.bar("⭐ added — at once");
            tick(pig);
            far.bar("and still, a tick on");
            other.bar("the second added");
            assertTrue(
                    helper,
                    "the pig is nobody, and the one not added sees nothing: " + bar.getPlayers(),
                    bar.getPlayers().size() == 2 && near.drawsNone());

            bar.removePlayer(far.player);
            assertTrue(helper, "⭐ taken back — at once", far.drawsNone());
            other.bar("the other still sees it");

            bar.setAudience(BossBarComponent.Audience.RADIUS);
            bar.setRadius(4f);
            bar.addPlayer(near.player);
            bar.addPlayer(far.player);
            far.bar("⭐ added, seen beyond the radius");
            tick(pig);
            near.bar("within the radius");
            int sent = near.packets();
            bar.removePlayer(near.player);
            near.bar("⭐ taken back, but within the radius: still seen");
            assertEq(helper, "⭐ and not taken off its screen in between", sent, near.packets());

            bar.removeAllPlayers();
            assertTrue(helper, "⭐ all taken back — at once: only the radius's", far.drawsNone() && other.drawsNone());
            near.bar("the radius's");
            assertEq(helper, "the radius's untouched", sent, near.packets());
        });
    }

    /**
     * ⭐ <b>An added player keeps it through a respawn</b> — a respawn makes them a new player object (with the old one's
     * entity id, so the two are equal to Minecraft), and Minecraft's own {@code /bossbar} keeps its players by who they
     * are. The bar is shown to the new object, not left on the removed one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAddedPlayerKeepsItThroughARespawn(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper);
        inOneTick(helper, pig, () -> {
            Screen added = player(helper, 6.5, 5.5);
            BossBarComponent bar = body(helper, pig, true, b -> b.setAudience(BossBarComponent.Audience.SCRIPT));
            bar.addPlayer(added.player);
            tick(pig);
            added.bar("added");

            // as a client asks: dead, then the respawn button
            ServerPlayer before = added.player;
            before.setHealth(0f);
            before.connection.handleClientCommand(
                    new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            added.player = before.connection.player;
            MADE.add(added.player);
            assertTrue(helper, "a new player object, as a respawn makes", added.player != before && before.isRemoved());
            int adds = added.adds();
            tick(pig);
            assertTrue(
                    helper,
                    "⭐ shown to the new object, not the removed one: " + bar.getPlayers(),
                    bar.getPlayers().size() == 1 && bar.getPlayers().get(0) == added.player);
            assertEq(helper, "⭐ given to its client again, through the new one", adds + 1, added.adds());
            added.bar("respawned, still added");

            bar.removePlayer(added.player);
            assertTrue(helper, "and the new one is who a script takes back", added.drawsNone());
        });
    }

    /**
     * ⭐ <b>An added player who leaves and comes back sees it again</b> — the same player on a new connection, as
     * Minecraft's own {@code /bossbar} shows its players again when they join.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAddedPlayerWhoComesBackSeesItAgain(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper);
        inOneTick(helper, pig, () -> {
            Screen added = player(helper, 6.5, 5.5);
            BossBarComponent bar = body(helper, pig, true, b -> b.setAudience(BossBarComponent.Audience.SCRIPT));
            bar.addPlayer(added.player);
            tick(pig);
            added.bar("added");

            helper.getLevel().getServer().getPlayerList().remove(added.player);
            tick(pig);
            assertTrue(
                    helper,
                    "gone, so shown to nobody: " + bar.getPlayers(),
                    bar.getPlayers().isEmpty());

            Screen back = join(helper, added.player.getGameProfile(), 6.5, 5.5);
            tick(pig);
            back.bar("⭐ back, on a new connection");
            assertTrue(
                    helper,
                    "the one that came back is who it shows to",
                    bar.getPlayers().size() == 1 && bar.getPlayers().get(0) == back.player);
        });
    }

    // ---- what it says ----

    /**
     * ⭐ <b>The body's name, until it is given a title</b> — its name tag's when it gets one, at the next tick; a title is a
     * language key, translated on the client; an empty one is the name again. The look and Minecraft's three switches go
     * out as set on the prefab, and as a script changes them.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void itSaysTheBodysNameOrItsTitleAndLooksAsSet(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper);
        inOneTick(helper, pig, () -> {
            Screen near = player(helper, 2.5, 1.5);
            BossBarComponent bar = body(helper, pig, true, b -> {
                b.setAudience(BossBarComponent.Audience.RADIUS);
                b.setRadius(4f);
                b.setColor(BossEvent.BossBarColor.RED);
                b.setOverlay(BossEvent.BossBarOverlay.NOTCHED_10);
                b.setDarkenScreen(true);
                b.setCreateWorldFog(true);
            });
            tick(pig);
            Drawn drawn = near.bar("set on the prefab");
            assertEq(helper, "⭐ the body's name", pig.getDisplayName().getString(), drawn.name.getString());
            assertEq(helper, "red", BossEvent.BossBarColor.RED, drawn.color);
            assertEq(helper, "ten notches", BossEvent.BossBarOverlay.NOTCHED_10, drawn.overlay);
            assertTrue(
                    helper,
                    "the sky darkened and fog made, no music",
                    drawn.darkenScreen && drawn.createWorldFog && !drawn.playMusic);

            pig.setCustomName(Component.literal("Ares"));
            tick(pig);
            assertEq(
                    helper,
                    "⭐ a name tag, at the next tick",
                    "Ares",
                    near.bar("named").name.getString());

            bar.setTitle("estest.boss_bar.title");
            drawn = near.bar("titled");
            assertTrue(
                    helper,
                    "⭐ a title is a language key: " + drawn.name,
                    drawn.name.getContents() instanceof TranslatableContents key
                            && key.getKey().equals("estest.boss_bar.title"));
            tick(pig);
            assertTrue(
                    helper,
                    "and stays one while the body keeps its name",
                    near.bar("a tick on").name.getContents() instanceof TranslatableContents);
            bar.setTitle("");
            assertEq(
                    helper,
                    "empty: the name again",
                    "Ares",
                    near.bar("untitled").name.getString());

            bar.setColor(BossEvent.BossBarColor.GREEN);
            bar.setOverlay(BossEvent.BossBarOverlay.PROGRESS);
            bar.setDarkenScreen(false);
            bar.setPlayBossMusic(true);
            drawn = near.bar("changed by a script");
            assertTrue(
                    helper,
                    "⭐ as a script changes them",
                    drawn.color == BossEvent.BossBarColor.GREEN
                            && drawn.overlay == BossEvent.BossBarOverlay.PROGRESS
                            && !drawn.darkenScreen
                            && drawn.playMusic
                            && drawn.createWorldFog);
        });
    }

    // ---- on and off ----

    /**
     * ⭐ <b>Hidden, it keeps who it is shown to</b> — Minecraft's {@code setVisible}: off every screen, and one stepping into
     * the radius meanwhile is held but shown nothing; shown again, on every screen it holds.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void hiddenItKeepsWhoItIsShownTo(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper);
        inOneTick(helper, pig, () -> {
            Screen near = player(helper, 2.5, 1.5);
            Screen later = player(helper, 6.5, 5.5);
            BossBarComponent bar = body(helper, pig, true, b -> {
                b.setAudience(BossBarComponent.Audience.RADIUS);
                b.setRadius(4f);
            });
            tick(pig);
            near.bar("shown");

            bar.setVisible(false);
            assertTrue(helper, "⭐ hidden: off the screen at once", near.drawsNone() && !bar.isVisible());
            moveTo(helper, later, 1.5, 3.5);
            tick(pig);
            assertTrue(
                    helper,
                    "⭐ still held, both: " + bar.getPlayers(),
                    bar.getPlayers().size() == 2);
            assertTrue(helper, "and drawn by neither", near.drawsNone() && later.drawsNone());

            bar.setVisible(true);
            near.bar("⭐ shown again");
            later.bar("⭐ and to the one held meanwhile");
        });
    }

    /**
     * ⭐ <b>Switched off, it is off every screen</b>; switched back on, it is back on the audience's and on those a script
     * had added — they were not forgotten — and hidden while it was off, it comes back hidden, holding them all.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void switchedOffItIsOffEveryScreenAndBackAfter(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper);
        inOneTick(helper, pig, () -> {
            Screen near = player(helper, 2.5, 1.5);
            Screen added = player(helper, 6.5, 5.5);
            BossBarComponent bar = body(helper, pig, true, b -> {
                b.setAudience(BossBarComponent.Audience.RADIUS);
                b.setRadius(4f);
            });
            bar.addPlayer(added.player);
            tick(pig);
            near.bar("the radius's");
            added.bar("the script's");

            bar.setEnabled(false);
            assertTrue(helper, "⭐ off: off every screen", near.drawsNone() && added.drawsNone());
            tick(pig);
            assertTrue(
                    helper,
                    "and stays off",
                    near.drawsNone() && added.drawsNone() && bar.getPlayers().isEmpty());

            bar.setEnabled(true);
            tick(pig);
            near.bar("⭐ back on the radius's");
            added.bar("⭐ and on the one the script added");

            bar.setEnabled(false);
            bar.setVisible(false);
            bar.setEnabled(true);
            tick(pig);
            assertTrue(helper, "⭐ hidden while off: back hidden", near.drawsNone() && added.drawsNone());
            assertTrue(
                    helper,
                    "⭐ holding both: " + bar.getPlayers(),
                    bar.getPlayers().size() == 2);
            bar.setVisible(true);
            near.bar("shown, the radius's");
            added.bar("shown, the script's");
        });
    }

    /**
     * ⭐ <b>A dead body's bar is empty</b>, and stays on the screen while the body is there to see; when Minecraft takes the
     * body away, the bar goes with it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDeadBodysBarIsEmptyAndGoesWithIt(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper);
        inOneTick(helper, pig, () -> {
            Screen near = player(helper, 2.5, 1.5);
            body(helper, pig, true, b -> {
                b.setAudience(BossBarComponent.Audience.RADIUS);
                b.setRadius(4f);
            });
            tick(pig);
            near.bar("alive");

            pig.hurt(pig.damageSources().generic(), 1000f);
            assertTrue(helper, "dead", pig.isDeadOrDying());
            tick(pig);
            assertEq(helper, "⭐ empty, still drawn", 0f, near.bar("dead").progress, EPS);

            // Minecraft's own, at the end of its dying second: LivingEntity.tickDeath
            pig.remove(Entity.RemovalReason.KILLED);
            assertTrue(helper, "⭐ the body gone, the bar gone", near.drawsNone());
        });
    }

    /**
     * ⭐ <b>The players the body is sent to</b> — the wither's bar, and the default: a player near enough to be sent the body
     * sees it, one it is not sent to does not — however near, with the radius at 512 — and one that walks out of range
     * stops. While it is sent the body, the other two audiences still decide: script only, it is not shown; a radius of
     * one, it is not either.
     *
     * <p>⚠️ The server's own ticks, the only test here that needs them: being sent a body waits for the chunk it stands in
     * to reach the player's client, and that client acknowledging it. The players here acknowledge each batch of chunks as a
     * client does, and are moved as their client's move would.
     */
    @GameTest(template = "empty", batch = TRACKING_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void theTrackingAudienceIsThePlayersTheBodyIsSentTo(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper);
        trackingPig = pig;
        Screen near = player(helper, 3.5, 2.5);
        Screen far = player(helper, 200.5, 1.5);
        BossBarComponent bar = body(helper, pig, true, b -> b.setRadius(512f));
        ServerLevel level = helper.getLevel();
        helper.onEachTick(() -> {
            for (Screen screen : List.of(near, far)) {
                if (!screen.player.isRemoved()) {
                    screen.bars();
                    level.getChunkSource().move(screen.player);
                }
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        level.getChunkSource().chunkMap.getPlayersWatching(pig).contains(near.player),
                        "the pig is sent to the near player"))
                .thenWaitUntil(() -> helper.assertTrue(near.bars().size() == 1, "⭐ and the bar is on its screen"))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "the pig's",
                            pig.getDisplayName().getString(),
                            near.bar("sent").name.getString());
                    assertTrue(
                            helper,
                            "⭐ not on the screen of one the pig is not sent to, 199 blocks off",
                            !level.getChunkSource()
                                            .chunkMap
                                            .getPlayersWatching(pig)
                                            .contains(far.player)
                                    && far.drawsNone());
                    bar.setAudience(BossBarComponent.Audience.SCRIPT);
                })
                .thenWaitUntil(() -> helper.assertTrue(near.bars().isEmpty(), "⭐ sent the pig, but script only: off"))
                .thenExecute(() -> {
                    bar.setAudience(BossBarComponent.Audience.RADIUS);
                    bar.setRadius(1f);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "⭐ sent the pig, but beyond a radius of one: still off",
                            near.drawsNone()
                                    && level.getChunkSource()
                                            .chunkMap
                                            .getPlayersWatching(pig)
                                            .contains(near.player));
                    bar.setAudience(BossBarComponent.Audience.TRACKING);
                    bar.setRadius(512f);
                })
                .thenWaitUntil(() -> helper.assertTrue(near.bars().size() == 1, "tracking again: on"))
                .thenExecute(() -> moveTo(helper, near, 120.5, 1.5))
                .thenWaitUntil(() -> helper.assertTrue(near.bars().isEmpty(), "⭐ walked out of range: off its screen"))
                .thenExecute(() -> {
                    pig.discard();
                    trackingPig = null;
                    leave(level);
                })
                .thenSucceed();
    }

    // ---- saved ----

    /** <b>What an author set is saved and read back</b>, the attribute pair and the vanilla enums with it. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatAnAuthorSetIsSavedAndReadBack(GameTestHelper helper) {
        BossBarComponent bar = new BossBarComponent();
        bar.setTitle("estest.boss_bar.saved");
        bar.setColor(BossEvent.BossBarColor.YELLOW);
        bar.setOverlay(BossEvent.BossBarOverlay.NOTCHED_12);
        bar.setDarkenScreen(true);
        bar.setPlayBossMusic(true);
        bar.setCreateWorldFog(true);
        bar.setProgressAttribute(AttributeRef.of(AttributeSets.STAMINA));
        bar.setMaxAttribute(AttributeRef.of(AttributeSets.MAX_STAMINA));
        bar.setAudience(BossBarComponent.Audience.RADIUS);
        bar.setRadius(12f);

        BossBarComponent read = new BossBarComponent();
        read.deserialize(bar.serialize());

        assertEq(helper, "title", "estest.boss_bar.saved", read.title());
        assertEq(helper, "colour", BossEvent.BossBarColor.YELLOW, read.color());
        assertEq(helper, "overlay", BossEvent.BossBarOverlay.NOTCHED_12, read.overlay());
        assertTrue(helper, "the three switches", read.darkenScreen() && read.playBossMusic() && read.createWorldFog());
        assertEq(
                helper,
                "⭐ the attribute filling it",
                AttributeSets.STAMINA,
                read.progressAttribute().id());
        assertEq(
                helper,
                "⭐ and the one it is over",
                AttributeSets.MAX_STAMINA,
                read.maxAttribute().id());
        assertEq(helper, "audience", BossBarComponent.Audience.RADIUS, read.audience());
        assertEq(helper, "radius", 12f, read.radius(), EPS);
        helper.succeed();
    }
}
