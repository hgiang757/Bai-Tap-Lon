package com.auction.client.model;

import com.auction.client.util.FormatUtil;

/** Entity đại diện cho sản phẩm được đưa lên sàn đấu giá. */
public class Item {
  private final String id;
  private String name;
  private String description;
  private final String category;
  private final double startingPrice;
  private final String sellerUsername;

  /** Creates a client item data object for mapping or display. */
  public Item(
      String id,
      String name,
      String description,
      String category,
      double startingPrice,
      String sellerUsername) {
    this.id = id;
    this.name = name;
    this.description = description;
    this.category = category;
    this.startingPrice = startingPrice;
    this.sellerUsername = sellerUsername;
  }

  public String getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public String getCategory() {
    return ItemCategory.from(category).getLabel();
  }

  public double getStartingPrice() {
    return startingPrice;
  }

  public String getSellerUsername() {
    return sellerUsername;
  }

  @Override
  public String toString() {
    return name + " (" + getCategory() + ") - " + FormatUtil.formatCurrency(startingPrice);
  }
}
