package org.jahia.modules.contentintegrity.mcp.support;

import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.mcp.spi.tool.ToolContext;

import javax.jcr.RepositoryException;
import java.util.HashMap;
import java.util.Map;

/**
 * Tells whether the caller of a tool can read the node of an error. The scans run with a system session, so the results
 * hold errors on nodes that the caller can't read: the tools return only the errors on the nodes that the caller can
 * read. The answers are kept for the duration of one call.
 */
public final class NodeVisibility {

    private final PermissionChecker checker;
    private final ToolContext ctx;
    private final Map<String, Boolean> answers = new HashMap<>();

    public NodeVisibility(PermissionChecker checker, ToolContext ctx) {
        this.checker = checker;
        this.ctx = ctx;
    }

    /**
     * @return true if the error is on no node, or if the caller's session can read its node
     */
    public boolean isVisible(ContentIntegrityError error) throws RepositoryException {
        if (error.getPath() == null || error.getWorkspace() == null) return true;
        return isReadable(error.getWorkspace(), error.getPath());
    }

    public boolean isReadable(String workspace, String path) throws RepositoryException {
        final String key = workspace + ":" + path;
        final Boolean known = answers.get(key);
        if (known != null) return known;
        final boolean readable = checker.canRead(ctx, workspace, path);
        answers.put(key, readable);
        return readable;
    }
}
