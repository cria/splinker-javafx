package br.org.cria.splinkerapp.controllers;

import br.org.cria.splinkerapp.components.SchemaResultView;
import br.org.cria.splinkerapp.i18n.I18n;
import br.org.cria.splinkerapp.i18n.LocalizedViews;
import br.org.cria.splinkerapp.managers.FileSourceManager;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class DataValidationController {
    @FXML private Label status;
    @FXML private Label detail;
    @FXML private ProgressBar progress;
    @FXML private SchemaResultView result;
    private Node retry;
    private Task<Report> task;

    private record Report(Map<String, List<String>> tables, Set<String> missing) {}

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
            protected Report call() throws Exception {
                var ds = DataSetService.getDataSet(token);
                if (ds == null) throw new IllegalStateException(I18n.text("validation.noCollection"));
                if (!ds.isFile() && !ds.isAccessDb()) return null;

                var expected = new LinkedHashSet<>(DataSetService.getDataSourceTableNamesFromApi(token));
                if (expected.isEmpty()) throw new IllegalArgumentException(I18n.text("validation.noTables"));
                var schema = new FileSourceManager(ds).inspectSchema(expected);
                for (String name : schema.keySet()) expected.removeIf(name::equalsIgnoreCase);
                return new Report(schema, expected);
            }
        };
        task.setOnSucceeded(event -> {
            progress.setVisible(false);
            var report = task.getValue();
            if (report == null) {
                status.setText(I18n.text("validation.direct"));
                return;
            }
            status.setText(I18n.text("validation.summary").formatted(report.tables().size(),
                    report.tables().size() + report.missing().size()));
            detail.setText(I18n.text("validation.result"));
            detail.setVisible(true);
            result.showSchema(report.tables(), report.missing());
            result.setVisible(true);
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
}
