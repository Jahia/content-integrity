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
import org.junit.BeforeClass;
import org.junit.Test;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTPivotCacheDefinition;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static org.hamcrest.CoreMatchers.is;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.assertTrue;

public class ExcelReportTest {

    // More than the rows that SXSSF keeps in memory, so that some rows are flushed to its temporary file
    private static final int NB_ERRORS = 250;

    private static final ExcelReport report = new ExcelReport();
    private static List<ContentIntegrityError> errors;
    private static XSSFWorkbook workbook;

    @BeforeClass
    public static void writeReport() throws IOException {
        errors = new ArrayList<>();
        for (int i = 0; i < NB_ERRORS; i++) {
            errors.add(ContentIntegrityErrorImpl.restoreError("error-" + i, "/sites/mySite/home/page-" + i, "uuid-" + i,
                    "jnt:page", null, i % 2 == 0 ? "default" : "live", "en",
                    new ContentIntegrityErrorTypeImpl("BROKEN_REF"), "Broken reference", "ReferencesSanityCheck",
                    "ReferencesSanityCheck", Collections.emptyMap(), Collections.emptySet(), false));
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        report.write(out, errors);
        workbook = new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()));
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
        assertRow(data.getRow(1), errors.get(0));
        assertRow(data.getRow(NB_ERRORS), errors.get(NB_ERRORS - 1));
    }

    @Test
    public void givesEachColumnABoundedWidth() {
        final XSSFSheet data = workbook.getSheet("Data");
        for (int i = 0; i < report.getColumns().size(); i++) {
            final int width = data.getColumnWidth(i);
            assertTrue("Column " + i + " has the width " + width, width >= 8 * 256 && width <= 80 * 256);
        }
        // "/sites/mySite/home/page-0" and the next paths are longer than the header "Node path"
        assertThat(data.getColumnWidth(6), is(("/sites/mySite/home/page-99".length() + 2) * 256));
    }

    @Test
    public void buildsThePivotTableOnTheWholeDataSheet() {
        final List<XSSFPivotTable> pivotTables = workbook.getSheet("Analysis").getPivotTables();
        assertThat(pivotTables.size(), is(1));
        final XSSFPivotTable pivotTable = pivotTables.get(0);
        // The fields of the pivot table are read by the name of their column in the Data sheet
        final Row header = workbook.getSheet("Data").getRow(0);
        assertThat(pivotTable.getRowLabelColumns().stream().map(c -> header.getCell(c).getStringCellValue()).collect(Collectors.toList()),
                is(Arrays.asList("Check ID", "Error message", "Workspace", "Site")));
        // The items of a label do not grow with the number of rows
        for (int column : pivotTable.getRowLabelColumns()) {
            assertThat(pivotTable.getCTPivotTableDefinition().getPivotFields().getPivotFieldArray(column).getItems().getCount(), is(2L));
        }
        final int countColumn = (int) pivotTable.getCTPivotTableDefinition().getDataFields().getDataFieldArray(0).getFld();
        assertThat(header.getCell(countColumn).getStringCellValue(), is("Error type"));
        // A pivot table read from a file is not linked to its cache definition, which is one of its relations
        final CTPivotCacheDefinition cacheDefinition = pivotTable.getRelations().stream()
                .filter(XSSFPivotCacheDefinition.class::isInstance)
                .map(part -> ((XSSFPivotCacheDefinition) part).getCTPivotCacheDefinition())
                .findFirst()
                .orElseThrow(() -> new AssertionError("No cache definition for the pivot table"));
        assertThat(cacheDefinition.getRefreshOnLoad(), is(true));
        assertThat(cacheDefinition.getCacheSource().getWorksheetSource().getRef(), is("A1:N" + (NB_ERRORS + 1)));
    }

    private static void assertRow(Row row, ContentIntegrityError error) {
        final List<String> expected = Report.toTextElementsList(error);
        for (int i = 0; i < expected.size(); i++) {
            // A null value is written as a blank cell
            assertThat(row.getCell(i).getStringCellValue(), is(StringUtils.defaultString(expected.get(i))));
        }
    }
}
