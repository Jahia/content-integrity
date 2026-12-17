package org.jahia.modules.contentintegrity.mcp.support;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.Map;

/**
 * The settings of the tools, read from the configuration {@code org.jahia.community.contentintegrity.mcp}. A change
 * applies to the next call of a tool. A missing or invalid value takes its default value.
 */
@Component(service = McpToolsSettings.class, configurationPid = McpToolsSettings.PID, immediate = true)
public class McpToolsSettings {

    public static final String PID = "org.jahia.community.contentintegrity.mcp";

    static final String FIX_ENABLED = "fixEnabled";
    static final String MAX_ERRORS_PER_FIX = "maxErrorsPerFix";
    static final String MAX_RESULTS_AGE_HOURS = "maxResultsAgeHours";
    static final String MAX_PAGE_SIZE = "maxPageSize";
    static final String MAX_VALUE_LENGTH = "maxValueLength";
    static final String MIN_SCAN_INTERVAL_SECONDS = "minScanIntervalSeconds";

    static final int DEFAULT_MAX_ERRORS_PER_FIX = 20;
    static final int DEFAULT_MAX_RESULTS_AGE_HOURS = 24;
    static final int DEFAULT_MAX_PAGE_SIZE = 50;
    static final int DEFAULT_MAX_VALUE_LENGTH = 200;
    static final int DEFAULT_MIN_SCAN_INTERVAL_SECONDS = 60;

    private static final Logger logger = LoggerFactory.getLogger(McpToolsSettings.class);

    private volatile boolean fixEnabled;
    private volatile int maxErrorsPerFix = DEFAULT_MAX_ERRORS_PER_FIX;
    private volatile int maxResultsAgeHours = DEFAULT_MAX_RESULTS_AGE_HOURS;
    private volatile int maxPageSize = DEFAULT_MAX_PAGE_SIZE;
    private volatile int maxValueLength = DEFAULT_MAX_VALUE_LENGTH;
    private volatile int minScanIntervalSeconds = DEFAULT_MIN_SCAN_INTERVAL_SECONDS;

    @Activate
    @Modified
    public void configure(Map<String, ?> properties) {
        final Map<String, ?> props = properties == null ? Collections.emptyMap() : properties;
        // Only the exact value true turns the fix on: a typo keeps it off
        fixEnabled = "true".equalsIgnoreCase(String.valueOf(props.get(FIX_ENABLED)).trim());
        maxErrorsPerFix = readPositive(props, MAX_ERRORS_PER_FIX, DEFAULT_MAX_ERRORS_PER_FIX);
        maxResultsAgeHours = readPositive(props, MAX_RESULTS_AGE_HOURS, DEFAULT_MAX_RESULTS_AGE_HOURS);
        maxPageSize = readPositive(props, MAX_PAGE_SIZE, DEFAULT_MAX_PAGE_SIZE);
        maxValueLength = readPositive(props, MAX_VALUE_LENGTH, DEFAULT_MAX_VALUE_LENGTH);
        minScanIntervalSeconds = readPositiveOrZero(props, MIN_SCAN_INTERVAL_SECONDS, DEFAULT_MIN_SCAN_INTERVAL_SECONDS);
    }

    private static int readPositive(Map<String, ?> props, String key, int defaultValue) {
        final int value = readInt(props, key, defaultValue);
        return value > 0 ? value : warn(key, value, defaultValue);
    }

    private static int readPositiveOrZero(Map<String, ?> props, String key, int defaultValue) {
        final int value = readInt(props, key, defaultValue);
        return value >= 0 ? value : warn(key, value, defaultValue);
    }

    private static int readInt(Map<String, ?> props, String key, int defaultValue) {
        final Object value = props.get(key);
        if (value == null) return defaultValue;
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            logger.warn("The value of {} in the configuration {} is not a number, {} is used: {}", key, PID, defaultValue, value);
            return defaultValue;
        }
    }

    private static int warn(String key, int value, int defaultValue) {
        logger.warn("The value of {} in the configuration {} is out of range, {} is used: {}", key, PID, defaultValue, value);
        return defaultValue;
    }

    /**
     * @return true if the tool which fixes errors may run
     */
    public boolean isFixEnabled() {
        return fixEnabled;
    }

    public int getMaxErrorsPerFix() {
        return maxErrorsPerFix;
    }

    public int getMaxResultsAgeHours() {
        return maxResultsAgeHours;
    }

    public int getMaxPageSize() {
        return maxPageSize;
    }

    public int getMaxValueLength() {
        return maxValueLength;
    }

    public int getMinScanIntervalSeconds() {
        return minScanIntervalSeconds;
    }
}
