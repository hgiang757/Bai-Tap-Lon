package com.auction.client;

import com.auction.client.model.UserRole;
import com.auction.client.navigation.ViewNavigator;
import com.auction.client.service.ServiceRegistry;
import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.text.Font;
import javafx.stage.Stage;

/**
 * Entry point chuẩn khởi chạy ứng dụng JavaFX Online Auction Client. Thiết lập Stage chính, nạp
 * giao diện Auth và áp dụng hệ thống CSS đồng bộ.
 */
public class Main extends Application {
  private static final Logger LOGGER = Logger.getLogger(Main.class.getName());

  @Override
  public void start(Stage primaryStage) {
    try {
      ServiceRegistry.validateMode();
      ServiceRegistry.getService()
          .addChangeListener(
              type -> {
                if (type.equals("SESSION_EXPIRED") || type.equals("USER_CHANGED")) {
                  Platform.runLater(
                      () -> {
                        try {
                          ViewNavigator.clearHistory();
                          var user = ServiceRegistry.getService().getCurrentUser();
                          ViewNavigator.navigate(
                              user == null
                                  ? ViewNavigator.Route.AUTH
                                  : user.getRole() == UserRole.ADMIN
                                      ? ViewNavigator.Route.ADMIN
                                      : ViewNavigator.Route.DASHBOARD);
                        } catch (IOException e) {
                          LOGGER.warning(e.getMessage());
                        }
                      });
                }
              });
      String fontFamily = Font.getFamilies().contains("Segoe UI") ? "Segoe UI" : "System";
      LOGGER.info("Phông chữ giao diện đang dùng: " + fontFamily);
      // Đăng ký primaryStage vào tiện ích ViewNavigator để chuyển đổi màn hình linh hoạt
      ViewNavigator.setPrimaryStage(primaryStage);

      // Cấu hình các thông số cơ bản cho cửa sổ ứng dụng
      primaryStage.setMinWidth(640);
      primaryStage.setMinHeight(640);

      // Nạp màn hình đầu tiên: AuthView (Login/Register)
      ViewNavigator.loadView(ViewNavigator.Route.AUTH.getPath(), "Đăng nhập / Đăng ký");

    } catch (IOException | RuntimeException e) {
      LOGGER.log(Level.SEVERE, "Không thể khởi động ứng dụng JavaFX.", e);
      Alert alert =
          new Alert(
              Alert.AlertType.ERROR,
              "Không thể mở ứng dụng đấu giá. Hãy kiểm tra cài đặt và thử lại.");
      alert.setTitle("Lỗi khởi động");
      alert.setHeaderText("Không thể khởi động ứng dụng");
      ViewNavigator.localizeCloseButton(alert);
      alert.showAndWait();
      Platform.exit();
    }
  }

  @Override
  public void stop() {
    ViewNavigator.disposeCurrentView();
    ServiceRegistry.close();
  }

  /** Starts the JavaFX auction client. */
  public static void main(String[] args) {
    launch(args);
  }
}
