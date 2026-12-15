package com.auction.client.controller;

import com.auction.client.model.Transaction;
import com.auction.client.model.TransactionType;
import com.auction.client.navigation.DisposableView;
import com.auction.client.navigation.ViewNavigator;
import com.auction.client.navigation.ViewTasks;
import com.auction.client.service.ServiceRegistry;
import com.auction.client.service.WalletService;
import com.auction.client.ui.AppFooter;
import com.auction.client.ui.SmoothScroll;
import com.auction.client.util.FormatUtil;
import com.auction.client.util.Validators;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Điều khiển trang ví mô phỏng. */
public class WalletController implements DisposableView {
  private final ViewTasks tasks = new ViewTasks();
  private final Consumer<String> serverChanges =
      type ->
          tasks.dispatch(
              () -> {
                if (type.equals("WALLET_CHANGED") || type.equals("RECONNECTED")) {
                  reload();
                }
              });

  @Override
  public void dispose() {
    ServiceRegistry.getService().removeChangeListener(serverChanges);
    tasks.close();
  }

  @FXML private ScrollPane scroll;
  @FXML private VBox pageContent;
  @FXML private FlowPane statistics;
  @FXML private ComboBox<String> typeFilter;
  @FXML private TextField search;
  @FXML private TableView<Transaction> table;
  private final WalletService wallet = ServiceRegistry.getWalletService();
  private List<Transaction> transactions = List.of();
  private String username;
  private boolean loading;
  private boolean reloadAgain;

  public boolean isLoading() {
    return loading;
  }

  private long balance;
  private final Label[] values = new Label[6];

  /** Khởi tạo bố cục và tải dữ liệu ví. */
  @FXML
  public void initialize() {
    pageContent
        .minHeightProperty()
        .bind(
            Bindings.createDoubleBinding(
                () -> scroll.getViewportBounds().getHeight(), scroll.viewportBoundsProperty()));
    SmoothScroll.apply(scroll, 3.0);
    AppFooter.install(scroll, pageContent);
    var user = ServiceRegistry.getService().getCurrentUser();
    if (user == null) {
      table.setPlaceholder(new Label("Vui lòng đăng nhập để xem ví."));
      return;
    }
    username = user.getUsername();
    ServiceRegistry.getService().addChangeListener(serverChanges);
    String[] headings = {
      "Tổng số dư",
      "Có thể sử dụng",
      "Tiền tạm giữ cho đấu giá",
      "Tổng đã nạp",
      "Tổng đã rút",
      "Số giao dịch"
    };
    for (int i = 0; i < headings.length; i++) {
      Label heading = new Label(headings[i]);
      heading.getStyleClass().add("text-secondary");
      heading.setWrapText(true);
      heading.setMinHeight(Region.USE_PREF_SIZE);
      values[i] = new Label("—");
      values[i].getStyleClass().addAll("t-h3", "wallet-value");
      values[i].setWrapText(true);
      values[i].setMinHeight(Region.USE_PREF_SIZE);
      values[i].setMaxWidth(Double.MAX_VALUE);
      Tooltip exact = new Tooltip();
      exact.textProperty().bind(values[i].textProperty());
      values[i].setTooltip(exact);
      values[i].accessibleTextProperty().bind(values[i].textProperty());
      VBox card = new VBox(8, heading, values[i]);
      card.getStyleClass().addAll("card-panel", "wallet-stat");
      card.setMinWidth(0);
      card.prefWidthProperty()
          .bind(
              Bindings.createDoubleBinding(
                  () -> {
                    double width = Math.max(0, statistics.getWidth());
                    int columns =
                        Math.max(1, Math.min(3, (int) ((width + statistics.getHgap()) / 312)));
                    return Math.floor(
                        Math.max(0, (width - (columns - 1) * statistics.getHgap()) / columns));
                  },
                  statistics.widthProperty(),
                  statistics.hgapProperty()));
      statistics.getChildren().add(card);
    }
    statistics.prefWrapLengthProperty().bind(statistics.widthProperty());
    typeFilter.getItems().add("Tất cả loại");
    for (var t : TransactionType.values()) {
      typeFilter.getItems().add(t.getLabel());
    }
    typeFilter.getSelectionModel().selectFirst();
    typeFilter.valueProperty().addListener((o, a, b) -> filter());
    search.textProperty().addListener((o, a, b) -> filter());
    table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
    table.setPlaceholder(new Label("Chưa có giao dịch nào."));
    column("Thời gian", t -> t.timestamp().format(FormatUtil.DATE_TIME_FORMAT));
    var type = column("Loại", t -> t.type().getLabel());
    type.setCellFactory(
        c ->
            new TableCell<>() {
              @Override
              protected void updateItem(String v, boolean empty) {
                super.updateItem(v, empty);
                setText(null);
                setGraphic(null);
                if (!empty && v != null) {
                  Label badge = new Label(v);
                  badge.getStyleClass().add("badge-status");
                  setGraphic(badge);
                }
              }
            });
    var amount =
        column(
            "Số tiền",
            t ->
                (t.type() == TransactionType.BID_HOLD || t.type() == TransactionType.BID_RELEASE
                        ? "↔ "
                        : incoming(t.type()) ? "+" : "−")
                    + FormatUtil.formatCurrency(t.amount()));
    amount.setCellFactory(
        c ->
            new TableCell<>() {
              @Override
              protected void updateItem(String v, boolean empty) {
                super.updateItem(v, empty);
                setText(empty ? null : v);
                getStyleClass().removeAll("field-success", "field-error");
                if (!empty && v != null) {
                  if (v.startsWith("+")) {
                    getStyleClass().add("field-success");
                  } else if (v.startsWith("−")) {
                    getStyleClass().add("field-error");
                  }
                }
              }
            });
    column("Tổng số dư sau", t -> FormatUtil.formatCurrency(t.balanceAfter()));
    column(
        "Ghi chú/phiên",
        t -> (t.note() == null ? "" : t.note()) + (t.auctionId() == null ? "" : t.auctionId()));
    reload();
  }

