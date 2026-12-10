package org.jahia.modules.contentintegrity.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jahia.modules.contentintegrity.api.ContentIntegrityResultsSummary;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.mcp.support.AbstractIntegrityTool;
import org.jahia.modules.contentintegrity.mcp.support.PermissionChecker;
import org.jahia.modules.contentintegrity.mcp.support.ResultsInputs;
import org.jahia.modules.contentintegrity.mcp.support.UntrustedValues;
import org.jahia.modules.mcp.spi.tool.JahiaMcpTool;
import org.jahia.modules.mcp.spi.tool.ToolContext;
import org.jahia.modules.mcp.spi.tool.ToolResult;
import org.jahia.modules.mcp.spi.tool.ToolSafety;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

@Component(service = JahiaMcpTool.class, immediate = true)
public class ResultsListTool extends AbstractIntegrityTool {

    @Reference
    private ContentIntegrityService service;

    public ResultsListTool() {
        super("/schemas/integrity.results.list.json");
    }

    @Override
    public String name() {
        return "integrity.results.list";
    }

    @Override
    public String description() {
        return "Lists the stored results of the scans, the latest first, with their identifier, their date, the scanned workspace"
                + " and the number of errors. The number of errors counts all the errors, including the errors on nodes that you"
                + " can't read." + UntrustedValues.DESCRIPTION_NOTE;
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
        final int limit = ResultsInputs.integer(input, "limit", settings.getMaxPageSize(), 1, settings.getMaxPageSize());
        final List<ContentIntegrityResultsSummary> summaries = service.getResultsSummaries();
        final ObjectNode payload = mapper.createObjectNode();
        final ArrayNode results = payload.putArray("results");
        summaries.stream()
                .sorted(Comparator.comparingLong(ContentIntegrityResultsSummary::getTestDate).reversed())
                .limit(limit)
                .forEach(summary -> results.add(toJson(summary)));
        payload.put("storedResultsCount", summaries.size());
        return ToolResult.ok(payload);
    }

    private ObjectNode toJson(ContentIntegrityResultsSummary summary) {
        final ObjectNode node = mapper.createObjectNode();
        node.put("resultsId", summary.getID());
        node.put("scanDate", Instant.ofEpochMilli(summary.getTestDate()).toString());
        node.put("workspace", summary.getWorkspace());
        node.put("status", summary.getStatus() == null ? null : summary.getStatus().getValue());
        node.put("errorCount", summary.getErrorCount());
        node.put("importErrorCount", summary.getImportErrorCount());
        node.putObject(UntrustedValues.FIELD).put("scannedPath", UntrustedValues.truncate(summary.getScannedPath(), settings.getMaxValueLength()));
        return node;
    }
}
