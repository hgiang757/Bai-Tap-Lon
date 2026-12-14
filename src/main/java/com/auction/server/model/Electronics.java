package com.auction.server.model;

/** Đại diện cho sản phẩm điện tử được đăng bán. */
public class Electronics extends Item {
  private static final long serialVersionUID = 1L;

  Electronics(String id, String name, String description, Seller owner) {
    super(id, name, description, owner);
  }

  @Override
  public String getCategory() {
    return "ELECTRONICS";
  }
}
