package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * NBT codec for {@link Montage} — the payload of an {@code .es_montage} asset (doc 24 §4.9.1).
 *
 * <p>Defaults are not written, the way {@link ClipCodec} leaves out empty curves: a montage with
 * Unreal's default blends, no sync group and the default group is {@code name + slots + sections
 * + notifies} and nothing else, and a key added later reads back as its default from every file
 * saved before it existed. The editor's own segment ({@code esEditor}) is written beside this by
 * the document, not here.
 */
public final class MontageCodec {
    private MontageCodec() {}

    public static CompoundTag write(Montage montage) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", montage.name());
        if (!Montage.DEFAULT_GROUP.equals(montage.group())) {
            tag.putString("group", montage.group());
        }
        if (!montage.tags().isEmpty()) {
            ListTag tags = new ListTag();
            for (GameplayTag each : montage.tags()) {
                tags.add(StringTag.valueOf(each.name()));
            }
            tag.put("tags", tags);
        }

        ListTag slots = new ListTag();
        for (int i = 0; i < montage.slotTrackCount(); i++) {
            slots.add(writeSlot(montage.slotTrack(i)));
        }
        tag.put("slots", slots);

        ListTag sections = new ListTag();
        for (int i = 0; i < montage.sectionCount(); i++) {
            MontageSection section = montage.section(i);
            CompoundTag sectionTag = new CompoundTag();
            sectionTag.putString("name", section.name());
            sectionTag.putFloat("time", section.time());
            if (section.hasNext()) {
                sectionTag.putString("next", section.next());
            }
            sections.add(sectionTag);
        }
        tag.put("sections", sections);

        if (!MontageBlend.DEFAULT.equals(montage.blendIn())) {
            tag.put("blendIn", writeBlend(montage.blendIn()));
        }
        if (!MontageBlend.DEFAULT.equals(montage.blendOut())) {
            tag.put("blendOut", writeBlend(montage.blendOut()));
        }
        if (montage.blendOutTriggerTime() != Montage.BLEND_OUT_TRIGGER_DEFAULT) {
            tag.putFloat("blendOutTriggerTime", montage.blendOutTriggerTime());
        }
        if (!montage.enableAutoBlendOut()) {
            tag.putBoolean("autoBlendOut", false);
        }
        if (!montage.syncGroup().isEmpty()) {
            tag.putString("syncGroup", montage.syncGroup());
        }
        if (montage.syncSlotIndex() != 0) {
            tag.putInt("syncSlotIndex", montage.syncSlotIndex());
        }

