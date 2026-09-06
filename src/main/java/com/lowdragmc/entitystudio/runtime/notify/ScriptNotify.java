package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A notify whose behaviour is a script</b> — Unreal's Blueprint {@code UAnimNotify} subclass.
 * The script asset is the class; this placement is its instance.
 *
 * <p>When it fires, the script is entered from its {@code Anim Notify} entries, with the animated
 * entity and the notify's name on the pins. {@link #name} is optional: it is what those entries
 * see and may filter on, and what the bar says; left empty, the bar says the script.
 *
 * <p><b>Runs in the editor's preview too</b>, with no entity on the pin: that is how an author sees
 * the script react while scrubbing, and a node that needs the entity answers its default there.
 * Uncheck the event's <i>Fire In Editor</i> to stop it.
 */
public final class ScriptNotify extends ConfiguredInstantNotify {

    public static final String ID = "es:script";
    public static final NotifyType<ScriptNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.INSTANT, ScriptNotify::new).build());

    @Configurable(name = "es.notify.script", tips = "es.notify.script.tips")
    @ESAssetRef(ESAssetKinds.SCRIPT_ID)
    private AssetRef script = AssetRef.EMPTY;

    @Configurable(name = "es.notify.name", tips = "es.notify.script_name.tips")
    private String name = "";

    private final ScriptNotifyRunner runner = new ScriptNotifyRunner();

    public ScriptNotify() {
    }

    public ScriptNotify(String scriptRef) {
        this.script = AssetRef.of(scriptRef);
    }

    public String scriptRef() {
        return script.ref();
    }

    public void setScriptRef(String ref) {
        this.script = AssetRef.of(ref);
    }

    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null ? "" : name;
    }

    /** This notify's runner on one side, or null before anything fired there. For tests. */
    @Nullable
    public EsScriptRunner runner(boolean clientSide) {
        return runner.runner(clientSide);
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    @Override
    public String label() {
        return name.isEmpty() ? lastSegment(script.ref()) : name;
    }

    /** The optional tag: what a retyped bar or a "Replace with..." from a named notify sets. */
    @Override
    public boolean canRelabel() {
        return true;
    }

    @Override
    public boolean relabel(String label) {
        String next = label == null ? "" : label;
        if (next.equals(name)) {
            return false;
        }
        name = next;
        return true;
    }

    @Override
    public void notify(NotifyContext ctx) {
        runner.run(ctx, script);
    }

    /** {@code entitystudio:scripts/footstep} → {@code footstep}: what fits on a bar. */
    static String lastSegment(String ref) {
        int slash = ref.lastIndexOf('/');
        int colon = ref.lastIndexOf(':');
        return ref.substring(Math.max(slash, colon) + 1);
    }
}
