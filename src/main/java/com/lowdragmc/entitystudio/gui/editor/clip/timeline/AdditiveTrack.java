package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The Additive Layer Tracks rows — one per corrected joint, opening into its translation, rotation
 * and scale corrections.
 *
 * <p>Two levels, the way Unreal nests a bone's transform curve under the bone. The joint row exists
 * so a rig with a dozen corrections is a dozen rows rather than thirty-six, and so that "this joint
 * is corrected" is answerable at a glance; the child rows exist because the three axis sets are
 * keyed independently and a shared row could not show which of them a diamond belonged to.
 */
public final class AdditiveTrack {

    private AdditiveTrack() {}

    /** A corrected joint. Its children are whichever of T/R/S actually carry a correction. */
    public record Joint(String jointName, List<ClipTrack> children) implements ClipTrack {

        public static Joint of(ClipDocument document, String jointName) {
            List<ClipTrack> children = new ArrayList<>();
            for (ClipDocument.AdditivePath path : ClipDocument.AdditivePath.values()) {
                ClipDocument.AdditiveChannel channel = document.additiveChannel(jointName, path);
                if (channel != null) {
                    children.add(new Axis(channel));
                }
            }
            return new Joint(jointName, children);
        }

        @Override
        public String key() {
            return "additive:" + jointName;
        }

        @Override
        public Component displayName() {
            return Component.literal(jointName);
        }

        @Override
        public ClipTrackEditor editor() {
            return AdditiveTrackEditor.JOINT;
        }

        @Override
        public int depth() {
            return 1;
        }

        /** Which channel this row is about, or null — a joint row is about all three. */
        @Nullable
        public ClipDocument.AdditiveChannel channel() {
            return null;
        }
    }

    /** One axis set of one joint's correction. */
    public record Axis(ClipDocument.AdditiveChannel channel) implements ClipTrack {

        @Override
        public String key() {
            return "additive:" + channel.jointName() + ":" + channel.path();
        }

        @Override
        public Component displayName() {
            return Component.translatable(
                    "es.clip.additive." + channel.path().name().toLowerCase(Locale.ROOT));
        }

        @Override
        public ClipTrackEditor editor() {
            return AdditiveTrackEditor.AXIS;
        }

        @Override
        public int depth() {
            return 2;
        }
    }
}
