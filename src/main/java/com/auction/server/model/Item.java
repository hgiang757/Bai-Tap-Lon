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

  /** Phân biệt sản phẩm đăng mới với dữ liệu đã lưu theo lược đồ cũ. */
  public enum Source { NEW, SAVED }

  /** Khởi tạo sản phẩm với giá khởi điểm ngay cả khi nạp lại phiên đã có lượt đấu. */
  protected Item(String id, String name, String description, long startingPrice,
      Seller seller, Source source) {
    super(id, name);
    if (source == Source.SAVED) {
      // File cũ có thể chứa tên hoặc mô tả trống. Giữ nguyên nội dung đã lưu.
      if (startingPrice <= 0) {
        throw new IllegalArgumentException("Invalid saved starting price");
      }
    } else {
      validateDetails(name, description, startingPrice);
    }
    this.description = description;
    this.startingPrice = startingPrice;
    this.seller = seller;
  }

  private static void validateDetails(String name, String description, long price) {
    if (name == null || name.isBlank() || name.length() > 200) {
      throw new ApiException("VALIDATION_ERROR", "Invalid name");
    }
    if (description == null || description.isBlank() || description.length() > 10_000) {
      throw new ApiException("VALIDATION_ERROR", "Invalid description");
    }
    if (price <= 0) {
      throw new ApiException("VALIDATION_ERROR", "Invalid money: startingPrice");
    }
  }

  /** Kiểm tra toàn bộ thông tin trước khi sửa sản phẩm đang gắn với phiên. */
  public void updateDetails(String name, String description, long price) {
    validateDetails(name, description, price);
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
}
