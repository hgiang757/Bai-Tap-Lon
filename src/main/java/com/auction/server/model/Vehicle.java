package com.auction.server.model;

/** Đại diện cho phương tiện được đăng bán. */
public class Vehicle extends Item {
  private static final long serialVersionUID = 1L;

  Vehicle(String id, String name, String description, long startingPrice,
      Seller owner, Source source) {
    super(id, name, description, startingPrice, owner, source);
  }

  @Override
  public String getCategory() {
    return "VEHICLE";
  }
}
