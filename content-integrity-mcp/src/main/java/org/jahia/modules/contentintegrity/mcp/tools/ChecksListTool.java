package org.jahia.modules.contentintegrity.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jahia.modules.contentintegrity.api.ContentIntegrityCheck;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.mcp.support.AbstractIntegrityTool;
import org.jahia.modules.contentintegrity.mcp.support.PermissionChecker;
import org.jahia.modules.mcp.spi.tool.JahiaMcpTool;
import org.jahia.modules.mcp.spi.tool.ToolContext;
import org.jahia.modules.mcp.spi.tool.ToolResult;
import org.jahia.modules.mcp.spi.tool.ToolSafety;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Component(service = JahiaMcpTool.class, immediate = true)
public class ChecksListTool extends AbstractIntegrityTool {

    @Reference
    private ContentIntegrityService service;

    public ChecksListTool() {
        super("/schemas/integrity.checks.list.json");
    }

    @Override
    public String name() {
        return "integrity.checks.list";
    }

    @Override
    public String description() {
        return "Lists the checks of Content Integrity which a scan can run, with their identifier, their name and whether they are"
                + " enabled. A scan runs the enabled checks, or the checks whose identifiers integrity.scan.start is given.";
    }

    @Override
    public Set<String> tags() {
        return Set.of("content-integrity");
    }

    @Override
    public ToolSafety safety() {
        return ToolSafety.READ_ONLY;
    }

    @Override
    protected String mcpPermission() {
        return PermissionChecker.MCP_PERMISSION;
    }

    @Override
    protected List<String> modulePermissions() {
        return List.of(PermissionChecker.ADMIN_PERMISSION);
    }

    @Override
    protected ToolResult run(JsonNode input, ToolContext ctx) {
        final ObjectNode payload = mapper.createObjectNode();
        final ArrayNode checks = payload.putArray("checks");
        service.getContentIntegrityChecksIdentifiers(false).stream()
                .map(service::getContentIntegrityCheck)
                .filter(Objects::nonNull)
                .forEach(check -> checks.add(toJson(check)));
        payload.put("count", checks.size());
        return ToolResult.ok(payload);
    }

    private ObjectNode toJson(ContentIntegrityCheck check) {
        final ObjectNode node = mapper.createObjectNode();
        node.put("id", check.getId());
        node.put("name", check.getName());
        node.put("enabled", check.isEnabled());
        node.put("priority", check.getPriority());
        node.put("fixable", check instanceof ContentIntegrityCheck.SupportsIntegrityErrorFix);
        return node;
    }

    @Override
    protected Map<String, Object> auditDetails(JsonNode input, ToolResult result) {
        final Map<String, Object> details = super.auditDetails(input, result);
        details.put("count", result.payload().get("count").asInt());
        return details;
    }
}
