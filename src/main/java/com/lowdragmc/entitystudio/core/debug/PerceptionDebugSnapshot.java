package com.lowdragmc.entitystudio.core.debug;

import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What the server's copy of an AI perception holds (doc 50 §6) — perception is the server's alone and nothing of it is
 * replicated, so a client sees it only as this: where the eyes are and look, each sense's dials, and what it knows of
 * each body. Unreal's gameplay debugger draws the same from {@code DescribeSelfToGameplayDebugger}.
 *
 * @param eyeX   the eyes, as the reading was taken
 * @param dirX   which way they look, a unit vector
 * @param senses         its senses, in its list's order; the first {@link #MAX_SENSES} are sent
 * @param known          what it knows of each body, at most {@link #MAX_KNOWN}; the first {@link #MAX_SENSES} stimuli
 *                       of each are sent
 * @param levelListeners how many perceptions its level has listening
 * @param levelTickNanos what a tick of its level's perception takes, all of them together, on average
 * @param levelSenses    each sense its level has made, as the sense describes itself — Unreal's PerceptionSystem
 *                       debugger category; at most {@link #MAX_LEVEL_SENSES}, each cut to {@link #MAX_LINE}
 */
public record PerceptionDebugSnapshot(
        double eyeX,
        double eyeY,
        double eyeZ,
        float dirX,
        float dirY,
        float dirZ,
        List<Sense> senses,
        List<Known> known,
        int levelListeners,
        long levelTickNanos,
        List<String> levelSenses) {

    /** How many senses a reading carries at most, and so how many stimuli of one body. */
    public static final int MAX_SENSES = 16;
    /** How many bodies a reading carries at most. */
    public static final int MAX_KNOWN = 16;
    /** How many of its level's senses a reading describes at most. */
    public static final int MAX_LEVEL_SENSES = 16;
    /** How long a sense's line may be. */
    public static final int MAX_LINE = 256;

    /**
     * A sense and its dials.
     *
     * @param radius     sight's radius, hearing's range; 0 for a sense without one
     * @param loseRadius sight's lose-sight radius
     * @param halfAngle  sight's half angle, degrees
     * @param color      what the debugger draws it in, ARGB
     */
    public record Sense(String id, boolean enabled, float radius, float loseRadius, float halfAngle, int color) {}

    /** One body it knows, and the last stimulus of each sense that perceived it. */
    public record Known(int entityId, String name, boolean hostile, boolean friendly, List<Stimulus> stimuli) {}

    /** One stimulus: its sense, whether it is perceived now, how old, how strong, and where. */
    public record Stimulus(
            String sense,
            boolean sensed,
            boolean expired,
            float age,
            float strength,
            double x,
            double y,
            double z,
            int color) {}

    public static final StreamCodec<ByteBuf, PerceptionDebugSnapshot> STREAM_CODEC =
            StreamCodec.of(PerceptionDebugSnapshot::write, PerceptionDebugSnapshot::read);

    private static void write(ByteBuf buf, PerceptionDebugSnapshot snapshot) {
        buf.writeDouble(snapshot.eyeX).writeDouble(snapshot.eyeY).writeDouble(snapshot.eyeZ);
        buf.writeFloat(snapshot.dirX).writeFloat(snapshot.dirY).writeFloat(snapshot.dirZ);
        int senseCount = Math.min(snapshot.senses.size(), MAX_SENSES);
        ByteBufCodecs.VAR_INT.encode(buf, senseCount);
        for (int i = 0; i < senseCount; i++) {
            Sense sense = snapshot.senses.get(i);
            ByteBufCodecs.STRING_UTF8.encode(buf, sense.id);
            buf.writeBoolean(sense.enabled);
            buf.writeFloat(sense.radius).writeFloat(sense.loseRadius).writeFloat(sense.halfAngle);
            buf.writeInt(sense.color);
        }
        int knownCount = Math.min(snapshot.known.size(), MAX_KNOWN);
        ByteBufCodecs.VAR_INT.encode(buf, knownCount);
        for (int i = 0; i < knownCount; i++) {
            Known known = snapshot.known.get(i);
            ByteBufCodecs.VAR_INT.encode(buf, known.entityId);
            ByteBufCodecs.STRING_UTF8.encode(buf, known.name);
            buf.writeBoolean(known.hostile).writeBoolean(known.friendly);
            int stimulusCount = Math.min(known.stimuli.size(), MAX_SENSES);
            ByteBufCodecs.VAR_INT.encode(buf, stimulusCount);
            for (int j = 0; j < stimulusCount; j++) {
                Stimulus stimulus = known.stimuli.get(j);
                ByteBufCodecs.STRING_UTF8.encode(buf, stimulus.sense);
                buf.writeBoolean(stimulus.sensed).writeBoolean(stimulus.expired);
                buf.writeFloat(stimulus.age).writeFloat(stimulus.strength);
                buf.writeDouble(stimulus.x).writeDouble(stimulus.y).writeDouble(stimulus.z);
                buf.writeInt(stimulus.color);
            }
        }
        ByteBufCodecs.VAR_INT.encode(buf, snapshot.levelListeners);
        ByteBufCodecs.VAR_LONG.encode(buf, snapshot.levelTickNanos);
        int lines = Math.min(snapshot.levelSenses.size(), MAX_LEVEL_SENSES);
        ByteBufCodecs.VAR_INT.encode(buf, lines);
        for (int i = 0; i < lines; i++) {
            ByteBufCodecs.stringUtf8(MAX_LINE).encode(buf, clip(snapshot.levelSenses.get(i)));
        }
    }

    /** At most {@link #MAX_LINE} chars, one fewer where the cut would split a surrogate pair. */
    static String clip(String line) {
        if (line.length() <= MAX_LINE) {
            return line;
        }
        return line.substring(0, Character.isHighSurrogate(line.charAt(MAX_LINE - 1)) ? MAX_LINE - 1 : MAX_LINE);
    }

    /** Each count is checked against its cap before anything is allocated: the bytes come from the other side. */
    private static PerceptionDebugSnapshot read(ByteBuf buf) {
        double eyeX = buf.readDouble();
        double eyeY = buf.readDouble();
        double eyeZ = buf.readDouble();
        float dirX = buf.readFloat();
        float dirY = buf.readFloat();
        float dirZ = buf.readFloat();
        int senseCount = ByteBufCodecs.readCount(buf, MAX_SENSES);
        List<Sense> senses = new ArrayList<>(senseCount);
        for (int i = 0; i < senseCount; i++) {
            senses.add(new Sense(
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    buf.readBoolean(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readInt()));
        }
        int knownCount = ByteBufCodecs.readCount(buf, MAX_KNOWN);
        List<Known> known = new ArrayList<>(knownCount);
        for (int i = 0; i < knownCount; i++) {
            int entityId = ByteBufCodecs.VAR_INT.decode(buf);
            String name = ByteBufCodecs.STRING_UTF8.decode(buf);
            boolean hostile = buf.readBoolean();
            boolean friendly = buf.readBoolean();
            int stimulusCount = ByteBufCodecs.readCount(buf, MAX_SENSES);
            List<Stimulus> stimuli = new ArrayList<>(stimulusCount);
            for (int j = 0; j < stimulusCount; j++) {
                stimuli.add(new Stimulus(
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        buf.readBoolean(),
                        buf.readBoolean(),
                        buf.readFloat(),
                        buf.readFloat(),
                        buf.readDouble(),
                        buf.readDouble(),
                        buf.readDouble(),
                        buf.readInt()));
            }
            known.add(new Known(entityId, name, hostile, friendly, stimuli));
        }
        int levelListeners = ByteBufCodecs.VAR_INT.decode(buf);
        long levelTickNanos = ByteBufCodecs.VAR_LONG.decode(buf);
        int lines = ByteBufCodecs.readCount(buf, MAX_LEVEL_SENSES);
        List<String> levelSenses = new ArrayList<>(lines);
        for (int i = 0; i < lines; i++) {
            levelSenses.add(ByteBufCodecs.stringUtf8(MAX_LINE).decode(buf));
        }
        return new PerceptionDebugSnapshot(
                eyeX, eyeY, eyeZ, dirX, dirY, dirZ, senses, known, levelListeners, levelTickNanos, levelSenses);
    }
}
