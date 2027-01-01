package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.geometry.Pos;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** The list of printed bills on the left, or of unprinted ones on the right. */
class BillList extends VBox {

    private static final double WIDTH = 200;
    private static final double SMALLEST_WIDTH = 160;

    private final boolean printed;
    private final Consumer<Entry> whenClicked;
    private final TextField search = Ui.upperCase(new TextField());
    private final CheckBox creditOnly = new CheckBox(Texts.tr("ණය (Credit)"));
    private final ListView<Entry> list = new ListView<>();
    private List<Entry> bills = List.of();
    private String selectedKey;

    /** One bill with its lines. */
    static class Entry {
        private final String customer;
        private final String billNo;
        private final List<JsonObject> sales = new ArrayList<>();

        Entry(String customer, String billNo) {
            this.customer = customer;
            this.billNo = billNo;
        }

        String getCustomer() {
            return customer;
        }

        /** The bill number, or null for an unprinted bill. */
        String getBillNo() {
            return billNo;
        }

        List<JsonObject> getSales() {
            return sales;
        }

        /** What the list shows. It is also unique in the list. */
        String getKey() {
            return billNo == null ? customer : customer + "-" + billNo;
        }

        private String newestHeld() {
            return sales.stream().filter(sale -> "N".equals(Json.text(sale, "bill_printed"))).map(sale -> Json.textOrEmpty(sale, "created_at").replace(' ', 'T'))
                .max(Comparator.naturalOrder()).orElse("");
        }
    }

    BillList(boolean printed, Consumer<Entry> whenClicked) {
        this.printed = printed;
        this.whenClicked = whenClicked;
        getStyleClass().add("bill-list");
        getStyleClass().add(printed ? "printed-bills" : "unprinted-bills");
        setMinWidth(SMALLEST_WIDTH);
        setPrefWidth(WIDTH);
        setMaxWidth(WIDTH);
        FlowPane title = new FlowPane(10, 4, Ui.label(Texts.tr(printed ? "මුද්‍රණය කළ" : "මුද්‍රණය නොකළ"), "bill-list-title"));
        title.setAlignment(Pos.CENTER_LEFT);
        if (printed) {
            creditOnly.setOnAction(event -> show());
            creditOnly.setFocusTraversable(false);
            title.getChildren().add(creditOnly);
        }
        search.setPromptText(Texts.tr("සෙවීම") + " " + Texts.tr(printed ? "බිල්පත් අංකය/කේතය..." : "ගනුදෙනු කේතය..."));
        search.textProperty().addListener((property, before, text) -> show());
        VBox head = new VBox(4, title, search);
        head.getStyleClass().add("bill-list-head");
        list.setCellFactory(view -> new BillCell());
        list.setPlaceholder(new Label(Texts.tr("වාර්තා නොමැත.")));
        list.setFocusTraversable(false);
        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(head, list);
    }

    private class BillCell extends ListCell<Entry> {

        BillCell() {
            setOnMouseClicked(event -> {
                if (getItem() != null) {
                    whenClicked.accept(getItem());
                }
            });
        }

        @Override
        protected void updateItem(Entry entry, boolean empty) {
            super.updateItem(entry, empty);
            setText(empty ? null : entry.getKey());
            getStyleClass().remove("chosen-bill");
            if (!empty && entry.getKey().equals(selectedKey)) {
                getStyleClass().add("chosen-bill");
            }
        }
    }

    /** @param selected the key of the bill on the screen, or null */
    void update(Collection<JsonObject> sales, Set<Long> printing, String selected) {
        boolean selectionChanged = !Objects.equals(selected, selectedKey);
        selectedKey = selected;
        bills = printed ? printedBills(sales) : unprintedBills(sales, printing);
        show();
        if (selectionChanged) {
            list.refresh();
        }
    }

    private void show() {
        String text = search.getText().trim();
        List<Entry> matching = bills.stream()
            .filter(bill -> bill.customer.toUpperCase().startsWith(text) || printed && bill.billNo.startsWith(text))
            .filter(bill -> !printed || bill.sales.stream().anyMatch(this::isWantedKind)).collect(Collectors.toList());
        List<String> before = list.getItems().stream().map(Entry::getKey).collect(Collectors.toList());
        list.getItems().setAll(matching);
        if (!before.equals(matching.stream().map(Entry::getKey).collect(Collectors.toList()))) {
            list.refresh();
        }
    }

    /** Ticked: only credit bills; unticked: only the others. */
    private boolean isWantedKind(JsonObject sale) {
        return "Y".equals(Json.text(sale, "bill_printed")) && (creditOnly.isSelected() ? "Y" : "N").equals(Json.text(sale, "credit_transaction"));
    }

    private static List<Entry> printedBills(Collection<JsonObject> sales) {
        Map<String, Entry> bills = new LinkedHashMap<>();
        for (JsonObject sale : sales) {
            String billNo = Json.textOrEmpty(sale, "bill_no");
            if (!billNo.isEmpty()) {
                Entry bill = new Entry(Json.textOrEmpty(sale, "customer_code"), billNo);
                bills.computeIfAbsent(bill.getKey(), key -> bill).sales.add(sale);
            }
        }
        return bills.values().stream().sorted(Comparator.comparingDouble((Entry bill) -> Json.number(bill.billNo)).reversed()).collect(Collectors.toList());
    }

    /** Only held lines (F5) put a customer on the list; the newest bill is first. */
    private static List<Entry> unprintedBills(Collection<JsonObject> sales, Set<Long> printing) {
        Map<String, Entry> bills = new LinkedHashMap<>();
        for (JsonObject sale : sales) {
            if (!"Y".equals(Json.text(sale, "bill_printed")) && !printing.contains(Json.id(sale))) {
                bills.computeIfAbsent(Json.textOrEmpty(sale, "customer_code"), customer -> new Entry(customer, null)).sales.add(sale);
            }
        }
        return bills.values().stream().filter(bill -> !bill.newestHeld().isEmpty()).sorted(Comparator.comparing(Entry::newestHeld).reversed())
            .collect(Collectors.toList());
    }
}
