package com.lowdragmc.entitystudio.runtime.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.ProfileName;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.asset.NotifyCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * {@link AttackNotify} as an asset: registered under its id, every setting round-trips through the
 * clip codec — the nested volume and rules by the persisted walk, the actions by their own codec — a
 * window saved before doc 41 opens as what it meant, and the name is what the timeline shows and
 * renames.
 */
class AttackNotifyTest {

    private static final GameplayTag DAMAGE = GameplayTag.of("damage");
    private static final GameplayTag HEAVY = GameplayTag.of("attack.heavy");

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
        RuntimeNotifyTypes.bootstrap();
        CollisionProfiles.bootstrap();
    }

    @Test
    void theTypeIsRegisteredAsAWindowUnderItsId() {
        assertSame(AttackNotify.TYPE, NotifyTypes.byId(AttackNotify.ID));
        assertTrue(AttackNotify.TYPE.create() instanceof AttackNotify);
        assertTrue(NotifyEvent.state(1, 0f, 0.3f, 0, new AttackNotify("Light")).isState());
        assertTrue(AttackNotify.TYPE.canBePlaced(NotifySource.CLIP), "a clip may carry one too");
        assertTrue(AttackNotify.TYPE.canBePlaced(NotifySource.MONTAGE));
    }

    @Test
    void theDefaultsAreTheCommonSwing() {
        AttackNotify notify = new AttackNotify();
        assertEquals(AttackNotify.SourceMode.VOLUMES, notify.sourceMode());
        assertEquals(CollisionChannels.ATTACK_ID, notify.sourceChannel());
        assertTrue(notify.onlyObjectTypes().isEmpty(), "whoever answers an attack, bodies included");
        assertTrue(notify.rules().sweep);
        assertTrue(notify.rules().followPose, "a sweep follows the swing between two ticks unless the author says not");
        assertEquals(0f, notify.rules().reHitSeconds, "once per window");
        assertEquals(0, notify.rules().maxHits, "no cap");
        assertFalse(notify.rules().hitSelf);
        assertFalse(notify.rules().hitVehicle);
        assertTrue(notify.rules().lineOfSight, "a wall stops a blade unless the author says otherwise");
        assertEquals(EsShape.Kind.BOX, notify.shape().shape.kind);
        assertEquals(0.5f, notify.shape().shape.halfExtents.x);
        assertEquals(
                CollisionProfiles.ATTACK_VOLUME,
                notify.shape().profile.id(),
                "a shape is a blade: dark until lit, seen by shields while it is");
        assertTrue(notify.actions().save().isEmpty(), "a hit that only its listeners answer");
        assertFalse(notify.actions().whenBlocked, "a blocked blow does nothing but tell both sides");
        assertEquals("", notify.label(), "unnamed: the bar shows the type");
    }

    /**
     * A window saved before doc 41 said "target channel, and whether plain bodies count"; it opens as
     * the object types that meant, so a hurt-boxes-only window stays one.
     */
    @Test
    void aWindowSavedWithATargetChannelOpensAsTheObjectTypesItMeant() {
        assertEquals(
                List.of(CollisionChannels.HURT_ID),
                legacy(CollisionChannels.HURT_ID, false),
                "plain bodies off: the target's type alone");
        assertTrue(
                legacy(CollisionChannels.HURT_ID, true).isEmpty(),
                "the usual target with plain bodies on: whoever answers the attack, which is the default");
        assertEquals(
                List.of(CollisionChannels.TRIGGER_ID, CollisionChannels.BODY_ID),
                legacy(CollisionChannels.TRIGGER_ID, true),
                "an unusual target keeps the bodies it used to hit");
    }

    private static List<String> legacy(String targetChannel, boolean hitPlainBodies) {
        CompoundTag tag = new AttackNotify("Old").save();
        CompoundTag rules = tag.getCompound("rules");
        rules.remove("onlyObjectTypes");
        rules.putString("targetChannel", targetChannel);
        rules.putBoolean("hitPlainBodies", hitPlainBodies);
        tag.put("rules", rules);
        AttackNotify read = new AttackNotify();
        read.load(tag);
        return read.onlyObjectTypes();
    }

    /**
     * ⚠️⚠️ A window saved before doc 41 carried one effect and a payload of string rows. The effect is
     * the first of the effects now, and a row whose value is a number is a Set By Caller under a tag of
     * its own name — which is what the effect's executions were reading it as. A row that is not a
     * number had only ever been read by a graph, which reads Set By Caller now, so it goes.
     */
    @Test
    void aWindowSavedWithAPayloadOpensWithItsNumbersAsSetByCaller() {
        CompoundTag tag = new AttackNotify("Old").save();
        tag.putString("effect", "estest:strike");
        ListTag payload = new ListTag();
        payload.add(row("damage", " 12 "));
        payload.add(row("effect", "minecraft:slowness"));
        payload.add(row("", "5"));
        payload.add(row("launch", "2.5"));
        tag.put("payload", payload);

        AttackNotify read = new AttackNotify();
        read.load(tag);

        assertEquals(List.of(AssetRef.of("estest:strike")), read.actions().effects, "the effect is the first effect");
        assertEquals(12f, read.actions().setByCallerMagnitude(DAMAGE, -1f), 1e-6f, "a number is a Set By Caller");
        assertEquals(2.5f, read.actions().setByCallerMagnitude(GameplayTag.of("launch"), -1f), 1e-6f);
        assertEquals(2, read.actions().setByCaller.size(), "a word and a blank key are not numbers anyone reads");
    }

    private static CompoundTag row(String key, String value) {
        CompoundTag row = new CompoundTag();
        row.putString("key", key);
        row.putString("value", value);
        return row;
    }

    /** ⚠️ And a window saved since carries its actions and nothing is migrated over them. */
    @Test
    void aWindowWithActionsIgnoresAStalePayload() {
        AttackNotify notify = new AttackNotify("New");
        notify.actions().setByCaller(DAMAGE, 3f);
        CompoundTag tag = notify.save();
        ListTag payload = new ListTag();
        payload.add(row("damage", "99"));
        tag.put("payload", payload);

        AttackNotify read = new AttackNotify();
        read.load(tag);

        assertEquals(3f, read.actions().setByCallerMagnitude(DAMAGE, -1f), 1e-6f);
    }

    /**
     * ⚠️⚠️ {@code volumes} was {@code colliders} until doc 41 named it, and LDLib2 reads an enum name it
     * does not know back as null — a window that would then swing nothing and say nothing.
     */
    @Test
    void aWindowSavedInCollidersModeOpensInVolumesMode() {
        AttackNotify notify = new AttackNotify("Old");
        notify.setSourceMode(AttackNotify.SourceMode.SHAPE);
        CompoundTag tag = notify.save();
        CompoundTag volume = tag.getCompound("volume");
        assertEquals("shape", volume.getString("mode"), "the mode is saved where this test rewrites it");
        volume.putString("mode", "colliders");
        tag.put("volume", volume);

        AttackNotify read = new AttackNotify();
        read.load(tag);

        assertEquals(AttackNotify.SourceMode.VOLUMES, read.sourceMode());
    }

    @Test
    void everySettingRoundTripsThroughTheCodec() {
        AttackNotify notify = new AttackNotify("Heavy");
        notify.setSourceMode(AttackNotify.SourceMode.SHAPE);
        notify.setSourceChannel(CollisionChannels.TRIGGER_ID);
        notify.setSourceUnder("Hand_L");
        notify.setOnlyObjectTypes(CollisionChannels.HURT_ID, CollisionChannels.BODY_ID);
        notify.shape().shape.kind = EsShape.Kind.CAPSULE;
        notify.shape().shape.radius = 0.15f;
        notify.shape().shape.halfHeight = 0.6f;
        notify.shape().bone = BoneName.of("Hand_R");
        notify.shape().offset.set(0.1f, 0.2f, 0.3f);
        notify.shape().rotation.set(10f, 20f, 30f);
        notify.shape().profile = ProfileName.of(CollisionProfiles.TRIGGER);
        notify.rules().sweep = false;
        notify.rules().followPose = false;
        notify.rules().reHitSeconds = 0.25f;
        notify.rules().maxHits = 4;
        notify.rules().hitSelf = true;
        notify.rules().hitVehicle = true;
        notify.rules().hitAllies = true;
        notify.rules().lineOfSight = false;
        notify.actions()
                .effect("estest:strike")
                .effect("estest:ignite")
                .setByCaller(DAMAGE, 12f)
                .attackTag(HEAVY)
                .eventToInstigator(GameplayTag.of("event.hit.landed"))
                .eventToTarget(GameplayTag.of("event.hit.taken"))
                .whenBlocked(true);

        NotifyEvent back =
                NotifyCodec.read(NotifyCodec.write(NotifyEvent.state(3, 0.2f, 0.3f, 1, notify)), NotifySource.MONTAGE);

        assertEquals(AttackNotify.TYPE, back.type());
        AttackNotify read = (AttackNotify) back.instance();
        assertEquals("Heavy", read.name());
        assertEquals("Heavy", back.label());
        assertEquals(AttackNotify.SourceMode.SHAPE, read.sourceMode());
        assertEquals(CollisionChannels.TRIGGER_ID, read.sourceChannel());
        assertEquals("Hand_L", read.sourceUnder());
        assertEquals(List.of(CollisionChannels.HURT_ID, CollisionChannels.BODY_ID), read.onlyObjectTypes());
        assertEquals(EsShape.Kind.CAPSULE, read.shape().shape.kind);
        assertEquals(0.15f, read.shape().shape.radius, 1e-6f);
        assertEquals(0.6f, read.shape().shape.halfHeight, 1e-6f);
        assertEquals("Hand_R", read.shape().bone.name());
        assertEquals(0.2f, read.shape().offset.y, 1e-6f);
        assertEquals(30f, read.shape().rotation.z, 1e-6f);
        assertEquals(CollisionProfiles.TRIGGER, read.shape().profile.id());
        assertFalse(read.rules().sweep);
        assertFalse(read.rules().followPose);
        assertEquals(0.25f, read.rules().reHitSeconds, 1e-6f);
        assertEquals(4, read.rules().maxHits);
        assertTrue(read.rules().hitSelf);
        assertTrue(read.rules().hitVehicle);
        assertTrue(read.rules().hitAllies);
        assertFalse(read.rules().lineOfSight);
        assertEquals(List.of(AssetRef.of("estest:strike"), AssetRef.of("estest:ignite")), read.actions().effects);
        assertEquals(12f, read.actions().setByCallerMagnitude(DAMAGE, -1f), 1e-6f);
        assertTrue(read.actions().attackTags.hasTag(HEAVY));
        assertEquals(GameplayTag.of("event.hit.landed"), read.actions().eventToInstigator);
        assertEquals(GameplayTag.of("event.hit.taken"), read.actions().eventToTarget);
        assertTrue(read.actions().whenBlocked);
    }

    @Test
    void noActionsWritesNoActionsKeyAndALoadReplacesThem() {
        CompoundTag tag = new AttackNotify("Light").save();
        assertFalse(tag.contains("actions", Tag.TAG_COMPOUND), "nothing authored, nothing written");
        AttackNotify read = new AttackNotify();
        read.actions().setByCaller(DAMAGE, 1f);
        read.load(tag);
        assertTrue(read.actions().save().isEmpty(), "a load replaces, it does not merge");
        assertEquals("Light", read.name());
    }

    @Test
    void theNameIsWhatTheTimelineRenames() {
        AttackNotify notify = new AttackNotify("Light");
        assertTrue(notify.canRelabel());
        assertTrue(notify.relabel("Heavy"));
        assertEquals("Heavy", notify.label());
        assertFalse(notify.relabel("Heavy"), "the same name again changes nothing");
        assertTrue(notify.relabel(null));
        assertEquals("", notify.name());
    }

    /**
     * ⚠️⚠️ <b>The gizmo cannot drag a volume outside the range its own Inspector row declares.</b>
     *
     * <p>A scale handle is the one writer of a shape's numbers that does not go through the
     * configurator — so it was free to write what the row would refuse. Dragged to the volume's centre
     * that is a radius of 0: {@code boundingRadius()} returns 0, the swept volume is a point that
     * nothing can overlap, and the row shows a number outside the range it is drawn from. Which reads
     * as "the attack stopped hitting" with a shape still drawn in the viewport, since a degenerate
     * outline still looks like an outline at a glance.
     *
     * <p>Round-tripped both ways as well: {@code scale()} then {@code setScale()} must leave a shape
     * alone, or a gizmo appearing over a volume would resize it by being drawn.
     */
    @Test
    void aScaleDragStaysInsideTheRangeTheRowsDeclare() {
        for (EsShape.Kind kind : EsShape.Kind.values()) {
            AttackNotify notify = new AttackNotify("Light");
            notify.volume().mode = AttackNotify.SourceMode.SHAPE;
            EsShape shape = notify.volume().shape.shape;
            shape.kind = kind;

            Vector3f before = new Vector3f(notify.scale());
            notify.setScale(before);
            assertEquals(before, notify.scale(), kind + ": reading a scale and writing it back resized it");

            notify.setScale(new Vector3f(0f, 0f, 0f));
            assertTrue(
                    shape.boundingRadius() > 0f,
                    kind + ": dragged to the centre it became a volume that cannot be hit");
            // ⚠️ Compared as a float, because that is what the fields are: the range is declared in
            // doubles for the annotation, and (float) 0.01 is a hair below 0.01
            float min = (float) EsShape.MIN_RADIUS;
            assertTrue(shape.radius >= min, kind + ": a radius below its own minimum, " + shape.radius);
            assertTrue(
                    shape.halfExtents.minComponent() >= min,
                    kind + ": a box half extent below the minimum, " + shape.halfExtents);
            // ⚠️ A capsule's half height may be zero — that one is a sphere, and its radius is still
            // holding it open. Only the sign is refused.
            assertTrue(shape.halfHeight >= 0f, kind + ": a negative half height");

            notify.setScale(new Vector3f(500f, -500f, 500f));
            assertTrue(shape.radius <= EsShape.MAX_SIZE, kind + ": radius past the maximum");
            assertTrue(shape.halfHeight <= EsShape.MAX_SIZE, kind + ": half height past the maximum");
            assertTrue(shape.halfExtents.maxComponent() <= EsShape.MAX_SIZE, kind + ": half extents past the maximum");
        }
    }

    @Test
    void aCopyIsIndependent() {
        AttackNotify notify = new AttackNotify("Light");
        notify.actions().setByCaller(DAMAGE, 3f);
        AttackNotify copy = (AttackNotify) notify.copy();
        copy.actions().setByCaller(DAMAGE, 9f);
        copy.rules().maxHits = 2;
        assertEquals(3f, notify.actions().setByCallerMagnitude(DAMAGE, -1f), 1e-6f);
        assertEquals(0, notify.rules().maxHits);
        assertEquals(9f, copy.actions().setByCallerMagnitude(DAMAGE, -1f), 1e-6f);
    }
}
