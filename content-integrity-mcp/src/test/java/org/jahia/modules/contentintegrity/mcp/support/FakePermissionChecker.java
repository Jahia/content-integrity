package org.jahia.modules.contentintegrity.mcp.support;

import org.jahia.modules.mcp.spi.tool.ToolContext;

import java.util.HashSet;
import java.util.Set;

/**
 * Grants the permissions and the readable nodes it is given, to every caller
 */
public class FakePermissionChecker implements PermissionChecker {

    public final Set<String> permissions = new HashSet<>();
    // Written as <workspace>:<path>
    public final Set<String> readableNodes = new HashSet<>();

    public FakePermissionChecker grant(String... names) {
        permissions.addAll(Set.of(names));
        return this;
    }

    public FakePermissionChecker readable(String workspace, String path) {
        readableNodes.add(workspace + ":" + path);
        return this;
    }

    @Override
    public boolean hasPermissionOnRoot(ToolContext ctx, String permission) {
        return permissions.contains(permission);
    }

    @Override
    public boolean canRead(ToolContext ctx, String workspace, String path) {
        return readableNodes.contains(workspace + ":" + path);
    }
}
