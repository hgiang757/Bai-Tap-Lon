package com.auction.client.ui;

import com.auction.client.navigation.ViewNavigator;
import com.auction.client.navigation.ViewTasks;
import com.auction.client.service.ServiceRegistry;
import com.auction.client.util.FormatUtil;
import java.io.IOException;
import java.util.function.Consumer;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Thanh điều hướng dùng chung, cập nhật tài khoản mỗi khi được hiển thị. */
public final class AppHeader extends HBox {
  private Node account;
  private ViewTasks tasks;
  private boolean readingBalance;
  private boolean readAgain;
  private Runnable balanceRefresh = () -> {};
  private final Label connectionState = new Label(ServiceRegistry.modeLabel());
  private final Consumer<String> serverChanges =
      type -> {
        if (tasks != null) {
          tasks.dispatch(
              () -> {
                if (type.equals("DISCONNECTED")) {
                  connectionState.setText("Mất kết nối");
                } else if (type.equals("RECONNECTED")) {
                  connectionState.setText("Đã kết nối");
                }
                if (type.equals("WALLET_CHANGED") || type.equals("RECONNECTED")) {
                  balanceRefresh.run();
                }
              });
        }
      };
  private final String path = ViewNavigator.getCurrentPath();

  /** Installs shared account and connection controls when the header joins a scene. */
  public AppHeader() {
    setAlignment(Pos.CENTER_LEFT);
    sceneProperty()
        .addListener(
            (obs, oldScene, scene) -> {
              ServiceRegistry.getService().removeChangeListener(serverChanges);
              if (tasks != null) {
                tasks.close();
              }
              readingBalance = false;
              if (scene != null) {
                tasks = new ViewTasks();
                ServiceRegistry.getService().addChangeListener(serverChanges);
                refreshAccount();
              }
            });
  }

  private void refreshAccount() {
    setAlignment(Pos.CENTER_LEFT);
    for (Node child : getChildren()) {
      if (child instanceof Button button) {
        button.setMinWidth(Region.USE_PREF_SIZE);
      } else if (child instanceof VBox vbox) {
        vbox.setAlignment(Pos.CENTER_LEFT);
      } else if (child instanceof HBox hbox && hbox != account) {
        hbox.setAlignment(Pos.CENTER_LEFT);
      }
    }
    if (account != null) {
      getChildren().remove(account);
    }
    if (ServiceRegistry.getService().getCurrentUser() != null) {
      UserMenu menu = new UserMenu();
      menu.setMinWidth(Region.USE_PREF_SIZE);
      if (ViewNavigator.Route.DASHBOARD.getPath().equals(path)
          || ViewNavigator.AUCTION_ROOM_PATH.equals(path)) {
        Button balance = new Button("Ví: …");
        balance.visibleProperty().bind(widthProperty().greaterThanOrEqualTo(900));
        balance.managedProperty().bind(balance.visibleProperty());
        balance.setMinWidth(Region.USE_PREF_SIZE);
        balance.setOnAction(
            e -> {
              try {
                ViewNavigator.navigate(ViewNavigator.Route.WALLET);
              } catch (IOException ex) {
                throw new IllegalStateException(ex);
              }
            });
        HBox group = new HBox(8, connectionState, balance, menu);
        group.setAlignment(Pos.CENTER_RIGHT);
        account = group;
        Runnable update =
            () -> {
              var user = ServiceRegistry.getService().getCurrentUser();
              if (user == null) {
                return;
              }
              if (readingBalance) {
                readAgain = true;
                return;
              }
              readingBalance = true;
              tasks.submit(
                  "balance",
                  () -> ServiceRegistry.getWalletService().getAvailable(user.getUsername()),
                  value -> {
                    readingBalance = false;
                    balance.setText("Ví: " + FormatUtil.formatCurrency(value));
                    if (readAgain) {
                      readAgain = false;
                      balanceRefresh.run();
                    }
                  },
                  error -> {
                    readingBalance = false;
                    readAgain = false;
                    balance.setText("Ví: không thể tải");
                  });
            };
        balanceRefresh = update;
        update.run();
      } else {
        account = menu;
      }
    } else {
      Button login = new Button("Đăng nhập");
      login.setMinWidth(Region.USE_PREF_SIZE);
      login.getStyleClass().add("btn-primary");
      login.setOnAction(
          e -> {
            try {
              ViewNavigator.navigate(ViewNavigator.Route.AUTH);
            } catch (IOException ex) {
              ViewNavigator.showError(null, "Không thể mở màn hình đăng nhập.");
            }
          });
      account = login;
    }
    getChildren().add(account);
  }
}
