package com.auction.server.model;

/** Tạo đúng loại tài khoản khi đăng ký, đổi vai trò hoặc khôi phục dữ liệu. */
public final class UserFactory {
  private UserFactory() {}

  /** Chọn lớp theo vai trò và dùng trực tiếp mật khẩu đã băm để tránh băm lại khi nạp dữ liệu. */
  public static User create(String role, String id, String username, String passwordHash,
      String email, long balance) {
    return switch (role) {
      case "BIDDER" -> new Bidder(id, username, passwordHash, email, balance);
      case "SELLER" -> new Seller(id, username, passwordHash, email, balance);
      case "ADMIN" -> new Admin(id, username, passwordHash, email, balance);
      default -> throw new IllegalArgumentException("Unknown role: " + role);
    };
  }
}
