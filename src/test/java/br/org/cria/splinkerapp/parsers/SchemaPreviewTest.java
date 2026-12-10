package br.org.cria.splinkerapp.parsers;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

public class SchemaPreviewTest extends ParserBaseTest {
    @Test
    public void previewsSelectedSheetsWithoutReplacingLocalTablesAndReadsChanges() throws Exception {
        try (var conn = DriverManager.getConnection(url); var stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE ocorrencias (saved TEXT)");
            stmt.execute("INSERT INTO ocorrencias VALUES ('preserved')");
        }
        Path source = temp.getRoot().toPath().resolve("source.xlsx");
        var selected = Set.of("ocorrencias", "locais", "missing");
        for (String heading : List.of("Municipio", "Estado")) {
            try (var workbook = new XSSFWorkbook(); var out = Files.newOutputStream(source)) {
                var occurrences = workbook.createSheet("Ocorrencias");
                var header = occurrences.createRow(0);
                header.createCell(0).setCellValue("Numero Catalogo");
                header.createCell(2).setCellValue(heading);
                occurrences.createRow(1).createCell(0).setCellValue("source record");
                workbook.createSheet("Locais").createRow(0).createCell(0).setCellValue("ID");
                workbook.createSheet("Ignored").createRow(0).createCell(0).setCellValue("other");
                workbook.write(out);
            }
            try (var parser = new XLSXFileParser(source.toString())) {
                assertEquals(Map.of("ocorrencias", List.of("numero_catalogo", heading.toLowerCase()),
                                "locais", List.of("id")), parser.inspectSchema(selected));
                assertEquals(0, parser.getCurrentRow());
            }
            assertEquals(List.of(List.of("preserved")), rows("ocorrencias"));
            try (var conn = DriverManager.getConnection(url); var stmt = conn.createStatement();
                 var tables = stmt.executeQuery("SELECT name FROM sqlite_master WHERE type = 'table'")) {
                assertTrue(tables.next());
                assertEquals("ocorrencias", tables.getString(1));
                assertFalse(tables.next());
            }
        }
    }
}
