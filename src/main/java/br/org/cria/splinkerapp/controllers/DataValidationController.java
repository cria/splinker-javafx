package br.org.cria.splinkerapp.controllers;

import br.org.cria.splinkerapp.components.SchemaResultView;
import br.org.cria.splinkerapp.i18n.I18n;
import br.org.cria.splinkerapp.i18n.LocalizedViews;
import br.org.cria.splinkerapp.managers.FileSourceManager;
import br.org.cria.splinkerapp.parsers.SourceNames;
import br.org.cria.splinkerapp.services.implementations.DataSetService;
import br.org.cria.splinkerapp.utils.AppTheme;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Window;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class DataValidationController {
    @FXML private Label status;
    @FXML private Label detail;
    @FXML private ProgressBar progress;
    @FXML private SchemaResultView result;
    private Node retry;
    private Task<Map<String, List<String>>> task;

    static void show(Window owner, String token) throws IOException {
        var loader = LocalizedViews.loader(DataValidationController.class.getResource(
                "/br/org/cria/splinkerapp/data-validation.fxml"));
        VBox content = LocalizedViews.load(loader);
        DataValidationController controller = loader.getController();
        var dialog = AppTheme.apply(new Dialog<Void>());
        dialog.initOwner(owner);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle(I18n.text("validation.title"));
        dialog.setResizable(true);
        var pane = dialog.getDialogPane();
        pane.setContent(content);
        var retryType = new ButtonType(I18n.text("validation.retry"), ButtonBar.ButtonData.LEFT);
        var closeType = new ButtonType(I18n.text("button.close"), ButtonBar.ButtonData.CANCEL_CLOSE);
        pane.getButtonTypes().setAll(retryType, closeType);
        controller.retry = pane.lookupButton(retryType);
        controller.retry.managedProperty().bind(controller.retry.visibleProperty());
        controller.retry.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            controller.validate(token);
        });
        dialog.setOnShown(event -> controller.validate(token));
        dialog.setOnHidden(event -> {
            if (controller.task != null) controller.task.cancel();
            LocalizedViews.dispose(content);
        });
        dialog.showAndWait();
    }

    @FXML
    private void initialize() {
        progress.managedProperty().bind(progress.visibleProperty());
        result.managedProperty().bind(result.visibleProperty());
        detail.managedProperty().bind(detail.visibleProperty());
    }

    private void validate(String token) {
        result.setRoot(null);
        result.setVisible(false);
        detail.setVisible(false);
        retry.setVisible(false);
        progress.setVisible(true);
        status.setText(I18n.text("validation.loading"));

        task = new Task<>() {
            @Override
            protected Map<String, List<String>> call() throws Exception {
                var ds = DataSetService.getDataSet(token);
                if (ds == null) throw new IllegalStateException(I18n.text("validation.noCollection"));
                if (ds.isFile() || ds.isAccessDb()) return new FileSourceManager(ds).inspectSchema(null);
                try (var connection = ds.getDataSetConnection()) {
                    return inspectDatabase(connection);
                }
            }
        };
        task.setOnSucceeded(event -> {
            progress.setVisible(false);
            var tables = task.getValue();
            status.setText(tables.isEmpty() ? I18n.text("validation.noTables")
                    : I18n.text("validation.summary").formatted(tables.size()));
            result.showSchema(tables, Set.of());
            result.setVisible(!tables.isEmpty());
            retry.setVisible(true);
        });
        task.setOnFailed(event -> {
            progress.setVisible(false);
            status.setText(I18n.text("validation.error"));
            Throwable error = task.getException();
            detail.setText(error.getLocalizedMessage() == null ? error.toString() : error.getLocalizedMessage());
            detail.setVisible(true);
            retry.setVisible(true);
        });
        var thread = new Thread(task, "splinker-data-validation");
        thread.setDaemon(true);
        thread.start();
    }

    static Map<String, List<String>> inspectDatabase(java.sql.Connection connection) throws java.sql.SQLException {
        var metadata = connection.getMetaData();
        String catalog = connection.getCatalog();
        record Table(String catalog, String schema, String name) {}
        var tables = new LinkedHashMap<Table, List<String>>();
        try (var rows = metadata.getTables(catalog, null, "%", new String[]{"TABLE"})) {
            while (rows.next()) {
                String name = rows.getString("TABLE_NAME");
                String schema = rows.getString("TABLE_SCHEM");
                tables.put(new Table(rows.getString("TABLE_CAT"), schema, name), new ArrayList<>());
            }
        }
        try (var rows = metadata.getColumns(catalog, null, "%", "%")) {
            while (rows.next()) {
                var columns = tables.get(new Table(rows.getString("TABLE_CAT"), rows.getString("TABLE_SCHEM"),
                        rows.getString("TABLE_NAME")));
                if (columns != null) columns.add(rows.getString("COLUMN_NAME"));
            }
        }
        var labels = SourceNames.unique(tables.keySet().stream()
                .map(table -> qualifiedName(table.schema(), table.name())).toList()).iterator();
        var result = new LinkedHashMap<String, List<String>>();
        tables.values().forEach(columns -> result.put(labels.next(), SourceNames.unique(columns)));
        return result;
    }

    private static String qualifiedName(String schema, String name) {
        return schema == null || schema.isEmpty() ? name : schema + "." + name;
    }
}
