package org.jahia.modules.contentintegrity.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jahia.modules.contentintegrity.api.ScanExecution;
import org.jahia.modules.contentintegrity.api.ScanExecutionService;
import org.jahia.modules.contentintegrity.mcp.support.AbstractIntegrityTool;
import org.jahia.modules.contentintegrity.mcp.support.PermissionChecker;
import org.jahia.modules.contentintegrity.mcp.support.ResultsInputs;
import org.jahia.modules.contentintegrity.mcp.support.ToolRefusal;
import org.jahia.modules.mcp.spi.tool.JahiaMcpTool;
import org.jahia.modules.mcp.spi.tool.ToolContext;
import org.jahia.modules.mcp.spi.tool.ToolResult;
import org.jahia.modules.mcp.spi.tool.ToolSafety;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component(service = JahiaMcpTool.class, immediate = true)
public class ScanStopTool extends AbstractIntegrityTool {

    @Reference
    private ScanExecutionService executionService;

    public ScanStopTool() {
        super("/schemas/integrity.scan.stop.json");
    }

    @Override
    public String name() {
        return "integrity.scan.stop";
    }

    @Override
    public String description() {
        return "Asks a running scan to stop. The scan stops after the node it is checking, and stores the errors found so far as"
                + " interrupted results. Follow it with integrity.scan.status.";
    }

    @Override
    public Set<String> tags() {
        return Set.of("content-integrity");
    }

    @Override
    public ToolSafety safety() {
        return ToolSafety.MUTATING;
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
        final String executionID = ResultsInputs.text(input, ScanStatusTool.EXECUTION_ID);
        if (executionID == null) {
            throw ToolRefusal.validation("The field executionId is mandatory", "Send the executionId returned by integrity.scan.start");
        }
        final ScanExecution execution = executionService.getExecution(executionID);
        if (execution == null) {
            throw ToolRefusal.notFound("No scan has the executionId " + executionID, "Send the executionId returned by integrity.scan.start");
        }
        if (!execution.isRunning()) {
            throw ToolRefusal.conflict("The scan " + executionID + " is not running, its status is " + execution.getStatus().getDescription(),
                    "Read its results with integrity.scan.status");
        }
        final ObjectNode payload = mapper.createObjectNode();
        payload.put("executionId", executionID);
        payload.put("stopRequested", executionService.stopScan(executionID));
        return ToolResult.ok(payload);
    }

    @Override
    protected Map<String, Object> auditDetails(JsonNode input, ToolResult result) {
        final Map<String, Object> details = super.auditDetails(input, result);
        details.put("executionId", result.payload().get("executionId").asText());
        return details;
    }
}
