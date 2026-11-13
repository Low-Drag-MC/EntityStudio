package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

/**
 * Names a movement base where an object cannot go (the wire, a correction, a request): its kind (the position of its
 * {@code MovementBaseKind} in the sorted registry, the same on both ends), its key within that kind (an entity id, a
 * rigid body's network number…) and a part of it (Unreal's {@code MovementBaseBoneName}; -1 for the whole).
 */
public record BaseRef(int kind, long key, int part) {

    public static final int NO_KIND = -1;
    public static final int NO_PART = -1;
    public static final BaseRef NONE = new BaseRef(NO_KIND, 0L, NO_PART);

    public boolean isNone() {
        return kind == NO_KIND;
    }

    public boolean names(MovementBase base) {
        return base != null && base.kind() == kind && base.key() == key && base.part() == part;
    }

    public static BaseRef of(MovementBase base) {
        return base == null ? NONE : new BaseRef(base.kind(), base.key(), base.part());
    }

    /** One byte for none, which is every body not standing on anything. */
    public static void write(ESStateOut out, int kind, long key, int part) {
        out.varInt(kind + 1);
        if (kind != NO_KIND) {
            out.varLong(key);
            out.varInt(part + 1);
        }
    }

    public static BaseRef read(ESStateIn in) {
        int kind = readKind(in);
        if (kind == NO_KIND) {
            return NONE;
        }
        return new BaseRef(kind, in.varLong(), readPart(in));
    }

    /**
     * {@link #write}'s parts one at a time, for a decoder that runs per body per tick and keeps them where they are
     * stored rather than in a new reference: this for the kind; when it is not {@link #NO_KIND}, {@code in.varLong()}
     * for the key and then {@link #readPart}.
     */
    public static int readKind(ESStateIn in) {
        return in.varInt() - 1;
    }

    public static int readPart(ESStateIn in) {
        return in.varInt() - 1;
    }
}
