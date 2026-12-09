package org.jahia.modules.contentintegrity.mcp.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jahia.modules.mcp.spi.tool.JahiaMcpTool;
import org.jahia.modules.mcp.spi.tool.ToolContext;
import org.jahia.modules.mcp.spi.tool.ToolError;
import org.jahia.modules.mcp.spi.tool.ToolResult;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The base class of the tools of Content Integrity. Before a tool runs, it checks two permissions of the caller on the
 * root node {@code /}: the permission of the tool in the MCP server, and the permission of the administration screen of
 * content-integrity. It then records the outcome of each call in the audit of the MCP server.
 * <p>
 * The audit records the name of the tool, the caller and the outcome, and never a value read from the content.
 */
public abstract class AbstractIntegrityTool implements JahiaMcpTool {

    public static final String AUDIT_OK = "contentIntegrity.tool.ok";
    public static final String AUDIT_REFUSED = "contentIntegrity.tool.refused";
    public static final String AUDIT_ERROR = "contentIntegrity.tool.error";
    public static final String AUDIT_TOOL = "tool";
    public static final String AUDIT_USER = "user";
    public static final String AUDIT_CODE = "code";

    private static final Logger logger = LoggerFactory.getLogger(AbstractIntegrityTool.class);

    protected final ObjectMapper mapper = new ObjectMapper();

    @Reference
    protected PermissionChecker permissionChecker;

    @Reference
    protected McpToolsSettings settings;

    private final String schemaResource;
    private JsonNode schema;

    /**
     * @param schemaResource the classpath resource of the JSON schema of the input of the tool
     */
    protected AbstractIntegrityTool(String schemaResource) {
        this.schemaResource = schemaResource;
    }

    @Activate
    public void activate() {
        try (InputStream in = getClass().getResourceAsStream(schemaResource)) {
            if (in == null) throw new IllegalStateException("The schema " + schemaResource + " is not on the classpath");
            schema = mapper.readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException("The schema " + schemaResource + " can't be read", e);
        }
    }

    @Override
    public final JsonNode inputSchema() {
        return schema;
    }

    /**
     * The permission that the MCP server checks before it lists or runs the tool (ADR 0021 of mcp-server). There is no
     * {@code @Override}: mcp-server 1.0 declares this method only from the version which checks it, and this tool checks
     * the permission itself in {@link #execute}, whatever the version.
     */
    public String requiredPermission() {
        return mcpPermission();
    }

    /**
     * @return the permission of the MCP server that the tool requires, such as {@link PermissionChecker#MCP_PERMISSION}
     */
    protected abstract String mcpPermission();

    /**
     * @return the permissions of content-integrity that the tool requires, such as {@link PermissionChecker#ADMIN_PERMISSION}
     */
    protected abstract List<String> modulePermissions();

    /**
     * The work of the tool, run once the permissions are checked. A refusal is thrown as a {@link ToolRefusal}.
     *
     * @return the outcome, which the caller records in the audit before it returns it
     */
    protected abstract ToolResult run(JsonNode input, ToolContext ctx) throws RepositoryException;

    /**
     * @return the details that the audit records for a successful call, in addition to the tool and the caller. They
     * contain no value read from the content
     */
    protected Map<String, Object> auditDetails(JsonNode input, ToolResult result) {
        return new LinkedHashMap<>();
    }

    @Override
    public final ToolResult execute(JsonNode input, ToolContext ctx) {
        try {
            checkPermissions(ctx);
            final ToolResult result = run(input, ctx);
            final Map<String, Object> details = auditDetails(input, result);
            details.putAll(baseDetails(ctx));
            ctx.audit().recordEvent(AUDIT_OK, details);
            return result;
        } catch (ToolRefusal refusal) {
            final Map<String, Object> details = baseDetails(ctx);
            details.put(AUDIT_CODE, refusal.getCode());
            ctx.audit().recordEvent(AUDIT_REFUSED, details);
            return ToolResult.error(refusal.getCode(), refusal.getMessage(), refusal.getHint());
        } catch (RepositoryException e) {
            logger.error("The tool {} failed for the user {}", name(), ctx.username(), e);
            final Map<String, Object> details = baseDetails(ctx);
            details.put(AUDIT_CODE, ToolError.CODE_INTERNAL);
            ctx.audit().recordEvent(AUDIT_ERROR, details);
            return ToolResult.error(ToolError.CODE_INTERNAL, "The tool " + name() + " failed to read or write the repository",
                    "Retry later. If the error persists, ask a server administrator to read the log of the server");
        }
    }

    private void checkPermissions(ToolContext ctx) throws RepositoryException {
        final List<String> permissions = new ArrayList<>();
        permissions.add(mcpPermission());
        permissions.addAll(modulePermissions());
        for (String permission : permissions) {
            if (!permissionChecker.hasPermissionOnRoot(ctx, permission)) {
                throw ToolRefusal.forbidden(String.format("The tool %s requires the permissions %s on the root node", name(),
                                String.join(", ", permissions)),
                        "Ask a server administrator to grant you a role on the server which holds these permissions");
            }
        }
    }

    private Map<String, Object> baseDetails(ToolContext ctx) {
        final Map<String, Object> details = new LinkedHashMap<>();
        details.put(AUDIT_TOOL, name());
        details.put(AUDIT_USER, ctx.username());
        return details;
    }
}
