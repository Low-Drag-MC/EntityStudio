package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;

/**
 * <b>A sense, as a pin of its own type</b> (doc 50 §6) — what Unreal passes as {@code TSubclassOf<UAISense>}, and we
 * register by id ({@link AISenses}). A member says it with {@code @ScriptPin(kind = "ai_sense")} on a {@code String}, so
 * the pin offers the senses there are — the declared ones, an add-on's among them, and the library's sense assets
 * ({@link AISenses#senseIds}) — rather than a text box to spell an id into. Blank is none: "any sense" where a member
 * says so.
 */
public final class PerceptionPins {

    /** A sense, by id — searched among the senses there are. */
    public static final TypeHandle SENSE = TypeHandleHelpers.customType(String.class, "ES_AI_SENSE", "AI Sense");

    static {
        TypeHandleHelpers.setCustomColor(SENSE, 0xFFB88A5F);
        TypeHandleHelpers.setCustomDefaultValue(SENSE, () -> "");
        TypeHandleHelpers.setCustomConfigurable(
                SENSE,
                (value, type) -> IConfigurable.create(group -> group.addConfigurator(
                        CollisionFilterPins.search(value, AISenses::senseIds, "es.ai_sense.none"))));
    }

    private PerceptionPins() {}

    /** Forces the class to load, so the editor is registered before the first graph is drawn. */
    public static void init() {}
}
