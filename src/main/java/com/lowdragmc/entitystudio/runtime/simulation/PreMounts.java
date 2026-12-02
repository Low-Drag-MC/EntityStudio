package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

/**
 * What the editor puts on a body for a prefab it simulates (doc 76 §9.20): the prefab's Pre-mounts that hold, in their
 * order, then the prefab itself under its own mount id. Decided where it is used, against the prefabs there are then —
 * a file names what it likes, and a prefab may have gone since. One that does not hold is left out and said why; the
 * rest still go on.
 */
public final class PreMounts {

    /** {@link Issue#index()} of the prefab's own mount id. */
    public static final int OWN = -1;

    public enum Problem {
        /** No prefab picked. */
        NO_PREFAB,
        /** A prefab there is none of. */
        MISSING_PREFAB,
        /** The prefab being simulated, which goes on after them anyway. */
        ITSELF,
        /** Not a mount id ({@link Simulations#isMountId}). */
        BAD_ID,
        /** An id an earlier one, or the prefab itself, is worn under: worn too, it would take that one off. */
        SAME_ID;

        public String translationKey() {
            return switch (this) {
                case NO_PREFAB -> "es.pre_mounts.problem.no_prefab";
                case MISSING_PREFAB -> "es.pre_mounts.problem.missing_prefab";
                case ITSELF -> "es.pre_mounts.problem.itself";
                case BAD_ID -> "es.pre_mounts.problem.bad_id";
                case SAME_ID -> "es.pre_mounts.problem.same_id";
            };
        }
    }

    /**
     * @param index  the entry's place in the list, or {@link #OWN} for the prefab's own mount id
     * @param detail what was there: the prefab or the id
     */
    public record Issue(int index, Problem problem, String detail) {

        public static final StreamCodec<ByteBuf, Issue> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,
                Issue::index,
                ByteBufCodecs.idMapper(i -> Problem.values()[i], Problem::ordinal),
                Issue::problem,
                ByteBufCodecs.STRING_UTF8,
                Issue::detail,
                Issue::new);

        /** Why, on its own: an entry's line in the editor. */
        public Component reason() {
            if (problem != Problem.BAD_ID) {
                return Component.translatable(problem.translationKey(), detail);
            }
            return detail.isBlank()
                    ? Component.translatable("es.pre_mounts.problem.no_id")
                    : Component.translatable(problem.translationKey(), detail, Simulations.MOUNT_ID_MAX);
        }

        /** Which and why: what the player is told when the simulation starts without it. */
        public Component describe() {
            return index == OWN
                    ? Component.translatable("es.pre_mounts.own_skipped", reason(), Simulations.MOUNT_ID)
                    : Component.translatable("es.pre_mounts.skipped", index + 1, reason());
        }
    }

    /**
     * @param first  what goes on first, in order
     * @param ownId  what the prefab itself goes on under
     * @param issues each entry left out, and the own id when it was not one, in order
     */
    public record Plan(List<ESMount> first, String ownId, List<Issue> issues) {}

    private PreMounts() {}

    /**
     * @param self   the prefab simulated; null when it has no id yet
     * @param ownId  the id it asked to go on under; blank is the simulation's own ({@link Simulations#MOUNT_ID})
     * @param exists whether there is a prefab of that id here
     */
    public static Plan resolve(
            @Nullable ResourceLocation self,
            List<PreMount> preMounts,
            String ownId,
            Predicate<ResourceLocation> exists) {
        List<Issue> issues = new ArrayList<>();
        String own = ownId == null || ownId.isBlank() ? Simulations.MOUNT_ID : ownId;
        if (!Simulations.isMountId(own)) {
            issues.add(new Issue(OWN, Problem.BAD_ID, own));
            own = Simulations.MOUNT_ID;
        }
        Set<String> taken = new HashSet<>();
        taken.add(own);
        List<ESMount> first = new ArrayList<>();
        for (int i = 0; i < preMounts.size(); i++) {
            PreMount entry = preMounts.get(i);
            ResourceLocation prefab = ResourceLocation.tryParse(entry.prefab());
            Problem problem;
            String detail = entry.prefab();
            if (entry.prefab().isBlank()) {
                problem = Problem.NO_PREFAB;
            } else if (prefab == null || !exists.test(prefab)) {
                problem = Problem.MISSING_PREFAB;
            } else if (prefab.equals(self)) {
                problem = Problem.ITSELF;
            } else if (!Simulations.isMountId(entry.id())) {
                problem = Problem.BAD_ID;
                detail = entry.id();
            } else if (!taken.add(entry.id())) {
                problem = Problem.SAME_ID;
                detail = entry.id();
            } else {
                first.add(new ESMount(entry.id(), prefab, entry.flags()));
                continue;
            }
            issues.add(new Issue(i, problem, detail));
        }
        return new Plan(List.copyOf(first), own, List.copyOf(issues));
    }
}
