package org.jahia.modules.contentintegrity.services.reporting;

import org.apache.commons.lang.StringUtils;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFPivotCacheDefinition;
import org.apache.poi.xssf.usermodel.XSSFPivotTable;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.services.ContentIntegrityErrorImpl;
import org.jahia.modules.contentintegrity.services.ContentIntegrityErrorTypeImpl;
import org.apache.xmlbeans.XmlCursor;
import org.junit.BeforeClass;
import org.junit.Test;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTItems;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTPageField;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTPivotCacheDefinition;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTSharedItems;

import javax.xml.namespace.QName;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import static org.hamcrest.CoreMatchers.is;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.assertTrue;

public class ExcelReportTest {

    // More than the rows that SXSSF keeps in memory, so that some rows are flushed to its temporary file
    private static final int NB_ERRORS = 250;

    private static final List<String> CHECKS = Arrays.asList("ReferencesSanityCheck", "LockSanityCheck", "AceSanityCheck");
    // BROKEN_REF blocks an XML import, INCONSISTENT_LOCK does not
    private static final List<String> ERROR_TYPES = Arrays.asList("BROKEN_REF", "INCONSISTENT_LOCK");
    // The rows sort by check ID, error type, workspace and node path, the columns 0, 2, 4 and 6
    private static final Comparator<List<String>> DATA_ORDER = Comparator.<List<String>, String>comparing(row -> row.get(0))
            .thenComparing(row -> row.get(2)).thenComparing(row -> row.get(4)).thenComparing(row -> row.get(6));

    private static final ExcelReport report = new ExcelReport();
    // The rows expected in the Data sheet, in their order
    private static List<List<String>> expectedRows;
    private static XSSFWorkbook workbook;

    @BeforeClass
    public static void writeReport() throws IOException {
        // In no order of the sort: the checks, the error types and the workspaces alternate, the paths go down
        final List<ContentIntegrityError> errors = new ArrayList<>();
        for (int i = 0; i < NB_ERRORS; i++) {
            final String check = CHECKS.get(i % CHECKS.size());
            final String errorType = ERROR_TYPES.get(i % ERROR_TYPES.size());
            errors.add(error(i, check, new ContentIntegrityErrorTypeImpl(errorType, errorType.equals(ERROR_TYPES.get(0)))));
        }
        expectedRows = errors.stream()
                .map(Report::toTextElementsList)
                .map(row -> row.stream().map(StringUtils::defaultString).collect(Collectors.toList()))
                .sorted(DATA_ORDER)
                .collect(Collectors.toList());

        workbook = write(errors);
    }

    private static ContentIntegrityError error(int i, String check, ContentIntegrityErrorTypeImpl errorType) {
        // ReferencesSanityCheck sorts last, after the 100 rows which give the widths: its paths are the longest ones
        final String folder = check.equals(CHECKS.get(0)) ? "/sites/mySite/home/a-folder-sorted-last/" : "/sites/mySite/home/";
        return ContentIntegrityErrorImpl.restoreError("error-" + i, folder + "page-" + (NB_ERRORS - i), "uuid-" + i,
                "jnt:page", null, i % 5 < 2 ? "default" : "live", "en", errorType, "Broken reference", check,
                check, Collections.emptyMap(), Collections.emptySet(), false);
    }

