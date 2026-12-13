package com.lowdragmc.entitystudio.runtime.sequence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.controlrig.RigControlChannels;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.CustomPrimitiveDataTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LifetimeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.MaterialParameterTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ParameterKind;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** Reading a file this version did not write: whatever of it can be played still is. */
class SequenceCodecTest {

    @Test
    void anEmptyFileIsAnEmptySequence() {
        Sequence read = SequenceCodec.read(new CompoundTag());
        assertEquals(0f, read.duration());
        assertEquals(Sequence.DEFAULT_FRAME_RATE, read.frameRate());
        assertTrue(read.bindings().isEmpty());
        assertTrue(read.tracks().isEmpty());
    }

    /** A length that is no number would be a playback that never ends, holding its bodies for good. */
    @Test
    void aLengthThatIsNoNumberIsNoLength() {
        CompoundTag tag = SequenceCodec.write(Sequence.builder().duration(3f).build());
        tag.putFloat("duration", Float.NaN);
        assertEquals(0f, SequenceCodec.read(tag).duration());
        tag.putFloat("duration", Float.POSITIVE_INFINITY);
        assertEquals(0f, SequenceCodec.read(tag).duration());
        tag.putFloat("duration", -2f);
        assertEquals(0f, SequenceCodec.read(tag).duration());

        tag.putFloat("frameRate", Float.NaN);
        assertEquals(Sequence.DEFAULT_FRAME_RATE, SequenceCodec.read(tag).frameRate());
    }

    /** Which object each body parameter of an event takes is kept, "none" included, and an entry that is no id dropped. */
    @Test
    void theObjectsAnEventKeyNamesAreKept() {
        Sequence written = Sequence.builder()
                .duration(2f)
                .role("attacker", tracks -> {})
                .role("victim", tracks -> {})
                .event(1f, "execute", null, java.util.Map.of("victim", "victim", "attacker", "attacker", "nobody", ""))
                .build();
        CompoundTag tag = SequenceCodec.write(written);
        Sequence read = SequenceCodec.read(tag);
        assertEquals(written, read);
        EventTrack.Key key = ((EventTrack) read.tracks().get(0)).keys().get(0);
        assertEquals(SequenceBinding.idOf("victim"), key.objects().get("victim"));
        assertEquals(EventTrack.NOBODY, key.objects().get("nobody"));

        CompoundTag mangled = tag.copy();
        mangled.getList("tracks", Tag.TAG_COMPOUND)
                .getCompound(0)
                .getCompound("data")
                .getList("keys", Tag.TAG_COMPOUND)
                .getCompound(0)
                .getCompound("objects")
                .putString("victim", "not an id");
        EventTrack.Key kept = ((EventTrack) SequenceCodec.read(mangled).tracks().get(0))
                .keys()
                .get(0);
        assertEquals(2, kept.objects().size());
        assertTrue(!kept.objects().containsKey("victim"));
    }

    @Test
    void anAnimationsWarpTargetsAndMixAnEventForThePreviewAndAStandInsPlaceAreKept() {
        AnimationTrack.Section lunge = AnimationTrack.Section.montage("lunge", 0f, 1.5f)
                .withMix(new RootMotionMix(MoveMixMode.OVERRIDE_VELOCITY, RootMotionTurn.LOCKED))
                .withWarps(java.util.List.of(
                        AnimationTrack.Warp.at("Reach", SequenceBinding.idOf("victim"))
                                .offset(OffsetDirection.TARGET_TO_OWNER, new Vector3f(1.2f, 0f, 0f)),
                        new AnimationTrack.Warp(
                                "Face",
                                SequenceBinding.idOf("victim"),
                                "head",
                                false,
                                OffsetDirection.WORLD,
                                null,
                                15f)));
        Sequence written = Sequence.builder()
                .duration(2f)
                .role("attacker", attacker -> attacker.animation("", track -> track.section(lunge)))
                .role("victim", victim -> victim.standIn(0f, 0f, 4.5f, 180f)
                        // doc 69 §34: stepping back from wherever it stands
                        .transform(keys -> keys.at(1f, 0f, 0f, -1f).fromStart()))
                .eventInPreview(1f, "struck", null, java.util.Map.of())
                .event(1.2f, "killed", null, java.util.Map.of())
                .build();
        Sequence read = SequenceCodec.read(SequenceCodec.write(written));
        assertEquals(written, read);

        AnimationTrack.Section section = ((AnimationTrack)
                        read.binding("attacker").tracks().get(0))
                .sections()
                .get(0);
        assertEquals(AnimationTrack.Kind.MONTAGE, section.kind());
        assertEquals(RootMotionTurn.LOCKED, section.mix().turn());
        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, section.mix().mixMode());
        assertEquals(2, section.warps().size());
        assertEquals(new Vector3f(1.2f, 0f, 0f), section.warps().get(0).offset());
        assertEquals("head", section.warps().get(1).part());
        assertTrue(!section.warps().get(1).follow());