        ListTag notifies = new ListTag();
        for (int i = 0; i < montage.notifyCount(); i++) {
            notifies.add(NotifyCodec.write(montage.notify(i)));
        }
        tag.put("notifies", notifies);
        // only when the tracks say something the notifies do not: a spare row, or a name
        if (!NotifyTrack.isImplied(
                montage.notifyTracks(), NotifyTrack.tracksInUse(montage.notifyCount(), montage::notify))) {
            tag.put("notifyTracks", NotifyCodec.writeTracks(montage.notifyTracks()));
        }
        // Written only when there are any, so every montage saved before montages had curves reads
        // back unchanged and needs no converter — ClipCodec's shape, for the same reason.
        if (montage.curveCount() > 0) {
            ListTag curves = new ListTag();
            for (int i = 0; i < montage.curveCount(); i++) {
                curves.add(ClipCodec.writeCurve(montage.curve(i)));
            }
            tag.put("curves", curves);
        }
        return tag;
    }

    public static Montage read(CompoundTag tag) {
        String name = tag.getString("name");
        String group = tag.contains("group", Tag.TAG_STRING) ? tag.getString("group") : Montage.DEFAULT_GROUP;

        ListTag slotsTag = tag.getList("slots", Tag.TAG_COMPOUND);
        List<MontageSlotTrack> slots = new ArrayList<>(slotsTag.size());
        for (int i = 0; i < slotsTag.size(); i++) {
            slots.add(readSlot(slotsTag.getCompound(i)));
        }

        ListTag sectionsTag = tag.getList("sections", Tag.TAG_COMPOUND);
        List<MontageSection> sections = new ArrayList<>(sectionsTag.size());
        for (int i = 0; i < sectionsTag.size(); i++) {
            CompoundTag sectionTag = sectionsTag.getCompound(i);
            sections.add(new MontageSection(
                    sectionTag.getString("name"), sectionTag.getFloat("time"), sectionTag.getString("next")));
        }
        if (sections.isEmpty()) {
            // For a HAND-WRITTEN file, not for history: the editor has always written at least one
            // section, so this is not a migration. Without a section at 0 a montage would play and
            // stop on its first sub-step (INVALID_SECTION); Unreal's EnsureStartingSection gives
            // such an asset the default one, and so does this
            sections = Montage.defaultSections();
        }

        MontageBlend blendIn = tag.contains("blendIn", Tag.TAG_COMPOUND)
                ? readBlend(tag.getCompound("blendIn"))
                : MontageBlend.DEFAULT;
        MontageBlend blendOut = tag.contains("blendOut", Tag.TAG_COMPOUND)
                ? readBlend(tag.getCompound("blendOut"))
                : MontageBlend.DEFAULT;
        float blendOutTriggerTime = tag.contains("blendOutTriggerTime", Tag.TAG_FLOAT)
                ? tag.getFloat("blendOutTriggerTime")
                : Montage.BLEND_OUT_TRIGGER_DEFAULT;
        boolean autoBlendOut = !tag.contains("autoBlendOut", Tag.TAG_BYTE) || tag.getBoolean("autoBlendOut");
        String syncGroup = tag.getString("syncGroup");
        int syncSlotIndex = tag.getInt("syncSlotIndex");

        NotifyEvent[] notifies = NotifyCodec.readAll(tag.getList("notifies", Tag.TAG_COMPOUND), NotifySource.MONTAGE);
        NotifyTrack[] notifyTracks = NotifyCodec.readTracks(tag.getList("notifyTracks", Tag.TAG_COMPOUND));
        ListTag curvesTag = tag.getList("curves", Tag.TAG_COMPOUND);
        ClipCurve[] curves = new ClipCurve[curvesTag.size()];
        for (int i = 0; i < curves.length; i++) {
            curves[i] = ClipCodec.readCurve(curvesTag.getCompound(i));
        }
        ListTag tagsTag = tag.getList("tags", Tag.TAG_STRING);
        List<String> tags = new ArrayList<>(tagsTag.size());
        for (int i = 0; i < tagsTag.size(); i++) {
            tags.add(tagsTag.getString(i));
        }
        return new Montage(
                name,
                group,
                slots,
                sections,
                blendIn,
                blendOut,
                blendOutTriggerTime,
                autoBlendOut,
                syncGroup,
                syncSlotIndex,
                notifies,
                notifyTracks,
                curves,
                tags);
    }

    private static CompoundTag writeSlot(MontageSlotTrack track) {
        CompoundTag tag = new CompoundTag();
        tag.putString("slot", track.slot());
        ListTag segments = new ListTag();
        for (MontageSegment segment : track.segments()) {
            CompoundTag segmentTag = new CompoundTag();
            segmentTag.putString("clip", segment.clipName());
            segmentTag.putFloat("startPos", segment.startPos());
            segmentTag.putFloat("animStart", segment.animStart());
            segmentTag.putFloat("animEnd", segment.animEnd());
            if (segment.playRate() != 1f) {
                segmentTag.putFloat("playRate", segment.playRate());
            }
            if (segment.loopCount() != 1) {
                segmentTag.putInt("loopCount", segment.loopCount());
            }
            segments.add(segmentTag);
        }
        tag.put("segments", segments);
        return tag;
    }

    private static MontageSlotTrack readSlot(CompoundTag tag) {
        ListTag segmentsTag = tag.getList("segments", Tag.TAG_COMPOUND);
        List<MontageSegment> segments = new ArrayList<>(segmentsTag.size());
        for (int i = 0; i < segmentsTag.size(); i++) {
            CompoundTag segmentTag = segmentsTag.getCompound(i);
            segments.add(new MontageSegment(
                    segmentTag.getString("clip"),
                    segmentTag.getFloat("startPos"),
                    segmentTag.getFloat("animStart"),
                    segmentTag.getFloat("animEnd"),
                    segmentTag.contains("playRate", Tag.TAG_FLOAT) ? segmentTag.getFloat("playRate") : 1f,
                    segmentTag.contains("loopCount", Tag.TAG_INT) ? segmentTag.getInt("loopCount") : 1));
        }
        return new MontageSlotTrack(tag.getString("slot"), segments);
    }

    private static CompoundTag writeBlend(MontageBlend blend) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("time", blend.time());
        if (blend.option() != AlphaBlendOption.DEFAULT) {
            tag.putString("option", blend.option().name());
        }
        // whatever the option: a curve drawn and then set aside for another shape is still the author's
        if (blend.customCurve().hasAnyData()) {
            tag.put("curve", RichCurveCodec.writeCurve(blend.customCurve()));
        }
        if (blend.hasBlendProfile()) {
            tag.putString("profile", blend.blendProfile());
        }
        return tag;
    }

    private static MontageBlend readBlend(CompoundTag tag) {
        return new MontageBlend(
                tag.contains("time", Tag.TAG_FLOAT) ? tag.getFloat("time") : MontageBlend.DEFAULT_TIME,
                AlphaBlendOption.parse(tag.getString("option"), AlphaBlendOption.DEFAULT),
                RichCurveCodec.readCurve(tag.getCompound("curve")),
                tag.getString("profile"));
    }
}
