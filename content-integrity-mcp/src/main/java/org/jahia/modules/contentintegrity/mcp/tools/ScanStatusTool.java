package org.jahia.modules.contentintegrity.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jahia.modules.contentintegrity.api.ScanExecution;
import org.jahia.modules.contentintegrity.api.ScanExecutionService;
import org.jahia.modules.contentintegrity.mcp.support.AbstractIntegrityTool;
import org.jahia.modules.contentintegrity.mcp.support.PermissionChecker;
import org.jahia.modules.contentintegrity.mcp.support.ResultsInputs;
import org.jahia.modules.contentintegrity.mcp.support.ToolRefusal;
import org.jahia.modules.contentintegrity.mcp.support.UntrustedValues;
import org.jahia.modules.mcp.spi.tool.JahiaMcpTool;
import org.jahia.modules.mcp.spi.tool.ToolContext;
import org.jahia.modules.mcp.spi.tool.ToolResult;
import org.jahia.modules.mcp.spi.tool.ToolSafety;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import java.util.List;
import java.util.Set;

@Component(service = JahiaMcpTool.class, immediate = true)
public class ScanStatusTool extends AbstractIntegrityTool {

    public static final String EXECUTION_ID = "executionId";
    // The scan log names nodes: only its last lines are returned
    static final int LOG_LINES = 20;

    @Reference
    private ScanExecutionService executionService;

    public ScanStatusTool() {
        super("/schemas/integrity.scan.status.json");
    }

    @Override
    public String name() {
        return "integrity.scan.status";
    }

    @Override
    public String description() {
        return "Tells the status of a scan: running, finished, interrupted or failed, with the last lines of its log. Once the scan"
                + " is finished, resultsId identifies its results, for integrity.results.get and integrity.errors.list."
                + UntrustedValues.DESCRIPTION_NOTE;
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
        final String requested = ResultsInputs.text(input, EXECUTION_ID);
        final String executionID = requested == null ? executionService.getLatestExecutionID() : requested;
        final ScanExecution execution = executionID == null ? null : executionService.getExecution(executionID);
        if (execution == null) {
            throw requested == null ?
                    ToolRefusal.notFound("No scan was started since the start of the server", "Start a scan with integrity.scan.start") :
                    ToolRefusal.notFound("No scan has the executionId " + requested, "Send the executionId returned by integrity.scan.start");
        }
        final ObjectNode payload = mapper.createObjectNode();
        payload.put("executionId", execution.getID());
        payload.put("status", execution.getStatus().getDescription());
        payload.put("startDate", execution.getStartDate() == null ? null : execution.getStartDate().toString());
        payload.put("resultsId", execution.getResultsID());
        final List<String> logs = execution.getLogs();
        payload.put("logLineCount", logs.size());
        final ArrayNode lastLines = payload.putObject(UntrustedValues.FIELD).putArray("lastLogLines");
        logs.subList(Math.max(0, logs.size() - LOG_LINES), logs.size())
                .forEach(line -> lastLines.add(UntrustedValues.truncate(line, settings.getMaxValueLength())));
        return ToolResult.ok(payload);
    }
}
