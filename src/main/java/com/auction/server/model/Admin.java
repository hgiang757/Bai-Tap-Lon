package com.auction.server.model;

/** Đại diện cho tài khoản quản trị trên máy chủ. */
public class Admin extends User {
  private static final long serialVersionUID = 1L;

  /** Khởi tạo thông tin cơ sở của tài khoản quản trị. */
  public Admin(String id, String name, String passwordHash) {
    super(id, name, passwordHash);
  }

  /** Khôi phục tài khoản quản trị và số dư từ trạng thái đã lưu. */
  public Admin(String id, String name, String passwordHash, String email, long balance) {
    super(id, name, passwordHash, email, balance);
  }

  @Override
  public boolean can(Permission permission) {
    return permission == Permission.MANAGE;
  }

  @Override
  public UserRole getRole() {
    return UserRole.ADMIN;
  }
}
