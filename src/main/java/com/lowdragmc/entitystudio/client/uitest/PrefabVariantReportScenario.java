package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.importer.DefaultPrefabVariants;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ImportedIds;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>The prefabs of a real library that are a copy of a model, made variants of its model prefab</b>
 * (doc 42 §8) — on the shard's copy of the library it was seeded from, which is the author's own.
 *
 * <p>First the dry run, exactly as {@code /entitystudio_prefab_variants} runs it, with the matching
 * report written to {@code logs/entitystudio-prefab-variants.txt} in the shard — the report a person
 * reads before anything of theirs is converted. Then every prefab that read back the same is converted
 * for real, in the copy, and read back from its file.
 *
 * <p>What it holds the conversion to: a prefab the report calls exact reads back the same; planning
 * writes none of the prefabs it plans; a converted prefab is a variant on disk and reads back as the
 * prefab it was, object for object and value for value, ids aside.
 */
@LDLRegisterClient(name = "es_prefab_variant_report", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PrefabVariantReportScenario implements UIScenario {

    private static final String PLANS = "es.report.plans";
    private static final String BYTES = "es.report.bytes";
    private static final String BEFORE = "es.report.before";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "prefab", "variant").guiScale(2).scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);

        s.timeoutMs(300_000).step("plan every prefab that is a copy of a model, and write the report", ctx -> {
            var library = NestedPrefabEditing.library();
            ctx.require("the editor's library is installed", library != null);
            Map<ResourceLocation, byte[]> bytes = new HashMap<>();
            Map<ResourceLocation, CompoundTag> before = new HashMap<>();
            var candidates = DefaultPrefabVariants.candidates(library);
            for (var candidate : candidates) {
                bytes.put(candidate.prefab(), readBytes(PrefabLoader.fileFor(candidate.prefab())));
                ESObject read = PrefabFile.fromTag(library.read(candidate.prefab()), library);
                if (read != null) {
                    before.put(candidate.prefab(), canonical(read));
                }
            }
            List<DefaultPrefabVariants.Plan> plans = new ArrayList<>();
            for (var candidate : candidates) {
                plans.add(DefaultPrefabVariants.plan(candidate, library));
            }
            String report = DefaultPrefabVariants.describe(plans);
            File file = new File(Minecraft.getInstance().gameDirectory, "logs/entitystudio-prefab-variants.txt");
            try {
                Files.createDirectories(file.getParentFile().toPath());
                Files.writeString(file.toPath(), report);
            } catch (Exception e) {
                ctx.require("the report could be written: " + e, false);
            }
            ctx.log("the report is at " + file.getAbsolutePath());
            for (String line : report.split("\n")) {
                ctx.log(line);
            }
            ctx.put(PLANS, plans);
            ctx.put(BYTES, bytes);
            ctx.put(BEFORE, before);
        });
        s.check("a conversion the report calls exact reads back the same", ctx -> {
            List<DefaultPrefabVariants.Plan> plans = ctx.get(PLANS);
            for (var plan : plans) {
                if (plan.report() != null && plan.report().isExact() && !plan.readsBackTheSame()) {
                    ctx.log("exact, yet it differs: " + plan.candidate().prefab() + " " + plan.differences());
                    return false;
                }
            }
            return true;
        }).check("planning wrote none of the prefabs it planned", ctx -> {
            List<DefaultPrefabVariants.Plan> plans = ctx.get(PLANS);
            Map<ResourceLocation, byte[]> bytes = ctx.get(BYTES);
            for (var plan : plans) {
                ResourceLocation id = plan.candidate().prefab();
                if (!plan.madeByTheImport() && !java.util.Arrays.equals(bytes.get(id), readBytes(PrefabLoader.fileFor(id)))) {
                    ctx.log("written while planning: " + id);
                    return false;
                }
            }
            return true;
        });

        s.step("convert, in this copy of the library, every prefab that read back the same", ctx -> {
            var library = NestedPrefabEditing.library();
            List<DefaultPrefabVariants.Plan> plans = ctx.get(PLANS);
            for (var plan : plans) {
                if (plan.readsBackTheSame() && !plan.madeByTheImport()) {
                    ctx.require(plan.candidate().prefab() + " was written", DefaultPrefabVariants.convert(plan, library));
                }
            }
        }).check("each is a variant of its model on disk, and reads back as the prefab it was", ctx -> {
            var library = NestedPrefabEditing.library();
            List<DefaultPrefabVariants.Plan> plans = ctx.get(PLANS);
            Map<ResourceLocation, CompoundTag> before = ctx.get(BEFORE);
            for (var plan : plans) {
                if (!plan.readsBackTheSame() || plan.madeByTheImport()) {
                    continue;
                }
                ResourceLocation id = plan.candidate().prefab();
                CompoundTag file = new PrefabFile(PrefabLoader.fileFor(id)).readTag();
                PrefabInstanceRecord record = file == null ? null : PrefabInstanceRecord.read(file.getCompound("root"));
                if (record == null || !record.prefab().equals(plan.candidate().model())) {
                    ctx.log(id + " is not a variant of " + plan.candidate().model() + " on disk");
                    return false;
                }
                ESObject reread = PrefabFile.fromTag(file, library);
                if (reread == null || !canonical(reread).equals(before.get(id))) {
                    ctx.log(id + " does not read back as it was");
                    return false;
                }
            }
            return true;
        });
    }

    /** A tree's saved form with every id replaced by where the thing is: "the same tree, whatever its ids". */
    private static CompoundTag canonical(ESObject tree) {
        return ImportedIds.assign(tree, "canonical").serialize();
    }

    private static byte[] readBytes(File file) {
        try {
            return Files.readAllBytes(file.toPath());
        } catch (Exception e) {
            return new byte[0];
        }
    }
}
