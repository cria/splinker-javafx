package br.org.cria.splinkerapp.components;

import br.org.cria.splinkerapp.i18n.I18n;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.css.PseudoClass;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Displays SQL table names and their import columns in source order. */
public final class SchemaResultView extends TreeTableView<SchemaResultView.Entry> {
    private enum Kind { TABLE, MISSING_TABLE, COLUMN }
    record Entry(String name, String detail, Kind kind) {}
    private static final PseudoClass TABLE = PseudoClass.getPseudoClass("schema-table");
    private static final PseudoClass COLUMN = PseudoClass.getPseudoClass("schema-column");
    private static final PseudoClass MISSING = PseudoClass.getPseudoClass("missing");

    public SchemaResultView() {
        var name = new TreeTableColumn<Entry, String>(I18n.text("validation.name"));
        name.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().getValue().name()));
        name.setPrefWidth(365);
        var detail = new TreeTableColumn<Entry, String>(I18n.text("validation.detail"));
        detail.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().getValue().detail()));
        detail.setPrefWidth(185);
        name.setSortable(false);
        detail.setSortable(false);
        getColumns().setAll(List.of(name, detail));
        setColumnResizePolicy(TreeTableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        setShowRoot(false);
        setAccessibleText(I18n.text("validation.name"));
        setRowFactory(view -> new TreeTableRow<>() {
            @Override
            protected void updateItem(Entry item, boolean empty) {
                super.updateItem(item, empty);
                var kind = empty || item == null ? null : item.kind();
                pseudoClassStateChanged(TABLE, kind == Kind.TABLE || kind == Kind.MISSING_TABLE);
                pseudoClassStateChanged(COLUMN, kind == Kind.COLUMN);
                pseudoClassStateChanged(MISSING, kind == Kind.MISSING_TABLE);
            }
        });

        var copy = new MenuItem(I18n.text("validation.copy"));
        copy.disableProperty().bind(getSelectionModel().selectedItemProperty().isNull());
        copy.setOnAction(event -> copyName());
        setContextMenu(new ContextMenu(copy));
        setOnKeyPressed(event -> {
            if (event.isShortcutDown() && event.getCode() == KeyCode.C) {
                copyName();
                event.consume();
            }
        });
    }

    public void showSchema(Map<String, List<String>> tables, Collection<String> missing) {
        var root = new TreeItem<Entry>();
        for (String name : missing) {
            root.getChildren().add(new TreeItem<>(new Entry(name, I18n.text("validation.absent"), Kind.MISSING_TABLE)));
        }
        boolean first = true;
        for (var table : tables.entrySet()) {
            var columns = table.getValue();
            var item = new TreeItem<>(new Entry(table.getKey(),
                    I18n.text("validation.columnCount").formatted(columns.size()), Kind.TABLE));
            for (String column : columns) {
                item.getChildren().add(new TreeItem<>(new Entry(column, "", Kind.COLUMN)));
            }
            item.setExpanded(first);
            first = false;
            root.getChildren().add(item);
        }
        root.setExpanded(true);
        setRoot(root);
    }

    private void copyName() {
        var selected = getSelectionModel().getSelectedItem();
        if (selected == null) return;
        var content = new ClipboardContent();
        content.putString(selected.getValue().name());
        Clipboard.getSystemClipboard().setContent(content);
    }
}