  private boolean incoming(TransactionType type) {
    return type == TransactionType.SALE
        || type == TransactionType.DEPOSIT
        || type == TransactionType.BID_RELEASE
        || type == TransactionType.REFUND;
  }

  private TableColumn<Transaction, String> column(
      String name, Function<Transaction, String> formatter) {
    TableColumn<Transaction, String> column = new TableColumn<>(name);
    column.setCellValueFactory(v -> new SimpleStringProperty(formatter.apply(v.getValue())));
    table.getColumns().add(column);
    return column;
  }

  private void reload() {
    if (username == null) {
      return;
    }
    if (loading) {
      reloadAgain = true;
      return;
    }
    loading = true;
    tasks.submit(
        "wallet-read",
        () -> wallet.getSnapshot(username),
        data -> {
          loading = false;
          balance = data.balance();
          transactions = data.transactions();
          long deposited = 0;
          long withdrawn = 0;
          for (Transaction transaction : transactions) {
            if (transaction.type() == TransactionType.DEPOSIT) {
              deposited += transaction.amount();
            } else if (transaction.type() == TransactionType.WITHDRAW) {
              withdrawn += transaction.amount();
            }
          }
          long[] numbers = {balance, data.available(), data.held(), deposited, withdrawn};
          for (int i = 0; i < numbers.length; i++) {
            values[i].setText(FormatUtil.formatCurrency(numbers[i]));
          }
          values[5].setText(Integer.toString(transactions.size()));
          filter();
          if (reloadAgain) {
            reloadAgain = false;
            reload();
          }
        },
        error -> {
          loading = false;
          reloadAgain = false;
          showError(error.getMessage());
        });
  }

  private void filter() {
    String query = search.getText().trim().toLowerCase(Locale.ROOT);
    boolean filterByType = typeFilter.getSelectionModel().getSelectedIndex() > 0;
    String selectedType = typeFilter.getValue();
    List<Transaction> filtered = new ArrayList<>();
    for (Transaction transaction : transactions) {
      boolean matchesType = !filterByType || transaction.type().getLabel().equals(selectedType);
      String note = transaction.note() == null ? "" : transaction.note();
      String auctionId = transaction.auctionId() == null ? "" : transaction.auctionId();
      boolean matchesQuery =
          (note + " " + auctionId).toLowerCase(Locale.ROOT).contains(query);
      if (matchesType && matchesQuery) {
        filtered.add(transaction);
      }
    }
    table.setItems(FXCollections.observableArrayList(filtered));
  }

  @FXML
  private void deposit() {
    showTransactionDialog(true);
  }

  @FXML
  private void withdraw() {
    showTransactionDialog(false);
  }

