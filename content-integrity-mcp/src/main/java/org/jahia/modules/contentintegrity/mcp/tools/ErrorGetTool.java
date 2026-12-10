package org.jahia.modules.contentintegrity.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.api.FixValuesDefinition;
import org.jahia.modules.contentintegrity.api.ScanResultsDetails;
import org.jahia.modules.contentintegrity.api.ScanResultsService;
import org.jahia.modules.contentintegrity.mcp.support.AbstractIntegrityTool;
import org.jahia.modules.contentintegrity.mcp.support.ErrorJson;
import org.jahia.modules.contentintegrity.mcp.support.FixDescriptions;
import org.jahia.modules.contentintegrity.mcp.support.NodeVisibility;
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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import java.util.List;
import java.util.Set;

@Component(service = JahiaMcpTool.class, immediate = true)
public class ErrorGetTool extends AbstractIntegrityTool {

    private static final Logger logger = LoggerFactory.getLogger(ErrorGetTool.class);

    public static final String ERROR_ID = "errorId";

    @Reference
    private ContentIntegrityService service;

    @Reference
    private ScanResultsService resultsService;

    @Reference
    private FixDescriptions fixDescriptions;

    public ErrorGetTool() {
        super("/schemas/integrity.error.get.json");
    }

    @Override
    public String name() {
        return "integrity.error.get";
    }

    @Override
    public String description() {
        return "Reads an error of stored results: its node, its message, its extra information, and its fix. fixDescription tells"
                + " what the fix changes in the repository. When fixValues is present, the fix takes values: integrity.errors.fix"
                + " needs one value per field, chosen among the choices when they are given." + UntrustedValues.DESCRIPTION_NOTE;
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
        final String errorID = ResultsInputs.text(input, ERROR_ID);
        if (errorID == null) throw ToolRefusal.validation("The field errorId is mandatory", "Take an errorId from integrity.errors.list");
        final ScanResultsDetails details = ResultsInputs.details(resultsService, ResultsInputs.text(input, ResultsInputs.RESULTS_ID), List.of());
        final ContentIntegrityError error = details.getError(errorID);
        // An error on a node that the caller can't read is reported as unknown, so the tool does not tell that it exists
        if (error == null || !new NodeVisibility(permissionChecker, ctx).isVisible(error)) {
            throw ToolRefusal.notFound("The results " + details.getResultsID() + " have no error " + errorID,
                    "Take an errorId from integrity.errors.list, with the same resultsId");
        }
        final int maxLength = settings.getMaxValueLength();
        final ObjectNode payload = ErrorJson.summary(details, error, maxLength);
        payload.put("resultsId", details.getResultsID());
        payload.put("nodeMixins", error.getMixins());
        final boolean fixable = !error.isFixed() && service.isFixable(error);
        payload.put("fixable", fixable);
        final String errorType = payload.path("errorType").asText(null);
        payload.put("fixDescription", fixable ? fixDescriptions.get(error.getIntegrityCheckName(), errorType) : null);

        final ObjectNode untrusted = (ObjectNode) payload.get(UntrustedValues.FIELD);
        untrusted.set("extraInfos", UntrustedValues.toJson(error.getAllExtraInfos(), maxLength));
        untrusted.put("fixFailureMessage", UntrustedValues.truncate(error.getFixFailureMessage(), maxLength));
        FixValuesDefinition definition = null;
        if (fixable) {
            try {
                definition = service.getFixValuesDefinition(error);
            } catch (RepositoryException e) {
                // The node of the error, or its translation, cannot be read: the error is described without the values of
                // its fix, as the administration screen does, and the fix of all the errors skips it with UNREADABLE_TARGET
                logger.debug("Impossible to read the values which fix the error {}", errorID, e);
            }
        }
        if (definition != null) {
            final ObjectNode fixValues = payload.putObject("fixValues");
            fixValues.put("name", definition.getName());
            fixValues.put("type", definition.getType());
            fixValues.put("multiple", definition.isMultiple());
            fixValues.put("description", definition.getDescription());
            final ArrayNode constraints = fixValues.putArray("constraints");
            if (definition.getConstraints() != null) definition.getConstraints().forEach(constraints::add);
            // The choices are values of the repository, such as names of users or of roles
            final ObjectNode untrustedValues = untrusted.putObject("fixValues");
            untrustedValues.set("choices", UntrustedValues.toJson(definition.getChoices(), maxLength));
            untrustedValues.set("choiceLabels", UntrustedValues.toJson(definition.getChoiceLabels(), maxLength));
            untrustedValues.set("defaultValues", UntrustedValues.toJson(definition.getDefaultValues(), maxLength));
        }
        return ToolResult.ok(payload);
    }
}
