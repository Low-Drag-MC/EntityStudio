package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.debug.ScriptDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.ScriptDebugSnapshot.Status;
import com.lowdragmc.entitystudio.core.debug.ScriptDebugSnapshot.Variable;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import com.lowdragmc.entitystudio.runtime.debug.DebugText;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What the server reads off a script for the debugger</b> — the collecting half of the Script section; the
 * client's {@code ScriptDebugger} draws it beside the same reading taken off its own copy. See
 * {@link ScriptDebugSnapshot} for why a script, unlike a mover, is read on both sides.
 *
 * <p>Unreal's Blueprint debugger shows a debug object's variables by their watch text
 * ({@code KismetDebugUtilities.cpp:1695} {@code GetWatchText}) and its pending latent actions by the node they
 * wait under ({@code SKismetDebugTreeView.cpp:916-930}); this carries both, and what the copy's life stands at.
 *
 * <p>⚠️ <b>Both copies go through {@link #of}</b> — the server's here, a client's in its debugger — so the
 * two texts of one value are written by the same code and differ only when the values do.
 *
 * <p>⚠️ <b>Read without resolving</b> ({@link ScriptComponent#resolvedRunner()}): resolving a script that was saved
 * over retires its graph, and looking must not be what changes it.
 */
public final class ScriptReading implements ComponentReading<ScriptComponent, ScriptDebugSnapshot> {

    public static final ScriptReading INSTANCE = new ScriptReading();

    private ScriptReading() {}

    @Override
    public String id() {
        return "es:script";
    }

    @Override
    public Class<ScriptComponent> target() {
        return ScriptComponent.class;
    }

    @Override
    public StreamCodec<? super RegistryFriendlyByteBuf, ScriptDebugSnapshot> codec() {
        return ScriptDebugSnapshot.STREAM_CODEC;
    }

    @Override
    public ScriptDebugSnapshot read(ScriptComponent component) {
        EsScriptRunner runner = component.resolvedRunner();
        return of(
                component,
                runner == null ? List.of() : declared(runner),
                ScriptDebugSnapshot.VARIABLE_CAP,
                ScriptDebugSnapshot.LATENT_CAP);
    }

    /**
     * One variable the graph declares, as the debugger needs it — worked out once per graph ({@link #declared}),
     * which is what lets a client describe its copy every frame without walking the blackboard each time.
     *
     * <p>⚠️ Text and flags only, no declaration: a client keeps these per component in a weak table, and anything
     * reaching back to the graph's runner would reach the component too (its retention test is a lambda over it) —
     * the key would never be let go, and with it the whole body.
     *
     * @param asset       whether it holds a library reference, written short ({@link DebugText#shortId})
     * @param defaultText the declaration's default, written out — what it reads while nothing has set it
     */
    public record Declared(String name, boolean exposed, boolean asset, String defaultText) {}

    /** The graph's variables, in blackboard order. */
    public static List<Declared> declared(EsScriptRunner runner) {
        List<Declared> found = new ArrayList<>();
        // ⚠️ sparse: a deleted variable leaves a null so the indices the nodes hold stay put (ScriptComponent's
        // exposedVariables says the same)
        for (VariableDeclarationModelBase declaration :
                runner.graph().graphModel.getGraphVariableModels()) {
            if (declaration != null) {
                boolean asset = ScriptVariableKinds.forDeclaration(declaration) == ScriptVariableKinds.ASSET;
                found.add(new Declared(
                        declaration.getName(),
                        declaration.getScope() == VariableScope.EXPOSED,
                        asset,
                        text(ScriptVariableKinds.declaredDefault(declaration), asset)));
            }
        }
        return found;
    }

    /**
     * <b>One copy, as a reading</b> — on the thread that copy runs on.
     *
     * @param declared   {@link #declared} of the copy's runner as it is now, or empty when it has none
     * @param maxVariables how many variables to write out; {@link ScriptDebugSnapshot#variableCount} still counts
     *                   them all
     * @param maxLatent  how many pending latent actions to name
     */
    public static ScriptDebugSnapshot of(
            ScriptComponent component, List<Declared> declared, int maxVariables, int maxLatent) {
        EsScriptRunner runner = component.resolvedRunner();
        Status status = status(component, runner);
        List<Variable> variables = new ArrayList<>(Math.min(maxVariables, declared.size()));
        int count = 0;
        if (runner != null) {
            count = declared.size();
            for (int i = 0; i < declared.size() && i < maxVariables; i++) {
                Declared variable = declared.get(i);
                variables.add(new Variable(variable.name(), variable.exposed(), valueText(runner, variable)));
            }
        }
        List<String> latent = new ArrayList<>();
        for (UUID node : component.pendingLatentNodes()) {
            latent.add(node.toString());
        }
        // sorted before it is cut, so two copies waiting on the same nodes keep the same ones
        latent.sort(null);
        if (latent.size() > maxLatent) {
            latent = latent.subList(0, maxLatent);
        }
        return new ScriptDebugSnapshot(
                component.scriptRef(),
                status,
                component.isActive(),
                variables,
                count,
                latent,
                component.runningTaskCount(),
                component.boundEvents().size());
    }

    private static Status status(ScriptComponent component, @Nullable EsScriptRunner runner) {
        if (component.scriptRef().isEmpty()) {
            return Status.NO_SCRIPT;
        }
        if (runner == null) {
            return Status.UNRESOLVED;
        }
        if (runner.hasFailed()) {
            return Status.FAILED;
        }
        return component.hasBegun() ? Status.BEGUN : Status.NOT_BEGUN;
    }

    /**
     * What a variable holds now, written out: the store's value when something set one, else the declaration's
     * default — what the next node to read it would get, and what {@link ScriptComponent#readVariable} answers.
     *
     * <p>⚠️ Not {@code readVariable} itself: it warns, once, for a name that is not exposed, and most of a graph's
     * variables are not.
     */
    public static String valueText(EsScriptRunner runner, Declared variable) {
        return runner.hasVariable(variable.name())
                ? text(runner.variable(variable.name()), variable.asset())
                : variable.defaultText();
    }

    /**
     * A value as the Script section writes it — {@link DebugText#value}, a library reference by its short name, and
     * never longer than {@link ScriptDebugSnapshot#TEXT_CAP}.
     */
    public static String text(@Nullable Object value, boolean asset) {
        String text = asset && value instanceof String ref
                ? (ref.isEmpty() ? "none" : DebugText.shortId(ref))
                : DebugText.value(value);
        return DebugText.capped(text, ScriptDebugSnapshot.TEXT_CAP);
    }
}
