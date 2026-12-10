package org.jahia.modules.contentintegrity.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jahia.modules.contentintegrity.api.ScanExecution;
import org.jahia.modules.contentintegrity.api.ScanExecutionService;
import org.jahia.modules.contentintegrity.mcp.support.FakePermissionChecker;
import org.jahia.modules.contentintegrity.mcp.support.FakeToolContext;
import org.jahia.modules.contentintegrity.mcp.support.PermissionChecker;
import org.jahia.modules.contentintegrity.mcp.support.UntrustedValues;
import org.jahia.modules.mcp.spi.tool.ToolError;
import org.jahia.modules.mcp.spi.tool.ToolResult;
import org.junit.Before;
import org.junit.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ScanToolsTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private FakePermissionChecker checker;
    private FakeToolContext ctx;
    private ResultsFixture fixture;
    private final List<List<Object>> starts = new ArrayList<>();
    private final List<String> stops = new ArrayList<>();
    private ScanExecution execution;
    private ScanExecutionService executionService;

    @Before
    public void setUp() {
        checker = new FakePermissionChecker().grant(PermissionChecker.MCP_PERMISSION, PermissionChecker.ADMIN_PERMISSION);
        checker.readable("default", "/sites/mysite").readable("live", "/sites/mysite");
        ctx = new FakeToolContext("alice");
        fixture = new ResultsFixture(System.currentTimeMillis());
        final List<String> logs = IntStream.range(0, 30).mapToObj(i -> "line " + i).collect(Collectors.toList());
        execution = new ScanExecution("x1", ScanExecution.Status.RUNNING, Instant.EPOCH, null, null, logs);
        executionService = Fakes.bean(ScanExecutionService.class, new HashMap<>(), Map.of(
                "startScan", args -> {
                    starts.add(Arrays.asList(args));
                    return "x" + (starts.size() + 1);
                },
                "getExecution", args -> "x1".equals(args[0]) ? execution : null,
                "getLatestExecutionID", args -> "x1",
                "stopScan", args -> stops.add((String) args[0])));
    }

    private ScanStartTool startTool(Clock clock) {
        final ScanStartTool tool = Fakes.prepare(new ScanStartTool(), checker, Map.of());
        Fakes.inject(tool, "service", fixture.service());
        Fakes.inject(tool, "executionService", executionService);
        tool.clock = clock;
        return tool;
    }

    private JsonNode input(String json) throws Exception {
        return mapper.readTree(json);
    }

    @Test
    public void startsAScanFromAReadableNode() throws Exception {
        final ToolResult result = startTool(Clock.systemUTC()).execute(input("{\"path\": \"/sites/mysite\", \"workspace\": \"BOTH\", \"checks\": [\"2\"]}"), ctx);
        assertTrue(result.isOk());
        assertEquals("x2", result.payload().get("executionId").asText());
        assertEquals(Arrays.asList("default", "live"), starts.get(0).get(0));
        assertEquals(List.of("2"), starts.get(0).get(4));
        assertEquals("/sites/mysite", ctx.events.get(0).details.get("path"));
    }

    @Test
    public void refusesANodeThatTheCallerCantRead() throws Exception {
        final ToolResult result = startTool(Clock.systemUTC()).execute(input("{\"path\": \"/\"}"), ctx);
        assertEquals(ToolError.CODE_NOT_FOUND, result.error().code());
        assertTrue(starts.isEmpty());
    }

    @Test
    public void refusesAnUnknownCheck() throws Exception {
        final ToolResult result = startTool(Clock.systemUTC()).execute(input("{\"path\": \"/sites/mysite\", \"checks\": [\"99\"]}"), ctx);
        assertEquals(ToolError.CODE_VALIDATION, result.error().code());
    }

    @Test
    public void refusesAScanWhileAnotherRuns() throws Exception {
        fixture.scanRunning = true;
        final ToolResult result = startTool(Clock.systemUTC()).execute(input("{\"path\": \"/sites/mysite\"}"), ctx);
        assertEquals(ToolError.CODE_CONFLICT, result.error().code());
    }

    @Test
    public void refusesAScanStartedTooSoonAfterThePreviousOne() throws Exception {
        final ScanStartTool tool = startTool(Clock.fixed(Instant.ofEpochSecond(1000), ZoneOffset.UTC));
        assertTrue(tool.execute(input("{\"path\": \"/sites/mysite\"}"), ctx).isOk());
        final ToolResult second = tool.execute(input("{\"path\": \"/sites/mysite\"}"), ctx);
        assertEquals(ToolError.CODE_RATE_LIMITED, second.error().code());
        assertTrue(second.error().hint().contains("60 seconds"));

        tool.clock = Clock.fixed(Instant.ofEpochSecond(1060), ZoneOffset.UTC);
        assertTrue(tool.execute(input("{\"path\": \"/sites/mysite\"}"), ctx).isOk());
    }

    @Test
    public void tellsTheStatusWithTheLastLinesOfTheLog() throws Exception {
        final ScanStatusTool tool = Fakes.prepare(new ScanStatusTool(), checker, Map.of());
        Fakes.inject(tool, "executionService", executionService);
        final JsonNode payload = tool.execute(input("{}"), ctx).payload();
        assertEquals("running", payload.get("status").asText());
        assertEquals(30, payload.get("logLineCount").asInt());
        final JsonNode lines = payload.get(UntrustedValues.FIELD).get("lastLogLines");
        assertEquals(ScanStatusTool.LOG_LINES, lines.size());
        assertEquals("line 29", lines.get(lines.size() - 1).asText());
    }

    @Test
    public void stopsARunningScanOnly() throws Exception {
        final ScanStopTool tool = Fakes.prepare(new ScanStopTool(), checker, Map.of());
        Fakes.inject(tool, "executionService", executionService);
        assertTrue(tool.execute(input("{\"executionId\": \"x1\"}"), ctx).isOk());
        assertEquals(List.of("x1"), stops);

        execution = new ScanExecution("x1", ScanExecution.Status.FINISHED, Instant.EPOCH, "r1", null, List.of());
        assertEquals(ToolError.CODE_CONFLICT, tool.execute(input("{\"executionId\": \"x1\"}"), ctx).error().code());
        assertEquals(ToolError.CODE_NOT_FOUND, tool.execute(input("{\"executionId\": \"x9\"}"), ctx).error().code());
    }
}
