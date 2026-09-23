package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.runtime.asset.NotifyCodec;
import com.lowdragmc.entitystudio.runtime.combat.HitPayload;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AttackNotify} as an asset: registered under its id, every setting round-trips through the
 * clip codec — the nested shape and rules by the persisted walk, the payload rows by hand — and the
 * name is what the timeline shows and renames.
 */
class AttackNotifyTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
        RuntimeNotifyTypes.bootstrap();
        CollisionChannels.bootstrap();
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
        assertEquals(AttackNotify.SourceMode.COLLIDERS, notify.sourceMode());
        assertEquals(CollisionChannels.ATTACK_ID, notify.sourceChannel());
        assertTrue(notify.onlyObjectTypes().isEmpty(), "whoever answers an attack, bodies included");
        assertTrue(notify.rules().sweep);
        assertEquals(0f, notify.rules().reHitSeconds, "once per window");
        assertEquals(0, notify.rules().maxHits, "no cap");
        assertFalse(notify.rules().hitSelf);
        assertFalse(notify.rules().hitVehicle);
        assertEquals(EsShape.Kind.BOX, notify.shape().shape.kind);
        assertEquals(0.5f, notify.shape().shape.halfExtents.x);
        assertTrue(notify.payload().isEmpty());
        assertEquals("", notify.label(), "unnamed: the bar shows the type");
    }

    /**
     * A window saved before doc 41 said "target channel, and whether plain bodies count"; it opens as
     * the object types that meant, so a hurt-boxes-only window stays one.
     */
    @Test
    void aWindowSavedWithATargetChannelOpensAsTheObjectTypesItMeant() {
        assertEquals(java.util.List.of(CollisionChannels.HURT_ID), legacy(CollisionChannels.HURT_ID, false),
                "plain bodies off: the target's type alone");
        assertTrue(legacy(CollisionChannels.HURT_ID, true).isEmpty(),
                "the usual target with plain bodies on: whoever answers the attack, which is the default");
        assertEquals(java.util.List.of(CollisionChannels.TRIGGER_ID, CollisionChannels.BODY_ID),
                legacy(CollisionChannels.TRIGGER_ID, true), "an unusual target keeps the bodies it used to hit");
    }

    private static java.util.List<String> legacy(String targetChannel, boolean hitPlainBodies) {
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

    @Test
    void everySettingRoundTripsThroughTheCodec() {
        AttackNotify notify = new AttackNotify("Heavy");
        notify.setSourceMode(AttackNotify.SourceMode.SHAPE);
        notify.setSourceChannel(CollisionChannels.TRIGGER_ID);
        notify.setOnlyObjectTypes(CollisionChannels.HURT_ID, CollisionChannels.BODY_ID);
        notify.shape().shape.kind = EsShape.Kind.CAPSULE;
        notify.shape().shape.radius = 0.15f;
        notify.shape().shape.halfHeight = 0.6f;
        notify.shape().bone = BoneName.of("Hand_R");
        notify.shape().offset.set(0.1f, 0.2f, 0.3f);
        notify.shape().rotation.set(10f, 20f, 30f);
        notify.rules().sweep = false;
        notify.rules().reHitSeconds = 0.25f;
        notify.rules().maxHits = 4;
        notify.rules().hitSelf = true;
        notify.rules().hitVehicle = true;
        notify.setPayload("damage", "12");
        notify.setPayload("effect", "minecraft:slowness");

        NotifyEvent back = NotifyCodec.read(NotifyCodec.write(NotifyEvent.state(3, 0.2f, 0.3f, 1, notify)),
                NotifySource.MONTAGE);

        assertEquals(AttackNotify.TYPE, back.type());
        AttackNotify read = (AttackNotify) back.instance();
        assertEquals("Heavy", read.name());
        assertEquals("Heavy", back.label());
        assertEquals(AttackNotify.SourceMode.SHAPE, read.sourceMode());
        assertEquals(CollisionChannels.TRIGGER_ID, read.sourceChannel());
        assertEquals(java.util.List.of(CollisionChannels.HURT_ID, CollisionChannels.BODY_ID), read.onlyObjectTypes());
        assertEquals(EsShape.Kind.CAPSULE, read.shape().shape.kind);
        assertEquals(0.15f, read.shape().shape.radius, 1e-6f);
        assertEquals(0.6f, read.shape().shape.halfHeight, 1e-6f);
        assertEquals("Hand_R", read.shape().bone.name());
        assertEquals(0.2f, read.shape().offset.y, 1e-6f);
        assertEquals(30f, read.shape().rotation.z, 1e-6f);
        assertFalse(read.rules().sweep);
        assertEquals(0.25f, read.rules().reHitSeconds, 1e-6f);
        assertEquals(4, read.rules().maxHits);
        assertTrue(read.rules().hitSelf);
        assertTrue(read.rules().hitVehicle);
        assertEquals(2, read.payload().size());
        assertEquals("damage", read.payload().get(0).key());
        assertEquals("12", read.payload().get(0).value());
        assertEquals("minecraft:slowness", read.payload().get(1).value());

        HitPayload payload = HitPayload.of(read.name(), read.payload());
        assertEquals("Heavy", payload.tag());
        assertEquals(12f, payload.number("damage", 0f));
        assertEquals(1f, payload.number("missing", 1f), "absent is the fallback");
        assertEquals(1f, payload.number("effect", 1f), "not a number is the fallback too");
        assertEquals("minecraft:slowness", payload.get("effect"));
        assertNull(payload.get("missing"));
    }

    @Test
    void anEmptyPayloadWritesNoPayloadKeyAndReadsBackEmpty() {
        CompoundTag tag = new AttackNotify("Light").save();
        assertFalse(tag.contains("payload"), "nothing authored, nothing written");
        AttackNotify read = new AttackNotify();
        read.setPayload("stale", "1");
        read.load(tag);
        assertTrue(read.payload().isEmpty(), "a load replaces, it does not merge");
        assertEquals("Light", read.name());
    }

    @Test
    void aBlankPayloadKeyIsDroppedFromWhatAHitCarries() {
        AttackNotify notify = new AttackNotify("Light");
        notify.setPayload("", "ignored");
        notify.setPayload("damage", "3");
        HitPayload payload = HitPayload.of(notify.name(), notify.payload());
        assertEquals(1, payload.data().size());
        assertTrue(payload.has("damage"));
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
            assertTrue(shape.boundingRadius() > 0f,
                    kind + ": dragged to the centre it became a volume that cannot be hit");
            // ⚠️ Compared as a float, because that is what the fields are: the range is declared in
            // doubles for the annotation, and (float) 0.01 is a hair below 0.01
            float min = (float) EsShape.MIN_RADIUS;
            assertTrue(shape.radius >= min, kind + ": a radius below its own minimum, " + shape.radius);
            assertTrue(shape.halfExtents.minComponent() >= min,
                    kind + ": a box half extent below the minimum, " + shape.halfExtents);
            // ⚠️ A capsule's half height may be zero — that one is a sphere, and its radius is still
            // holding it open. Only the sign is refused.
            assertTrue(shape.halfHeight >= 0f, kind + ": a negative half height");

            notify.setScale(new Vector3f(500f, -500f, 500f));
            assertTrue(shape.radius <= EsShape.MAX_SIZE, kind + ": radius past the maximum");
            assertTrue(shape.halfHeight <= EsShape.MAX_SIZE, kind + ": half height past the maximum");
            assertTrue(shape.halfExtents.maxComponent() <= EsShape.MAX_SIZE,
                    kind + ": half extents past the maximum");
        }
    }

    @Test
    void aCopyIsIndependent() {
        AttackNotify notify = new AttackNotify("Light");
        notify.setPayload("damage", "3");
        AttackNotify copy = (AttackNotify) notify.copy();
        copy.setPayload("damage", "9");
        copy.rules().maxHits = 2;
        assertEquals("3", notify.payload().get(0).value());
        assertEquals(0, notify.rules().maxHits);
        assertEquals("9", copy.payload().get(0).value());
    }
}
