package com.lowdragmc.entitystudio.gui.editor.importer;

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
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>The prefabs that were a copy of a model, made variants of its model prefab</b> (doc 42 §8,
 * decided 2026-09-23: "转成 variant，出匹配报告").
 *
 * <p>Before model prefabs, an import wrote the model's whole tree as the source's default prefab, and
 * the examples built their prefabs the same way; everything an author then did was done to that
 * copy. Each such prefab is made an occurrence of its model's prefab by Reconnect Prefab
 * ({@link ConvertToPrefabInstanceSettings#RECONNECT}, the top keeping its own name): what it has that
 * the model has is found by name path, what differs is kept as an override, what it added is added,
 * what it took out is left out. So a re-import reaches it from then on, as it reaches any variant.
 *
 * <p>A <b>dry run first</b>, always: {@link #plan} converts a copy, saves it, reads it back and says
 * whether that reads back as the prefab did — object for object, value for value, ids aside — with
 * the matching report beside it. {@link #convert} writes only a plan that does. Nothing here decides
 * on a person's files by itself.
 */
public final class DefaultPrefabVariants {

    private DefaultPrefabVariants() {
    }

    /** Reconnect Prefab, the top keeping the name its author gave it. */
    public static final ConvertToPrefabInstanceSettings SETTINGS =
            ConvertToPrefabInstanceSettings.RECONNECT.withChangeRootNameToAssetName(false);

    /**
     * A prefab that may become a variant of {@code model}.
     *
     * @param atDefaultId whether it is where the import puts the source's default prefab — otherwise
     *                    it was recognised by the assets it draws, all of them the source's
     */
    public record Candidate(ResourceLocation prefab, ResourceLocation model, SourceModel source, boolean atDefaultId) {
    }

    /**
     * What converting one candidate would do, worked out on a copy.
     *
     * @param converted         the prefab as it would be saved, or null when it could not be converted
     * @param readsBackTheSame  whether that reads back as the prefab does now, ids aside
     * @param differences       where it would not, path by path — empty when it would
     * @param madeByTheImport   it was the import's own output, which nobody had saved: importing the model
     *                          wrote it again as a variant already, the way every import now writes one
     */
    public record Plan(Candidate candidate, @Nullable ConversionReport report, @Nullable CompoundTag converted,
                       boolean readsBackTheSame, List<String> differences, @Nullable String refused,
                       boolean madeByTheImport) {
    }

    /** A source's cache folder, as the paths of the assets it drew are written. */
    private static final Pattern CACHE = Pattern.compile("/cache/([0-9a-fA-F-]{36})/");

    /**
     * Every prefab that is a copy of one source's model rather than a variant of it: the source's
     * default prefab, and any other whose assets are all of one source. Model prefabs, variants, and
     * prefabs drawing on several sources or none are not.
     */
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
        for (ResourceLocation id : PrefabLoader.list()) {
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

    /**
     * Converts a copy of {@code candidate}, saves the copy, reads it back and compares — nothing is
     * written. The model prefab is imported first if it is not there yet.
     */
    public static Plan plan(Candidate candidate, PrefabUtility.Library library) {
        if (!PrefabFile.isModel(library.read(candidate.model()))) {
            SourceCache.ensureParsed(candidate.source());
            if (!PrefabFile.isModel(library.read(candidate.model()))) {
                return refused(candidate, candidate.model() + " could not be made by importing " + candidate.source().fileName());
            }
        }
        CompoundTag file = library.read(candidate.prefab());
        if (file != null && PrefabInstanceRecord.isRecord(file.getCompound("root"))) {
            // the import's own output, written again as a variant by the import just now
            return new Plan(candidate, null, null, true, List.of(), null, true);
        }
        ESObject plain = PrefabFile.fromTag(file, library);
        if (plain == null) {
            return refused(candidate, candidate.prefab() + " could not be read");
        }
        CompoundTag before = canonical(plain);
        ConversionResult result = PrefabUtility.convertToPrefabInstance(plain, candidate.model(), SETTINGS, library);
        if (!result.converted() || result.root() == null) {
            return refused(candidate, result.refused());
        }
        CompoundTag converted = PrefabFile.toTag(result.root());
        ESObject reread = PrefabFile.fromTag(converted, library);
        if (reread == null) {
            return new Plan(candidate, result.report(), converted, false, List.of("the variant could not be read back"), null, false);
        }
        List<String> differences = new ArrayList<>();
        for (NbtPatch.Change change : NbtPatch.diff(before, canonical(reread))) {
            String value = String.valueOf(change.value());
            differences.add(change.describePath() + (change.remove() ? " (gone)"
                    : " = " + (value.length() > 80 ? value.substring(0, 80) + "…" : value)));
        }
        return new Plan(candidate, result.report(), converted, differences.isEmpty(), differences, null, false);
    }

    private static Plan refused(Candidate candidate, @Nullable String why) {
        return new Plan(candidate, null, null, false, List.of(), why == null ? "refused" : why, false);
    }

    /**
     * Writes a plan's variant over the prefab — only one that reads back as the prefab did.
     *
     * @return whether it was written
     */
    public static boolean convert(Plan plan, PrefabUtility.Library library) {
        return plan.readsBackTheSame() && !plan.madeByTheImport() && plan.converted() != null
                && library.write(plan.candidate().prefab(), plan.converted());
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
                .append(plans.stream().filter(Plan::readsBackTheSame).count()).append(" read back the same once converted\n\n");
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
                out.append("    the import's own output, which nobody had saved: importing the model made it a variant already\n\n");
                continue;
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
