package com.lowdragmc.entitystudio.gui.editor.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;

/**
 * <b>An {@code es_ability} while an author is editing it</b> — the mutable half of
 * {@link AbilityDef}, which the runtime shares between every body granted it.
 *
 * <p>One field today, and that is the honest state of the layer: an ability in M1 is a name you can
 * grant, activate and end, whose body is a custom event on the owner's script. Every gate — cost,
 * cooldown, the four tag sets, instancing — is a field here when M4 brings the machinery that reads
 * it (doc 33 §6.1b).
 */
public class AbilityDocument implements IConfigurable {

    private String event = "";

    public AbilityDocument() {
    }

    public static AbilityDocument of(AbilityDef def) {
        AbilityDocument document = new AbilityDocument();
        document.event = def.event();
        return document;
    }

    public AbilityDocument copy() {
        return of(toDef(""));
    }

    public String event() {
        return event;
    }

    public void setEvent(String event) {
        this.event = event == null ? "" : event;
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        father.addConfigurators(new StringConfigurator("es.ability.event",
                this::event, this::setEvent, "", true));
    }

    /** @param id the asset's name, which the file carries and the document does not */
    public AbilityDef toDef(String id) {
        return new AbilityDef(id, event);
    }
}
