package com.auction.server.model;

/** Định nghĩa thông tin chung và danh mục của sản phẩm đấu giá. */
public abstract class Item extends Entity {
  private static final long serialVersionUID = 1L;

  private String description;
  private double basePrice;
  private String imageUrl;
  private Seller seller;

  /** Khởi tạo thông tin cơ sở của sản phẩm. */
  public Item() {
    super();
  }

  /** Khởi tạo sản phẩm từ thông tin người bán cung cấp cho factory. */
  Item(String id, String name, String description, Seller seller) {
    initializeProduct(id, name, description, seller);
  }

  /** Khởi tạo thông tin cơ sở của sản phẩm. */
  public Item(String id, String name, double basePrice) {
    this(id, name, "", basePrice, "");
  }

  /** Khởi tạo thông tin cơ sở của sản phẩm. */
  public Item(String id, String name, String description, double basePrice, String imageUrl) {
    super(id, name);
    this.description = description;
    this.basePrice = basePrice;
    this.imageUrl = imageUrl;
  }

  /** Trả về danh mục do lớp sản phẩm cụ thể xác định. */
  public abstract String getCategory();

  /** Gán mã, tên, mô tả và người bán cho sản phẩm. */
  public Item create(String id, String name, String description, Seller seller) {
    initializeProduct(id, name, description, seller);
    return this;
  }

  private void initializeProduct(String id, String name, String description, Seller seller) {
    setId(id);
    setName(name);
    setDescription(description);
    setSeller(seller);
  }

  public Seller getSeller() {
    return seller;
  }

  /** Đổi người bán và ghi nhận thời điểm cập nhật. */
  public void setSeller(Seller seller) {
    this.seller = seller;
    markAsUpdated();
  }

  public String getDescription() {
    return description;
  }

  /** Đổi mô tả và ghi nhận thời điểm cập nhật. */
  public void setDescription(String description) {
    this.description = description;
    markAsUpdated();
  }

  public double getBasePrice() {
    return basePrice;
  }

  public double getStartingPrice() {
    return basePrice;
  }

  /** Đổi giá khởi điểm và ghi nhận thời điểm cập nhật. */
  public void setBasePrice(double basePrice) {
    this.basePrice = basePrice;
    markAsUpdated();
  }

  public String getImageUrl() {
    return imageUrl;
  }

  /** Đổi địa chỉ ảnh và ghi nhận thời điểm cập nhật. */
  public void setImageUrl(String imageUrl) {
    this.imageUrl = imageUrl;
    markAsUpdated();
  }
}
