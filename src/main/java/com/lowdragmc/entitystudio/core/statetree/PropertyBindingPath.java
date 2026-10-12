package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * <b>A path to a property</b> — Unreal's {@code FPropertyBindingPath} ({@code PropertyBindingPath.h}): the id of the struct it
 * starts in (a node's instance data, the parameters, an event…) and segments, each a property name and optionally an index
 * into it: {@code Array[1].B}.
 */
public final class PropertyBindingPath {

    /**
     * One step: a property, an index into it when it is a list or an array ({@code -1} for the whole), and — Unreal's
     * {@code InstanceStruct} — the class of the object it held when the path was made from a value
     * ({@link StateTreePropertyAccess#updateSegmentsFromValue}), so a path through a reference to a base class (or an
     * {@code Object}) still resolves from types alone. Equal only with the same class, as Unreal's.
     *
     * <p>{@code id} is a property bag's property id — Unreal's {@code PropertyGuid}: the property is found by it
     * ({@link StateTreePropertyBag#entryFor}), so one renamed keeps what is bound to and from it
     * ({@link StateTreePropertyAccess#refresh}). Unreal keeps it in memory only, which follows a rename made while the tree is
     * loaded; it is saved here, as a graph's variable is renamed in another asset (doc 52 §4.1). Not part of equality, as
     * Unreal's.
     */
    public record Segment(String name, int arrayIndex, @Nullable Class<?> instanceType, @Nullable UUID id) {

        public Segment(String name, int arrayIndex) {
            this(name, arrayIndex, null, null);
        }

        public Segment(String name, int arrayIndex, @Nullable Class<?> instanceType) {
            this(name, arrayIndex, instanceType, null);
        }

        public Segment withInstanceType(@Nullable Class<?> type) {
            return new Segment(name, arrayIndex, type, id);
        }

        public Segment withNameAndId(String newName, @Nullable UUID newId) {
            return new Segment(newName, arrayIndex, instanceType, newId);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Segment other && name.equals(other.name) && arrayIndex == other.arrayIndex
                    && instanceType == other.instanceType;
        }

        @Override
        public int hashCode() {
            return Objects.hash(name, arrayIndex, instanceType);
        }

        @Override
        public String toString() {
            return arrayIndex >= 0 ? name + "[" + arrayIndex + "]" : name;
        }
    }

    @Nullable
    private final UUID structId;
    private final List<Segment> segments;

    public PropertyBindingPath(@Nullable UUID structId, List<Segment> segments) {
        this.structId = structId;
        this.segments = List.copyOf(segments);
    }

    /** No segments: the whole struct. */
    public static PropertyBindingPath empty(@Nullable UUID structId) {
        return new PropertyBindingPath(structId, Collections.emptyList());
    }

    /**
     * Unreal's {@code FromString} ({@code PropertyBindingPath.cpp:18-88}): {@code "A.B[1].C"}, every segment non-empty; null
     * when it does not parse. As Unreal's, a segment with both a {@code [} and a {@code ]} is a name (at least one character)
     * and the index between the first {@code [} and the last {@code ]} (at least one character), read as C's {@code atoi}
     * reads it and refused when negative; what follows the {@code ]} is ignored. A segment without both brackets is all name.
     */
    @Nullable
    public static PropertyBindingPath parse(@Nullable UUID structId, String text) {
        if (text == null || text.isEmpty()) {
            return empty(structId);
        }
        List<Segment> segments = new ArrayList<>();
        for (String part : text.split("\\.", -1)) {
            Segment segment = parseSegment(part);
            if (segment == null) {
                return null;
            }
            segments.add(segment);
        }
        return new PropertyBindingPath(structId, segments);
    }

    /** Whether a property called {@code name} reads back as one segment from a path's text — no {@code .}, {@code [}, {@code ]}. */
    public static boolean isSegmentName(String name) {
        return !name.isEmpty() && name.indexOf('.') < 0 && name.indexOf('[') < 0 && name.indexOf(']') < 0;
    }

    @Nullable
    private static Segment parseSegment(String part) {
        if (part.isEmpty()) {
            return null;
        }
        int first = part.indexOf('[');
        int last = part.lastIndexOf(']');
        if (first < 0 || last < 0) {
            return new Segment(part, -1);
        }
        if (first < 1 || last - first - 1 <= 0) {
            return null;
        }
        int index = atoi(part, first + 1);
        if (index < 0) {
            return null;
        }
        return new Segment(part.substring(0, first), index);
    }

    /** C's {@code atoi} from {@code begin}: spaces skipped, a sign, the digits that follow; 0 when there are none. */
    private static int atoi(String text, int begin) {
        int i = begin;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        boolean negative = false;
        if (i < text.length() && (text.charAt(i) == '-' || text.charAt(i) == '+')) {
            negative = text.charAt(i) == '-';
            i++;
        }
        long value = 0;
        while (i < text.length() && text.charAt(i) >= '0' && text.charAt(i) <= '9') {
            value = Math.min(value * 10 + (text.charAt(i) - '0'), (long) Integer.MAX_VALUE + 1);
            i++;
        }
        value = negative ? -value : value;
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
    }

    public PropertyBindingPath withSegments(List<Segment> newSegments) {
        return new PropertyBindingPath(structId, newSegments);
    }

    @Nullable
    public UUID structId() {
        return structId;
    }

    public List<Segment> segments() {
        return segments;
    }

    public boolean isEmpty() {
        return segments.isEmpty();
    }

    /**
     * Unreal's {@code Includes} ({@code PropertyBindingPath.cpp:231-269}): this path is {@code other} or goes on under it — an
     * element counting as under its whole array ({@code Items[3]} is under {@code Items}).
     */
    public boolean includes(PropertyBindingPath other) {
        if (!Objects.equals(structId, other.structId) || segments.size() < other.segments.size()) {
            return false;
        }
        for (int i = 0; i < other.segments.size(); i++) {
            Segment segment = segments.get(i);
            Segment otherSegment = other.segments.get(i);
            if (otherSegment.equals(segment)) {
                continue;
            }
            return i == other.segments.size() - 1 && segment.arrayIndex() >= 0
                    && segment.name().equals(otherSegment.name()) && otherSegment.arrayIndex() < 0;
        }
        return true;
    }

    public PropertyBindingPath withStructId(@Nullable UUID id) {
        return new PropertyBindingPath(id, segments);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PropertyBindingPath other && Objects.equals(structId, other.structId)
                && segments.equals(other.segments);
    }

    @Override
    public int hashCode() {
        return Objects.hash(structId, segments);
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder();
        for (Segment segment : segments) {
            if (!text.isEmpty()) {
                text.append('.');
            }
            text.append(segment);
        }
        return text.toString();
    }
}
