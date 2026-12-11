package com.auction.server.model;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Chọn lớp khởi tạo theo danh mục và giao việc tạo sản phẩm cho lớp đó. */
public abstract class ItemFactory {
  private record Registration(String category, ItemFactory factory) {}

  private static final Map<String, Registration> REGISTRY = new HashMap<>();

  static {
    register(new ElectronicsFactory(), "ELECTRONICS", "TECHNOLOGY", "DIGITAL");
    register(new ArtFactory(), "ART", "FASHION", "WATCHES", "COLLECTIBLES");
    register(new VehicleFactory(), "VEHICLE", "VEHICLES", "AUTOMOTIVE", "CAR");
    registerCategory("JEWELRY");
    registerCategory("REAL_ESTATE");
    registerCategory("OTHER");
  }

  /** Tạo sản phẩm thuộc danh mục của lớp khởi tạo đã chọn. */
  public abstract Item create(String id, String name, String description, Seller owner);

  /** Chọn lớp khởi tạo theo danh mục hoặc tên cũ được hỗ trợ. */
  public static synchronized ItemFactory forCategory(String category) {
    Registration registration = REGISTRY.get(normalize(category));
    if (registration == null) {
      throw new IllegalArgumentException("Unknown category");
    }
    return registration.factory();
  }

  /** Kiểm tra mã chính thức dùng trong yêu cầu và dữ liệu lưu của server. */
  public static synchronized boolean isCanonicalCategory(String category) {
    Registration registration = REGISTRY.get(category);
    return registration != null && registration.category().equals(category);
  }

  /** Đăng ký factory khi khởi động; item tạo ra phải trả về mã danh mục chính thức. */
  public static synchronized void register(
      ItemFactory factory, String category, String... aliases) {
    String canonical = normalize(category);
    Set<String> keys = new HashSet<>();
    keys.add(canonical);
    for (String alias : aliases) {
      keys.add(normalize(alias));
    }
    for (String key : keys) {
      if (REGISTRY.containsKey(key)) {
        throw new IllegalArgumentException("Category already registered: " + key);
      }
    }
    Registration registration = new Registration(canonical, Objects.requireNonNull(factory));
    for (String key : keys) {
      REGISTRY.put(key, registration);
    }
  }

  /** Đăng ký danh mục dùng các thuộc tính chung của Item. */
  public static void registerCategory(String category) {
    String canonical = normalize(category);
    register(new CategoryItemFactory(canonical), canonical);
  }

  private static String normalize(String category) {
    if (category == null || category.isBlank()) {
      throw new IllegalArgumentException("Empty category");
    }
    return category.trim().toUpperCase(Locale.ROOT);
  }

  private static final class ElectronicsFactory extends ItemFactory {
    @Override
    public Item create(String id, String name, String description, Seller owner) {
      return new Electronics(id, name, description, owner);
    }
  }

  private static final class ArtFactory extends ItemFactory {
    @Override
    public Item create(String id, String name, String description, Seller owner) {
      return new Art(id, name, description, owner);
    }
  }

  private static final class VehicleFactory extends ItemFactory {
    @Override
    public Item create(String id, String name, String description, Seller owner) {
      return new Vehicle(id, name, description, owner);
    }
  }

  private static final class CategoryItemFactory extends ItemFactory {
    private final String category;

    CategoryItemFactory(String category) {
      this.category = category;
    }

    @Override
    public Item create(String id, String name, String description, Seller owner) {
      return new CategoryItem(id, name, description, owner, category);
    }
  }

  private static final class CategoryItem extends Item {
    private final String category;

    CategoryItem(String id, String name, String description, Seller owner, String category) {
      super(id, name, description, 0, "");
      setSeller(owner);
      this.category = category;
    }

    @Override
    public String getCategory() {
      return category;
    }
  }
}
