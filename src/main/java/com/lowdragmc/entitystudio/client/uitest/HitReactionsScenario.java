package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.runtime.VanillaHitReactions;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.dev.LooksCommand;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.combat.BodyPresets;
import com.lowdragmc.entitystudio.runtime.combat.BodyTags;
import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent;
import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent.Side;
import com.lowdragmc.entitystudio.runtime.entity.DefaultMounts;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerMontages;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What a body does when it is hit, seen on a client: the built-in player flinching by the side the blow came from, over
 * whatever it is doing, and lying on the ground and getting up as the server has it; a body Minecraft draws leaning away
 * and back, held leaning, lying down and dying there, its name staying where it is.
 */
@LDLRegisterClient(
        name = "es_hit_reactions",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class HitReactionsScenario implements UIScenario {

    private static final String WORN = "es.hit.worn";
    private static final String HUSK = "es.hit.husk";
    private static final String SPIDER = "es.hit.spider";
    private static final String DIFFICULTY = "es.hit.difficulty";
    private static final String BEFORE = "es.hit.before";
    private static final List<String> BODIES = List.of(WORN, HUSK, SPIDER);
    private static final String BEHIND = "es.hit.behind";
    private static final String LED = "es.hit.led";
    private static final String HORSE = "es.hit.horse";
    private static final String RIDER = "es.hit.rider";
    private static final List<String> BEHIND_BODIES = List.of(BEHIND, LED, HORSE, RIDER);
    private static final ResourceLocation WEAPON =
            ResourceLocation.fromNamespaceAndPath("estest", "hit_reactions_weapon");

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime")
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardownServer("the bodies gone", sc -> {
            if (sc.get(DIFFICULTY) instanceof Difficulty was) {
                sc.server().setDifficulty(was, true);
            }
            for (String key :
                    Stream.concat(BODIES.stream(), BEHIND_BODIES.stream()).toList()) {
                Integer id = sc.get(key);
                var entity = id == null ? null : sc.level().getEntity(id);
                if (entity != null) {
                    entity.discard();
                }
            }
        });
        s.teardown("bodies tilt as made", ctx -> {
            ESClientConfig.setVanillaHitTilt(1.0);
            leaveOut(List.of());
        });
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.untilEntitiesTick(s, 8);
        s.server("bodies in front, facing south", sc -> {
            sc.put(DIFFICULTY, sc.level().getDifficulty());
            sc.server().setDifficulty(Difficulty.NORMAL, true);
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 180f, 10f);
            Vec3 at = player.position();
            stand(sc, WORN, EntityType.HUSK, at.add(-2.5, 0, -4));
            command(sc, "es mount " + body(sc, WORN).getStringUUID() + " " + ESMount.BODY + " " + PlayerPrefab.ID);
            stand(sc, HUSK, EntityType.HUSK, at.add(0, 0, -4));
            body(sc, HUSK).setCustomName(Component.literal("Named"));
            body(sc, HUSK).setCustomNameVisible(true);
            stand(sc, SPIDER, EntityType.SPIDER, at.add(2.5, 0, -4));
        });
        s.timeoutMs(20_000)
                .waitUntil(
                        "they are here, and the player's model posed",
                        ctx -> body(ctx, HUSK) != null
                                && body(ctx, SPIDER) != null
                                && body(ctx, WORN) != null
                                && ESEntityRuntime.bodyTree(body(ctx, WORN)) != null
                                && bone(ctx, "head").y > 1.2f);
        s.waitMs(500);

        flinches(s);
        turnedDown(s);
        wielding(s);
        givenByKind(s);
        down(s);
        others(s);
        behindTheView(s);
        dying(s);
    }

    /** Bodies the view is turned away from, so that nothing draws them but the asking here. */
    private static void behindTheView(ScenarioBuilder s) {
        s.server("bodies behind", sc -> {
            Vec3 at = sc.player().position();
            stand(sc, BEHIND, EntityType.HUSK, at.add(-3, 0, 6));
            stand(sc, LED, EntityType.COW, at.add(0, 0, 6));
            ((Mob) body(sc, LED)).setLeashedTo(sc.player(), true);
            stand(sc, HORSE, EntityType.HORSE, at.add(3, 0, 6));
            stand(sc, RIDER, EntityType.HUSK, at.add(3, 0, 6));
            body(sc, RIDER).startRiding(body(sc, HORSE), true);
        });
        s.timeoutMs(10_000)
                .waitUntil(
                        "they are here",
                        ctx -> BEHIND_BODIES.stream().allMatch(key -> body(ctx, key) != null)
                                && body(ctx, RIDER).isPassenger()
                                && ((Leashable) body(ctx, LED)).getLeashHolder() != null);
        s.server(
                "knocked down",
                sc -> BEHIND_BODIES.forEach(key -> LooksCommand.put(body(sc, key), StandardEffects.KNOCKDOWN, 3f)));
        s.waitMs(1_200);
        s.check("⭐ it lies already as it comes into view", ctx -> {
            Drawn seen = drawn(ctx, BEHIND);
            ctx.log("first seen " + seen);
            return seen.count > 0 && seen.highest < 1f;
        });
        s.check("⭐ one on a lead stands, and one that is ridden", ctx -> {
            Drawn led = drawn(ctx, LED);
            Drawn horse = drawn(ctx, HORSE);
            ctx.log("led " + led + ", ridden " + horse);
            return led.highest > 1.2f && led.nameUpright && horse.highest > 1.5f && horse.nameUpright;
        });
        s.check("⭐ its rider sways where it sits", ctx -> {
            Drawn rider = drawn(ctx, RIDER);
            ctx.log("rider " + rider);
            return rider.highest > 1.5f && rider.top().length() > 0.3f;
        });
        s.waitMs(3_000);
        s.check("⭐ and stands as it is seen again, once it is up", ctx -> drawn(ctx, BEHIND)
                .isUpright());
        s.server("gone", sc -> BEHIND_BODIES.forEach(key -> body(sc, key).discard()));
    }

    private static void flinches(ScenarioBuilder s) {
        s.check("nobody leans", ctx -> {
            Drawn husk = drawn(ctx, HUSK);
            ctx.log("husk " + husk);
            return husk.count > 0 && husk.isUpright() && Math.abs(husk.highest - 2.16f) < 0.05f;
        });
        for (Side side : Side.values()) {
            String name = side.name().toLowerCase(Locale.ROOT);
            s.step("how it stands", ctx -> ctx.put(BEFORE, chest(ctx)));
            s.server("a blow from the " + name, sc -> each(sc, body -> LooksCommand.flinch(body, side)));
            s.timeoutMs(3_000).waitUntil("⭐ the flinch of that side, and its chest turned by it", ctx -> {
                Quaternionf turned = chest(ctx).mul(ctx.<Quaternionf>get(BEFORE).conjugate(new Quaternionf()));
                double degrees = Math.toDegrees(2 * Math.acos(Math.min(1f, Math.abs(turned.w))));
                ctx.log(montages(ctx) + ": chest turned " + degrees);
                return isPlaying(ctx, "flinch_" + name) && degrees > 6;
            });
            s.timeoutMs(3_000)
                    .waitUntil(
                            "over in a moment",
                            ctx -> blueprint(ctx).montages().instances().isEmpty());
            s.waitMs(100);
        }
        // facing south its left is east: away from a blow in front of it is north
        leans(s, Side.FRONT, 0f, -1f);
        leans(s, Side.BACK, 0f, 1f);
        leans(s, Side.LEFT, -1f, 0f);
        leans(s, Side.RIGHT, 1f, 0f);
    }

    private static void leans(ScenarioBuilder s, Side side, float x, float z) {
        s.step("where it is", ctx -> ctx.put(BEFORE, drawn(ctx, HUSK).top()));
        s.server("a blow from " + side, sc -> LooksCommand.flinch(body(sc, HUSK), side));
        s.timeoutMs(3_000).waitUntil("⭐ the husk leans away from it", ctx -> {
            Vector3f moved = drawn(ctx, HUSK).top().sub(ctx.<Vector3f>get(BEFORE));
            float away = moved.x * x + moved.z * z;
            float aside = Math.abs(moved.x * z - moved.z * x);
            return away > 0.2f && aside < 0.1f;
        });
        s.timeoutMs(3_000)
                .waitUntil("⭐ and is back", ctx -> drawn(ctx, HUSK).top().distance(ctx.<Vector3f>get(BEFORE)) < 0.01f);
        s.waitMs(600);
    }

    /** As far as this player has it set, and not at all for a kind a pack leaves out. */
    private static void turnedDown(ScenarioBuilder s) {
        farthest(s, "as made", 1.0);
        farthest(s, "at half", 0.5);
        s.check("⭐ half as far at half", ctx -> {
            float share = ctx.<Float>get("at half") / ctx.<Float>get("as made");
            ctx.log("of it " + share);
            return share > 0.3f && share < 0.7f;
        });
        farthest(s, "at 0", 0.0);
        // Minecraft swings its arms a little as it is hit
        s.check("⭐ not at all at 0", ctx -> ctx.<Float>get("at 0") < 0.05f);
        stands(s, "at 0", true);
        s.step("as made, and the husk's kind left out", ctx -> {
            ESClientConfig.setVanillaHitTilt(1.0);
            leaveOut(List.of(EntityType.HUSK));
        });
        farthest(s, "left out", 1.0);
        s.check("⭐ not at all, left out", ctx -> ctx.<Float>get("left out") < 0.05f);
        stands(s, "left out", false);
        s.step("no kind left out", ctx -> leaveOut(List.of()));
    }

    /** How far the husk leans at most from a blow in front of it, under {@code key}. */
    private static void farthest(ScenarioBuilder s, String key, double strength) {
        s.step("where it is, " + key, ctx -> {
            ESClientConfig.setVanillaHitTilt(strength);
            ctx.put(BEFORE, drawn(ctx, HUSK).top());
            ctx.put(key, 0f);
        });
        s.server("a blow", sc -> LooksCommand.flinch(body(sc, HUSK), Side.FRONT));
        s.timeoutMs(3_000).waitUntil("the blow is here", ctx -> body(ctx, HUSK).hurtTime > 0);
        s.timeoutMs(3_000).waitUntil("watched until it is over", ctx -> {
            float moved = drawn(ctx, HUSK).top().distance(ctx.<Vector3f>get(BEFORE));
            ctx.put(key, Math.max(ctx.<Float>get(key), moved));
            return body(ctx, HUSK).hurtTime == 0;
        });
        s.step("how far", ctx -> ctx.log(key + ": " + ctx.<Float>get(key)));
        s.waitMs(700);
    }

    private static void stands(ScenarioBuilder s, String how, boolean spiderToo) {
        s.step("how the spider stands", ctx -> ctx.put(BEFORE, drawn(ctx, SPIDER).lowest));
        s.server("knocked down", sc -> {
            LooksCommand.put(body(sc, HUSK), StandardEffects.KNOCKDOWN, 1.5f);
            LooksCommand.put(body(sc, SPIDER), StandardEffects.KNOCKDOWN, 1.5f);
        });
        s.waitMs(900);
        s.check("⭐ knocked down the husk stands, " + how, ctx -> {
            Drawn husk = drawn(ctx, HUSK);
            Drawn spider = drawn(ctx, SPIDER);
            ctx.log("husk " + husk + ", spider " + spider);
            return husk.isUpright()
                    && husk.highest > 2f
                    && Math.abs(spider.lowest - ctx.<Float>get(BEFORE)) < 0.02f == spiderToo
                    && BodyTags.has(body(ctx, HUSK), EsGameplayTags.STATE_CC_KNOCKED_DOWN);
        });
        s.waitMs(1_600);
    }

    private static void leaveOut(List<EntityType<?>> kinds) {
        var registry = BuiltInRegistries.ENTITY_TYPE;
        Map<TagKey<EntityType<?>>, List<Holder<EntityType<?>>>> tags = new HashMap<>();
        registry.getTags()
                .forEach(
                        tag -> tags.put(tag.getFirst(), tag.getSecond().stream().toList()));
        tags.put(
                VanillaHitReactions.NO_TILT,
                kinds.stream()
                        .<Holder<EntityType<?>>>map(EntityType::builtInRegistryHolder)
                        .toList());
        registry.bindTags(tags);
    }

    /** A weapon beside the body with one side of its own: that one is played, and of the others the body's. */
    private static void wielding(ScenarioBuilder s) {
        s.server("a weapon in its hand", sc -> {
            Prefabs.register(WEAPON, () -> {
                HitReactionComponent hit = new HitReactionComponent();
                hit.setFlinch(Side.FRONT, AssetRef.of(PlayerModelAssets.montageRef(PlayerMontages.FLINCH_LEFT)));
                ESObject root = new ESObject("Weapon");
                root.addComponent(hit);
                return root;
            });
            IESEntity.of(body(sc, WORN)).addESMount(new ESMount("weapon", WEAPON, ESMountFlags.ADDITIVE));
        });
        s.timeoutMs(3_000)
                .waitUntil(
                        "on the client too",
                        ctx -> ESEntityRuntime.of(body(ctx, WORN))
                                        .findAllCached(HitReactionComponent.class)
                                        .size()
                                == 2);
        s.waitMs(200);
        flinchesAs(s, Side.FRONT, PlayerMontages.FLINCH_LEFT);
        flinchesAs(s, Side.BACK, PlayerMontages.FLINCH_BACK);
        s.server("put away", sc -> IESEntity.of(body(sc, WORN)).removeESMount("weapon"));
        s.waitMs(300);
        flinchesAs(s, Side.FRONT, PlayerMontages.FLINCH_FRONT);
    }

    private static void flinchesAs(ScenarioBuilder s, Side side, String montage) {
        s.server("a blow from " + side, sc -> LooksCommand.flinch(body(sc, WORN), side));
        s.timeoutMs(3_000).waitUntil("⭐ " + montage + " and nothing else", ctx -> montages(ctx)
                .equals(List.of(PlayerModelAssets.montageRef(montage))));
        s.timeoutMs(3_000).waitUntil("over", ctx -> montages(ctx).isEmpty());
        s.waitMs(100);
    }

    /** A body its kind makes stand firm: on a client it wears it, gives way, and is drawn as it was. */
    private static void givenByKind(ScenarioBuilder s) {
        s.server("the husk stands firm by its kind", sc -> {
            LivingEntity husk = body(sc, HUSK);
            DefaultMounts.settle(
                    husk, List.of(new DefaultMounts.Entry(DefaultMounts.DEFAULT_ID, BodyPresets.POISE, null)));
        });
        s.timeoutMs(3_000).waitUntil("on the client too", ctx -> {
            ESMount given = IESEntity.of(body(ctx, HUSK)).esMount(DefaultMounts.DEFAULT_ID);
            return given != null && given.givesWay();
        });
        s.waitMs(200);
        s.server("staggered", sc -> LooksCommand.put(body(sc, HUSK), StandardEffects.STAGGER, 1f));
        s.waitMs(400);
        s.check("⭐ it does not lean", ctx -> drawn(ctx, HUSK).isUpright());
        s.server("its poise worn out", sc -> {
            for (int i = 0; i < 10; i++) {
                LooksCommand.put(body(sc, HUSK), StandardEffects.POISE_DAMAGE, 0f);
            }
        });
        s.timeoutMs(3_000).waitUntil("⭐ now it does", ctx -> {
            float leaning = drawn(ctx, HUSK).top().length();
            ctx.log("leaning " + leaning);
            return leaning > 0.3f;
        });
        s.waitMs(400);
        s.screenshot("poise_broken");
        s.timeoutMs(4_000)
                .waitUntil("⭐ and stands again", ctx -> drawn(ctx, HUSK).isUpright());
        s.server("no longer given", sc -> DefaultMounts.settle(body(sc, HUSK), List.of()));
        s.timeoutMs(3_000).waitUntil("gone from the client too", ctx -> IESEntity.of(body(ctx, HUSK))
                .esMounts()
                .isEmpty());
        s.waitMs(200);
    }

    private static void down(ScenarioBuilder s) {
        s.server("knocked down", sc -> each(sc, body -> LooksCommand.put(body, StandardEffects.KNOCKDOWN, 4f)));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ the player's model lies",
                        ctx -> isPlaying(ctx, PlayerMontages.KNOCKED_DOWN)
                                && bone(ctx, "head").y < 0.5f
                                && bone(ctx, "hips").y < 0.5f);
        s.timeoutMs(3_000).waitUntil("⭐ the husk on its side, on the ground, the spider on its back", ctx -> {
            Drawn husk = drawn(ctx, HUSK);
            Drawn spider = drawn(ctx, SPIDER);
            ctx.log("husk " + husk + ", spider " + spider);
            return husk.highest < 1f && husk.lowest > -0.3f && spider.highest < 1.3f && spider.lowest > -0.3f;
        });
        s.waitMs(300);
        s.screenshot("knocked_down");
        s.check("⭐ its name is where it was", ctx -> drawn(ctx, HUSK).nameUpright);
        s.server("hit there", sc -> LooksCommand.flinch(body(sc, WORN), Side.LEFT));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ it flinches, and goes on lying",
                        ctx -> isPlaying(ctx, PlayerMontages.FLINCH_LEFT)
                                && isPlaying(ctx, PlayerMontages.KNOCKED_DOWN)
                                && bone(ctx, "hips").y < 0.5f);
        s.timeoutMs(6_000)
                .waitUntil(
                        "⭐ all on their feet again",
                        ctx -> montages(ctx).isEmpty()
                                && bone(ctx, "head").y > 1.2f
                                && drawn(ctx, HUSK).isUpright()
                                && drawn(ctx, SPIDER).isUpright());
    }

    private static void others(ScenarioBuilder s) {
        s.server("staggered", sc -> each(sc, body -> LooksCommand.put(body, StandardEffects.STAGGER, 1.5f)));
        s.waitMs(800);
        s.check("⭐ held leaning", ctx -> {
            Vector3f husk = drawn(ctx, HUSK).top();
            ctx.log("husk's top at " + husk);
            return isPlaying(ctx, PlayerMontages.STAGGERED) && husk.length() > 0.3f && husk.length() < 0.8f;
        });
        s.screenshot("staggered");
        s.timeoutMs(4_000)
                .waitUntil(
                        "⭐ and let go",
                        ctx -> montages(ctx).isEmpty() && drawn(ctx, HUSK).isUpright());

        s.server("thrown up", sc -> each(sc, body -> LooksCommand.put(body, StandardEffects.KNOCKUP, 1f)));
        s.timeoutMs(3_000).waitUntil("⭐ askew in the air", ctx -> {
            float husk = drawn(ctx, HUSK).highest;
            return isPlaying(ctx, PlayerMontages.AIRBORNE) && !body(ctx, HUSK).onGround() && husk > 1f && husk < 1.9f;
        });
        s.screenshot("thrown");
        s.timeoutMs(6_000)
                .waitUntil(
                        "⭐ landed, and up",
                        ctx -> montages(ctx).isEmpty()
                                && bone(ctx, "head").y > 1.2f
                                && drawn(ctx, HUSK).isUpright());
    }

    private static void dying(ScenarioBuilder s) {
        s.server("knocked down", sc -> each(sc, body -> LooksCommand.put(body, StandardEffects.KNOCKDOWN, 4f)));
        s.waitMs(1_000);
        s.server("and killed", sc -> each(sc, LivingEntity::kill));
        s.timeoutMs(3_000).waitUntil("dying", ctx -> body(ctx, HUSK).deathTime > 1 && body(ctx, WORN).deathTime > 1);
        for (int i = 0; i < 4; i++) {
            s.waitMs(130);
            s.check("⭐ they stay on the ground", ctx -> {
                LivingEntity husk = body(ctx, HUSK);
                LivingEntity worn = body(ctx, WORN);
                if (husk == null || worn == null) {
                    return true;
                }
                float head = bone(ctx, "head").y;
                ctx.log("after " + husk.deathTime + " ticks: husk " + drawn(ctx, HUSK) + ", head at " + head);
                return drawn(ctx, HUSK).highest < 1f && head < 0.6f;
            });
        }
        s.timeoutMs(5_000).waitUntil("gone", ctx -> BODIES.stream().allMatch(key -> body(ctx, key) == null));
    }

    // ---- helpers ----

    /**
     * What Minecraft's drawing of a body hands over, from the body's own place.
     *
     * @param nameUpright whether its name was drawn as if nothing had tilted it, and nothing was left tilted after
     */
    private record Drawn(int count, float lowest, float highest, float topX, float topZ, boolean nameUpright) {

        Vector3f top() {
            return new Vector3f(topX, 0f, topZ);
        }

        boolean isUpright() {
            return nameUpright && Math.abs(topX) < 0.35f && Math.abs(topZ) < 0.35f && lowest > -0.1f;
        }
    }

    private static final class Corners implements VertexConsumer {
        int count;
        float lowest = Float.MAX_VALUE;
        final Vector3f highest = new Vector3f(0f, -Float.MAX_VALUE, 0f);
        /** The mean of the corners in the upper half of the model, which is where a lean shows. */
        final Vector3f sum = new Vector3f();

        int upper;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            count++;
            lowest = Math.min(lowest, y);
            if (y > highest.y) {
                highest.set(x, y, z);
            }
            if (y > 1.2f) {
                upper++;
                sum.add(x, y, z);
            }
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }

    private static Drawn drawn(TestContext ctx, String key) {
        LivingEntity body = body(ctx, key);
        Corners corners = new Corners();
        Corners ignored = new Corners();
        MultiBufferSource into = type -> type.format() == DefaultVertexFormat.NEW_ENTITY ? corners : ignored;
        PoseStack stack = new PoseStack();
        Matrix4f[] named = {null};
        Consumer<RenderNameTagEvent> name = event -> {
            if (event.getEntity() == body) {
                named[0] = new Matrix4f(event.getPoseStack().last().pose());
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderNameTagEvent.class, name);
        try {
            float partial = ctx.mc().getTimer().getGameTimeDeltaPartialTick(false);
            ctx.mc()
                    .getEntityRenderDispatcher()
                    .getRenderer(body)
                    .render(body, body.getYRot(), partial, stack, into, LightTexture.FULL_BRIGHT);
        } finally {
            NeoForge.EVENT_BUS.unregister(name);
        }
        Matrix4f still = new Matrix4f();
        boolean upright = named[0] != null
                && named[0].equals(still, 1e-5f)
                && stack.clear()
                && stack.last().pose().equals(still, 1e-5f);
        Vector3f top = corners.upper == 0 ? new Vector3f() : corners.sum.div(corners.upper);
        return new Drawn(corners.count, corners.lowest, corners.highest.y, top.x, top.z, upright);
    }

    private static Vector3f bone(TestContext ctx, String name) {
        ESObject found = ESEntityRuntime.bodyTree(body(ctx, WORN)).root().findByName(name);
        return found.transform().localToWorld().getTranslation(new Vector3f());
    }

    private static Quaternionf chest(TestContext ctx) {
        ESObject chest = ESEntityRuntime.bodyTree(body(ctx, WORN)).root().findByName("chest");
        return chest.transform().localToWorld().getUnnormalizedRotation(new Quaternionf());
    }

    private static AnimationBlueprintComponent blueprint(TestContext ctx) {
        return ESEntityRuntime.find(body(ctx, WORN), AnimationBlueprintComponent.class);
    }

    private static List<String> montages(TestContext ctx) {
        return blueprint(ctx).montages().instances().stream()
                .filter(MontageInstance::isActive)
                .map(instance -> instance.montage().name())
                .toList();
    }

    private static boolean isPlaying(TestContext ctx, String montage) {
        return montages(ctx).contains(PlayerModelAssets.montageRef(montage));
    }

    private static LivingEntity body(TestContext ctx, String key) {
        return (LivingEntity) ctx.mc().level.getEntity(ctx.<Integer>get(key));
    }

    private static LivingEntity body(ServerContext sc, String key) {
        return (LivingEntity) sc.level().getEntity(sc.<Integer>get(key));
    }

    private static void each(ServerContext sc, Consumer<LivingEntity> to) {
        BODIES.forEach(key -> to.accept(body(sc, key)));
    }

    private static void stand(ServerContext sc, String key, EntityType<? extends Mob> type, Vec3 at) {
        Mob mob = type.create(sc.level());
        mob.moveTo(at.x, at.y, at.z, 0f, 0f);
        mob.setYBodyRot(0f);
        mob.setYHeadRot(0f);
        mob.goalSelector.removeAllGoals(goal -> true);
        mob.targetSelector.removeAllGoals(goal -> true);
        mob.setSilent(true);
        mob.setPersistenceRequired();
        sc.level().addFreshEntity(mob);
        sc.put(key, mob.getId());
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
