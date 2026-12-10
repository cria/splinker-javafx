package br.org.cria.splinkerapp.parsers;

import java.io.File;
import java.io.FileInputStream;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import br.org.cria.splinkerapp.utils.StringStandards;
import io.sentry.Sentry;

public class XLSFileParser extends FileParser {
    @Override
    public void close() throws Exception {
        workbook.close();
    }

    String fileSourcePath;
    Workbook workbook;

    private final List<String> tableNames;

    public XLSFileParser(String fileSourcePath) throws Exception {
        this.fileSourcePath = fileSourcePath;
        var excelFile = new File(fileSourcePath);
        try (var stream = new FileInputStream(excelFile)) {
            workbook = new HSSFWorkbook(stream);
            var names = new ArrayList<String>();
            workbook.forEach(sheet -> names.add(StringStandards.normalizeString(sheet.getSheetName())));
            tableNames = SourceNames.unique(names);
        }
    }

    @Override
    protected String buildCreateTableCommand(Set<String> tabelas, TablePreparation prepare) throws Exception {
        int numberOfTabs = workbook.getNumberOfSheets();
        var builder = new StringBuilder();
        for (int i = 0; i < numberOfTabs; i++) {
            var sheet = workbook.getSheetAt(i);
            Row headerRow = sheet.getRow(0);
            var tableName = tableNames.get(i);
            if (tabelas != null && !tabelas.contains(tableName.toLowerCase())) continue;
            prepare.table(tableName);

            builder.append("CREATE TABLE IF NOT EXISTS %s (".formatted(tableName));

            for (var column : columns(headerRow)) {
                builder.append(column.sqlName()).append(" VARCHAR(1),");
            }
            builder.append(");");
        }
        var command = builder.toString().replace(",);", ");");
        return command;
    }

    private List<SourceNames.Column> columns(Row header) {
        return SourceNames.columns(getRowAsStringList(header, header.getLastCellNum()));
    }

    @Override
    protected List<String> getRowAsStringList(Object row, int numberOfColumns) {
        var fullRow = (Row) row;
        var list = new ArrayList<String>();
        var formatter = new DataFormatter();

        for (int colNum = 0; colNum < numberOfColumns; colNum++) {
            Cell cell = fullRow.getCell(colNum, Row.MissingCellPolicy.CREATE_NULL_AS_BLANK);
            var cellValue = formatter.formatCellValue(cell);
            list.add(cellValue);
        }

        return list;

    }

    @Override
    public void insertDataIntoTable(Set<String> tabelas) throws Exception {
        try (Connection conn = getConnection()) {
            conn.setAutoCommit(false);

            var workbookIterator = workbook.sheetIterator();
            var names = tableNames.iterator();
            var formatter = new DataFormatter();
            var evaluator = workbook.getCreationHelper().createFormulaEvaluator();

            try {
                while (workbookIterator.hasNext()) {
                    var sheet = workbookIterator.next();
                    totalRowCount = sheet.getLastRowNum();
                    var sheetIterator = sheet.iterator();
                    var tableName = names.next();

                    if (tabelas != null && !tabelas.contains(tableName.toLowerCase())) continue;

                    var headerRow = sheetIterator.next();

                    var columns = columns(headerRow);
                    totalColumnCount = columns.size();
                    var valuesStr = "?,".repeat(totalColumnCount);
                    var columnNames = String.join(",", columns.stream().map(SourceNames.Column::sqlName).toList());
                    var command = insertIntoCommand.formatted(tableName, columnNames, valuesStr)
                            .replace(",)", ")");
                    try (var statement = conn.prepareStatement(command)) {
                        while (sheetIterator.hasNext()) {
                            var row = sheetIterator.next();
                            if (row != null) {
                                for (int i = 0; i < columns.size(); i++) {
                                    Cell cell = null;
                                    try {
                                        cell = row.getCell(columns.get(i).index());
                                    } catch (Exception ex) {
                                        // ignora célula ausente
                                    }

                                    String value;
                                    if (cell == null) {
                                        value = "";
                                    } else {
                                        String formatted = formatter.formatCellValue(cell, evaluator);
                                        value = getCellValue(formatted);
                                    }

                                    statement.setString(i + 1, value);
                                }
                                statement.addBatch();
                            }

                            currentRow++;
                            if (currentRow % 10_000 == 0) {
                                statement.executeBatch();
                                conn.commit();
                                statement.clearBatch();
                            }
                            readRowEventBus.post(currentRow);
                        }

                        statement.executeBatch();
                        conn.commit();
                        statement.clearBatch();
                    }
                }
                totalRowCount = currentRow;
            } catch (Exception e) {
                conn.rollback();
                Sentry.captureException(e);
                e.printStackTrace();
                throw new RuntimeException(e);
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }


}
