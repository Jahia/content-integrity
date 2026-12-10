package org.jahia.modules.contentintegrity.api;

import java.util.Arrays;

/**
 * Why the fix of all the errors has skipped an error. The names are stable: they are stored with the results of the
 * scan, read back with them, and translated by the clients.
 */
public enum FixSkipReason {
    NO_FIX, TAKES_VALUES, VIRTUAL_NODE, NODE_NOT_FOUND, UNREADABLE_TARGET;

    /**
     * @return the reason of a stored value, null when no reason carries this name: a value written by hand or by
     * another version of the module is dropped at the parse boundary, rather than displayed raw
     */
    public static FixSkipReason fromName(String name) {
        return Arrays.stream(values()).filter(reason -> reason.name().equals(name)).findFirst().orElse(null);
    }
}
