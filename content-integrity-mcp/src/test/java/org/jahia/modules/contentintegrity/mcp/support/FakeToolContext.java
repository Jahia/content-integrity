package org.jahia.modules.contentintegrity.mcp.support;

import org.jahia.modules.mcp.spi.tool.ToolContext;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * A context with no JCR session, which keeps the audit events
 */
public class FakeToolContext implements ToolContext {

    public static final class Event {
        public final String name;
        public final Map<String, Object> details;

        Event(String name, Map<String, Object> details) {
            this.name = name;
            this.details = new LinkedHashMap<>(details);
        }
    }

    public final List<Event> events = new ArrayList<>();
    private final String username;

    public FakeToolContext(String username) {
        this.username = username;
    }

    @Override
    public String username() {
        return username;
    }

    @Override
    public String workspace() {
        return "default";
    }

    @Override
    public Locale locale() {
        return Locale.ENGLISH;
    }

    @Override
    public Optional<String> conversationId() {
        return Optional.empty();
    }

    @Override
    public Audit audit() {
        return (event, details) -> events.add(new Event(event, details));
    }

    @Override
    public Optional<HttpServletRequest> request() {
        return Optional.empty();
    }

    @Override
    public Optional<HttpServletResponse> response() {
        return Optional.empty();
    }

    @Override
    public <T> T withUserSession(JcrCallback<T> callback) {
        throw new UnsupportedOperationException("No JCR session in the unit tests");
    }

    @Override
    public <T> T withUserSession(Locale localeOverride, JcrCallback<T> callback) {
        throw new UnsupportedOperationException("No JCR session in the unit tests");
    }
}