    private static XSSFWorkbook write(List<ContentIntegrityError> errors) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        report.write(out, errors);
        return new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()));
    }

    private static XSSFPivotTable getPivotTable(XSSFWorkbook workbook) {
        final List<XSSFPivotTable> pivotTables = workbook.getSheet("Analysis").getPivotTables();
        assertThat(pivotTables.size(), is(1));
        return pivotTables.get(0);
    }

    // A pivot table read from a file is not linked to its cache definition, which is one of its relations
    private static CTPivotCacheDefinition getCacheDefinition(XSSFPivotTable pivotTable) {
        return pivotTable.getRelations().stream()
                .filter(XSSFPivotCacheDefinition.class::isInstance)
                .map(part -> ((XSSFPivotCacheDefinition) part).getCTPivotCacheDefinition())
                .findFirst()
                .orElseThrow(() -> new AssertionError("No cache definition for the pivot table"));
    }

    @Test
    public void putsTheAnalysisSheetBeforeTheDataSheet() {
        assertThat(workbook.getNumberOfSheets(), is(2));
        assertThat(workbook.getSheetName(0), is("Analysis"));
        assertThat(workbook.getSheetName(1), is("Data"));
    }

    @Test
    public void writesTheHeaderAndOneRowPerError() {
        final XSSFSheet data = workbook.getSheet("Data");
        final List<String> columns = report.getColumns();
        final Row header = data.getRow(0);
        assertThat(header.getLastCellNum(), is((short) columns.size()));
        for (int i = 0; i < columns.size(); i++) {
            assertThat(header.getCell(i).getStringCellValue(), is(columns.get(i)));
        }

        assertThat(data.getLastRowNum(), is(NB_ERRORS));
    }

    @Test
    public void sortsTheRowsByCheckIdErrorTypeWorkspaceAndNodePath() {
        final XSSFSheet data = workbook.getSheet("Data");
        for (int i = 0; i < NB_ERRORS; i++) {
            assertThat("Row " + (i + 1), readRow(data.getRow(i + 1)), is(expectedRows.get(i)));
        }
    }

    @Test
    public void filtersTheDataSheetFromItsHeader() {
        assertThat(workbook.getSheet("Data").getCTWorksheet().getAutoFilter().getRef(), is("A1:N" + (NB_ERRORS + 1)));
        // The filter on the impact on the XML import is set on the pivot table only: the Data sheet shows every row
        assertThat(workbook.getSheet("Data").getCTWorksheet().getAutoFilter().sizeOfFilterColumnArray(), is(0));
    }

    @Test
    public void givesEachColumnABoundedWidth() {
        final XSSFSheet data = workbook.getSheet("Data");
        for (int i = 0; i < report.getColumns().size(); i++) {
            final int width = data.getColumnWidth(i);
            assertTrue("Column " + i + " has the width " + width, width >= 8 * 256 && width <= 80 * 256);
        }
        // The paths are longer than the header "Node path": the longest one of the first 100 rows gives the width
        final int longestPath = expectedRows.subList(0, 100).stream().mapToInt(row -> row.get(6).length()).max().orElse(0);
        final int longestPathOfAllRows = expectedRows.stream().mapToInt(row -> row.get(6).length()).max().orElse(0);
        assertTrue("A longer path follows the first 100 rows", longestPathOfAllRows > longestPath);
        assertThat(data.getColumnWidth(6), is((longestPath + 2) * 256));
    }

    @Test
    public void buildsThePivotTableOnTheWholeDataSheet() {
        final XSSFPivotTable pivotTable = getPivotTable(workbook);
        // The fields of the pivot table are read by the name of their column in the Data sheet
        final Row header = workbook.getSheet("Data").getRow(0);
        assertThat(pivotTable.getRowLabelColumns().stream().map(c -> header.getCell(c).getStringCellValue()).collect(Collectors.toList()),
                is(Arrays.asList("Check ID", "Error type", "Workspace", "Error message", "Extra information")));
        // The items of a label do not grow with the number of rows
        for (int column : pivotTable.getRowLabelColumns()) {
            assertThat(pivotTable.getCTPivotTableDefinition().getPivotFields().getPivotFieldArray(column).getItems().getCount(), is(2L));
        }
        final int countColumn = (int) pivotTable.getCTPivotTableDefinition().getDataFields().getDataFieldArray(0).getFld();
        assertThat(header.getCell(countColumn).getStringCellValue(), is("Fixed"));
        final int filterColumn = (int) pivotTable.getCTPivotTableDefinition().getPageFields().getPageFieldArray(0).getFld();
        assertThat(pivotTable.getCTPivotTableDefinition().getPageFields().getCount(), is(1L));
        assertThat(header.getCell(filterColumn).getStringCellValue(), is("Impact on XML import"));
        final CTPivotCacheDefinition cacheDefinition = getCacheDefinition(pivotTable);
        assertThat(cacheDefinition.getRefreshOnLoad(), is(true));
        assertThat(cacheDefinition.getCacheSource().getWorksheetSource().getRef(), is("A1:N" + (NB_ERRORS + 1)));
    }

    @Test
    public void opensThePivotTableOnTheErrorsWhichBlockAnXmlImport() {
        final XSSFPivotTable pivotTable = getPivotTable(workbook);
        final CTPageField filter = pivotTable.getCTPivotTableDefinition().getPageFields().getPageFieldArray(0);
        final int column = (int) filter.getFld();
        // The selected item of the filter points at the value "true" of the cache
        final CTItems items = pivotTable.getCTPivotTableDefinition().getPivotFields().getPivotFieldArray(column).getItems();
        final int value = (int) items.getItemArray((int) filter.getItem()).getX();
        final List<String> values = readValues(getCacheDefinition(pivotTable).getCacheFields().getCacheFieldArray(column).getSharedItems());
        assertThat(values, is(Arrays.asList("false", "true")));
        assertThat(values.get(value), is("true"));
        // One item per value, then the subtotal
        assertThat(items.getCount(), is((long) values.size() + 1));
    }

    @Test
    public void selectsNoValueOfTheFilterWhenNoErrorBlocksAnXmlImport() throws IOException {
        final XSSFPivotTable pivotTable = getPivotTable(write(Collections.singletonList(
                error(0, CHECKS.get(0), new ContentIntegrityErrorTypeImpl(ERROR_TYPES.get(1), false)))));
        assertThat(pivotTable.getCTPivotTableDefinition().getPageFields().getPageFieldArray(0).isSetItem(), is(false));
    }

    @Test
    public void writesAReportWithoutError() throws IOException {
        final XSSFWorkbook written = write(Collections.emptyList());
        final XSSFSheet data = written.getSheet("Data");
        assertThat(data.getLastRowNum(), is(0));
        assertThat(data.getRow(0).getCell(0).getStringCellValue(), is("Check ID"));
        assertThat(data.getCTWorksheet().getAutoFilter().getRef(), is("A1:N1"));
        assertThat(getPivotTable(written).getCTPivotTableDefinition().getPageFields().getPageFieldArray(0).isSetItem(), is(false));
    }

    @Test
    public void countsAColumnWhichHasAValueInEveryRow() throws IOException {
        // A pivot table counts the cells which are not blank: an error without path must be counted too
        final ContentIntegrityError withoutPath = ContentIntegrityErrorImpl.restoreError("error-0", null, "uuid-0", "jnt:page", null,
                "default", "en", new ContentIntegrityErrorTypeImpl(ERROR_TYPES.get(0), true), "Broken reference", CHECKS.get(0),
                CHECKS.get(0), Collections.emptyMap(), Collections.emptySet(), false);
        final XSSFWorkbook written = write(Arrays.asList(withoutPath, error(1, CHECKS.get(1), new ContentIntegrityErrorTypeImpl(ERROR_TYPES.get(1), false))));
        final int countColumn = (int) getPivotTable(written).getCTPivotTableDefinition().getDataFields().getDataFieldArray(0).getFld();
        final XSSFSheet data = written.getSheet("Data");
        for (int i = 1; i <= data.getLastRowNum(); i++) {
            assertTrue("Row " + i, StringUtils.isNotEmpty(data.getRow(i).getCell(countColumn).getStringCellValue()));
        }
    }

    // The class of a text value of the cache is not in poi-ooxml-lite: the values are read from the XML
    private static List<String> readValues(CTSharedItems sharedItems) {
        final List<String> values = new ArrayList<>();
        final XmlCursor cursor = sharedItems.newCursor();
        try {
            for (boolean found = cursor.toFirstChild(); found; found = cursor.toNextSibling()) {
                values.add(cursor.getAttributeText(new QName("v")));
            }
        } finally {
            cursor.dispose();
        }
        return values;
    }

    // A null value is written as a blank cell, read as an empty text
    private static List<String> readRow(Row row) {
        final List<String> values = new ArrayList<>();
        for (int i = 0; i < report.getColumns().size(); i++) {
            values.add(row.getCell(i).getStringCellValue());
        }
        return values;
    }
}
