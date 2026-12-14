package com.auction.server.model;

/** Lớp cơ sở của tài khoản đặt giá, bán hàng và quản trị. */
public abstract class User extends Entity {
  private static final long serialVersionUID = 1L;

  private final String passwordHash;
  private final String email;
  private final Wallet wallet;
  private boolean locked;
  private boolean deleted;

  /** Tạo tài khoản với số dư bằng 0 và địa chỉ email trống. */
  public User(String id, String name, String passwordHash) {
    this(id, name, passwordHash, "", 0);
  }

  /** Tạo tài khoản hoạt động từ thông tin định danh và số dư đã có. */
  public User(String id, String name, String passwordHash, String email, long balance) {
    super(id, name);
    this.passwordHash = passwordHash;
    this.email = email;
    wallet = new Wallet(balance);
  }

  /** Trả về mã vai trò do lớp tài khoản cụ thể xác định. */
  public abstract UserRole getRole();

  public String getRoleName() {
    return getRole().name();
  }

  public String getPasswordHash() {
    return passwordHash;
  }

  public String getUsername() {
    return getName();
  }

  public String getEmail() {
    return email;
  }

  /** Ví thực của tài khoản; mọi thay đổi số dư đi qua ví này. */
  public Wallet wallet() {
    return wallet;
  }

  public boolean isActive() {
    return !locked && !deleted;
  }

  public boolean isLocked() {
    return locked;
  }

  public boolean isDeleted() {
    return deleted;
  }

  /** Khóa quyền sử dụng tài khoản, kể cả phiên đã đăng nhập. */
  public void lock() {
    locked = true;
  }

  /** Gỡ khóa tài khoản. */
  public void unlock() {
    locked = false;
  }

  /** Đánh dấu tài khoản đã xóa để giữ các tham chiếu lịch sử. */
  public void delete() {
    deleted = true;
  }

  /** Các quyền cần kiểm tra tại điểm thực thi lệnh. */
  public enum Permission { SELL, MANAGE, PARTICIPATE }

  /** Kiểm tra quyền theo loại tài khoản hiện tại. */
  public abstract boolean can(Permission permission);
}
