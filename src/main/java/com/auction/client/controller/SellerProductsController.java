package com.auction.client.controller;

import com.auction.client.model.Auction;
import com.auction.client.model.AuctionStatus;
import com.auction.client.model.Bid;
import com.auction.client.model.Item;
import com.auction.client.model.ItemCategory;
import com.auction.client.model.User;
import com.auction.client.model.UserRole;
import com.auction.client.navigation.DisposableView;
import com.auction.client.navigation.ViewNavigator;
import com.auction.client.navigation.ViewTasks;
import com.auction.client.service.ProductService;
import com.auction.client.service.ServiceRegistry;
import com.auction.client.ui.Icons;
import com.auction.client.ui.ProductImages;
import com.auction.client.ui.SellerProductFormView;
import com.auction.client.util.FormatUtil;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Điều khiển trang quản lý sản phẩm của người bán. */
public class SellerProductsController implements DisposableView {
  private final ViewTasks tasks = new ViewTasks();
  private boolean operationBusy;
  private boolean loadAgain;
  private final Consumer<String> serverChanges =
      type ->
          tasks.dispatch(
              () -> {
                if (type.startsWith("AUCTION_")
                    || type.equals("BID_PLACED")
                    || type.equals("RECONNECTED")) {
                  load();
                }
              });

  public boolean isLoading() {
    return progress.isVisible();
  }

  @Override
  public void dispose() {
    closeForm();
    ServiceRegistry.getService().removeChangeListener(serverChanges);
    tasks.close();
    imageScopes.forEach(ViewTasks::close);
    imageScopes.clear();
  }

  @FXML private TextField search;
  @FXML private ComboBox<String> status;
  @FXML private ComboBox<String> category;
  @FXML private TableView<Auction> table;
  @FXML private TableColumn<Auction, String> image;
  @FXML private TableColumn<Auction, String> nameColumn;
  @FXML private TableColumn<Auction, String> categoryColumn;
  @FXML private TableColumn<Auction, String> startingPrice;
  @FXML private TableColumn<Auction, String> currentPrice;
  @FXML private TableColumn<Auction, String> state;
  @FXML private TableColumn<Auction, String> startColumn;
  @FXML private TableColumn<Auction, String> endColumn;
  @FXML private TableColumn<Auction, String> actions;
  @FXML private Button addButton;
  @FXML private VBox listPane;
  @FXML private BorderPane editorHost;
  private SellerProductFormView activeForm;
  @FXML private Label message;
  @FXML private ProgressIndicator progress;
  private final ProductService service = ServiceRegistry.getProductService();
  private final ObservableList<Auction> rows = FXCollections.observableArrayList();
  private final Map<String, String> images = new HashMap<>();
  private final List<ViewTasks> imageScopes = new ArrayList<>();
  private User currentUser;

