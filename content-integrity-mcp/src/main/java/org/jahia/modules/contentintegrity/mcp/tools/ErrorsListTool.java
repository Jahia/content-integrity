package org.jahia.modules.contentintegrity.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ScanResultsDetails;
import org.jahia.modules.contentintegrity.api.ScanResultsService;
import org.jahia.modules.contentintegrity.mcp.support.AbstractIntegrityTool;
import org.jahia.modules.contentintegrity.mcp.support.ErrorJson;
import org.jahia.modules.contentintegrity.mcp.support.NodeVisibility;
import org.jahia.modules.contentintegrity.mcp.support.PermissionChecker;
import org.jahia.modules.contentintegrity.mcp.support.ResultsInputs;
import org.jahia.modules.contentintegrity.mcp.support.UntrustedValues;
import org.jahia.modules.mcp.spi.tool.JahiaMcpTool;
import org.jahia.modules.mcp.spi.tool.ToolContext;
import org.jahia.modules.mcp.spi.tool.ToolResult;
import org.jahia.modules.mcp.spi.tool.ToolSafety;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import javax.jcr.RepositoryException;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component(service = JahiaMcpTool.class, immediate = true)
public class ErrorsListTool extends AbstractIntegrityTool {

    public static final String OFFSET = "offset";
    public static final String LIMIT = "limit";

    @Reference
    private ScanResultsService resultsService;

    public ErrorsListTool() {
        super("/schemas/integrity.errors.list.json");
    }

    @Override
    public String name() {
        return "integrity.errors.list";
    }

    @Override
    public String description() {
        return "Lists the errors of stored results, sorted by node, one page at a time. The filters keep the errors whose value in each"
                + " column is the given one. Only the errors on nodes that you can read are returned. To read the next page, call the"
                + " tool again with offset set to nextOffset, which is missing after the last page. Use integrity.error.get to read"
                + " the details of an error and how to fix it." + UntrustedValues.DESCRIPTION_NOTE;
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
    protected ToolResult run(JsonNode input, ToolContext ctx) throws RepositoryException {
        final ScanResultsDetails details = ResultsInputs.details(resultsService, ResultsInputs.text(input, ResultsInputs.RESULTS_ID),
                ResultsInputs.filters(input));
        final int offset = ResultsInputs.integer(input, OFFSET, 0, 0, Integer.MAX_VALUE);
        final int limit = ResultsInputs.integer(input, LIMIT, settings.getMaxPageSize(), 1, settings.getMaxPageSize());
        final List<ContentIntegrityError> errors = details.getErrors();
        final NodeVisibility visibility = new NodeVisibility(permissionChecker, ctx);

        final ObjectNode payload = mapper.createObjectNode();
        payload.put("resultsId", details.getResultsID());
        payload.put("matchingErrorCount", errors.size());
        final ArrayNode page = payload.putArray("errors");
        int hidden = 0;
        int position = offset;
        // The offset is a position in the list of all the matching errors, so the next page starts where this one ends,
        // whatever the number of errors skipped because the caller can't read their node
        while (position < errors.size() && page.size() < limit) {
            final ContentIntegrityError error = errors.get(position++);
            if (visibility.isVisible(error)) {
                page.add(ErrorJson.summary(details, error, settings.getMaxValueLength()));
            } else {
                hidden++;
            }
        }
        if (position < errors.size()) payload.put("nextOffset", position);
        payload.put("skippedUnreadableCount", hidden);
        return ToolResult.ok(payload);
    }

    @Override
    protected Map<String, Object> auditDetails(JsonNode input, ToolResult result) {
        final Map<String, Object> details = super.auditDetails(input, result);
        details.put("resultsId", result.payload().get("resultsId").asText());
        details.put("returned", result.payload().get("errors").size());
        return details;
    }
}
