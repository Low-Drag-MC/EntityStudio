package com.lowdragmc.entitystudio.core.navigation;

import java.util.regex.Pattern;

/**
 * What a navigation registry id may be: {@code namespace:path}, as a resource location allows — an area's id names its
 * block tag, and a capability's travels as text and names a checkbox. Its own class, so that the registries, whose
 * built-in entries name each other, never initialise one another to check an id.
 */
public final class NavIds {

    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private NavIds() {
    }

    public static boolean valid(String id) {
        return id != null && ID.matcher(id).matches();
    }
}
