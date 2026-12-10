package org.jahia.modules.contentintegrity.mcp.support;

import org.jahia.modules.mcp.spi.tool.ToolContext;

import javax.jcr.RepositoryException;

/**
 * Checks the rights of the caller of a tool with the caller's own JCR session. The scans and the fixes run with a system
 * session, so these checks are the only ones which apply to the caller.
 */
public interface PermissionChecker {

    /**
     * The permission of the tools which read the checks and the results, and run the scans
     */
    String MCP_PERMISSION = "contentIntegrityMcp";
    /**
     * The permission of the tool which fixes errors
     */
    String MCP_FIX_PERMISSION = "contentIntegrityMcpFix";
    /**
     * The permission of the administration screen of content-integrity
     */
    String ADMIN_PERMISSION = "adminContentIntegrity";
    /**
     * The permission to fix errors from the administration screen of content-integrity
     */
    String ADMIN_FIX_PERMISSION = "adminContentIntegrityFix";

    /**
     * @return true if the caller holds the permission on the root node {@code /}
     */
    boolean hasPermissionOnRoot(ToolContext ctx, String permission) throws RepositoryException;

    /**
     * @return true if the node exists in the workspace and the caller's session can read it
     */
    boolean canRead(ToolContext ctx, String workspace, String path) throws RepositoryException;
}