  private void showTransactionDialog(boolean deposit) {
    if (username == null) {
      return;
    }
    Dialog<ButtonType> dialog = new Dialog<>();
    dialog.setTitle(deposit ? "Nạp tiền" : "Rút tiền");
    ButtonType confirm = new ButtonType("Xác nhận", ButtonBar.ButtonData.OK_DONE);
    ButtonType cancel = new ButtonType("Hủy", ButtonBar.ButtonData.CANCEL_CLOSE);
    dialog.getDialogPane().getButtonTypes().addAll(confirm, cancel);
    ViewNavigator.prepareDialog(dialog);
    TextField input = new TextField();
    input.setPromptText("VD: 500000");
    final Label format = new Label();
    final Label after = new Label();
    final Label error = new Label();
    final Label simulation = new Label("Đây là tính năng mô phỏng, không phát sinh tiền thật.");
    error.getStyleClass().add("field-error");
    error.setWrapText(true);
    simulation.getStyleClass().add("text-secondary");
    simulation.setWrapText(true);
    FlowPane quick = new FlowPane(6, 6);
    for (long v : new long[] {100_000, 500_000, 1_000_000, 5_000_000}) {
      Button b = new Button(FormatUtil.formatCurrency(v));
      b.setOnAction(e -> input.setText(Long.toString(v)));
      quick.getChildren().add(b);
    }
    input
        .textProperty()
        .addListener(
            (o, a, b) -> {
              if (b == null || b.isBlank()) {
                format.setText("");
                after.setText("");
                error.setText("");
                return;
              }
              try {
                long n = FormatUtil.parsePositiveVnd(b);
                format.setText(FormatUtil.formatCurrency(n));
                after.setText(
                    "Tổng số dư sau giao dịch: "
                        + FormatUtil.formatCurrency(
                            deposit ? Math.addExact(balance, n) : balance - n));
                error.setText(validateTransactionAmount(n, deposit));
              } catch (NumberFormatException ex) {
                format.setText("");
                after.setText("Tổng số dư sau giao dịch: —");
                error.setText("Số tiền phải là số nguyên dương.");
              } catch (ArithmeticException ex) {
                format.setText("");
                after.setText("Tổng số dư sau giao dịch: —");
                error.setText(
                    "Tổng số dư sau giao dịch vượt quá hạn mức tối đa 9.000.000.000.000 ₫.");
              }
            });
    VBox content =
        new VBox(10, new Label("Số tiền (₫)"), input, format, quick, after, error, simulation);
    content.setPrefWidth(540);
    dialog.getDialogPane().setContent(content);
    Button submit = (Button) dialog.getDialogPane().lookupButton(confirm);
    submit.addEventFilter(
        ActionEvent.ACTION,
        e -> {
          e.consume();
          long n;
          try {
            n = FormatUtil.parsePositiveVnd(input.getText());
          } catch (NumberFormatException ex) {
            error.setText("Số tiền phải là số nguyên dương.");
            return;
          }
          String validationError = validateTransactionAmount(n, deposit);
          if (!validationError.isEmpty()) {
            error.setText(validationError);
            return;
          }
          submit.setDisable(true);
          tasks.submit(
              "wallet-write",
              () -> {
                if (deposit) {
                  wallet.deposit(username, n);
                } else {
                  wallet.withdraw(username, n);
                }
              },
              () -> {
                dialog.close();
                reload();
              },
              failure -> {
                submit.setDisable(false);
                error.setText(failure.getMessage());
              });
        });
    dialog.showAndWait();
  }

  private String validateTransactionAmount(long amount, boolean deposit) {
    if (amount > Validators.MAX_MONEY) {
      return "Số tiền giao dịch không hợp lệ (tối đa 9.000.000.000.000 ₫).";
    }
    if (deposit && amount < Validators.MIN_DEPOSIT) {
      return "Số tiền nạp tối thiểu là 10.000 ₫.";
    }
    if (deposit && Validators.exceedsWalletLimit(balance, amount)) {
      return "Tổng số dư sau giao dịch vượt quá hạn mức tối đa 9.000.000.000.000 ₫.";
    }
    return "";
  }

  private void showError(String text) {
    ViewNavigator.showError(null, text);
  }

  @FXML
  private void back() {
    try {
      if (!ViewNavigator.back()) {
        ViewNavigator.navigate(ViewNavigator.Route.DASHBOARD);
      }
    } catch (IOException e) {
      showError("Không thể quay lại.");
    }
  }
}
