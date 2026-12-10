package org.jahia.modules.contentintegrity.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.api.ScanExecutionService;
import org.jahia.modules.contentintegrity.mcp.support.AbstractIntegrityTool;
import org.jahia.modules.contentintegrity.mcp.support.NodeVisibility;
import org.jahia.modules.contentintegrity.mcp.support.PermissionChecker;
import org.jahia.modules.contentintegrity.mcp.support.ResultsInputs;
import org.jahia.modules.contentintegrity.mcp.support.ToolRefusal;
import org.jahia.modules.mcp.spi.tool.JahiaMcpTool;
import org.jahia.modules.mcp.spi.tool.ToolContext;
import org.jahia.modules.mcp.spi.tool.ToolError;
import org.jahia.modules.mcp.spi.tool.ToolResult;
import org.jahia.modules.mcp.spi.tool.ToolSafety;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import javax.jcr.RepositoryException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

@Component(service = JahiaMcpTool.class, immediate = true)
public class ScanStartTool extends AbstractIntegrityTool {

    public static final String PATH = "path";
    public static final String WORKSPACE = "workspace";
    public static final String CHECKS = "checks";
    public static final String EXCLUDED_PATHS = "excludedPaths";
    public static final String SKIP_MOUNT_POINTS = "skipMountPoints";

    static final String EDIT_WORKSPACE = "default";
    static final String LIVE_WORKSPACE = "live";
    private static final Map<String, List<String>> WORKSPACES = Map.of(
            "EDIT", List.of(EDIT_WORKSPACE),
            "LIVE", List.of(LIVE_WORKSPACE),
            "BOTH", List.of(EDIT_WORKSPACE, LIVE_WORKSPACE));

    @Reference
    private ContentIntegrityService service;

    @Reference
    private ScanExecutionService executionService;

    // The start of the latest scan started by this tool, in milliseconds
    private final AtomicLong latestStart = new AtomicLong(Long.MIN_VALUE);
    Clock clock = Clock.systemUTC();

    public ScanStartTool() {
        super("/schemas/integrity.scan.start.json");
    }

    @Override
    public String name() {
        return "integrity.scan.start";
    }

    @Override
    public String description() {
        return "Starts a scan of the repository from a node that you can read, and returns its executionId at once. A scan reads"
                + " every node under the path, which can take hours for the root node /. One scan runs at a time. Follow it with"
                + " integrity.scan.status, which gives the resultsId once it is over. The scan changes no content.";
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
    protected ToolResult run(JsonNode input, ToolContext ctx) throws RepositoryException {
        final String path = ResultsInputs.text(input, PATH);
        if (path == null || !path.startsWith("/")) {
            throw ToolRefusal.validation("The field path must be the absolute path of a node", "Send a path such as /sites/mysite");
        }
        final String workspaceName = ResultsInputs.text(input, WORKSPACE) == null ? "EDIT" : ResultsInputs.text(input, WORKSPACE);
        final List<String> workspaces = WORKSPACES.get(workspaceName);
        if (workspaces == null) throw ToolRefusal.validation("The workspace " + workspaceName + " is unknown", "Send EDIT, LIVE or BOTH");
        final List<String> excludedPaths = ResultsInputs.texts(input, EXCLUDED_PATHS);
        if (excludedPaths.stream().anyMatch(p -> !p.startsWith("/"))) {
            throw ToolRefusal.validation("Each excluded path must be the absolute path of a node", "Send paths such as /sites/mysite/files");
        }
        final List<String> checks = ResultsInputs.texts(input, CHECKS);
        final List<String> knownChecks = service.getContentIntegrityChecksIdentifiers(false);
        final List<String> unknownChecks = checks.stream().filter(c -> !knownChecks.contains(c)).toList();
        if (!unknownChecks.isEmpty()) {
            throw ToolRefusal.validation("These checks are unknown: " + String.join(", ", unknownChecks),
                    "Take the identifiers of the checks from integrity.checks.list");
        }
        final JsonNode skip = input == null ? null : input.get(SKIP_MOUNT_POINTS);
        final boolean skipMountPoints = skip != null && skip.asBoolean(false);

        // The scan runs with a system session: the caller must be able to read the node it starts from
        final NodeVisibility visibility = new NodeVisibility(permissionChecker, ctx);
        for (String workspace : workspaces) {
            if (!visibility.isReadable(workspace, path)) {
                throw ToolRefusal.notFound(String.format("The node %s does not exist in the workspace %s, or you can't read it", path, workspace),
                        "Send the path of a node that you can read");
            }
        }
        if (service.isScanRunning()) {
            throw ToolRefusal.conflict("A scan is running", "Wait until it is over: follow it with integrity.scan.status");
        }
        reserveStart();
        final String executionID = executionService.startScan(workspaces, path, excludedPaths, skipMountPoints, checks.isEmpty() ? null : checks);

        final ObjectNode payload = mapper.createObjectNode();
        payload.put("executionId", executionID);
        payload.put("workspace", workspaceName);
        payload.put("path", path);
        return ToolResult.ok(payload);
    }

    /*
     * Refuses a scan started less than minScanIntervalSeconds after the previous one, so an agent in a loop can't keep the
     * server busy with scans
     */
    private void reserveStart() {
        final long now = clock.millis();
        final long interval = settings.getMinScanIntervalSeconds() * 1000L;
        while (true) {
            final long previous = latestStart.get();
            if (previous != Long.MIN_VALUE && now - previous < interval) {
                final long wait = (interval - (now - previous) + 999) / 1000;
                throw new ToolRefusal(ToolError.CODE_RATE_LIMITED, "A scan was started less than " + settings.getMinScanIntervalSeconds() + " seconds ago",
                        "Wait " + wait + " seconds before you start another scan");
            }
            if (latestStart.compareAndSet(previous, now)) return;
        }
    }

    @Override
    protected Map<String, Object> auditDetails(JsonNode input, ToolResult result) {
        final Map<String, Object> details = super.auditDetails(input, result);
        details.put("executionId", result.payload().get("executionId").asText());
        details.put("workspace", result.payload().get("workspace").asText());
        details.put("path", result.payload().get("path").asText());
        return details;
    }
}
