package org.jahia.modules.contentintegrity.services.reporting;

import org.apache.commons.lang.StringUtils;
import org.jahia.api.settings.SettingsBean;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;
import org.jahia.osgi.BundleUtils;

public class CsvReport extends Report {

    private static final String REPORT_COLUMN_NAMES_CONF = "modules.contentIntegrity.csv.header";
    private static final String CSV_SEPARATOR = ";";
    private static final String CSV_VALUE_WRAPPER = "\"";
    private static final String CSV_EMPTY_VALUE = CSV_VALUE_WRAPPER + CSV_VALUE_WRAPPER;
    private static final String ESCAPED_CSV_VALUE_WRAPPER = CSV_VALUE_WRAPPER + CSV_VALUE_WRAPPER;
    private static final String FORMULA_TRIGGER_CHARS = "=+-@";
    private static final String LITERAL_TEXT_PREFIX = "'";
    public static final int MAX_NUMBER_OF_LINES = 500 * 1000;

    @Override
    public void write(OutputStream out, List<ContentIntegrityError> errors) throws IOException {
        // Flushed, not closed: the stream belongs to the caller
        final Writer writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        writeLine(writer, getHeader());
        for (ContentIntegrityError error : errors) {
            writeLine(writer, toCSVLine(error));
        }
        writer.flush();
    }

    private static void writeLine(Writer writer, String line) throws IOException {
        writer.write(line);
        writer.write(System.lineSeparator());
    }

    @Override
    public String getFileExtension() {
        return "csv";
    }

    @Override
    public String getFileContentType() {
        return "text/csv";
    }

    @Override
    public int getMaxNumberOfLines() {
        return MAX_NUMBER_OF_LINES;
    }

    private String getHeader() {
        final String header = BundleUtils.getOsgiService(SettingsBean.class, null).getString(REPORT_COLUMN_NAMES_CONF, null);
        return StringUtils.isBlank(header) ? toCSVLine(getColumns()) : header;
    }

    private static String toCSVLine(ContentIntegrityError error) {
        return toCSVLine(toTextElementsList(error));
    }

    private static String toCSVLine(List<String> items) {
        return items.stream()
                .map(CsvReport::escapeCsv)
                .collect(Collectors.joining(CSV_SEPARATOR));
    }

    // Package-private for the unit test.
    static String escapeCsv(String text) {
        if (StringUtils.isBlank(text)) return CSV_EMPTY_VALUE;
        final String value = StringUtils.replace(text.trim(), CSV_VALUE_WRAPPER, ESCAPED_CSV_VALUE_WRAPPER);
        // A spreadsheet application evaluates a cell that starts with = + - or @ as a formula.
        // The leading single quote keeps such a value literal text.
        // TAB and CR are formula triggers too, and the trim above already removes them.
        final boolean startsWithFormulaTrigger = !value.isEmpty()
                && FORMULA_TRIGGER_CHARS.indexOf(value.charAt(0)) >= 0;
        return String.format("%s%s%s%s",
                CSV_VALUE_WRAPPER,
                startsWithFormulaTrigger ? LITERAL_TEXT_PREFIX : StringUtils.EMPTY,
                value,
                CSV_VALUE_WRAPPER);
    }
}
