package org.jahia.modules.contentintegrity.mcp.support;

import org.jahia.modules.mcp.spi.tool.ToolContext;
import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.content.JCRTemplate;
import org.osgi.service.component.annotations.Component;

import javax.jcr.RepositoryException;

@Component(service = PermissionChecker.class, immediate = true)
public class JcrPermissionChecker implements PermissionChecker {

    @Override
    public boolean hasPermissionOnRoot(ToolContext ctx, String permission) throws RepositoryException {
        return ctx.withUserSession(session -> ((JCRSessionWrapper) session).getRootNode().hasPermission(permission));
    }

    @Override
    public boolean canRead(ToolContext ctx, String workspace, String path) throws RepositoryException {
        // The workspace of the context is the edit one, and an error can be on a node of the live workspace
        return JCRTemplate.getInstance().doExecuteWithUserSession(ctx.username(), workspace, null, session -> session.nodeExists(path));
    }
}
