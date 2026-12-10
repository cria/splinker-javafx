package br.org.cria.splinkerapp.controllers;

import br.org.cria.splinkerapp.i18n.I18n;
import br.org.cria.splinkerapp.utils.AppTheme;
import br.org.cria.splinkerapp.i18n.Language;
import br.org.cria.splinkerapp.i18n.LocalizedViews;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import java.net.URL;
import java.nio.file.NoSuchFileException;
import java.util.ResourceBundle;

import br.org.cria.splinkerapp.ApplicationLog;
import br.org.cria.splinkerapp.Router;
import br.org.cria.splinkerapp.models.DataSet;
import br.org.cria.splinkerapp.repositories.TokenRepository;
import br.org.cria.splinkerapp.services.implementations.DataSetService;
import br.org.cria.splinkerapp.utils.ModalAlertUtil;
import com.google.common.eventbus.EventBus;
import io.sentry.Sentry;
import io.sentry.SentryLevel;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Alert.AlertType;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.stage.Stage;
import org.apache.commons.lang3.exception.ExceptionUtils;

public abstract class AbstractController implements Initializable {

    protected EventBus bus;
    protected String token;
    protected FXMLLoader loader;
    protected Stage modalStage = new Stage();
    @FXML
    Pane pane;
    @FXML
    private MenuButton languageSelector;
    Alert dialog = AppTheme.apply(new Alert(AlertType.INFORMATION));
    String basePath = "/br/org/cria/splinkerapp/%s.fxml";

    @Override
    public void initialize(URL location, ResourceBundle resources) {

        if (languageSelector != null) {
            languageSelector.setText(I18n.getLanguage().code().toUpperCase(java.util.Locale.ROOT));
            languageSelector.setAccessibleText(I18n.text("language") + ": " + I18n.getLanguage());
            languageSelector.setTooltip(new Tooltip(I18n.text("language") + ": " + I18n.getLanguage()));
            for (Language selected : Language.values()) {
                MenuItem item = new MenuItem(selected.toString());
                item.setStyle("-fx-font-size: 11px; -fx-padding: 3 8;");
                item.setOnAction(event -> {
                if (selected == I18n.getLanguage()) return;
                Language previous = I18n.getLanguage();
                try {
                    I18n.setLanguage(selected);
                    Router.navigateTo(getStage(), this instanceof HomeController ? "home" : "first-config-dialog");
                } catch (Exception e) {
                    I18n.setLanguage(previous);
                    handleErrors(e);
                }
                });
                languageSelector.getItems().add(item);
            }
        }
    }

    protected abstract void setScreensize();

    void navigateTo(String routeName) {
        try {
            Router.navigateTo(getStage(), routeName);
        } catch (Exception e) {
            handleErrors(e);
        }
    }

    void navigateTo(Stage stage, String routeName) {
        try {
            Router.navigateTo(stage, routeName);
        } catch (Exception e) {
            handleErrors(e);
        }
    }

    protected void showAlert(AlertType type, String title, String message) {
        if (type != null) {
            dialog = AppTheme.apply(new Alert(type));
        }

        dialog.setTitle(title);
        dialog.setHeaderText(null);
        dialog.setContentText(message);
        dialog.show();
    }

    protected Stage getStage() {
        try {
            var scene = pane.getScene();
            var stage = (Stage) scene.getWindow();
            return stage;
        } catch (Exception ex) {
            Sentry.captureException(ex);
            ex.printStackTrace();
            return null;
        }
    }

    @FXML
    void showDataSourceConfiguration(String token) {
        try {
            var ds = DataSetService.getDataSet(token);
            var pageName = "collection-database";

            if (ds.isAccessDb()) {
                pageName = "access-db-modal";
            }

            if (ds.isFile() || ds.isSQLiteDb()) {
                pageName = "file-selection";
            }

            loadPage(pageName);
            paintItBlue("dataLabel");
        } catch (Exception e) {
            handleErrors(e);
        }
    }

