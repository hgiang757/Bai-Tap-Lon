package com.auction.server.model;

/** Đại diện cho tài khoản tham gia đặt giá. */
public class Bidder extends User {
  private static final long serialVersionUID = 1L;

  /** Khởi tạo thông tin cơ sở của tài khoản đặt giá. */
  public Bidder(String id, String name, String passwordHash) {
    super(id, name, passwordHash);
  }

  /** Khởi tạo thông tin cơ sở của tài khoản đặt giá. */
  public Bidder(String id, String name, String passwordHash, String email, long balance) {
    super(id, name, passwordHash, email, balance);
  }

  @Override
  public boolean can(Permission permission) {
    return permission == Permission.PARTICIPATE;
  }

  @Override
  public UserRole getRole() {
    return UserRole.BIDDER;
  }
}
