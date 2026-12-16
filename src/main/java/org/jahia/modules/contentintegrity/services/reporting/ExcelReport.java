package org.jahia.modules.contentintegrity.services.reporting;

import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.DataConsolidateFunction;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.AreaReference;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFPivotTable;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.List;

public class ExcelReport extends Report {

    private static final Logger logger = LoggerFactory.getLogger(ExcelReport.class);

    private static final String MAIN_SHEET_NAME = "Data";
    private static final String ANALYSIS_SHEET_NAME = "Analysis";
    // Number of rows SXSSF keeps in memory before it flushes them to its temporary file
    private static final int ROW_ACCESS_WINDOW_SIZE = 100;
    // The column widths are computed on the header and on this number of rows
    private static final int NB_ROWS_FOR_COLUMN_WIDTHS = 100;
    // In characters
    private static final int MIN_COLUMN_WIDTH = 8;
    private static final int MAX_COLUMN_WIDTH = 80;
    // Excel counts the width of a column in 1/256 of a character
    private static final int CHARACTER_WIDTH_UNITS = 256;
    // The pivot table names its columns: an index shifts when a column is inserted
    private static final List<String> PIVOT_ROW_COLUMNS = Arrays.asList("Check ID", "Error message", "Workspace", "Site");
    private static final String PIVOT_COUNT_COLUMN = "Error type";

    @Override
    public String getFileExtension() {
        return "xlsx";
    }

    @Override
    public String getFileContentType() {
        return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    }

    @Override
    public int getMaxNumberOfLines() {
        return SpreadsheetVersion.EXCEL2007.getLastRowIndex() - 1;
    }

    @Override
    public void write(OutputStream stream, List<ContentIntegrityError> errors) throws IOException {
        final int maxRows = SpreadsheetVersion.EXCEL2007.getLastRowIndex();
        if ((errors.size() + 1) > maxRows) {
            logger.error(String.format("The number of errors is too high to be written in an Excel sheet. Max number of rows: %d", maxRows));
            return;
        }

        final List<String> colNames = getColumns();
        final int nbColumns = colNames.size();

        // The header and the pivot table are prepared in a regular workbook, whose rows stay in memory.
        // The pivot table reads its field names from the header, and its area is known in advance.
        final XSSFWorkbook template = new XSSFWorkbook();
        final XSSFSheet templateSheet = template.createSheet(WorkbookUtil.createSafeSheetName(MAIN_SHEET_NAME));
        final Row header = templateSheet.createRow(0);
        for (int i = 0; i < nbColumns; i++) {
            header.createCell(i).setCellValue(colNames.get(i));
        }
        // POI gives each label one item per row of the area: the labels are added on the header and the first row,
        // then the area is extended to all the rows. The cache is refreshed from the Data sheet when the file is opened.
        final XSSFPivotTable pivotTable = template.createSheet(WorkbookUtil.createSafeSheetName(ANALYSIS_SHEET_NAME)).createPivotTable(
                new AreaReference(new CellReference(0, 0), new CellReference(Math.min(errors.size(), 1), nbColumns - 1), SpreadsheetVersion.EXCEL2007),
                new CellReference(1, 1), templateSheet);
        for (String column : PIVOT_ROW_COLUMNS) {
            pivotTable.addRowLabel(colNames.indexOf(column));
        }
        pivotTable.addColumnLabel(DataConsolidateFunction.COUNT, colNames.indexOf(PIVOT_COUNT_COLUMN), "Count");
        pivotTable.getPivotCacheDefinition().getCTPivotCacheDefinition().getCacheSource().getWorksheetSource().setRef(
                new AreaReference(new CellReference(0, 0), new CellReference(errors.size(), nbColumns - 1), SpreadsheetVersion.EXCEL2007).formatAsString());
        template.setSheetOrder(templateSheet.getSheetName(), template.getNumberOfSheets() - 1);

        // The rows of the errors are streamed: only the last ROW_ACCESS_WINDOW_SIZE ones stay in memory
        final SXSSFWorkbook wb = new SXSSFWorkbook(template, ROW_ACCESS_WINDOW_SIZE);
        try {
            final SXSSFSheet sheet = wb.getSheet(templateSheet.getSheetName());
            final int[] columnWidths = new int[nbColumns];
            for (int i = 0; i < nbColumns; i++) {
                columnWidths[i] = colNames.get(i).length();
            }
            int rowNum = 1;
            for (ContentIntegrityError error : errors) {
                final List<String> data = toTextElementsList(error);
                final Row row = sheet.createRow(rowNum);
                for (int i = 0; i < data.size(); i++) {
                    final String value = data.get(i);
                    row.createCell(i).setCellValue(value);
                    if (rowNum <= NB_ROWS_FOR_COLUMN_WIDTHS && value != null && i < nbColumns) {
                        columnWidths[i] = Math.max(columnWidths[i], value.length());
                    }
                }
                rowNum++;
            }
            for (int i = 0; i < nbColumns; i++) {
                final int width = Math.min(Math.max(columnWidths[i] + 2, MIN_COLUMN_WIDTH), MAX_COLUMN_WIDTH);
                sheet.setColumnWidth(i, width * CHARACTER_WIDTH_UNITS);
            }

            wb.write(stream);
        } finally {
            wb.dispose();
            wb.close();
        }
    }
}
