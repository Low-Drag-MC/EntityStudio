package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/** Every enum a script member takes, gives back or exposes: what a script graph offers its enum pickers. */
public final class ScriptEnums {

    private ScriptEnums() {}

    @Nullable
    private static volatile List<TypeHandle> handles;

    /** Their handles, by simple name. */
    public static List<TypeHandle> handles() {
        List<TypeHandle> known = handles;
        if (known == null) {
            List<Class<?>> found = new ArrayList<>();
            for (ScriptMembers.ClassMembers members : ScriptMembers.all()) {
                for (MemberFunction function : members.functions()) {
                    function.params().forEach(param -> collect(found, param.type()));
                    if (function.result() != null) {
                        collect(found, function.result().type());
                    }
                }
                members.properties().forEach(property -> collect(found, property.type()));
            }
            found.sort(Comparator.comparing(Class::getSimpleName));
            known = found.stream().map(KGTypeHandles::handleFor).toList();
            handles = known;
        }
        return known;
    }

    private static void collect(List<Class<?>> found, Class<?> type) {
        if (type.isEnum() && !found.contains(type)) {
            found.add(type);
        }
    }
}