    protected void loadPage(String pageName) {
        try {
            var template = basePath.formatted(pageName);
            loader = LocalizedViews.loader(getClass().getResource(template));
            Node childNode = LocalizedViews.load(loader);

            var children = pane.getChildren();
            children.forEach(LocalizedViews::dispose);
            children.clear();
            children.add(childNode);
        } catch (Exception e) {
            handleErrors(e);
        }
    }

    void paintItBlue(String lblName) {
        var selected = javafx.css.PseudoClass.getPseudoClass("selected");
        pane.getScene().getRoot().lookupAll(".settings-tab").forEach(tab ->
                tab.pseudoClassStateChanged(selected, lblName.equals(tab.getId())));
    }
    protected void showErrorModal(String errorMessage, String detalhe) {
        ModalAlertUtil.show(errorMessage, detalhe);
    }

    protected void showErrorModal(String errorMessage) {
        ModalAlertUtil.show(errorMessage, null);
    }

    protected record ErrorFeedback(String message, String detail, String reportMessage) {}

    protected interface CollectionLookup<E extends Exception> {
        DataSet get() throws E;
    }

    protected static <E extends Exception> ErrorFeedback describeError(Throwable error, CollectionLookup<E> collection) throws E {
        for (Throwable cause : ExceptionUtils.getThrowableList(error)) {
            String message = cause.getLocalizedMessage();
            if (cause instanceof IllegalArgumentException && message != null && !message.isBlank()) {
                return new ErrorFeedback(message, null, null);
            }
            if (message != null) {
                boolean column = message.contains("no such column:");
                String prefix = column ? "no such column:" : "no such table:";
                int start = message.indexOf(prefix);
                if (start >= 0) {
                    String name = message.substring(start + prefix.length()).strip();
                    if (name.endsWith(")")) name = name.substring(0, name.length() - 1);
                    DataSet dataSet = collection.get();
                    if (dataSet == null) continue;
                    boolean file = dataSet.isFile();
                    String object = column ? "error.column" : (file ? "error.sheet" : "error.table");
                    String description = dataSet.getDataSetName() + " (" + dataSet.getDataSetAcronym()
                            + I18n.text(object) + name + I18n.text(file ? "error.in.spreadsheet" : "error.in.database");
                    return new ErrorFeedback(I18n.text("error.support") + description, message, description);
                }
                if (message.contains("Can't open the specified file input stream from file")
                        && cause.getCause() instanceof NoSuchFileException missing) {
                    return new ErrorFeedback(I18n.text("error.file.open") + missing.getFile()
                            + I18n.text("error.file.location") + I18n.text("error.file.help"), I18n.text("error.file.settings"), null);
                }
                if (message.contains("br.org.cria.splinkerapp.models.DataSet.getDataSetFilePath()") && message.contains("null")) {
                    return new ErrorFeedback(I18n.text("error.file.select"), null, null);
                }
            }
            if (cause instanceof java.net.SocketException || cause instanceof java.net.UnknownHostException) {
                return new ErrorFeedback(I18n.text("error.connection"), null, null);
            }
        }
        return null;
    }

    protected void handleErrors(Throwable ex) {
        try {
            var feedback = describeError(ex, () -> DataSetService.getDataSet(TokenRepository.getCurrentToken()));
            if (feedback != null) {
                if (feedback.detail() == null) showErrorModal(feedback.message());
                else showErrorModal(feedback.message(), feedback.detail());
                if (feedback.reportMessage() != null) Sentry.captureMessage(feedback.reportMessage(), SentryLevel.ERROR);
                return;
            }
        } catch (Exception lookupFailure) {
            // Keep the original failure available when collection metadata cannot be loaded.
        }
        Sentry.captureException(ex);
        String stackTrace = ExceptionUtils.getStackTrace(ex);
        ApplicationLog.error(stackTrace);
        showErrorModal(I18n.text("error.application"), stackTrace);
    }
}
