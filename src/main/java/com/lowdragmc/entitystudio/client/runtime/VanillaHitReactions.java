package com.lowdragmc.entitystudio.client.runtime;

import com.google.common.collect.MapMaker;
import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.combat.BodyTags;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * What a body Minecraft draws does when it is hit. It has no animations to play, so all of it is tilted
 * ({@link BodyTilt}): away from a blow and back, held leaning back while it is staggered, onto its side while it is
 * knocked down, askew in the air while it is thrown. It reads the damage and the tags every client has, and changes
 * nothing but what is drawn.
 *
 * <p>For anything drawn by a {@code LivingEntityRenderer}, another mod's too. A body one of our prefabs is drawn instead
 * of has a {@link HitReactionComponent} for this: Minecraft's own drawing is cancelled for it, and a cancelled event
 * does not get here.
 *
 * <p>Not for an entity type tagged {@link #NO_TILT}, by a pack or another mod; how far, or not at all, is each player's
 * ({@link ESClientConfig#vanillaHitTilt}).
 *
 * <p>A body nothing has happened to costs a look at its hurt time and at whether it holds a tag.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class VanillaHitReactions {

    /** Entity types it leaves as they stand, whatever hits them: none by default. */
    public static final TagKey<EntityType<?>> NO_TILT = TagKey.create(
            Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "no_hit_tilt"));

    /** The states it shows, the first held over the others: the order of a new {@link HitReactionComponent}'s rows. */
    private static final List<GameplayTag> STATES = List.of(
            EsGameplayTags.STATE_CC_AIRBORNE, EsGameplayTags.STATE_CC_KNOCKED_DOWN, EsGameplayTags.STATE_CC_STAGGERED);

    private static final float FLINCH = 14f * Mth.DEG_TO_RAD;
    /** For a blow from nowhere: a fall, a fire, a poison. */
    private static final float SHAKE = 7f * Mth.DEG_TO_RAD;

    private static final float STAGGERED = 16f * Mth.DEG_TO_RAD;
    private static final float THROWN = 50f * Mth.DEG_TO_RAD;
    private static final float ON_ITS_SIDE = 90f * Mth.DEG_TO_RAD;
    private static final float ON_ITS_BACK = 180f * Mth.DEG_TO_RAD;
    /** Times as wide as it is high a body lies on its back rather than its side: a spider, a turtle. */
    private static final float FLAT = 1.3f;

    /** The height, or width, a body is moved in full by a blow up to: a zombie's. */
    private static final float FULL_SIZE = 1.95f;

    /** Ticks since a hit it still shows as one: first seen later, a body was hit out of view. */
    private static final int FRESH_TICKS = 3;

    private static final class Body {
        final BodyTilt tilt = new BodyTilt();
        /** When it was last moved on, in ticks. */
        double at;
        /** When the level last drew it. */
        double inLevel = Double.NEGATIVE_INFINITY;
        /** {@code hurtTime} as last seen: it only ever goes up for a new hit. */
        int hurtTime;
        /** Where the last blow knocked it, for a stagger to hold it: back, until one says otherwise. */
        float ahead = -1f;

        float right;
    }

    /** The bodies that are tilted, or were a moment ago. The render thread's. */
    private static final Map<LivingEntity, Body> BODIES =
            new MapMaker().weakKeys().makeMap();

    // ---- the ones being drawn ----

    /**
     * A tilted body between its Pre and its Post.
     *
     * @param pose  the one it was tilted on, as {@code upright} and {@code normal} before that
     * @param outer the tilted body it is drawn in the middle of: what another mod has it carry, say
     */
    private record Drawn(
            LivingEntity entity,
            PoseStack.Pose pose,
            Matrix4f upright,
            Matrix3f normal,
            Quaternionf turn,
            float lift,
            @Nullable Drawn outer) {

        void tilt(PoseStack stack) {
            stack.translate(0f, lift, 0f);
            stack.mulPose(turn);
        }

        void putBack() {
            pose.pose().set(upright);
            pose.normal().set(normal);
        }
    }

    @Nullable
    private static Drawn drawn;

    private VanillaHitReactions() {}

    /** One called off after it was tilted, by a listener as late as this, never had its Post. */
    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Pre event) {
        drawn = null;
    }

    /**
     * Last of all, so that whatever calls the drawing off has. Set on the pose rather than pushed: nothing would pop it
     * for one called off after this.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPre(RenderLivingEvent.Pre<?, ?> event) {
        LivingEntity entity = event.getEntity();
        float partialTick = event.getPartialTick();
        BodyTilt tilt = tilt(entity, partialTick);
        if (tilt == null) {
            return;
        }
        float share = entity.isDeadOrDying() ? 1f - fallen(entity, partialTick) : 1f;
        float yaw = Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot);
        PoseStack stack = event.getPoseStack();
        PoseStack.Pose pose = stack.last();
        drawn = new Drawn(
                entity,
                pose,
                new Matrix4f(pose.pose()),
                new Matrix3f(pose.normal()),
                tilt.turn(yaw, share, new Quaternionf()),
                tilt.lift(entity.getBbWidth(), entity.getBbHeight(), share),
                drawn);
        drawn.tilt(stack);
    }

    /** Its name stays above where it stands, the right way up. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onNameTag(RenderNameTagEvent event) {
        if (isTilted(event.getEntity())) {
            drawn.putBack();
        }
    }

    /** For a renderer that draws no name tag. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPost(RenderLivingEvent.Post<?, ?> event) {
        if (isTilted(event.getEntity())) {
            drawn.putBack();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterRenderPost(RenderLivingEvent.Post<?, ?> event) {
        if (isTilted(event.getEntity())) {
            drawn = drawn.outer();
        }
    }

    /** Whether {@code entity} is being drawn, and tilted. */
    static boolean isTilted(Entity entity) {
        return drawn != null && drawn.entity() == entity;
    }

    /** Tilts what {@code entity} wears as it is itself: for a prefab drawn on it, once it is drawn. */
    static void applyTo(LivingEntity entity, PoseStack stack) {
        if (isTilted(entity)) {
            drawn.tilt(stack);
        }
    }

    /** How {@code entity} is tilted now; null for one that stands as it always does. */
    @Nullable
    private static BodyTilt tilt(LivingEntity entity, float partialTick) {
        boolean hurt = entity.hurtTime > 0 && entity.hurtTime >= entity.hurtDuration - FRESH_TICKS;
        GameplayTag state = BodyTags.first(entity, STATES, Function.identity());
        double now = entity.tickCount + (double) partialTick;
        Body body = BODIES.isEmpty() ? null : BODIES.get(entity);
        if (body == null && !hurt && state == null) {
            return null;
        }
        float strength = ESClientConfig.vanillaHitTilt();
        if (strength <= 0f || entity.getType().is(NO_TILT)) {
            BODIES.remove(entity);
            return null;
        }
        if (body == null) {
            body = new Body();
            // one that came into view as it lies there has been lying for a while
            body.at = now - (state == null ? 0 : BodyTags.ticksHeld(entity));
            BODIES.put(entity, body);
        }
        BodyTilt tilt = body.tilt;
        if (!entity.isDeadOrDying()) {
            // a dying body has lost its tags, and falls over from where it is
            rest(entity, body, state, strength);
        }
        // a screen draws it as at the tick's end, turned as the screen likes: one the level draws too is moved there
        boolean onScreen = partialTick >= 1f && now - body.inLevel < 2;
        if (partialTick < 1f) {
            body.inLevel = now;
        }
        if (!onScreen) {
            // drawn again in the frame, for a shadow map, it is moved on once
            if (now > body.at) {
                tilt.step((float) (now - body.at) / 20f);
                body.at = now;
            }
            if (hurt && entity.hurtTime > body.hurtTime) {
                hit(entity, body, strength);
            }
            body.hurtTime = entity.hurtTime;
        }
        if (tilt.isUpright() && entity.hurtTime == 0) {
            BODIES.remove(entity);
            return null;
        }
        return entity.hasPose(Pose.SLEEPING) || isHeldUpright(entity) ? null : tilt;
    }

    /**
     * One with a rider on it, who would not go with it, or on a lead, which is drawn inside the tilt and would come away
     * from the hand that holds it.
     */
    private static boolean isHeldUpright(LivingEntity entity) {
        return entity.isVehicle() || (entity instanceof Leashable leashed && leashed.getLeashHolder() != null);
    }

    private static void hit(LivingEntity entity, Body body, float strength) {
        float size = strength * Math.min(1f, FULL_SIZE / Math.max(entity.getBbHeight(), entity.getBbWidth()));
        float angle = EsDamage.angleFrom(entity.getLastDamageSource(), entity) * Mth.DEG_TO_RAD;
        if (Float.isNaN(angle)) {
            body.tilt.push(0f, (entity.tickCount & 1) == 0 ? 1f : -1f, SHAKE * size);
            return;
        }
        body.ahead = -Mth.cos(angle);
        body.right = -Mth.sin(angle);
        body.tilt.push(body.ahead, body.right, FLINCH * size);
    }

    /** Only a lean is as strong as it is set to: a body half knocked down is neither standing nor lying. */
    private static void rest(LivingEntity entity, Body body, @Nullable GameplayTag state, float strength) {
        float roll = 0f;
        float lean = 0f;
        if (EsGameplayTags.STATE_CC_STAGGERED.equals(state) || (state != null && entity.isPassenger())) {
            // a rider sways where it sits: rolled about its feet, it would lie through what it rides
            lean = STAGGERED * strength;
        } else if (EsGameplayTags.STATE_CC_AIRBORNE.equals(state)) {
            roll = THROWN;
        } else if (EsGameplayTags.STATE_CC_KNOCKED_DOWN.equals(state)) {
            roll = entity.getBbWidth() > entity.getBbHeight() * FLAT ? ON_ITS_BACK : ON_ITS_SIDE;
        }
        body.tilt.rest(body.ahead * lean, body.right * lean, roll);
    }

    /** How far over Minecraft has a dying body: {@code LivingEntityRenderer.setupRotations}. */
    private static float fallen(LivingEntity entity, float partialTick) {
        return entity.deathTime <= 0
                ? 0f
                : Math.min(1f, Mth.sqrt(Math.max(0f, (entity.deathTime + partialTick - 1f) / 20f * 1.6f)));
    }
}
