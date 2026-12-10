package br.org.cria.splinkerapp.parsers;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import com.google.common.eventbus.EventBus;
import br.org.cria.splinkerapp.enums.EventTypes;
import br.org.cria.splinkerapp.managers.EventBusManager;
import br.org.cria.splinkerapp.managers.LocalDbManager;
import br.org.cria.splinkerapp.utils.DbConnectionUtil;
import br.org.cria.splinkerapp.utils.StringStandards;

public abstract class FileParser implements AutoCloseable {
    @Override
    public void close() throws Exception {
        // Most parsers hold no open source after reading the header.
    }

    protected EventBus readRowEventBus;
    protected int totalRowCount = 0;
    ;
    protected int currentRow = 0;
    protected int totalColumnCount = 0;
    protected final String CONNECTION_STRING = System.getProperty("splinker.dbname", LocalDbManager.getLocalDbConnectionString());

    protected FileParser() throws Exception {
        readRowEventBus = EventBusManager.getEvent(EventTypes.READ_ROW.name());
    }

    public int getTotalRowCount() {
        return totalRowCount;
    }

    public int getCurrentRow() {
        return currentRow;
    }

    protected void dropTable(String tableName) throws Exception {
        if (tableName == null) {
            tableName = getTableName();
        }
        try (var conn = getConnection();
             var statement = conn.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS %s;".formatted(tableName));
        }
    }

    @SuppressWarnings("null")
    public static String getCellValue(String cell) {
        var isNull = cell == null;
        var hasNullValue = isNull || cell.equalsIgnoreCase("null");
        var value = hasNullValue ? "" :
                cell.replace("\r", " ")
                        .replace("\t", " ")
                        .replace("\n", " ")
                        .replaceAll("\\R", " ")
                        .replace("\\n", " ")
                        .replace("\\r", " ")
                        .trim();
        return value;
    }

    protected static String createTableCommand = "CREATE TABLE IF NOT EXISTS %s (%s)";
    protected static String insertIntoCommand = "INSERT INTO %s (%s) VALUES (%s);";

    protected Connection getConnection() throws SQLException {
        return DbConnectionUtil.getConnection(CONNECTION_STRING);
    }

    protected String getTableName() {
        return "spLinker";
    }

    public abstract void insertDataIntoTable(Set<String> tabelas) throws Exception;

    protected abstract List<String> getRowAsStringList(Object row, int numberOfColumns);

    @FunctionalInterface
    protected interface TablePreparation {
        void table(String name) throws Exception;
    }

    protected abstract String buildCreateTableCommand(Set<String> tables, TablePreparation prepare) throws Exception;

    protected String buildCreateTableCommand(Set<String> tables) throws Exception {
        return buildCreateTableCommand(tables, this::dropTable);
    }

    public Map<String, List<String>> inspectSchema(Set<String> tables) throws Exception {
        // The preview starts with an empty private database, so no existing tables need dropping.
        String ddl = buildCreateTableCommand(tables, name -> {});
        Map<String, List<String>> schema = new LinkedHashMap<>();
        if (ddl == null || ddl.isBlank()) return schema;
        try (var conn = DriverManager.getConnection("jdbc:sqlite::memory:");
             var statement = conn.createStatement()) {
            statement.executeUpdate(ddl);
            try (var rows = statement.executeQuery("""
                    SELECT m.name, c.name FROM sqlite_master m, pragma_table_info(m.name) c
                    WHERE m.type = 'table' ORDER BY m.name, c.cid
                    """)) {
                while (rows.next()) {
                    schema.computeIfAbsent(rows.getString(1), key -> new ArrayList<>()).add(rows.getString(2));
                }
            }
        }
        return schema;
    }

    protected String makeValueString(int numberOfColumns) {
        return "?,".repeat(numberOfColumns);
    }

    protected String makeColumnName(String originalField) {
        var chars = Arrays.asList("", " ", "\t", "\n");
        var isEmptyString = chars.contains(originalField);
        var column = isEmptyString ?
                null : "`%s`".formatted(StringStandards.normalizeString(originalField));
        return column;
    }

    public void createTableBasedOnSheet(Set<String> tabelas) throws Exception {
        var command = buildCreateTableCommand(tabelas);
        if (command == null || command.isBlank()) {
            return;
        }
        try (var conn = getConnection();
             var statement = conn.createStatement()) {
            statement.executeUpdate(command);
        }
    }
}
