package com.auction.server.model;

/** Đại diện cho tác phẩm nghệ thuật được đăng bán. */
public class Art extends Item {
  private static final long serialVersionUID = 1L;

  Art(String id, String name, String description, long startingPrice,
      Seller owner, Source source) {
    super(id, name, description, startingPrice, owner, source);
  }

  @Override
  public String getCategory() {
    return "ART";
  }
}
