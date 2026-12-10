package br.org.cria.splinkerapp.parsers;

import br.org.cria.splinkerapp.utils.SQLKeywordChecker;
import br.org.cria.splinkerapp.utils.StringStandards;
import com.healthmarketscience.jackcess.Database;
import com.healthmarketscience.jackcess.DatabaseBuilder;
import com.healthmarketscience.jackcess.Table;
import com.healthmarketscience.jackcess.query.Query;
import com.microsoft.sqlserver.jdbc.StringUtils;
import io.sentry.Sentry;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class AccessFileParser extends FileParser {
    @Override
    public void close() throws Exception {
        try {
            db.close();
        } finally {
            closeAccessResources();
        }
    }

    Database db;
    Set<String> tableNames;
    private final java.util.Map<String, String> resolvedNames = new java.util.LinkedHashMap<>();
    String filePath;
    String password;
    Statement stmt;
    Connection accessConnection;

    public AccessFileParser(String filePath, String password) throws Exception {
        super();
        this.filePath = filePath;
        this.password = password;
        var hasPassword = !StringUtils.isEmpty(password);
        if (hasPassword) {
            System.setProperty("jackcess.password", password);
        }
        db = DatabaseBuilder.open(new File(filePath));
        tableNames = db.getTableNames();
        List<Query> queries = db.getQueries();
        for (Query query : queries) {
            if (!query.getName().contains("sq")) {
                tableNames.add(query.getName());
            }
        }

        var names = SourceNames.unique(tableNames.stream().map(StringStandards::normalizeString).toList()).iterator();
        tableNames.forEach(name -> resolvedNames.put(name, names.next()));

        String url = "jdbc:ucanaccess://" + filePath;
        hasPassword = !StringUtils.isEmpty(this.password);
        if (hasPassword) {
            url = url + ";password=" + this.password;
        }
        accessConnection = DriverManager.getConnection(url);
        stmt = accessConnection.createStatement();
    }

    @Override
    public void insertDataIntoTable(Set<String> tabelas) throws Exception {
        try (var conn = getConnection()) {
            conn.setAutoCommit(false);
            List<String> columns;
            String valuesStr;
            try {
                for (var name : tableNames) {
                    try {
                        var finalTableName = resolvedNames.get(name);
                        if (SQLKeywordChecker.isReservedSQLKeyword(finalTableName)) continue;
                        if (tabelas != null && !tabelas.contains(finalTableName.toLowerCase())) continue;
                        var table = db.getTable(name);
                        if (table == null) {
                            columns = SourceNames.columns(gerarColunasDasViewsPorNome(name)).stream()
                                    .map(SourceNames.Column::sqlName)
                                    .toList();
                            int numberOfColumns = columns.size();
                            if (numberOfColumns == 0) {
                                continue;
                            }
                            valuesStr = "?,".repeat(numberOfColumns);
                        } else {
                            var headerRow = table.getColumns().stream().filter(e -> !StringUtils.isEmpty(e.getName())).toList();
                            int numberOfColumns = headerRow.size();
                            columns = SourceNames.columns(headerRow.stream().map(e -> e.getName()).toList()).stream()
                                    .map(SourceNames.Column::sqlName)
                                    .toList();
                            valuesStr = "?,".repeat(numberOfColumns);
                        }
                        var columnNames = String.join(",", columns);
                        var command = insertIntoCommand.formatted(finalTableName, columnNames, valuesStr).replace(",)", ")");
                        try (var statement = conn.prepareStatement(command)) {
                            if (table == null) {
                                List<Query> queries = db.getQueries();
                                for (Query query : queries) {
                                    if (query.getName().equals(name)) {
                                        inserirDadosViaQuery(query.toSQLString(), statement, conn);
                                        break;
                                    }
                                }
                            } else {
                                var rows = table.iterator();
                                currentRow = 0;
                                totalRowCount = table.getRowCount();
                                while (rows.hasNext()) {
                                    var row = rows.next();
                                    if (row != null) {
                                        var cells = row.values().iterator();
                                        var cellIndex = 1;
                                        while (cells.hasNext()) {
                                            var cell = cells.next();
                                            var isNullCell = cell == null;
                                            var value = getCellValue(isNullCell ? null : cell.toString());
                                            statement.setString(cellIndex, value);
                                            cellIndex++;
                                        }
                                        statement.addBatch();
                                        if ((currentRow % 10_000 == 0)) {
                                            statement.executeBatch();
                                            conn.commit();
                                            statement.clearBatch();
                                        }
                                        currentRow++;
                                        readRowEventBus.post(currentRow);
                                    }
                                }
                                statement.executeBatch();
                                conn.commit();
                                statement.clearBatch();
                                totalColumnCount = currentRow;
                            }
                        }
                    } catch (FileNotFoundException fnfe) {
                        continue;
                    } catch (Exception e) {
                        Sentry.captureException(e);
                        e.printStackTrace();
                    }
                }
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                db.close();
                closeAccessResources();
                conn.setAutoCommit(true);
            }
        }
    }


    private void inserirDadosViaQuery(String query, PreparedStatement statement, Connection conn) {
        try (ResultSet rs = stmt.executeQuery(query)) {
            ResultSetMetaData metaData = rs.getMetaData();
            int columnCount = metaData.getColumnCount();

            currentRow = 0;
            totalRowCount = columnCount;

            while (rs.next()) {
                var cellIndex = 1;
                for (int i = 1; i <= columnCount; i++) {
                    String columnValue = rs.getString(i);
                    var isNullCell = columnValue == null;
                    var value = getCellValue(isNullCell ? null : columnValue);
                    statement.setString(cellIndex, value);
                    cellIndex++;
                }
                statement.addBatch();
                if ((currentRow % 10_000 == 0)) {
                    statement.executeBatch();
                    conn.commit();
                    statement.clearBatch();
                }
                currentRow++;
                readRowEventBus.post(currentRow);
            }

            statement.executeBatch();
            conn.commit();
            statement.clearBatch();
            totalColumnCount = currentRow;
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }


    @Override
    protected List<String> getRowAsStringList(Object row, int numberOfColumns) {
        var values = (List<String>) row;
        return values;
    }

    @Override
    protected String buildCreateTableCommand(Set<String> tabelas, TablePreparation prepare) throws Exception {
        var builder = new StringBuilder();
        for (var name : tableNames) {
            List<String> columns = new ArrayList<>();
            try {
                var finalTableName = resolvedNames.get(name);
                if (SQLKeywordChecker.isReservedSQLKeyword(finalTableName)) continue;
                if (tabelas != null && !tabelas.contains(finalTableName.toLowerCase())) continue;

                Table table = db.getTable(name);
                if (table == null) {
                    List<Query> queries = db.getQueries();
                    for (Query query : queries) {
                        if (query.getName().equals(name)) {
                            List<String> colunasDasViews = gerarColunasDasViews(query.toSQLString());
                            if (colunasDasViews != null) columns.addAll(colunasDasViews);
                            break;
                        }
                    }
                } else {
                    var columnTable = table.getColumns();
                    for (var c : columnTable) {
                        columns.add(c.getName());
                    }
                }
                prepare.table(finalTableName);

                if (columns.isEmpty()) continue;
                builder.append("CREATE TABLE IF NOT EXISTS %s (".formatted(finalTableName));
                for (var column : SourceNames.columns(columns)) {
                    builder.append(column.sqlName()).append(" VARCHAR(1),");
                }
                builder.append(");");
            } catch (FileNotFoundException fnfe) {
                continue;
            } catch (Exception e) {
                Sentry.captureException(e);
                e.printStackTrace();
            }
        }
        var command = builder.toString().replace(",);", ");");
        return command;
    }


    public List<String> gerarColunasDasViews(String query) {
        try (ResultSet rs = stmt.executeQuery(query)) {
            ResultSetMetaData metaData = rs.getMetaData();
            int columnCount = metaData.getColumnCount();

            List<String> colunas = new ArrayList<>();
            for (int i = 1; i <= columnCount; i++) {
                String columnAlias = metaData.getColumnLabel(i);
                colunas.add(columnAlias);
            }
            return colunas;
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return List.of();
    }

    private List<String> gerarColunasDasViewsPorNome(String queryName) throws IOException {
        for (Query query : db.getQueries()) {
            if (query.getName().equals(queryName)) {
                return gerarColunasDasViews(query.toSQLString());
            }
        }
        return List.of();
    }

    private void closeAccessResources() {
        try {
            if (stmt != null) {
                stmt.close();
            }
        } catch (Exception ignored) {
        }

        try {
            if (accessConnection != null) {
                accessConnection.close();
            }
        } catch (Exception ignored) {
        }
    }

}
