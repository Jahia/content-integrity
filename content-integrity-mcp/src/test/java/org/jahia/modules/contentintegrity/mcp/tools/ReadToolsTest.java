package org.jahia.modules.contentintegrity.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jahia.modules.contentintegrity.mcp.support.FakePermissionChecker;
import org.jahia.modules.contentintegrity.mcp.support.FakeToolContext;
import org.jahia.modules.contentintegrity.mcp.support.PermissionChecker;
import org.jahia.modules.contentintegrity.mcp.support.UntrustedValues;
import org.jahia.modules.mcp.spi.tool.ToolError;
import org.jahia.modules.mcp.spi.tool.ToolResult;
import org.jahia.modules.mcp.spi.tool.ToolSafety;
import org.junit.Before;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ReadToolsTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private FakePermissionChecker checker;
    private FakeToolContext ctx;
    private ResultsFixture fixture;

    @Before
    public void setUp() {
        checker = new FakePermissionChecker().grant(PermissionChecker.MCP_PERMISSION, PermissionChecker.ADMIN_PERMISSION);
        ctx = new FakeToolContext("alice");
        fixture = new ResultsFixture(System.currentTimeMillis());
        for (int i = 1; i <= 5; i++) {
            fixture.add(Fakes.error("e" + i, "default", "/sites/mysite/n" + i, "CheckA", "TYPE_A"));
        }
        // The caller can't read the nodes of e2 and e4
        for (int i : new int[]{1, 3, 5}) checker.readable("default", "/sites/mysite/n" + i);
    }

    private ErrorsListTool errorsList() {
        final ErrorsListTool tool = Fakes.prepare(new ErrorsListTool(), checker, Map.of());
        Fakes.inject(tool, "resultsService", fixture.resultsService());
        return tool;
    }

    private JsonNode input(String json) throws Exception {
        return mapper.readTree(json);
    }

    @Test
    public void listsOnlyTheErrorsOnReadableNodes() throws Exception {
        final ToolResult result = errorsList().execute(input("{}"), ctx);
        assertTrue(result.isOk());
        final JsonNode payload = result.payload();
        assertEquals(3, payload.get("errors").size());
        assertEquals("e1", payload.get("errors").get(0).get("errorId").asText());
        assertEquals("e3", payload.get("errors").get(1).get("errorId").asText());
        assertEquals(2, payload.get("skippedUnreadableCount").asInt());
        assertFalse(payload.has("nextOffset"));
        assertEquals("/sites/mysite/n1", payload.get("errors").get(0).get(UntrustedValues.FIELD).get("path").asText());
    }

    @Test
    public void pagesTheErrorsWithAnOffsetInTheListOfAllTheErrors() throws Exception {
        JsonNode payload = errorsList().execute(input("{\"limit\": 2}"), ctx).payload();
        assertEquals(2, payload.get("errors").size());
        assertEquals(3, payload.get("nextOffset").asInt());

        payload = errorsList().execute(input("{\"limit\": 2, \"offset\": 3}"), ctx).payload();
        assertEquals(1, payload.get("errors").size());
        assertEquals("e5", payload.get("errors").get(0).get("errorId").asText());
        assertFalse(payload.has("nextOffset"));
    }

    @Test
    public void refusesAPageLargerThanTheSetting() throws Exception {
        final ErrorsListTool tool = Fakes.prepare(new ErrorsListTool(), checker, Map.of("maxPageSize", "2"));
        Fakes.inject(tool, "resultsService", fixture.resultsService());
        final ToolResult result = tool.execute(input("{\"limit\": 3}"), ctx);
        assertEquals(ToolError.CODE_VALIDATION, result.error().code());
    }

    @Test
    public void refusesAnUnknownFilter() throws Exception {
        final ToolResult result = errorsList().execute(input("{\"filters\": {\"message\": \"x\"}}"), ctx);
        assertEquals(ToolError.CODE_VALIDATION, result.error().code());
    }

    @Test
    public void refusesUnknownResults() throws Exception {
        final ToolResult result = errorsList().execute(input("{\"resultsId\": \"nope\"}"), ctx);
        assertEquals(ToolError.CODE_NOT_FOUND, result.error().code());
    }

    @Test
    public void shortensTheValuesReadFromTheContent() throws Exception {
        final ErrorsListTool tool = Fakes.prepare(new ErrorsListTool(), checker, Map.of("maxValueLength", "5"));
        Fakes.inject(tool, "resultsService", fixture.resultsService());
        final JsonNode error = tool.execute(input("{}"), ctx).payload().get("errors").get(0);
        assertTrue(error.get(UntrustedValues.FIELD).get("message").asText().startsWith("Messa [truncated"));
    }

    @Test
    public void readsAnErrorWithItsFix() throws Exception {
        fixture.fixable.add("e1");
        fixture.takesValues.add("e1");
        final ErrorGetTool tool = Fakes.prepare(new ErrorGetTool(), checker, Map.of());
        Fakes.inject(tool, "resultsService", fixture.resultsService());
        Fakes.inject(tool, "service", fixture.service());
        Fakes.inject(tool, "fixDescriptions", new org.jahia.modules.contentintegrity.mcp.support.FixDescriptions());
        final JsonNode payload = tool.execute(input("{\"errorId\": \"e1\"}"), ctx).payload();
        assertTrue(payload.get("fixable").asBoolean());
        assertEquals("principal", payload.get("fixValues").get("name").asText());
        assertEquals("alice", payload.get(UntrustedValues.FIELD).get("fixValues").get("choices").get(0).asText());
        assertEquals("text", payload.get(UntrustedValues.FIELD).get("extraInfos").get("property-name").asText());
        assertTrue(tool.safety() == ToolSafety.READ_ONLY);
    }

    @Test
    public void readsAnErrorWithoutTheValuesOfAFixWhoseTargetCannotBeRead() throws Exception {
        fixture.fixable.add("e1");
        fixture.unreadableTargets.add("e1");
        final ErrorGetTool tool = Fakes.prepare(new ErrorGetTool(), checker, Map.of());
        Fakes.inject(tool, "resultsService", fixture.resultsService());
        Fakes.inject(tool, "service", fixture.service());
        Fakes.inject(tool, "fixDescriptions", new org.jahia.modules.contentintegrity.mcp.support.FixDescriptions());
        final ToolResult result = tool.execute(input("{\"errorId\": \"e1\"}"), ctx);
        assertTrue(result.isOk());
        assertTrue(result.payload().get("fixable").asBoolean());
        assertNull(result.payload().get("fixValues"));
    }

    @Test
    public void reportsAnErrorOnAnUnreadableNodeAsUnknown() throws Exception {
        final ErrorGetTool tool = Fakes.prepare(new ErrorGetTool(), checker, Map.of());
        Fakes.inject(tool, "resultsService", fixture.resultsService());
        Fakes.inject(tool, "service", fixture.service());
        final ToolResult unreadable = tool.execute(input("{\"errorId\": \"e2\"}"), ctx);
        final ToolResult unknown = tool.execute(input("{\"errorId\": \"e9\"}"), ctx);
        assertEquals(ToolError.CODE_NOT_FOUND, unreadable.error().code());
        assertEquals(unknown.error().message().replace("e9", "e2"), unreadable.error().message());
    }

    @Test
    public void describesTheResultsWithTheSitesAsUntrustedContent() throws Exception {
        final ResultsGetTool tool = Fakes.prepare(new ResultsGetTool(), checker, Map.of());
        Fakes.inject(tool, "resultsService", fixture.resultsService());
        final JsonNode payload = tool.execute(input("{}"), ctx).payload();
        assertEquals(5, payload.get("totalErrorCount").asInt());
        assertEquals(5, payload.get("errorCountByColumn").get("checkName").get("CheckA").asInt());
        assertNull(payload.get("errorCountByColumn").get("site"));
        assertEquals(5, payload.get(UntrustedValues.FIELD).get("errorCountByColumn").get("site").get("mysite").asInt());
    }
}
