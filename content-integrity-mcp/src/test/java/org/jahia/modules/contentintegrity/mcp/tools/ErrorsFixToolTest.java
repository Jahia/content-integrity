package org.jahia.modules.contentintegrity.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jahia.modules.contentintegrity.mcp.support.FakePermissionChecker;
import org.jahia.modules.contentintegrity.mcp.support.FakeToolContext;
import org.jahia.modules.contentintegrity.mcp.support.PermissionChecker;
import org.jahia.modules.mcp.spi.tool.ToolError;
import org.jahia.modules.mcp.spi.tool.ToolResult;
import org.jahia.modules.mcp.spi.tool.ToolSafety;
import org.junit.Before;
import org.junit.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ErrorsFixToolTest {

    private static final long NOW = 1_800_000_000_000L;
    private static final Map<String, Object> ENABLED = Map.of("fixEnabled", "true", "maxErrorsPerFix", "3");

    private final ObjectMapper mapper = new ObjectMapper();
    private FakePermissionChecker checker;
    private FakeToolContext ctx;
    private ResultsFixture fixture;
    private String resultsID;

    @Before
    public void setUp() {
        checker = new FakePermissionChecker().grant(PermissionChecker.MCP_PERMISSION, PermissionChecker.MCP_FIX_PERMISSION,
                PermissionChecker.ADMIN_PERMISSION, PermissionChecker.ADMIN_FIX_PERMISSION);
        ctx = new FakeToolContext("alice");
        fixture = new ResultsFixture(NOW - 3_600_000L);
        for (int i = 1; i <= 4; i++) {
            fixture.add(Fakes.error("e" + i, "default", "/sites/mysite/n" + i, "CheckA", "TYPE_A"));
            fixture.fixable.add("e" + i);
            checker.readable("default", "/sites/mysite/n" + i);
        }
        resultsID = fixture.results().getID();
    }

    private ErrorsFixTool tool(Map<String, Object> settings) {
        final ErrorsFixTool tool = Fakes.prepare(new ErrorsFixTool(), checker, settings);
        Fakes.inject(tool, "resultsService", fixture.resultsService());
        Fakes.inject(tool, "service", fixture.service());
        tool.clock = Clock.fixed(Instant.ofEpochMilli(NOW), ZoneOffset.UTC);
        return tool;
    }

    private ToolResult fix(Map<String, Object> settings, String errorIds, String values) throws Exception {
        final String json = String.format("{\"resultsId\": \"%s\", \"errorIds\": %s%s}", resultsID, errorIds,
                values == null ? "" : ", \"values\": " + values);
        return tool(settings).execute(mapper.readTree(json), ctx);
    }

    @Test
    public void isDestructiveAndRequiresTheFixPermissions() {
        final ErrorsFixTool tool = tool(ENABLED);
        assertEquals(ToolSafety.DESTRUCTIVE, tool.safety());
        assertEquals(PermissionChecker.MCP_FIX_PERMISSION, tool.requiredPermission());
        checker.permissions.remove(PermissionChecker.ADMIN_FIX_PERMISSION);
        assertEquals(ToolError.CODE_FORBIDDEN, tool.execute(mapper.createObjectNode(), ctx).error().code());
    }

    @Test
    public void isOffByDefault() throws Exception {
        final ToolResult result = fix(Map.of(), "[\"e1\"]", null);
        assertEquals(ToolError.CODE_UNAVAILABLE, result.error().code());
        assertTrue(fixture.fixedIDs.isEmpty());
    }

    @Test
    public void fixesTheErrors() throws Exception {
        final ToolResult result = fix(ENABLED, "[\"e1\", \"e2\"]", null);
        assertTrue(result.isOk());
        assertEquals(Arrays.asList("e1", "e2"), fixture.fixedIDs);
        assertEquals(2, result.payload().get("fixedCount").asInt());
        assertEquals("fixed", result.payload().get("errors").get(0).get("outcome").asText());
        assertEquals("e1=fixed,e2=fixed", ctx.events.get(0).details.get("errors"));
    }

    @Test
    public void reportsAFailedFixWithItsMessageAsUntrustedContent() throws Exception {
        fixture.failingFixes.add("e2");
        final JsonNode payload = fix(ENABLED, "[\"e1\", \"e2\"]", null).payload();
        assertEquals(1, payload.get("notFixedCount").asInt());
        assertEquals("Failure of e2", payload.get("errors").get(1).get("untrustedContent").get("failureMessage").asText());
    }

    @Test
    public void refusesMoreErrorsThanTheSetting() throws Exception {
        final ToolResult result = fix(ENABLED, "[\"e1\", \"e2\", \"e3\", \"e4\"]", null);
        assertEquals(ToolError.CODE_VALIDATION, result.error().code());
        assertTrue(fixture.fixedIDs.isEmpty());
    }

    @Test
    public void refusesOldResults() throws Exception {
        fixture = new ResultsFixture(NOW - 25 * 3_600_000L);
        fixture.add(Fakes.error("e1", "default", "/sites/mysite/n1", "CheckA", "TYPE_A"));
        fixture.fixable.add("e1");
        resultsID = fixture.results().getID();
        final ToolResult result = fix(ENABLED, "[\"e1\"]", null);
        assertEquals(ToolError.CODE_VALIDATION, result.error().code());
        assertTrue(result.error().message().contains("24 hours"));
    }

    @Test
    public void fixesNothingWhenAnErrorIsOnAnUnreadableNode() throws Exception {
        checker.readableNodes.remove("default:/sites/mysite/n2");
        final ToolResult result = fix(ENABLED, "[\"e1\", \"e2\"]", null);
        assertEquals(ToolError.CODE_NOT_FOUND, result.error().code());
        assertTrue(fixture.fixedIDs.isEmpty());
    }

    @Test
    public void fixesNothingWhenAnErrorHasNoFix() throws Exception {
        fixture.fixable.remove("e2");
        final ToolResult result = fix(ENABLED, "[\"e1\", \"e2\"]", null);
        assertEquals(ToolError.CODE_VALIDATION, result.error().code());
        assertTrue(fixture.fixedIDs.isEmpty());
    }

    @Test
    public void fixesNothingWhenTheTargetOfAFixCannotBeRead() throws Exception {
        fixture.unreadableTargets.add("e2");
        final ToolResult result = fix(ENABLED, "[\"e1\", \"e2\"]", null);
        assertEquals(ToolError.CODE_VALIDATION, result.error().code());
        assertTrue(result.error().message().contains("e2"));
        assertTrue(fixture.fixedIDs.isEmpty());
    }

    @Test
    public void requiresTheValuesOfAFixWhichTakesValues() throws Exception {
        fixture.takesValues.add("e1");
        assertEquals(ToolError.CODE_VALIDATION, fix(ENABLED, "[\"e1\"]", null).error().code());
        assertEquals(ToolError.CODE_VALIDATION, fix(ENABLED, "[\"e2\"]", "{\"e2\": [\"x\"]}").error().code());

        assertTrue(fix(ENABLED, "[\"e1\", \"e2\"]", "{\"e1\": [\"bob\"]}").isOk());
        assertEquals(Arrays.asList("bob"), fixture.fixedValues.get(0));
        assertNull(fixture.fixedValues.get(1));
    }

    @Test
    public void reportsAnErrorAlreadyFixedWithoutFixingItAgain() throws Exception {
        fixture.errors.get(0).setFixed(true);
        final JsonNode payload = fix(ENABLED, "[\"e1\", \"e2\"]", null).payload();
        assertEquals(Arrays.asList("e2"), fixture.fixedIDs);
        assertEquals(1, payload.get("alreadyFixedCount").asInt());
    }

    @Test
    public void refusesTheFixWhileAllTheErrorsAreBeingFixed() throws Exception {
        fixture.fixAllRunning = true;
        assertEquals(ToolError.CODE_CONFLICT, fix(ENABLED, "[\"e1\"]", null).error().code());
    }
}
