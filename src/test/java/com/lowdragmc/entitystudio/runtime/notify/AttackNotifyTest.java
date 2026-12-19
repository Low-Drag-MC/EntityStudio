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
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * {@link AttackNotify} as an asset: registered under its id, every setting round-trips through the
 * clip codec — the nested volume and rules by the persisted walk, the actions by their own codec — and
 * the name is what the timeline shows and renames.
 */
class AttackNotifyTest {

    private static final GameplayTag DAMAGE = GameplayTag.of("damage");
    private static final GameplayTag HEAVY = GameplayTag.of("attack.heavy");
    private static final GameplayTag LAUNCH = GameplayTag.of("launch");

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
        assertEquals(
                AttackNotify.VolumeScope.THIS_PREFAB, notify.sourceScope(), "its own prefab, as before the switch");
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

    @Test
    void everySettingRoundTripsThroughTheCodec() {
        AttackNotify notify = new AttackNotify("Heavy");
        notify.setSourceMode(AttackNotify.SourceMode.SHAPE);
        notify.setSourceChannel(CollisionChannels.TRIGGER_ID);
        notify.setSourceUnder("Hand_L");
        notify.setSourceScope(AttackNotify.VolumeScope.WORN);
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
                .hitParameter(LAUNCH, 8f)
                .attackTag(HEAVY)
                .eventToInstigator(GameplayTag.of("event.hit.landed"))
                .eventToTarget(GameplayTag.of("event.hit.taken"))
                .cue(GameplayTag.of("gameplaycue.hit.clang"))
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
        assertEquals(AttackNotify.VolumeScope.WORN, read.sourceScope());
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
        assertEquals(
                List.of(AssetRef.of("estest:strike"), AssetRef.of("estest:ignite")),
                read.actions().effects.stream()
                        .map(entry -> AssetRef.of(entry.effect()))
                        .toList());
        assertTrue(read.actions().effects.get(0).parameters().isEmpty(), "the strike was given nothing");
        assertEquals(DAMAGE, read.actions().effects.get(1).parameters().get(0).tag(), "the ignite its own number");
        assertEquals(12f, read.actions().effects.get(1).parameters().get(0).value(), 1e-6f);
        assertEquals(8f, read.actions().getHitParameter(LAUNCH, -1f), 1e-6f);
        assertFalse(read.actions().hasHitParameter(DAMAGE), "an effect's number is not the hit's");
        assertTrue(read.actions().attackTags.hasTag(HEAVY));
        assertEquals(GameplayTag.of("event.hit.landed"), read.actions().eventToInstigator);
        assertEquals(GameplayTag.of("event.hit.taken"), read.actions().eventToTarget);
        assertEquals(
                List.of(GameplayTag.of("gameplaycue.hit.clang")),
                read.actions().cues.explicit());
        assertTrue(read.actions().whenBlocked);
    }

    /** A cleave saved before a window could name what is worn: no scope written, so its own prefab, as it then was. */
    @Test
    void aWindowSavedBeforeTheScopeReadsAsItsOwnPrefab() throws Exception {
        CompoundTag saved = TagParser.parseTag("{duration: 0.2799999713897705f, data: {volume: {mode: \"shape\","
                + " colliders: {channel: \"es:attack\", under: \"\"}, shape: {shape: {convexPoints: [],"
                + " meshTwoSided: 0b, kind: \"CAPSULE\", halfHeight: 0.7849999666213989f, radius: 0.25f,"
                + " convexTriangles: [], halfExtents: [0.5f, 0.5f, 0.5f], mesh: \"\"}, offset: [-0.04932428523898125f,"
                + " -0.8566486239433289f, -0.9879217147827148f], rotation: [53.21662521362305f, 3.656120538711548f,"
                + " -179.36097717285156f], profile: \"es:attack_volume\", bone: \"grip_r\"}}, name: \"zuijin_cleave\","
                + " rules: {onlyObjectTypes: [], sweep: 1b, hitSelf: 0b, reHitSeconds: 0.0f, hitVehicle: 0b,"
                + " hitAllies: 0b, lineOfSight: 1b, produceHitsOnServer: 0b, reportTolerance: 1.0f, followPose: 1b,"
                + " maxHits: 0}, actions: {effects: [{effect:"
                + " \"file(./ldlib2/assets/es_examples_cinderfall/ability/zuijin_damage.es_effect.nbt)\","
                + " parameters: [{tag: \"data.damage\", value: 6.0f}]}]}}, id: 1, time: 0.7599999904632568f,"
                + " type: \"es:attack\"}");

        AttackNotify read =
                (AttackNotify) NotifyCodec.read(saved, NotifySource.MONTAGE).instance();

        assertEquals("zuijin_cleave", read.name());
        assertEquals(AttackNotify.SourceMode.SHAPE, read.sourceMode());
        assertEquals(EsShape.Kind.CAPSULE, read.shape().shape.kind);
        assertEquals("grip_r", read.shape().bone.name());
        assertEquals(1, read.actions().effects.size(), "the rest of it read too");
        assertEquals(AttackNotify.VolumeScope.THIS_PREFAB, read.sourceScope());
    }

    @Test
    void noActionsWritesNoActionsKeyAndALoadReplacesThem() {
        CompoundTag tag = new AttackNotify("Light").save();
        assertFalse(tag.contains("actions", Tag.TAG_COMPOUND), "nothing authored, nothing written");
        AttackNotify read = new AttackNotify();
        read.actions().hitParameter(DAMAGE, 1f);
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
     * The gizmo cannot drag a volume outside the range its own Inspector row declares.
     *
     * <p>A scale handle is the one writer of a shape's numbers that does not go through the configurator — so it was
     * free to write what the row would refuse. Dragged to the volume's centre that is a radius of 0:
     * {@code boundingRadius()} returns 0, the swept volume is a point that nothing can overlap, and the row shows a
     * number outside the range it is drawn from. Which reads as "the attack stopped hitting" with a shape still drawn
     * in the viewport, since a degenerate outline still looks like an outline at a glance.
     *
     * <p>Round-tripped both ways as well: {@code scale()} then {@code setScale()} must leave a shape alone, or a gizmo
     * appearing over a volume would resize it by being drawn.
     */
    @Test
    void aScaleDragStaysInsideTheRangeTheRowsDeclare() {
        // the kinds a notify's shape can be: a hull or a mesh is a collider's, never a query's
        for (EsShape.Kind kind : EsShape.QUERY_KINDS) {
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
            // Compared as a float, because that is what the fields are: the range is declared in
            // doubles for the annotation, and (float) 0.01 is a hair below 0.01
            float min = (float) EsShape.MIN_RADIUS;
            assertTrue(shape.radius >= min, kind + ": a radius below its own minimum, " + shape.radius);
            assertTrue(
                    shape.halfExtents.minComponent() >= min,
                    kind + ": a box half extent below the minimum, " + shape.halfExtents);
            // A capsule's half height may be zero — that one is a sphere, and its radius is still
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
        notify.actions().hitParameter(DAMAGE, 3f);
        AttackNotify copy = (AttackNotify) notify.copy();
        copy.actions().hitParameter(DAMAGE, 9f);
        copy.rules().maxHits = 2;
        assertEquals(3f, notify.actions().getHitParameter(DAMAGE, -1f), 1e-6f);
        assertEquals(0, notify.rules().maxHits);
        assertEquals(9f, copy.actions().getHitParameter(DAMAGE, -1f), 1e-6f);
    }
}
