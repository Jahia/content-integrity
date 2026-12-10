package org.jahia.modules.contentintegrity.mcp.tools;

import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityErrorType;
import org.jahia.modules.contentintegrity.mcp.support.AbstractIntegrityTool;
import org.jahia.modules.contentintegrity.mcp.support.FakePermissionChecker;
import org.jahia.modules.contentintegrity.mcp.support.McpToolsSettings;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Fakes of the interfaces of content-integrity. A fake reads its getters from a map of properties, writes its setters to
 * it, and answers the methods given as handlers
 */
final class Fakes {

    private Fakes() {
    }

    @SuppressWarnings("unchecked")
    static <T> T bean(Class<T> type, Map<String, Object> properties, Map<String, Function<Object[], Object>> handlers) {
        return (T) Proxy.newProxyInstance(Fakes.class.getClassLoader(), new Class[]{type}, (proxy, method, args) -> {
            final String name = method.getName();
            if (handlers.containsKey(name)) return handlers.get(name).apply(args);
            if (name.equals("toString")) return type.getSimpleName() + properties;
            if (name.equals("hashCode")) return System.identityHashCode(proxy);
            if (name.equals("equals")) return proxy == args[0];
            if (name.startsWith("set") && args != null && args.length == 1) {
                properties.put(property(name.substring(3)), args[0]);
                return method.getReturnType().isInstance(proxy) ? proxy : null;
            }
            final String key = name.startsWith("get") ? property(name.substring(3)) : name.startsWith("is") ? property(name.substring(2)) : name;
            final Object value = properties.get(key);
            if (value == null && method.getReturnType() == boolean.class) return false;
            if (method.isDefault() && !properties.containsKey(key)) return null;
            return value;
        });
    }

    private static String property(String name) {
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    static ContentIntegrityError error(String id, String workspace, String path, String check, String type) {
        final Map<String, Object> props = new HashMap<>();
        props.put("errorID", id);
        props.put("workspace", workspace);
        props.put("path", path);
        props.put("uuid", "uuid-" + id);
        props.put("primaryType", "jnt:text");
        props.put("site", "mysite");
        props.put("constraintMessage", "Message of " + id);
        props.put("integrityCheckName", check);
        props.put("integrityCheckID", "1");
        props.put("allExtraInfos", new HashMap<>(Map.of("property-name", "text")));
        final Map<String, Object> typeProps = new HashMap<>(Map.of("key", type, "blockingImport", false));
        props.put("errorType", bean(ContentIntegrityErrorType.class, typeProps, Map.of()));
        return bean(ContentIntegrityError.class, props, Map.of());
    }

    static void inject(Object target, String field, Object value) {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                final Field f = type.getDeclaredField(field);
                f.setAccessible(true);
                f.set(target, value);
                return;
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalArgumentException("No field " + field);
    }

    static <T extends AbstractIntegrityTool> T prepare(T tool, FakePermissionChecker checker, Map<String, Object> settings) {
        final McpToolsSettings mcpSettings = new McpToolsSettings();
        mcpSettings.configure(settings);
        inject(tool, "permissionChecker", checker);
        inject(tool, "settings", mcpSettings);
        tool.activate();
        return tool;
    }
}
