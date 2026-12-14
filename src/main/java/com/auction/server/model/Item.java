package com.auction.server.model;

import com.auction.server.exception.ApiException;

/** Định nghĩa thông tin chung và danh mục của sản phẩm đấu giá. */
public abstract class Item extends Entity {
  private static final long serialVersionUID = 1L;

  private String description;
  private long startingPrice;
  private Seller seller;
  private String imageBase64 = "";
  private String imageType = "";

  /** Kiểm tra toàn bộ thông tin trước khi sửa sản phẩm đang gắn với phiên. */
  public void updateDetails(String name, String description, long price) {
    if (name == null || name.isBlank() || name.length() > 200) {
      throw new ApiException("VALIDATION_ERROR", "Invalid name");
    }
    if (description == null || description.isBlank() || description.length() > 10_000) {
      throw new ApiException("VALIDATION_ERROR", "Invalid description");
    }
    if (price <= 0) {
      throw new ApiException("VALIDATION_ERROR", "Invalid money: startingPrice");
    }
    setName(name);
    this.description = description;
    startingPrice = price;
  }

  /** Gắn ảnh đã được kiểm tra kích thước và định dạng. */
  public void setImage(String encoded, String type) {
    imageBase64 = encoded;
    imageType = type;
  }

  /** Dữ liệu ảnh dùng cho lưu trữ và GET_IMAGE. */
  public String imageBase64() {
    return imageBase64;
  }

  /** Định dạng ảnh đã nhận diện. */
  public String imageType() {
    return imageType;
  }

  /** Factory tạo đúng kiểu sản phẩm và liên kết với người bán đang ở trong RAM. */
  protected Item(String id, String name, String description, Seller seller) {
    super(id, name);
    this.description = description;
    this.seller = seller;
  }

  /** Trả về danh mục do lớp sản phẩm cụ thể xác định. */
  public abstract String getCategory();

  /** So sánh với tài khoản chủ sở hữu đang gắn với sản phẩm. */
  public boolean isOwnedBy(User user) {
    return seller != null && seller.equals(user);
  }

  public Seller getSeller() {
    return seller;
  }

  /** Cập nhật liên kết khi tài khoản chủ sở hữu đổi vai trò. */
  public void setSeller(Seller seller) {
    this.seller = seller;
  }

  public String getDescription() {
    return description;
  }

  public long getStartingPrice() {
    return startingPrice;
  }

  /** Nạp giá đã được validator kiểm tra từ file hiện có. */
  public void restoreStartingPrice(long price) {
    if (price <= 0) {
      throw new IllegalArgumentException("Invalid saved starting price");
    }
    startingPrice = price;
  }
}
