package com.auction.server.model;

/** Đại diện cho sản phẩm điện tử được đăng bán. */
public class Electronics extends Item {
  private static final long serialVersionUID = 1L;

  Electronics(String id, String name, String description, long startingPrice,
      Seller owner, Source source) {
    super(id, name, description, startingPrice, owner, source);
  }

  @Override
  public String getCategory() {
    return "ELECTRONICS";
  }
}
