package org.jahia.modules.contentintegrity.mcp.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.jahia.modules.mcp.spi.tool.ToolContext;
import org.jahia.modules.mcp.spi.tool.ToolError;
import org.jahia.modules.mcp.spi.tool.ToolResult;
import org.junit.Before;
import org.junit.Test;

import javax.jcr.RepositoryException;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class AbstractIntegrityToolTest {

    private FakePermissionChecker checker;
    private FakeToolContext ctx;
    private TestTool tool;

    private static final class TestTool extends AbstractIntegrityTool {
        private boolean ran;
        private RuntimeException refusal;
        private RepositoryException failure;

        TestTool() {
            super("/schemas/test.tool.json");
        }

        @Override
        public String name() {
            return "integrity.test";
        }

        @Override
        public String description() {
            return "A tool of the tests";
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
            ran = true;
            if (refusal != null) throw refusal;
            if (failure != null) throw failure;
            return ToolResult.ok(JsonNodeFactory.instance.objectNode().put("count", 3));
        }

        @Override
        protected Map<String, Object> auditDetails(JsonNode input, ToolResult result) {
            final Map<String, Object> details = super.auditDetails(input, result);
            details.put("count", result.payload().get("count").asInt());
            return details;
        }
    }

    @Before
    public void setUp() {
        checker = new FakePermissionChecker();
        ctx = new FakeToolContext("alice");
        tool = new TestTool();
        tool.permissionChecker = checker;
        tool.settings = new McpToolsSettings();
        tool.activate();
    }

    @Test
    public void loadsTheSchemaAndDeclaresThePermissionOfTheMcpServer() {
        assertNotNull(tool.inputSchema());
        assertEquals("object", tool.inputSchema().get("type").asText());
        assertEquals(PermissionChecker.MCP_PERMISSION, tool.requiredPermission());
    }

    @Test
    public void refusesACallerWithoutThePermissionOfTheMcpServer() {
        checker.grant(PermissionChecker.ADMIN_PERMISSION);
        assertRefused();
    }

    @Test
    public void refusesACallerWithoutThePermissionOfTheModule() {
        checker.grant(PermissionChecker.MCP_PERMISSION);
        assertRefused();
    }

    @Test
    public void runsAndAuditsTheCallOfACallerWithBothPermissions() {
        checker.grant(PermissionChecker.MCP_PERMISSION, PermissionChecker.ADMIN_PERMISSION);
        final ToolResult result = tool.execute(JsonNodeFactory.instance.objectNode(), ctx);

        assertTrue(result.isOk());
        assertTrue(tool.ran);
        assertEquals(1, ctx.events.size());
        assertEquals(AbstractIntegrityTool.AUDIT_OK, ctx.events.get(0).name);
        assertEquals("integrity.test", ctx.events.get(0).details.get(AbstractIntegrityTool.AUDIT_TOOL));
        assertEquals("alice", ctx.events.get(0).details.get(AbstractIntegrityTool.AUDIT_USER));
        assertEquals(3, ctx.events.get(0).details.get("count"));
    }

    @Test
    public void returnsARefusalOfTheToolAsAStructuredError() {
        checker.grant(PermissionChecker.MCP_PERMISSION, PermissionChecker.ADMIN_PERMISSION);
        tool.refusal = ToolRefusal.validation("The page size is too large", "Ask for 50 errors or fewer");
        final ToolResult result = tool.execute(JsonNodeFactory.instance.objectNode(), ctx);

        assertTrue(result.isError());
        assertEquals(ToolError.CODE_VALIDATION, result.error().code());
        assertEquals("Ask for 50 errors or fewer", result.error().hint());
        assertEquals(AbstractIntegrityTool.AUDIT_REFUSED, ctx.events.get(0).name);
        assertEquals(ToolError.CODE_VALIDATION, ctx.events.get(0).details.get(AbstractIntegrityTool.AUDIT_CODE));
    }

    @Test
    public void returnsAFailureOfTheRepositoryAsAnInternalError() {
        checker.grant(PermissionChecker.MCP_PERMISSION, PermissionChecker.ADMIN_PERMISSION);
        tool.failure = new RepositoryException("secret detail");
        final ToolResult result = tool.execute(JsonNodeFactory.instance.objectNode(), ctx);

        assertTrue(result.isError());
        assertEquals(ToolError.CODE_INTERNAL, result.error().code());
        assertFalse("The message of the exception stays in the log", result.error().message().contains("secret detail"));
        assertEquals(AbstractIntegrityTool.AUDIT_ERROR, ctx.events.get(0).name);
    }

    private void assertRefused() {
        final ToolResult result = tool.execute(JsonNodeFactory.instance.objectNode(), ctx);
        assertTrue(result.isError());
        assertEquals(ToolError.CODE_FORBIDDEN, result.error().code());
        assertTrue(result.error().message().contains(PermissionChecker.MCP_PERMISSION));
        assertTrue(result.error().message().contains(PermissionChecker.ADMIN_PERMISSION));
        assertFalse("The tool does not run", tool.ran);
        assertEquals(AbstractIntegrityTool.AUDIT_REFUSED, ctx.events.get(0).name);
    }
}
