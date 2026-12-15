package com.auction.client.controller;

import com.auction.client.model.AdminUser;
import com.auction.client.model.Auction;
import com.auction.client.model.AuctionStatus;
import com.auction.client.model.User;
import com.auction.client.model.UserRole;
import com.auction.client.navigation.DisposableView;
import com.auction.client.navigation.ViewNavigator;
import com.auction.client.navigation.ViewTasks;
import com.auction.client.service.AuctionAdminService;
import com.auction.client.service.ServiceRegistry;
import com.auction.client.service.UserAdminService;
import com.auction.client.util.FormatUtil;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Quản lý người dùng và phiên đấu giá. */
public class AdminController implements DisposableView {
  private final ViewTasks tasks = new ViewTasks();
  private boolean working;
  private boolean refreshQueued;
  private final Consumer<String> serverChanges =
      type ->
          tasks.dispatch(
              () -> {
                if (!this.authorized) {
                  return;
                }
                if (working) {
                  refreshQueued = true;
                  return;
                }
                refreshSelected();
              });

  private void refreshSelected() {
    if (usersPane.isVisible()) {
      users();
    } else {
      auctions();
    }
  }

  @Override
  public void dispose() {
    ServiceRegistry.getService().removeChangeListener(serverChanges);
    tasks.close();
  }

  @FXML private VBox content;
  @FXML private VBox usersPane;
  @FXML private VBox auctionsPane;
  @FXML private TextField userSearch;
  @FXML private TextField auctionSearch;
  @FXML private ComboBox<String> userRole;
  @FXML private ComboBox<String> auctionStatus;
  @FXML private TableView<AdminUser> userTable;
  @FXML private TableView<Auction> auctionTable;
  @FXML private TableColumn<AdminUser, String> userName;
  @FXML private TableColumn<AdminUser, String> userEmail;
  @FXML private TableColumn<AdminUser, String> userRoleColumn;
  @FXML private TableColumn<AdminUser, String> userState;
  @FXML private TableColumn<AdminUser, String> userCreated;
  @FXML private TableColumn<AdminUser, String> userAction;
  @FXML private TableColumn<Auction, String> auctionName;
  @FXML private TableColumn<Auction, String> auctionPrice;
  @FXML private TableColumn<Auction, String> auctionState;
  @FXML private TableColumn<Auction, String> auctionAction;
  @FXML private Label title;
  @FXML private Label message;
  @FXML private ProgressIndicator progress;
  private final UserAdminService userService = ServiceRegistry.getUserAdminService();
  private final AuctionAdminService auctionService = ServiceRegistry.getAuctionAdminService();
  private String actorId;
  private boolean authorized;
  private Runnable userFilter = () -> {};
  private Runnable auctionFilter = () -> {};

  /** Kiểm tra vai trò và tải danh sách phiên. */
  @FXML
  public void initialize() {
    message.visibleProperty().bind(message.textProperty().isNotEmpty());
    message.managedProperty().bind(message.visibleProperty());
    User user = ServiceRegistry.getService().getCurrentUser();
    authorized = user != null && user.getRole() == UserRole.ADMIN;
    if (!authorized) {
      message.setText("Chỉ quản trị viên được truy cập trang này.");
      content.setDisable(true);
      return;
    }
    actorId = user.getId();
    ServiceRegistry.getService().addChangeListener(serverChanges);
    configureTables();
    userSearch.textProperty().addListener((o, a, b) -> userFilter.run());
    userRole.valueProperty().addListener((o, a, b) -> userFilter.run());
    auctionSearch.textProperty().addListener((o, a, b) -> auctionFilter.run());
    auctionStatus.valueProperty().addListener((o, a, b) -> auctionFilter.run());
    auctions();
  }

