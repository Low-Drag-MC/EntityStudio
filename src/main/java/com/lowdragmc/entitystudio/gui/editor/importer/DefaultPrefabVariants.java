package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ImportedIds;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.ConversionReport;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.ConversionResult;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.ConvertToPrefabInstanceSettings;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.NbtPatch;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabTemplates;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes prefabs that are a copy of a model (written before model prefabs existed) variants of its model
 * prefab by Reconnect Prefab (doc 42 §8). {@link #plan} is a dry run that writes nothing and says whether
 * the result reads back the same; {@link #convert} writes only such a plan, backing the original up.
 */
public final class DefaultPrefabVariants {

    private DefaultPrefabVariants() {
    }

    /**
     * Reconnect Prefab keeping the top's name; what the copy lacks of the model stays out (ours: an
     * author who took a bone's mesh off did not want it back).
     */
    public static final ConvertToPrefabInstanceSettings SETTINGS = ConvertToPrefabInstanceSettings.RECONNECT
            .withChangeRootNameToAssetName(false).withPrefabObjectsNotMatchedBecomesOverride(true);

    /**
     * A prefab that may become a variant of {@code model}.
     *
     * @param atDefaultId at the source's default prefab id; otherwise found by the assets it draws
     */
    public record Candidate(ResourceLocation prefab, ResourceLocation model, SourceModel source, boolean atDefaultId) {
    }

    /**
     * What converting one candidate would do, worked out on a copy.
     *
     * @param converted       the prefab as it would be saved; null when refused or {@code madeByTheImport}
     * @param model           the model prefab to write first, when there is none yet
     * @param differences     where the result would not read back the same
     * @param dependents      prefabs naming this one's objects, which would lose them to the new ids
     * @param madeByTheImport an import's unsaved output: written again by the import instead of converted
     * @param original        the file as planned; a file changed since is not converted
     */
    public record Plan(Candidate candidate, @Nullable ConversionReport report, @Nullable CompoundTag converted,
                       @Nullable CompoundTag model, boolean readsBackTheSame, List<String> differences,
                       List<ResourceLocation> dependents, @Nullable String refused, boolean madeByTheImport,
                       @Nullable CompoundTag original) {

        /** Whether {@link #convert} writes it: it reads back the same, and no other prefab loses anything. */
        public boolean convertible() {
            return refused == null && dependents.isEmpty() && readsBackTheSame && (madeByTheImport || converted != null);
        }
    }

    /** A source's cache folder, as the paths of the assets it drew are written. */
    private static final Pattern CACHE = Pattern.compile("/cache/([0-9a-fA-F-]{36})/");

    /** Every plain prefab at a source's default id, or whose assets all come from one source. */
    public static List<Candidate> candidates(PrefabUtility.Library library) {
        Map<String, SourceModel> byUuid = new LinkedHashMap<>();
        Map<ResourceLocation, SourceModel> byDefaultId = new LinkedHashMap<>();
        AssetLookup.forEachEntry(SourceModelResource.INSTANCE, (name, source) -> {
            String base = PrefabLoader.nameFrom(ModelImporter.baseName(source.fileName()));
            if (base != null) {
                byUuid.put(source.uuid(), source);
                byDefaultId.put(PrefabLoader.defaultId(base), source);
            }
        });
        List<Candidate> found = new ArrayList<>();
        for (ResourceLocation id : library.list()) {
            CompoundTag file = library.read(id);
            if (file == null || PrefabFile.isModel(file) || PrefabInstanceRecord.isRecord(file.getCompound("root"))) {
                continue;
            }
            SourceModel source = byDefaultId.get(id);
            boolean atDefaultId = source != null;
            if (source == null) {
                Set<String> drawn = new LinkedHashSet<>();
                collectSources(file, drawn);
                if (drawn.size() == 1) {
                    source = byUuid.get(drawn.iterator().next());
                }
            }
            if (source == null) {
                continue;
            }
            String base = PrefabLoader.nameFrom(ModelImporter.baseName(source.fileName()));
            found.add(new Candidate(id, SourceCache.modelPrefabId(base), source, atDefaultId));
        }
        return found;
    }

    private static void collectSources(Tag tag, Set<String> into) {
        if (tag instanceof CompoundTag compound) {
            for (String key : compound.getAllKeys()) {
                collectSources(compound.get(key), into);
            }
        } else if (tag instanceof ListTag list) {
            for (Tag element : list) {
                collectSources(element, into);
            }
        } else if (tag instanceof StringTag string) {
            Matcher matcher = CACHE.matcher(string.getAsString().replace('\\', '/'));
            while (matcher.find()) {
                into.add(matcher.group(1));
            }
        }
    }

    /** Converts a copy of {@code candidate}, saves it to NBT, reads it back and compares; writes nothing. */
    public static Plan plan(Candidate candidate, PrefabUtility.Library library) {
        CompoundTag model = library.read(candidate.model());
        CompoundTag made = null;
        if (model == null) {
            made = SourceCache.modelPrefab(candidate.source());
            if (made == null) {
                return refused(candidate, candidate.model() + " is not there, and could not be made from "
                        + candidate.source().fileName() + " — import it again");
            }
        } else if (!PrefabFile.isModel(model)) {
            return refused(candidate, candidate.model() + " is where the model prefab goes, but a person made it");
        }
        PrefabUtility.Library reading = made == null ? library : withFile(library, candidate.model(), made);
        CompoundTag file = library.read(candidate.prefab());
        ESObject plain = PrefabFile.fromTag(file, reading);
        if (plain == null) {
            return refused(candidate, candidate.prefab() + " could not be read");
        }
        CompoundTag before = canonical(plain);
        if (candidate.atDefaultId() && PrefabFile.isGenerated(file)) {
            ESObject variant = SourceCache.defaultVariant(candidate.source(), candidate.model(), reading);
            if (variant == null) {
                return refused(candidate, candidate.model() + " could not be placed");
            }
            List<String> differences = differences(before, variant);
            return new Plan(candidate, null, null, made, differences.isEmpty(), differences,
                    PrefabUtility.dependentsNaming(candidate.prefab(), SourceCache.idsGoing(plain, variant), library),
                    null, true, file);
        }
        ConversionResult result = PrefabUtility.convertToPrefabInstance(plain, candidate.model(), SETTINGS, reading);
        if (!result.converted() || result.root() == null) {
            return refused(candidate, result.refused());
        }
        CompoundTag converted = PrefabFile.toTag(result.root());
        ESObject reread = PrefabFile.fromTag(converted, reading);
        List<String> differences = reread == null ? List.of("the variant could not be read back") : differences(before, reread);
        return new Plan(candidate, result.report(), converted, made, reread != null && differences.isEmpty(), differences,
                PrefabUtility.dependentsNaming(candidate.prefab(), SourceCache.idsGoing(plain, result.root()), library),
                null, false, file);
    }

    private static List<String> differences(CompoundTag before, ESObject after) {
        List<String> differences = new ArrayList<>();
        for (NbtPatch.Change change : NbtPatch.diff(before, canonical(after))) {
            String value = String.valueOf(change.value());
            differences.add(change.describePath() + (change.remove() ? " (gone)"
                    : " = " + (value.length() > 80 ? value.substring(0, 80) + "…" : value)));
        }
        return differences;
    }

    private static Plan refused(Candidate candidate, @Nullable String why) {
        return new Plan(candidate, null, null, null, false, List.of(), List.of(), why == null ? "refused" : why, false, null);
    }

    /** {@code library}, with {@code id} answering {@code file} — for a dry run, which writes nothing. */
    private static PrefabUtility.Library withFile(PrefabUtility.Library library, ResourceLocation id, CompoundTag file) {
        PrefabTemplates templates = new PrefabTemplates(new PrefabTemplates.Source() {
            @Nullable
            @Override
            public CompoundTag read(ResourceLocation at) {
                return at.equals(id) ? file.copy() : library.read(at);
            }

            @Override
            public long stamp(ResourceLocation at) {
                return 0;
            }
        });
        return new PrefabUtility.Library() {
            @Nullable
            @Override
            public ESObject template(ResourceLocation at) {
                return templates.template(at);
            }

            @Nullable
            @Override
            public CompoundTag read(ResourceLocation at) {
                return at.equals(id) ? file.copy() : library.read(at);
            }

            @Override
            public boolean write(ResourceLocation at, CompoundTag tag) {
                return false;
            }

            @Override
            public Collection<ResourceLocation> list() {
                Set<ResourceLocation> all = new LinkedHashSet<>(library.list());
                all.add(id);
                return all;
            }

            @Override
            public boolean exists(ResourceLocation at) {
                return at.equals(id) || library.exists(at);
            }
        };
    }

    /**
     * Writes a {@linkplain Plan#convertible() convertible} plan, the model prefab first when it made one.
     * Nothing is written when the prefab or the model prefab changed since the plan.
     *
     * @return whether it was written
     */
    public static boolean convert(Plan plan, PrefabUtility.Library library) {
        if (!plan.convertible()) {
            return false;
        }
        Candidate candidate = plan.candidate();
        if (!Objects.equals(library.read(candidate.prefab()), plan.original())) {
            EntityStudio.LOGGER.warn("[es] {} was saved since it was planned; plan again before converting", candidate.prefab());
            return false;
        }
        if (!plan.madeByTheImport() && !backUp(candidate.prefab())) {
            return false;
        }
        if (plan.model() != null) {
            CompoundTag there = library.read(candidate.model());
            if (there == null ? !library.write(candidate.model(), plan.model()) : !there.equals(plan.model())) {
                return false;
            }
        }
        if (plan.madeByTheImport()) {
            SourceCache.ensureDefaultPrefab(candidate.source());
            CompoundTag now = library.read(candidate.prefab());
            return now != null && PrefabInstanceRecord.isRecord(now.getCompound("root"));
        }
        return library.write(candidate.prefab(), plan.converted());
    }

    /** Copies the prefab's file to {@code <file>.bak} beside it, so the conversion can be undone by hand. */
    private static boolean backUp(ResourceLocation prefab) {
        Path file = PrefabLoader.fileFor(prefab).toPath();
        Path backup = file.resolveSibling(file.getFileName() + ".bak");
        try {
            Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
            EntityStudio.LOGGER.info("[es] {} backed up to {}", prefab, backup);
            return true;
        } catch (IOException e) {
            EntityStudio.LOGGER.error("[es] could not back up {}; not converting it", prefab, e);
            return false;
        }
    }

    /** A tree's saved form with every id replaced by where the thing is: "the same tree, whatever its ids". */
    private static CompoundTag canonical(ESObject tree) {
        return ImportedIds.assign(tree, "canonical").serialize();
    }

    /** The report, for a person: one section per prefab, in the order found. */
    public static String describe(List<Plan> plans) {
        StringBuilder out = new StringBuilder();
        out.append("EntityStudio: prefabs that are a copy of a model, as variants of its model prefab (doc 42 §8)\n");
        out.append(plans.size()).append(" prefab(s); ")
                .append(plans.stream().filter(Plan::convertible).count()).append(" would be converted\n\n");
        int n = 1;
        for (Plan plan : plans) {
            Candidate candidate = plan.candidate();
            out.append('[').append(n++).append("] ").append(candidate.prefab()).append(" — a variant of ")
                    .append(candidate.model()).append(" (").append(candidate.source().fileName())
                    .append(candidate.atDefaultId() ? ", its default prefab" : ", by the assets it draws").append(")\n");
            if (plan.refused() != null) {
                out.append("    not converted: ").append(plan.refused()).append("\n\n");
                continue;
            }
            if (plan.madeByTheImport()) {
                out.append("    the import's own output, which nobody has saved: written again as a variant of the model, "
                        + "as the next import would\n");
            }
            if (plan.model() != null) {
                out.append("    ").append(candidate.model()).append(" is not there yet: it is written first\n");
            }
            if (!plan.dependents().isEmpty()) {
                out.append("    not converted: its objects would answer to new ids, and these prefabs say something "
                        + "about them that would stop applying — ").append(plan.dependents()).append('\n');
            }
            out.append("    reads back the same: ").append(plan.readsBackTheSame() ? "yes" : "NO").append('\n');
            for (String difference : plan.differences().subList(0, Math.min(20, plan.differences().size()))) {
                out.append("      differs at ").append(difference).append('\n');
            }
            if (plan.differences().size() > 20) {
                out.append("      … and ").append(plan.differences().size() - 20).append(" more\n");
            }
            if (plan.report() != null) {
                for (String line : plan.report().describe().split("\n")) {
                    out.append("    ").append(line).append('\n');
                }
            }
            out.append('\n');
        }
        return out.toString();
    }
}