  /** Khởi tạo bảng và tải sản phẩm người bán. */
  @FXML
  public void initialize() {
    message
        .visibleProperty()
        .bind(message.textProperty().isNotEmpty().and(editorHost.visibleProperty().not()));
    message.managedProperty().bind(message.visibleProperty());
    currentUser = ServiceRegistry.getService().getCurrentUser();
    if (currentUser == null || currentUser.getRole() != UserRole.SELLER) {
      message.setText("Chỉ người bán được truy cập trang này.");
      table.setDisable(true);
      addButton.setDisable(true);
      return;
    }
    ServiceRegistry.getService().addChangeListener(serverChanges);
    status.getItems().add("Tất cả trạng thái");
    for (AuctionStatus value : AuctionStatus.values()) {
      status.getItems().add(value.getDescription());
    }
    status.getSelectionModel().selectFirst();
    category.getItems().add("Tất cả loại");
    for (ItemCategory itemCategory : ItemCategory.values()) {
      category.getItems().add(itemCategory.getLabel());
    }
    category.getSelectionModel().selectFirst();

    image.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getId()));
    image.setCellFactory(
        c ->
            new TableCell<>() {
              private final ViewTasks cellImages = ViewTasks.images();

              {
                imageScopes.add(cellImages);
                sceneProperty()
                    .addListener(
                        (o, oldScene, scene) -> {
                          if (scene == null) {
                            cellImages.cancelAll();
                          }
                        });
              }

              @Override
              protected void updateItem(String id, boolean empty) {
                super.updateItem(id, empty);
                cellImages.cancelAll();
                setGraphic(null);
                if (empty || id == null) {
                  return;
                }
                if (getTableRow().getItem() != null) {
                  var icon =
                      Icons.icon(
                          ItemCategory.from(getTableRow().getItem().getItemCategory()).getIcon(),
                          24);
                  icon.getStyleClass().add("icon-muted");
                  setGraphic(icon);
                }
                String path = images.get(id);
                cellImages.submit(
                    "thumbnail",
                    () -> ProductImages.load(path, 48, 48),
                    loaded -> {
                      if (loaded != null && !isEmpty() && id.equals(getItem())) {
                        setGraphic(new ImageView(loaded));
                      }
                    },
                    error -> {
                      /* Giữ icon; lỗi/hàng đợi đầy không khóa bảng. */
                    });
                setAlignment(Pos.CENTER);
              }
            });
    column(nameColumn, Auction::getItemName);
    column(categoryColumn, Auction::getItemCategory);
    column(startingPrice, a -> FormatUtil.formatCurrency(a.getStartingPrice()));
    column(currentPrice, a -> FormatUtil.formatCurrency(a.getCurrentPrice()));
    column(state, a -> a.getStatus().getDescription());
    column(startColumn, a -> a.getStartTime().format(FormatUtil.DATE_TIME_FORMAT));
    column(endColumn, a -> a.getEndTime().format(FormatUtil.DATE_TIME_FORMAT));
    configureColumnWidths();
    actions.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getId()));
    actions.setCellFactory(
        c ->
            new TableCell<>() {
              @Override
              protected void updateItem(String id, boolean empty) {
                super.updateItem(id, empty);
                setGraphic(null);
                if (empty || id == null || getTableRow().getItem() == null) {
                  return;
                }
                Auction a = getTableRow().getItem();
                Button detail = new Button("Chi tiết");
                Button edit = new Button("Sửa");
                Button delete = new Button("Xóa");
                for (Button button : List.of(detail, edit, delete)) {
                  button.setMinWidth(Region.USE_PREF_SIZE);
                }
                boolean locked = a.getTotalBids() > 0 || a.getStatus() != AuctionStatus.OPEN;
                edit.setDisable(locked);
                delete.setDisable(locked);
                edit.setTooltip(new Tooltip("Chỉ sửa phiên OPEN chưa có lượt đặt giá."));
                delete.setTooltip(new Tooltip("Chỉ xóa phiên OPEN chưa có lượt đặt giá."));
                detail.setOnAction(e -> detail(a));
                edit.setOnAction(e -> form(a));
                delete.setOnAction(
                    e -> {
                      if (ViewNavigator.confirm("Xóa sản phẩm " + a.getItemName() + "?")) {
                        run(
                            () -> service.deleteProduct(currentUser.getUsername(), id),
                            SellerProductsController.this::load);
                      }
                    });
                setGraphic(new HBox(5, detail, edit, delete));
              }
            });
    search.textProperty().addListener((o, a, b) -> filter());
    status.valueProperty().addListener((o, a, b) -> filter());
    category.valueProperty().addListener((o, a, b) -> filter());
    load();
  }

  private void configureColumnWidths() {
    image.setPrefWidth(54);
    nameColumn.setPrefWidth(125);
    categoryColumn.setPrefWidth(80);
    startingPrice.setPrefWidth(94);
    currentPrice.setPrefWidth(94);
    state.setPrefWidth(84);
    startColumn.setPrefWidth(104);
    endColumn.setPrefWidth(104);
    actions.setPrefWidth(212);
    actions.setMinWidth(205);
  }

  private void column(TableColumn<Auction, String> column, Function<Auction, String> value) {
    column.setCellValueFactory(row -> new SimpleStringProperty(value.apply(row.getValue())));
  }

  private void filter() {
    String query = search.getText().trim().toLowerCase(Locale.ROOT);
    boolean filterByStatus = status.getSelectionModel().getSelectedIndex() > 0;
    String selectedStatus = status.getValue();
    boolean filterByCategory = category.getSelectionModel().getSelectedIndex() > 0;
    String selectedCategory = category.getValue();
    table.setItems(
        rows.filtered(
            auction ->
                auction.getItemName().toLowerCase(Locale.ROOT).contains(query)
                    && (!filterByStatus
                        || auction.getStatus().getDescription().equals(selectedStatus))
                    && (!filterByCategory
                        || auction.getItemCategory().equals(selectedCategory))));
  }

  private record Products(List<Auction> rows, Map<String, String> paths) {}

  private void load() {
    if (operationBusy) {
      loadAgain = true;
      return;
    }
    run(
        () -> {
          List<Auction> list = service.listProducts(currentUser.getUsername());
          Map<String, String> paths = new HashMap<>();
          for (Auction a : list) {
            String path = service.getImagePath(a.getId());
            paths.put(a.getId(), path);
          }
          return new Products(list, paths);
        },
        result -> {
          images.clear();
          images.putAll(result.paths());
          rows.setAll(result.rows());
          filter();
          table.refresh();
        });
  }

  private <T> void run(Callable<T> work, Consumer<T> success) {
    showBusy(true);
    message.setText("");
    tasks.submit(
        "seller",
        work,
        value -> {
          showBusy(false);
          success.accept(value);
          if (loadAgain && !operationBusy) {
            loadAgain = false;
            load();
          }
        },
        error -> {
          showBusy(false);
          loadAgain = false;
          message.setText("Không thể thực hiện: " + error.getMessage());
          if (activeForm != null) {
            activeForm.showSaveError(message.getText());
          }
        });
  }

  private void run(Runnable work, Runnable success) {
    run(
        () -> {
          work.run();
          return null;
        },
        ignored -> success.run());
  }

  private void showBusy(boolean busy) {
    operationBusy = busy;
    progress.setVisible(busy);
    progress.setManaged(busy);
    table.setDisable(busy);
    addButton.setDisable(busy);
    if (activeForm != null) {
      activeForm.setBusy(busy);
    }
  }

  @FXML
  private void add() {
    form(null);
  }

  private void detail(Auction auction) {
    run(
        () -> service.getBidHistory(auction.getId()),
        history -> {
          String bids = formatBidHistory(history);
          ViewNavigator.showDetail(
              auction.getItemName(),
              auction.getItem().getDescription() + "\n\nLịch sử đặt giá:\n" + bids);
        });
  }

  private String formatBidHistory(List<Bid> history) {
    if (history.isEmpty()) {
      return "Chưa có dữ liệu";
    }
    StringBuilder lines = new StringBuilder();
    for (int i = 0; i < history.size(); i++) {
      if (i > 0) {
        lines.append('\n');
      }
      lines.append(history.get(i));
    }
    return lines.toString();
  }

  private void form(Auction original) {
    if (operationBusy || currentUser == null || currentUser.getRole() != UserRole.SELLER) {
      return;
    }
    if (original != null
        && (original.getTotalBids() > 0
            || original.getStatus() != AuctionStatus.OPEN
            || !currentUser.getUsername().equals(original.getSellerUsername()))) {
      message.setText("Chỉ sửa sản phẩm của mình khi phiên OPEN chưa có lượt đặt giá.");
      return;
    }
    closeForm();
    try {
      activeForm =
          new SellerProductFormView(
              original,
              original == null ? null : images.get(original.getId()),
              ServiceRegistry.getService()::serverNow,
              draft -> saveProduct(original, draft),
              this::closeForm);
      editorHost.setCenter(activeForm);
      BorderPane.setAlignment(activeForm, Pos.TOP_CENTER);
      editorHost.setVisible(true);
      editorHost.setManaged(true);
      listPane.setVisible(false);
      listPane.setManaged(false);
      message.setText("");
    } catch (IOException error) {
      closeForm();
      message.setText("Không thể mở biểu mẫu sản phẩm: " + error.getMessage());
    }
  }

  private void saveProduct(Auction original, SellerProductFormView.Draft draft) {
    String id = original == null ? UUID.randomUUID().toString() : original.getId();
    String itemId = original == null ? UUID.randomUUID().toString() : original.getItem().getId();
    String savedPath = original == null ? null : images.get(id);
    run(
        () -> {
          Item item =
              new Item(
                  itemId,
                  draft.name(),
                  draft.description(),
                  draft.category(),
                  draft.startingPrice(),
                  currentUser.getUsername());
          Auction auction =
              new Auction(
                  id,
                  item,
                  currentUser.getUsername(),
                  draft.startingPrice(),
                  null,
                  AuctionStatus.OPEN,
                  draft.schedule().start(),
                  draft.schedule().end(),
                  draft.minBidStep());
          String imagePath = draft.imagePath() == null ? "" : draft.imagePath();
          if (savedPath != null && savedPath.equals(imagePath)) {
            imagePath = null;
          }
          service.saveProduct(auction, imagePath, draft.schedule().startNow(), original != null);
        },
        () -> {
          closeForm();
          load();
        });
  }

  private void closeForm() {
    if (activeForm != null) {
      activeForm.close();
      activeForm = null;
    }
    if (editorHost == null) {
      return;
    }
    editorHost.setVisible(false);
    editorHost.setManaged(false);
    editorHost.setCenter(null);
    listPane.setVisible(true);
    listPane.setManaged(true);
    addButton.requestFocus();
  }

  @FXML
  private void handleBackToHome() {
    try {
      ViewNavigator.navigate(ViewNavigator.Route.DASHBOARD);
    } catch (IOException e) {
      message.setText("Không thể mở trang chủ.");
    }
  }
}
