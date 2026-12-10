package br.org.cria.splinkerapp.controllers;

import org.junit.Test;

import java.sql.DriverManager;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class DataValidationControllerTest {
    @Test
    public void listsSourceTablesAndColumnsWithoutAConfiguredQuery() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:sqlite::memory:");
             var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE records (id INTEGER, locality TEXT)");
            statement.execute("CREATE TABLE places (name TEXT)");
            statement.execute("CREATE VIEW names AS SELECT name FROM places");
            assertEquals(Map.of("records", List.of("id", "locality"), "places", List.of("name")),
                    DataValidationController.inspectDatabase(connection));
        }
    }
}
