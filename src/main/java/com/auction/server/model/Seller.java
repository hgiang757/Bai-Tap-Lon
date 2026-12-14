package com.auction.server.model;

/** Đại diện cho tài khoản người bán. */
public class Seller extends User {
  private static final long serialVersionUID = 1L;

  /** Khởi tạo thông tin cơ sở của tài khoản người bán. */
  public Seller(String id, String name, String passwordHash) {
    super(id, name, passwordHash);
  }

  /** Khởi tạo thông tin cơ sở của tài khoản người bán. */
  public Seller(String id, String name, String passwordHash, String email, long balance) {
    super(id, name, passwordHash, email, balance);
  }

  @Override
  public boolean can(Permission permission) {
    return permission == Permission.SELL || permission == Permission.PARTICIPATE;
  }

  @Override
  public UserRole getRole() {
    return UserRole.SELLER;
  }
}