        java.util.List<EventTrack.Key> keys = ((EventTrack) read.tracks().get(0)).keys();
        assertTrue(keys.get(0).inPreview());
        assertTrue(!keys.get(1).inPreview());

        assertEquals(
                new SequenceBinding.StandIn(0f, 0f, 4.5f, 180f),
                read.binding("victim").standIn());
        assertEquals(SequenceBinding.StandIn.ORIGIN, read.binding("attacker").standIn());
        assertEquals(
                TransformTrack.From.START,
                TransformTrack.of(read.binding("victim")).from(),
                "measured from where it starts, read back so");
    }

    @Test
    void anAnimationSaidNothingOfWritesNoneOfItsNewFields() {
        CompoundTag tag = SequenceCodec.write(Sequence.builder()
                .duration(1f)
                .role(
                        "attacker",
                        attacker -> attacker.animation(
                                "", track -> track.section(AnimationTrack.Section.clip("walk", 0f, 1f))))
                .build());
        CompoundTag section = tag.getList("bindings", Tag.TAG_COMPOUND)
                .getCompound(0)
                .getList("tracks", Tag.TAG_COMPOUND)
                .getCompound(0)
                .getCompound("data")
                .getList("sections", Tag.TAG_COMPOUND)
                .getCompound(0);
        assertTrue(!section.contains("mix") && !section.contains("turn") && !section.contains("warps"));
        assertTrue(!tag.getList("bindings", Tag.TAG_COMPOUND).getCompound(0).contains("settings"));
    }

    @Test
    void aPreviewSceneItsOriginAndTheObjectThatPlaysARoleThereAreKeptBesideTheStandIn() {
        UUID anchor = UUID.randomUUID();
        UUID boss = UUID.randomUUID();
        Sequence built =
                Sequence.builder().duration(1f).role("boss", tracks -> {}).build();
        SequenceBinding role = built.binding("boss");
        CompoundTag settings = SequenceBinding.StandIn.with(
                SequenceBinding.withSceneObject(role.settings(), boss), new SequenceBinding.StandIn(1f, 0f, 2f, 90f));
        Sequence written = new Sequence(
                built.duration(),
                built.frameRate(),
                List.of(new SequenceBinding(
                        role.id(), role.name(), role.kind(), "", false, false, false, settings, role.tracks())),
                built.tracks(),
                "",
                SequencePreviewScene.of("es:arena").onAnchor(anchor));
        Sequence read = SequenceCodec.read(SequenceCodec.write(written));
        assertEquals(SequencePreviewScene.of("es:arena").onAnchor(anchor), read.preview());
        // or at a place of the scene, in its numbers
        SequencePreviewScene placed = SequencePreviewScene.of("es:arena").laidOutAt(new Vec3(2.5, -60, -4), 135f);
        assertEquals(placed, SequencePreviewScene.read(placed.write()));
        assertTrue(
                !SequencePreviewScene.of("es:arena").write().contains("at"),
                "the scene's origin, the default, writes no place");
        assertEquals(boss, read.binding("boss").sceneObject());
        assertEquals(
                new SequenceBinding.StandIn(1f, 0f, 2f, 90f),
                read.binding("boss").standIn());
        // a stand-in moved keeps who plays the role in the scene, and the other way about
        CompoundTag moved = SequenceBinding.StandIn.with(settings, SequenceBinding.StandIn.ORIGIN);
        assertEquals(boss, SequenceBinding.sceneObjectOf(moved));
        assertEquals(SequenceBinding.StandIn.ORIGIN, SequenceBinding.StandIn.of(moved));
        assertEquals(
                new SequenceBinding.StandIn(1f, 0f, 2f, 90f),
                SequenceBinding.StandIn.of(SequenceBinding.withSceneObject(settings, null)));
    }

    @Test
    void noPreviewSceneWritesNothingAndAnOriginWithNoSceneIsNone() {
        CompoundTag tag = SequenceCodec.write(Sequence.builder().duration(1f).build());
        assertTrue(!tag.contains("preview"));
        assertEquals(SequencePreviewScene.NONE, SequenceCodec.read(tag).preview());
        assertEquals(SequencePreviewScene.NONE, new SequencePreviewScene("", UUID.randomUUID(), new Vec3(1, 2, 3), 9f));
    }

    @Test
    void aControlRigTracksRigWeightAndControlsAreKept() {
        Sequence written = Sequence.builder()
                .duration(2f)
                .role("actor", tracks -> tracks.controlRig(keys -> keys.fk()
                                .blend(ControlRigLayer.Blend.ADDITIVE)
                                .order(2)
                                .weight(0f, 0f)
                                .weight(0.5f, 1f)
                                .key("arm", RigControlType.EULER_TRANSFORM, 5, 0f, 0f)
                                .key("arm", RigControlType.EULER_TRANSFORM, 5, 1f, 90f)
                                .smooth())
                        .controlRig(keys -> keys.component(new ComponentPath("hand", "control_rig", 1))
                                .key("Reach", RigControlType.FLOAT, 0, 0.25f, 1f)
                                .whenFinished(SequenceTrack.WhenFinished.KEEP))
                        .controlRig(keys -> keys.rig("es:arm_rig").key("Target", RigControlType.POSITION, 1, 0f, 2f)))
                .build();
        CompoundTag tag = SequenceCodec.write(written);
        Sequence read = SequenceCodec.read(tag);
        assertEquals(written, read);
        ControlRigTrack fk = (ControlRigTrack) read.bindings().get(0).tracks().get(0);
        assertTrue(fk.fk());
        assertEquals(9, fk.controls().get(0).channels().size(), "every channel of its kind, those with no keys empty");
        float[] at = new float[RigControlChannels.MAX];
        fk.controls().get(0).eval(1f, at);
        assertEquals(90f, at[5], 1e-4f);
        assertTrue(Float.isNaN(at[0]), "a channel with no keys is none");
        ControlRigTrack component =
                (ControlRigTrack) read.bindings().get(0).tracks().get(1);
        assertEquals(new ComponentPath("hand", "control_rig", 1), component.component());
        assertEquals(SequenceTrack.WhenFinished.KEEP, component.whenFinished());
    }

    @Test
    void materialParameterAndCustomDataTracksAreKeptWithTheirSlotsKindsAndIndexes() {
        ComponentPath body = new ComponentPath("Body", "mesh_renderer", 1);
        Sequence written = Sequence.builder()
                .duration(2f)
                .role("actor", tracks -> tracks.materialParameters(body, keys -> keys.scalar("Glow", 0f, 0f)
                                .scalar("Glow", 1f, 4f)
                                .color("Tint", 0.5f, 1f, 0.5f, 0.25f, 1f)
                                .vector("Offset", 0f, 1f, 2f, 3f))
                        .materialParameters(body, keys -> keys.slot(2)
                                .scalar("Glow", 0f, 9f)
                                .whenFinished(SequenceTrack.WhenFinished.KEEP))
                        .customPrimitiveData(body, keys -> keys.scalar(4, 0f, 1f)
                                .vector2(34, 0f, 0.5f, 0.75f)
                                .vector3(0, 1f, 1f, 2f, 3f)
                                .color(8, 0f, 1f, 0f, 0f, 1f)
                                .whenFinished(SequenceTrack.WhenFinished.KEEP)))
                .build();
        Sequence read = SequenceCodec.read(SequenceCodec.write(written));
        assertEquals(written, read);
        List<SequenceTrack> tracks = read.bindings().get(0).tracks();
        MaterialParameterTrack all = (MaterialParameterTrack) tracks.get(0);
        assertEquals(MeshRendererBase.ALL_SLOTS, all.slot(), "every material unless a slot is said");
        assertEquals(SequenceTrack.WhenFinished.RESTORE, all.whenFinished(), "put back unless said");
        assertEquals(
                List.of("Glow", "Tint", "Offset"),
                all.parameters().stream()
                        .map(MaterialParameterTrack.Parameter::name)
                        .toList());
        assertEquals(ParameterKind.COLOR, all.parameters().get(1).kind());
        assertEquals(4, all.parameters().get(1).channels().size(), "a colour's alpha too");
        assertEquals(2, ((MaterialParameterTrack) tracks.get(1)).slot());
        CustomPrimitiveDataTrack data = (CustomPrimitiveDataTrack) tracks.get(2);
        assertEquals(
                List.of(4, 34, 0, 8),
                data.channels().stream()
                        .map(CustomPrimitiveDataTrack.Channel::index)
                        .toList());
        assertEquals(ParameterKind.VECTOR2, data.channels().get(1).kind());
        assertEquals(SequenceTrack.WhenFinished.KEEP, data.whenFinished());
    }

    @Test
    void aMaterialTrackSaysNothingOfWhatItLeavesAtItsDefaults() {
        ComponentPath body = ComponentPath.of("mesh_renderer");
        CompoundTag tag = SequenceCodec.write(Sequence.builder()
                .role("actor", tracks -> tracks.materialParameters(body, keys -> keys.scalar("Glow", 0f, 1f)))
                .build());
        CompoundTag track = tag.getList("bindings", Tag.TAG_COMPOUND)
                .getCompound(0)
                .getList("tracks", Tag.TAG_COMPOUND)
                .getCompound(0)
                .getCompound("data");
        assertTrue(track.contains("parameters"), track.toString());
        assertTrue(!track.contains("slot") && !track.contains("whenFinished"), track.toString());
    }

    @Test
    void customDataPastItsLastNumberIsCutAndAKindNobodyKnowsIsANumber() {
        CustomPrimitiveDataTrack.Channel last =
                new CustomPrimitiveDataTrack.Channel(99, ParameterKind.COLOR, List.of());
        assertEquals(35, last.index(), "no number past the 36th");
        assertEquals(4, last.channels().size(), "each number of its kind a curve, empty when not given");
        assertTrue(!last.keyed());
        CustomPrimitiveDataTrack past = new CustomPrimitiveDataTrack.Builder(ComponentPath.of("mesh_renderer"))
                .scalar(40, 0f, 1f)
                .scalar(50, 1f, 2f)
                .build();
        assertEquals(1, past.channels().size(), "keys cut to the one last number are one channel's");
        assertEquals(2, past.channels().get(0).channels().get(0).numKeys());
        CompoundTag saved = CustomPrimitiveDataTrack.TYPE.write(
                new CustomPrimitiveDataTrack.Builder(ComponentPath.of("mesh_renderer"))
                        .vector3(3, 0f, 1f, 2f, 3f)
                        .build());
        saved.getList("channels", Tag.TAG_COMPOUND).getCompound(0).putString("kind", "quaternion");
        CustomPrimitiveDataTrack read = CustomPrimitiveDataTrack.TYPE.read(saved);
        assertEquals(ParameterKind.SCALAR, read.channels().get(0).kind());
        assertEquals(3, read.channels().get(0).index());
        assertEquals(1f, read.channels().get(0).channels().get(0).eval(0f), "its first number kept");
    }

    @Test
    void aClipReadIntoAnFkTrackKeysOnlyTheChannelsThatMove() {
        LocalPose bind = new LocalPose(2);
        bind.setTranslation(1, 0f, 1f, 0f);
        Skeleton skeleton = new Skeleton(new Joint[] {new Joint("root", -1), new Joint("spine", 0)}, bind);
        Track lift =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 0.5f}, new float[] {
                    0f, 1f, 0f, 0f, 2f, 0f
                });
        Clip clip = new Clip("lift", 0.5f, false, new Track[] {lift}, Clip.NO_NOTIFIES, null);
        ControlRigTrack track =
                ControlRigTrack.builder().fk().loadClip(clip, skeleton, 1f, 10f).build();
        ControlRigTrack.Control spine = track.controls().stream()
                .filter(control -> control.name().equals("spine"))
                .findFirst()
                .orElseThrow();
        assertEquals(6, spine.channels().get(1).numKeys(), "a key each tenth of a second, the end one too");
        assertEquals(2, spine.channels().get(0).numKeys(), "one that never moves is keyed at the clip's two ends");
        assertEquals(1.5f, spine.channels().get(0).lastKey().time, 1e-5f);
        float[] at = new float[RigControlChannels.MAX];
        spine.eval(1.25f, at);
        assertEquals(1.5f, at[1], 1e-4f, "keyed from where the clip was put");
    }

    @Test
    void aTrackOfAKindNobodyRegisteredIsLeftOutAndTheRestKept() {
        Sequence written = Sequence.builder()
                .duration(2f)
                .role("actor", tracks -> tracks.event(1f, "hit", new CompoundTag()))
                .fade(keys -> keys.key(0f, 1f).key(1f, 0f))
                .build();
        CompoundTag tag = SequenceCodec.write(written);
        CompoundTag unknown = new CompoundTag();
        unknown.putString("type", "another_mod:wobble");
        unknown.put("data", new CompoundTag());
        ListTag own = tag.getList("tracks", Tag.TAG_COMPOUND);
        own.add(0, unknown);
        ListTag roles = tag.getList("bindings", Tag.TAG_COMPOUND).getCompound(0).getList("tracks", Tag.TAG_COMPOUND);
        roles.add(unknown.copy());

        Sequence read = SequenceCodec.read(tag);
        assertEquals(written, read);
        assertTrue(read.bindings().get(0).tracks().get(0) instanceof EventTrack);
    }

    @Test
    void whenASlotIsThereAndWhatDirectsItAreSavedWithIt() {
        Sequence written = Sequence.builder()
                .duration(4f)
                .director("estest:director")
                .spawn(
                        "prop",
                        "estest:prop",
                        tracks -> tracks.lifetime(
                                new LifetimeTrack.Section(2.5f, 1f), new LifetimeTrack.Section(0.5f, 1f)))
                .role("gone", tracks -> tracks.disabled())
                .build();
        Sequence read = SequenceCodec.read(SequenceCodec.write(written));
        assertEquals(written, read);
        assertEquals("estest:director", read.director());
        LifetimeTrack lifetime = LifetimeTrack.of(read.binding("prop"));
        assertEquals(0.5f, lifetime.sections().get(0).start(), "kept in order of start");
        assertEquals(
                "",
                SequenceCodec.read(SequenceCodec.write(Sequence.builder().build()))
                        .director());
        assertTrue(!SequenceCodec.write(Sequence.builder().build()).contains("director"), "none is not written at all");
        Sequence played = written.played();
        assertTrue(played != written && played.binding("gone") == null, "a disabled object is left out");
        assertEquals("estest:director", played.director(), "and the director is kept");
    }

    @Test
    void whatASlotFollowsAndForHowLongIsSavedWithIt() {
        Sequence written = Sequence.builder()
                .duration(4f)
                .role("actor", tracks -> {})
                .camera("chase", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 2f, -3f))
                        .attach(
                                AttachTrack.Section.of(0f, 1.5f, "actor"),
                                AttachTrack.Section.of(2f, 2f, "actor")
                                        .on("body/head")
                                        .placeOnly()))
                .build();
        Sequence read = SequenceCodec.read(SequenceCodec.write(written));
        assertEquals(written, read);
        AttachTrack attach = AttachTrack.of(read.binding("chase"));
        assertEquals(2, attach.sections().size());
        assertTrue(attach.sectionAt(1f).followRotation());
        assertEquals(null, attach.sectionAt(1.75f), "between its stretches it follows nothing");
        assertEquals("body/head", attach.sectionAt(3f).object());
        assertTrue(!attach.sectionAt(3f).followRotation());
        assertEquals(read.binding("actor").id(), attach.sectionAt(3f).target());
    }

    @Test
    void aSlotWithNoIdOrAKindNobodyKnowsIsStillASlot() {
        CompoundTag tag = SequenceCodec.write(
                Sequence.builder().duration(1f).role("actor", tracks -> {}).build());
        CompoundTag slot = tag.getList("bindings", Tag.TAG_COMPOUND).getCompound(0);
        slot.remove("id");
        slot.putString("kind", "HOLOGRAM");

        SequenceBinding read = SequenceCodec.read(tag).bindings().get(0);
        assertEquals(SequenceBinding.idOf("actor"), read.id(), "named by its name, as one made in code is");
        assertEquals(SequenceBinding.Kind.ROLE, read.kind());
    }
}
