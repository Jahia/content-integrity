package org.jahia.modules.contentintegrity.mcp.support;

import com.fasterxml.jackson.databind.JsonNode;
import org.jahia.modules.contentintegrity.api.ScanResultsDetails;
import org.jahia.modules.contentintegrity.api.ScanResultsService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Reads the inputs which name stored results and filter their errors
 */
public final class ResultsInputs {

    public static final String RESULTS_ID = "resultsId";
    public static final String FILTERS = "filters";

    /**
     * The columns that a tool can filter on. The column {@code message} is left out, because its values contain text
     * read from the content
     */
    public static final List<String> FILTER_COLUMNS = Arrays.asList(ScanResultsDetails.CHECK_NAME, ScanResultsDetails.ERROR_TYPE,
            ScanResultsDetails.WORKSPACE, ScanResultsDetails.SITE, ScanResultsDetails.NODE_PRIMARY_TYPE, ScanResultsDetails.LOCALE,
            ScanResultsDetails.IMPORT_ERROR, ScanResultsDetails.FIX_STATUS);

    private ResultsInputs() {
    }

    /**
     * @return the text of a field, or null when it is missing, null or blank
     */
    public static String text(JsonNode input, String field) {
        final JsonNode value = input == null ? null : input.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual()) throw ToolRefusal.validation("The field " + field + " must be a text", "Send " + field + " as a JSON string");
        final String text = value.asText().trim();
        return text.isEmpty() ? null : text;
    }

    /**
     * @return the integer value of a field, or the default value when it is missing. A value above the maximum is refused
     */
    public static int integer(JsonNode input, String field, int defaultValue, int min, int max) {
        final JsonNode value = input == null ? null : input.get(field);
        if (value == null || value.isNull()) return defaultValue;
        if (!value.canConvertToInt() || !value.isIntegralNumber()) {
            throw ToolRefusal.validation("The field " + field + " must be an integer", "Send " + field + " as a JSON number");
        }
        final int number = value.asInt();
        if (number < min || number > max) {
            throw ToolRefusal.validation(String.format("The field %s must be between %d and %d", field, min, max),
                    String.format("Send a value of %s between %d and %d", field, min, max));
        }
        return number;
    }

    /**
     * @return the texts of an array field, or an empty list when it is missing
     */
    public static List<String> texts(JsonNode input, String field) {
        final List<String> texts = new ArrayList<>();
        final JsonNode value = input == null ? null : input.get(field);
        if (value == null || value.isNull()) return texts;
        if (!value.isArray()) throw ToolRefusal.validation("The field " + field + " must be an array", "Send " + field + " as an array of strings");
        for (JsonNode item : value) {
            if (!item.isTextual()) throw ToolRefusal.validation("The field " + field + " must contain only texts", "Send " + field + " as an array of strings");
            texts.add(item.asText());
        }
        return texts;
    }

    /**
     * @return the filters of the input, written {@code <column>;<value>}
     */
    public static List<String> filters(JsonNode input) {
        final List<String> filters = new ArrayList<>();
        final JsonNode node = input == null ? null : input.get(FILTERS);
        if (node == null || node.isNull()) return filters;
        if (!node.isObject()) throw ToolRefusal.validation("The field filters must be an object", "Send filters as {\"checkName\": \"...\"}");
        final Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            final Map.Entry<String, JsonNode> filter = fields.next();
            if (!FILTER_COLUMNS.contains(filter.getKey())) {
                throw ToolRefusal.validation("The filter " + filter.getKey() + " is unknown", "Use only these filters: " + String.join(", ", FILTER_COLUMNS));
            }
            if (!filter.getValue().isValueNode() || filter.getValue().isNull()) {
                throw ToolRefusal.validation("The filter " + filter.getKey() + " must be a text", "Send each filter as a JSON string");
            }
            filters.add(filter.getKey() + ";" + filter.getValue().asText());
        }
        return filters;
    }

    /**
     * @param resultsID the identifier of the results, or null for the latest results of a scan which is over
     * @return the errors of the results which match the filters
     */
    public static ScanResultsDetails details(ScanResultsService resultsService, String resultsID, List<String> filters) {
        final ScanResultsDetails details = resultsService.getScanResultsDetails(resultsID, filters);
        if (details == null) {
            throw resultsID == null ?
                    ToolRefusal.notFound("No scan is over yet, so there are no results", "Start a scan with integrity.scan.start") :
                    ToolRefusal.notFound("No stored results have the identifier " + resultsID, "List the stored results with integrity.results.list");
        }
        return details;
    }
}
