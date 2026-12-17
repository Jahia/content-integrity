package org.jahia.modules.contentintegrity.mcp.support;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class McpToolsSettingsTest {

    @Test
    public void turnsTheFixOffWithNoConfiguration() {
        final McpToolsSettings settings = new McpToolsSettings();
        settings.configure(null);
        assertFalse(settings.isFixEnabled());
        assertEquals(McpToolsSettings.DEFAULT_MAX_ERRORS_PER_FIX, settings.getMaxErrorsPerFix());
        assertEquals(McpToolsSettings.DEFAULT_MAX_RESULTS_AGE_HOURS, settings.getMaxResultsAgeHours());
        assertEquals(McpToolsSettings.DEFAULT_MAX_PAGE_SIZE, settings.getMaxPageSize());
        assertEquals(McpToolsSettings.DEFAULT_MAX_VALUE_LENGTH, settings.getMaxValueLength());
        assertEquals(McpToolsSettings.DEFAULT_MIN_SCAN_INTERVAL_SECONDS, settings.getMinScanIntervalSeconds());
    }

    @Test
    public void readsTheValuesOfTheConfiguration() {
        final Map<String, Object> props = new HashMap<>();
        props.put(McpToolsSettings.FIX_ENABLED, " TRUE ");
        props.put(McpToolsSettings.MAX_ERRORS_PER_FIX, "5");
        props.put(McpToolsSettings.MAX_PAGE_SIZE, 10);
        props.put(McpToolsSettings.MIN_SCAN_INTERVAL_SECONDS, "0");
        final McpToolsSettings settings = new McpToolsSettings();
        settings.configure(props);
        assertTrue(settings.isFixEnabled());
        assertEquals(5, settings.getMaxErrorsPerFix());
        assertEquals(10, settings.getMaxPageSize());
        assertEquals(0, settings.getMinScanIntervalSeconds());
    }

    @Test
    public void keepsTheDefaultValueOfAnInvalidValue() {
        final Map<String, Object> props = new HashMap<>();
        props.put(McpToolsSettings.FIX_ENABLED, "yes");
        props.put(McpToolsSettings.MAX_ERRORS_PER_FIX, "many");
        props.put(McpToolsSettings.MAX_PAGE_SIZE, "0");
        props.put(McpToolsSettings.MIN_SCAN_INTERVAL_SECONDS, "-1");
        final McpToolsSettings settings = new McpToolsSettings();
        settings.configure(props);
        assertFalse(settings.isFixEnabled());
        assertEquals(McpToolsSettings.DEFAULT_MAX_ERRORS_PER_FIX, settings.getMaxErrorsPerFix());
        assertEquals(McpToolsSettings.DEFAULT_MAX_PAGE_SIZE, settings.getMaxPageSize());
        assertEquals(McpToolsSettings.DEFAULT_MIN_SCAN_INTERVAL_SECONDS, settings.getMinScanIntervalSeconds());
    }
}
