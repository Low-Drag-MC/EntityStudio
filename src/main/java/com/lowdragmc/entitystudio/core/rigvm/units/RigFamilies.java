package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitFactory;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import java.util.List;
import java.util.function.Function;

/**
 * How a family of nodes is written down: a node for whatever one type it is used with. For the libraries here and
 * for anyone adding their own.
 */
public final class RigFamilies {

    private RigFamilies() {}

    /**
     * A family with one type to be used with.
     *
     * @param member the node for a type, but for its title, category and description, which are the family's; it
     *               refuses a type the family has no node for by throwing an {@link IllegalArgumentException} that
     *               says why
     */
    public static RigUnitFactory family(
            String id, String name, String category, String doc, Function<RigType<?>, RigUnitInfo.Builder> member) {
        return new RigUnitFactory() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public String category() {
                return category;
            }

            @Override
            public String doc() {
                return doc;
            }

            @Override
            public int typeParameters() {
                return 1;
            }

            @Override
            public RigUnitInfo instantiate(List<RigType<?>> types) {
                return member.apply(types.get(0))
                        .name(name)
                        .category(category)
                        .doc(doc)
                        .build();
            }
        };
    }
}