  private <T> void run(Callable<T> work, Consumer<T> success) {
    if (!authorized) {
      return;
    }
    working = true;
    content.setDisable(true);
    progress.setVisible(true);
    progress.setManaged(true);
    message.setText("");
    tasks.submit(
        "admin",
        work,
        value -> {
          content.setDisable(false);
          progress.setVisible(false);
          progress.setManaged(false);
          working = false;
          success.accept(value);
          if (refreshQueued && !working) {
            refreshQueued = false;
            refreshSelected();
          }
        },
        error -> {
          content.setDisable(false);
          progress.setVisible(false);
          progress.setManaged(false);
          working = false;
          refreshQueued = false;
          message.setText("Không thể thực hiện: " + error.getMessage());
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

  @FXML
  private void users() {
    if (!authorized) {
      return;
    }
    title.setText("Quản lý người dùng");
    run(
        userService::listUsers,
        data -> {
          userSearch.clear();
          userRole.getSelectionModel().selectFirst();
          userFilter =
              () -> {
                String query = userSearch.getText().toLowerCase(Locale.ROOT);
                boolean filterByRole = userRole.getSelectionModel().getSelectedIndex() > 0;
                String selectedRole = userRole.getValue();
                List<AdminUser> filtered = new ArrayList<>();
                for (AdminUser adminUser : data) {
                  User account = adminUser.getUser();
                  boolean matchesText =
                      account.getUsername().toLowerCase(Locale.ROOT).contains(query)
                          || account.getEmail().toLowerCase(Locale.ROOT).contains(query);
                  boolean matchesRole =
                      !filterByRole || account.getRole().getDisplayName().equals(selectedRole);
                  if (matchesText && matchesRole) {
                    filtered.add(adminUser);
                  }
                }
                userTable.setItems(FXCollections.observableArrayList(filtered));
              };
          userFilter.run();
          showPane(usersPane);
        });
  }

  private void configureTables() {
    userRole
        .getItems()
        .setAll(
            "Tất cả",
            UserRole.BIDDER.getDisplayName(),
            UserRole.SELLER.getDisplayName(),
            UserRole.ADMIN.getDisplayName());
    auctionStatus.getItems().add("Tất cả");
    for (AuctionStatus status : AuctionStatus.values()) {
      auctionStatus.getItems().add(status.getDescription());
    }
    column(userName, u -> u.getUser().getUsername());
    column(userEmail, u -> u.getUser().getEmail());
    column(userRoleColumn, u -> u.getUser().getRole().getDisplayName());
    column(userState, u -> u.isLocked() ? "Bị khóa" : "Hoạt động");
    column(userCreated, u -> u.getCreatedAt().format(FormatUtil.DATE_TIME_FORMAT));
    userName.setPrefWidth(120);
    userEmail.setPrefWidth(165);
    userRoleColumn.setPrefWidth(115);
    userState.setPrefWidth(95);
    userCreated.setPrefWidth(135);
    userAction.setPrefWidth(310);
    userAction.setMinWidth(280);
    TableColumn<AdminUser, String> action = userAction;
    action.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getUser().getId()));
    action.setCellFactory(
        c ->
            new TableCell<>() {
              @Override
              protected void updateItem(String id, boolean empty) {
                super.updateItem(id, empty);
                setGraphic(null);
                if (empty || id == null || getTableRow().getItem() == null) {
                  return;
                }
                AdminUser u = getTableRow().getItem();
                boolean self = id.equals(actorId);
                Button lock = new Button(u.isLocked() ? "Mở khóa" : "Khóa");
                Button change = new Button("Đổi vai trò");
                Button delete = new Button("Xóa");
                for (Button button : List.of(lock, change, delete)) {
                  button.setMinWidth(Region.USE_PREF_SIZE);
                }
                lock.setDisable(self);
                change.setDisable(self);
                delete.setDisable(self);
                if (self) {
                  lock.setTooltip(new Tooltip("Không thể tự khóa."));
                  delete.setTooltip(new Tooltip("Không thể tự xóa."));
                  change.setTooltip(new Tooltip("Không thể tự đổi vai trò."));
                }
                lock.setOnAction(
                    e -> run(() -> userService.setLocked(actorId, id, !u.isLocked()),
                        AdminController.this::users));
                change.setOnAction(
                    e -> {
                      ChoiceDialog<UserRole> dialog =
                          new ChoiceDialog<>(u.getUser().getRole(), UserRole.values());
                      dialog.setTitle("Xác nhận");
                      dialog.setHeaderText("Chọn vai trò");
                      ViewNavigator.localizeConfirmButtons(dialog);
                      ViewNavigator.prepareDialog(dialog);
                      dialog
                          .showAndWait()
                          .ifPresent(
                              role ->
                                  run(
                                      () -> userService.setRole(actorId, id, role),
                                      AdminController.this::users));
                    });
                delete.setOnAction(
                    e -> {
                      if (ViewNavigator.confirm(
                          "Xóa người dùng " + u.getUser().getUsername() + "?")) {
                        run(
                            () -> userService.deleteUser(actorId, id),
                            AdminController.this::users);
                      }
                    });
                setGraphic(new HBox(5, lock, change, delete));
              }
            });
    column(auctionName, Auction::getItemName);
    column(auctionPrice, a -> FormatUtil.formatCurrency(a.getCurrentPrice()));
    column(auctionState, a -> a.getStatus().getDescription());
    auctionName.setPrefWidth(280);
    auctionPrice.setPrefWidth(170);
    auctionState.setPrefWidth(140);
    auctionAction.setPrefWidth(250);
    configureAuctionActions();
  }

  private void showPane(VBox selected) {
    for (VBox pane : List.of(usersPane, auctionsPane)) {
      pane.setVisible(pane == selected);
      pane.setManaged(pane == selected);
    }
  }

  @FXML
  private void auctions() {
    if (!authorized) {
      return;
    }
    title.setText("Quản lý phiên đấu giá");
    run(
        auctionService::listAuctions,
        data -> {
          auctionSearch.clear();
          auctionStatus.getSelectionModel().selectFirst();
          auctionFilter =
              () -> {
                String query = auctionSearch.getText().toLowerCase(Locale.ROOT);
                boolean filterByStatus = auctionStatus.getSelectionModel().getSelectedIndex() > 0;
                String selectedStatus = auctionStatus.getValue();
                List<Auction> filtered = new ArrayList<>();
                for (Auction auction : data) {
                  boolean matchesName =
                      auction.getItemName().toLowerCase(Locale.ROOT).contains(query);
                  boolean matchesStatus =
                      !filterByStatus
                          || auction.getStatus().getDescription().equals(selectedStatus);
                  if (matchesName && matchesStatus) {
                    filtered.add(auction);
                  }
                }
                auctionTable.setItems(FXCollections.observableArrayList(filtered));
              };
          auctionFilter.run();
          showPane(auctionsPane);
        });
  }

  private void configureAuctionActions() {
    TableColumn<Auction, String> action = auctionAction;
    action.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getId()));
    action.setCellFactory(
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
                Button cancel = new Button("Hủy");
                Button delete = new Button("Xóa");
                for (Button button : List.of(detail, cancel, delete)) {
                  button.setMinWidth(Region.USE_PREF_SIZE);
                }
                cancel.setDisable(
                    a.getStatus() != AuctionStatus.OPEN && a.getStatus() != AuctionStatus.RUNNING);
                delete.setDisable(a.getStatus() != AuctionStatus.CANCELED);
                cancel.setTooltip(new Tooltip("Chỉ hủy phiên OPEN hoặc RUNNING."));
                delete.setTooltip(new Tooltip("Chỉ xóa phiên đã hủy."));
                detail.setOnAction(
                    e ->
                        ViewNavigator.showDetail(
                            a.getItemName(),
                            "Tên: "
                                + a.getItemName()
                                + "\nNgười bán: "
                                + a.getSellerUsername()
                                + "\nGiá khởi điểm: "
                                + FormatUtil.formatCurrency(a.getStartingPrice())
                                + "\nGiá hiện tại: "
                                + FormatUtil.formatCurrency(a.getCurrentPrice())
                                + "\nNgười dẫn đầu: "
                                + a.getHighestBidderUsername()
                                + "\nSố lượt đặt giá: "
                                + a.getTotalBids()
                                + "\nThời gian: "
                                + a.getStartTime().format(FormatUtil.DATE_TIME_FORMAT)
                                + " – "
                                + a.getEndTime().format(FormatUtil.DATE_TIME_FORMAT)
                                + "\nMô tả: "
                                + a.getItem().getDescription()));
                cancel.setOnAction(
                    e -> {
                      TextInputDialog dialog = new TextInputDialog();
                      dialog.setTitle("Xác nhận");
                      dialog.setHeaderText("Nhập lý do hủy phiên");
                      ViewNavigator.localizeConfirmButtons(dialog);
                      ViewNavigator.prepareDialog(dialog);
                      dialog
                          .showAndWait()
                          .filter(reason -> !reason.isBlank())
                          .ifPresent(
                              reason ->
                                  run(
                                      () -> auctionService.cancelAuction(id, reason),
                                      AdminController.this::auctions));
                    });
                delete.setOnAction(
                    e -> {
                      if (ViewNavigator.confirm("Xóa phiên " + a.getItemName() + "?")) {
                        run(
                            () -> auctionService.deleteAuction(id),
                            AdminController.this::auctions);
                      }
                    });
                setGraphic(new HBox(5, detail, cancel, delete));
              }
            });
  }

  private <T> void column(TableColumn<T, String> column, Function<T, String> value) {
    column.setCellValueFactory(row -> new SimpleStringProperty(value.apply(row.getValue())));
  }

  @FXML
  private void logout() {
    if (!authorized) {
      return;
    }
    run(
        () -> ServiceRegistry.getService().logout(),
        () -> {
          ViewNavigator.clearHistory();
          try {
            ViewNavigator.loadView(
                ViewNavigator.Route.AUTH.getPath(), ViewNavigator.Route.AUTH.getTitle(), false);
          } catch (IOException e) {
            message.setText("Không thể đăng xuất.");
          }
        });
  }
}
