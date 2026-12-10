package org.jahia.modules.contentintegrity.mcp.support;

import org.jahia.modules.mcp.spi.tool.ToolError;

/**
 * Thrown by a tool to refuse a call with a structured error, which {@link AbstractIntegrityTool} records in the audit and
 * returns to the caller.
 */
public class ToolRefusal extends RuntimeException {

    private final String code;
    private final String hint;

    /**
     * @param code    a code of {@link ToolError}
     * @param message the reason of the refusal, safe to show to the user
     * @param hint    what the caller can do next
     */
    public ToolRefusal(String code, String message, String hint) {
        super(message);
        this.code = code;
        this.hint = hint;
    }

    public static ToolRefusal validation(String message, String hint) {
        return new ToolRefusal(ToolError.CODE_VALIDATION, message, hint);
    }

    public static ToolRefusal notFound(String message, String hint) {
        return new ToolRefusal(ToolError.CODE_NOT_FOUND, message, hint);
    }

    public static ToolRefusal forbidden(String message, String hint) {
        return new ToolRefusal(ToolError.CODE_FORBIDDEN, message, hint);
    }

    public static ToolRefusal conflict(String message, String hint) {
        return new ToolRefusal(ToolError.CODE_CONFLICT, message, hint);
    }

    public String getCode() {
        return code;
    }

    public String getHint() {
        return hint;
    }
}
