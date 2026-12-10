package org.jahia.modules.contentintegrity.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jahia.modules.contentintegrity.api.ContentIntegrityResults;
import org.jahia.modules.contentintegrity.api.ScanResultsDetails;
import org.jahia.modules.contentintegrity.api.ScanResultsService;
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
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component(service = JahiaMcpTool.class, immediate = true)
public class ResultsGetTool extends AbstractIntegrityTool {

    // The values of these columns are keys of sites and names of locales, set by administrators
    private static final Set<String> UNTRUSTED_COLUMNS = Set.of(ScanResultsDetails.SITE);

    @Reference
    private ScanResultsService resultsService;

    public ResultsGetTool() {
        super("/schemas/integrity.results.get.json");
    }

    @Override
    public String name() {
        return "integrity.results.get";
    }

    @Override
    public String description() {
        return "Describes stored results: their date, the scanned workspace, and the number of errors per check, per error type, per"
                + " site and per value of the other columns. The filters keep the errors whose value in each column is the given one."
                + " The numbers count all the errors, including the errors on nodes that you can't read. Use integrity.errors.list to"
                + " read the errors." + UntrustedValues.DESCRIPTION_NOTE;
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
        final ScanResultsDetails details = ResultsInputs.details(resultsService, ResultsInputs.text(input, ResultsInputs.RESULTS_ID),
                ResultsInputs.filters(input));
        final ContentIntegrityResults results = details.getResults();
        final int maxLength = settings.getMaxValueLength();

        final ObjectNode payload = mapper.createObjectNode();
        payload.put("resultsId", details.getResultsID());
        payload.put("scanDate", results.getTestDate() == null ? null : Instant.ofEpochMilli(results.getTestDate()).toString());
        payload.put("scanDuration", results.getFormattedTestDuration());
        payload.put("workspace", results.getWorkspace());
        payload.put("status", results.getStatus() == null ? null : results.getStatus().getValue());
        payload.put("totalErrorCount", details.getTotalErrorCount());
        payload.put("matchingErrorCount", details.getErrorCount());

        final ObjectNode breakdown = payload.putObject("errorCountByColumn");
        final ObjectNode untrusted = payload.putObject(UntrustedValues.FIELD);
        untrusted.put("scannedPath", UntrustedValues.truncate(results.getScannedPath(), maxLength));
        final ObjectNode untrustedBreakdown = untrusted.putObject("errorCountByColumn");
        for (Map.Entry<String, Map<String, Long>> column : details.getPossibleValues(ResultsInputs.FILTER_COLUMNS, true).entrySet()) {
            final ObjectNode counts = (UNTRUSTED_COLUMNS.contains(column.getKey()) ? untrustedBreakdown : breakdown).putObject(column.getKey());
            column.getValue().entrySet().stream()
                    .limit(settings.getMaxPageSize())
                    .forEach(value -> counts.put(UntrustedValues.truncate(value.getKey(), maxLength), value.getValue()));
        }
        return ToolResult.ok(payload);
    }
}
