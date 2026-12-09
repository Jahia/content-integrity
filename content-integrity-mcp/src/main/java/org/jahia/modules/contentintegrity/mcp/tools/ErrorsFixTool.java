package org.jahia.modules.contentintegrity.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityResults;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.api.FixAllRunningException;
import org.jahia.modules.contentintegrity.api.ScanResultsDetails;
import org.jahia.modules.contentintegrity.api.ScanResultsService;
import org.jahia.modules.contentintegrity.mcp.support.AbstractIntegrityTool;
import org.jahia.modules.contentintegrity.mcp.support.McpToolsSettings;
import org.jahia.modules.contentintegrity.mcp.support.NodeVisibility;
import org.jahia.modules.contentintegrity.mcp.support.PermissionChecker;
import org.jahia.modules.contentintegrity.mcp.support.ResultsInputs;
import org.jahia.modules.contentintegrity.mcp.support.ToolRefusal;
import org.jahia.modules.contentintegrity.mcp.support.UntrustedValues;
import org.jahia.modules.mcp.spi.tool.JahiaMcpTool;
import org.jahia.modules.mcp.spi.tool.ToolContext;
import org.jahia.modules.mcp.spi.tool.ToolError;
import org.jahia.modules.mcp.spi.tool.ToolResult;
import org.jahia.modules.mcp.spi.tool.ToolSafety;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import javax.jcr.RepositoryException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fixes a few errors of stored results. The fix of a check can remove content, so the tool is DESTRUCTIVE: the MCP server
 * asks for a confirmation before it runs, as its setting destructiveTools states. The tool is off until an administrator
 * sets fixEnabled to true in the configuration {@value McpToolsSettings#PID}.
 */
@Component(service = JahiaMcpTool.class, immediate = true)
public class ErrorsFixTool extends AbstractIntegrityTool {

    public static final String ERROR_IDS = "errorIds";
    public static final String VALUES = "values";

    @Reference
    private ContentIntegrityService service;

    @Reference
    private ScanResultsService resultsService;

    Clock clock = Clock.systemUTC();

    public ErrorsFixTool() {
        super("/schemas/integrity.errors.fix.json");
    }

    @Override
    public String name() {
        return "integrity.errors.fix";
    }

    @Override
    public String description() {
        return "Fixes errors of stored results with the fix of their check. A fix changes the repository, and some fixes remove"
                + " content, such as a node whose type is not declared anymore: read fixDescription with integrity.error.get"
                + " first. Only the errors on nodes that you can read are fixed, a few at a time, from recent results. An error"
                + " whose fix takes values needs its values. The fixes are saved one error after the other, so the errors fixed"
                + " before a failure stay fixed." + UntrustedValues.DESCRIPTION_NOTE;
    }

    @Override
    public Set<String> tags() {
        return Set.of("content-integrity");
    }

    @Override
    public ToolSafety safety() {
        return ToolSafety.DESTRUCTIVE;
    }

    @Override
    protected String mcpPermission() {
        return PermissionChecker.MCP_FIX_PERMISSION;
    }

    @Override
    protected List<String> modulePermissions() {
        return List.of(PermissionChecker.ADMIN_PERMISSION, PermissionChecker.ADMIN_FIX_PERMISSION);
    }

    @Override
    protected ToolResult run(JsonNode input, ToolContext ctx) throws RepositoryException {
        if (!settings.isFixEnabled()) {
            throw new ToolRefusal(ToolError.CODE_UNAVAILABLE, "The fix of errors from the MCP server is turned off on this server",
                    "Ask a server administrator to set fixEnabled=true in the configuration " + McpToolsSettings.PID
                            + ", or fix the errors from the administration screen of Content Integrity");
        }
        final String resultsID = ResultsInputs.text(input, ResultsInputs.RESULTS_ID);
        if (resultsID == null) {
            throw ToolRefusal.validation("The field resultsId is mandatory", "Take the resultsId from integrity.errors.list");
        }
        final List<String> errorIDs = new ArrayList<>(new LinkedHashSet<>(ResultsInputs.texts(input, ERROR_IDS)));
        if (errorIDs.isEmpty()) throw ToolRefusal.validation("The field errorIds is mandatory", "Send the identifiers of the errors to fix");
        if (errorIDs.size() > settings.getMaxErrorsPerFix()) {
            throw ToolRefusal.validation(String.format("At most %d errors can be fixed in one call", settings.getMaxErrorsPerFix()),
                    "Send fewer errors, and call the tool again for the others");
        }
        final ScanResultsDetails details = ResultsInputs.details(resultsService, resultsID, List.of());
        checkAge(details.getResults());
        final JsonNode values = input.get(VALUES);
        if (values != null && !values.isNull() && !values.isObject()) {
            throw ToolRefusal.validation("The field values must be an object", "Send values as {\"<errorId>\": [\"<value>\"]}");
        }

        final NodeVisibility visibility = new NodeVisibility(permissionChecker, ctx);
        final List<String> toFix = new ArrayList<>();
        final List<List<String>> toFixValues = new ArrayList<>();
        final List<String> alreadyFixed = new ArrayList<>();
        for (String errorID : errorIDs) {
            final ContentIntegrityError error = details.getError(errorID);
            if (error == null || !visibility.isVisible(error)) {
                throw ToolRefusal.notFound("The results " + resultsID + " have no error " + errorID + ": no error was fixed",
                        "Take the errorIds from integrity.errors.list, with the same resultsId");
            }
            if (error.isFixed()) {
                alreadyFixed.add(errorID);
                continue;
            }
            if (!service.isFixable(error)) {
                throw ToolRefusal.validation("The error " + errorID + " has no fix: no error was fixed",
                        "Remove it from errorIds. integrity.error.get tells whether an error is fixable");
            }
            final boolean takesValues;
            try {
                takesValues = service.getFixValuesDefinition(error) != null;
            } catch (RepositoryException e) {
                // The fix would fail the same way: the fix of all the errors skips such an error with UNREADABLE_TARGET
                throw ToolRefusal.validation("The node of the error " + errorID + ", or its translation, cannot be read "
                        + "to prepare its fix: no error was fixed", "Remove it from errorIds");
            }
            final List<String> errorValues = ResultsInputs.texts(values, errorID);
            if (takesValues && errorValues.isEmpty()) {
                throw ToolRefusal.validation("The fix of the error " + errorID + " takes values: no error was fixed",
                        "Send its values in values." + errorID + ", as integrity.error.get describes them");
            }
            if (!takesValues && !errorValues.isEmpty()) {
                throw ToolRefusal.validation("The fix of the error " + errorID + " takes no value: no error was fixed",
                        "Remove values." + errorID);
            }
            toFix.add(errorID);
            toFixValues.add(takesValues ? errorValues : null);
        }

        final List<ContentIntegrityError> fixed;
        try {
            fixed = toFix.isEmpty() ? List.of() : details.fixErrors(toFix, toFixValues);
        } catch (FixAllRunningException e) {
            throw ToolRefusal.conflict(e.getMessage(), "Wait until the fix of all the errors is over, then read the errors again");
        } catch (IllegalArgumentException e) {
            throw ToolRefusal.validation("The values are refused: " + e.getMessage(), "Read the expected values with integrity.error.get");
        }

        final ObjectNode payload = mapper.createObjectNode();
        payload.put("resultsId", resultsID);
        final ArrayNode outcomes = payload.putArray("errors");
        int fixedCount = 0;
        for (ContentIntegrityError error : fixed) {
            final ObjectNode outcome = outcomes.addObject();
            outcome.put("errorId", error.getErrorID());
            outcome.put("outcome", error.isFixed() ? "fixed" : "notFixed");
            if (error.isFixed()) fixedCount++;
            else outcome.putObject(UntrustedValues.FIELD).put("failureMessage",
                    UntrustedValues.truncate(error.getFixFailureMessage(), settings.getMaxValueLength()));
        }
        alreadyFixed.forEach(id -> outcomes.addObject().put("errorId", id).put("outcome", "alreadyFixed"));
        payload.put("fixedCount", fixedCount);
        payload.put("notFixedCount", fixed.size() - fixedCount);
        payload.put("alreadyFixedCount", alreadyFixed.size());
        return ToolResult.ok(payload);
    }

    /*
     * Refuses old results: the content changed since the scan, and a fix acts on what the scan saw
     */
    private void checkAge(ContentIntegrityResults results) {
        final long maxAge = settings.getMaxResultsAgeHours() * 3_600_000L;
        if (results.getTestDate() == null || clock.millis() - results.getTestDate() > maxAge) {
            throw ToolRefusal.validation(String.format("The results %s are more than %d hours old: no error was fixed", results.getID(),
                    settings.getMaxResultsAgeHours()), "Start a new scan with integrity.scan.start, and fix the errors of its results");
        }
    }

    @Override
    protected Map<String, Object> auditDetails(JsonNode input, ToolResult result) {
        final Map<String, Object> details = super.auditDetails(input, result);
        final JsonNode payload = result.payload();
        details.put("resultsId", payload.get("resultsId").asText());
        final List<String> ids = new ArrayList<>();
        payload.get("errors").forEach(e -> ids.add(e.get("errorId").asText() + "=" + e.get("outcome").asText()));
        details.put("errors", String.join(",", ids));
        details.put("fixedCount", payload.get("fixedCount").asInt());
        return details;
    }
}
