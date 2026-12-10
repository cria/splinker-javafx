package br.org.cria.splinkerapp.parsers;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import com.github.miachm.sods.Range;
import com.github.miachm.sods.Sheet;
import com.github.miachm.sods.SpreadSheet;
import br.org.cria.splinkerapp.utils.StringStandards;

public class OdsFileParser extends FileParser {
    private String filePath;
    private SpreadSheet spreadSheet;

    private final List<String> tableNames;

    public OdsFileParser(String filePath) throws Exception {
        this.filePath = filePath;
        var file = new File(this.filePath);
        //this.spreadSheet = new SpreadSheet(file);
        try (var input = new FileInputStream(file)) {
            this.spreadSheet = new SpreadSheet(input);
            tableNames = SourceNames.unique(spreadSheet.getSheets().stream()
                    .map(sheet -> StringStandards.normalizeString(sheet.getName())).toList());
        }
    }

    @Override
    public void insertDataIntoTable(Set<String> tabelas) throws Exception {
        int numberOfTabs = spreadSheet.getSheets().size();
        var commandBase = "INSERT INTO %s (%s) VALUES (%s);";

        try (var conn = getConnection()) {
            conn.setAutoCommit(false);
            try {
                for (int i = 0; i < numberOfTabs; i++) {
                    var sheet = spreadSheet.getSheet(i);
                    var tableName = tableNames.get(i);
                    if (tabelas != null && !tabelas.contains(tableName.toLowerCase())) continue;
                    var columns = columns(sheet);
                    var valuesStr = makeValueString(columns.size());
                    var columnNames = String.join(",", columns.stream().map(SourceNames.Column::sqlName).toList());
                    var command = commandBase.formatted(tableName, columnNames, valuesStr).replace(",)", ")");
                    try (var statement = conn.prepareStatement(command)) {
                        totalRowCount = sheet.getMaxRows();

                        for (int j = 1; j < totalRowCount; j++) {
                            for (int k = 0; k < columns.size(); k++) {
                                var value = sheet.getRange(j, columns.get(k).index()).getValue();
                                statement.setString(k + 1, getCellValue(value == null ? null : value.toString()));
                            }
                            statement.addBatch();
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
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    @Override
    protected List<String> getRowAsStringList(Object row, int numberOfColumns) {

        final var fullRow = (List<Range>) row;
        var arr = new String[numberOfColumns];

        for (int colNum = 0; colNum < numberOfColumns; colNum++) {
            var column = fullRow.get(colNum);
            var value = column.getValue();
            arr[colNum] = value == null ? "" : value.toString();
        }

        return Arrays.asList(arr);

    }

    private List<SourceNames.Column> columns(Sheet sheet) {
        var headers = new ArrayList<String>();
        for (int i = 0; i < sheet.getMaxColumns(); i++) {
            var value = sheet.getRange(0, i).getValue();
            headers.add(value == null ? null : value.toString());
        }
        return SourceNames.columns(headers);
    }

    @Override
    protected String buildCreateTableCommand(Set<String> tabelas, TablePreparation prepare) throws Exception {
        var builder = new StringBuilder();
        var names = tableNames.iterator();
        for (Sheet sheet : spreadSheet.getSheets()) {
            var tableName = names.next();
            if (tabelas != null && !tabelas.contains(tableName.toLowerCase())) continue;
            prepare.table(tableName);

            builder.append("CREATE TABLE IF NOT EXISTS %s (".formatted(tableName));

            for (var column : columns(sheet)) {
                builder.append(column.sqlName()).append(" VARCHAR(1),");
            }
            builder.append(");");
        }
        var command = builder.toString().replace(",);", ");");
        return command;
    }
}
