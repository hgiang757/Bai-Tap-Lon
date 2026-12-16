package com.auction.server.model;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Chọn lớp khởi tạo theo danh mục và giao việc tạo sản phẩm cho lớp đó. */
public abstract class ItemFactory {
  private static final Map<String, ItemFactory> REGISTRY = new HashMap<>();

  static {
    register(new ElectronicsFactory(), "ELECTRONICS");
    register(new ArtFactory(), "ART");
    register(new VehicleFactory(), "VEHICLE");
    registerCategory("JEWELRY");
    registerCategory("REAL_ESTATE");
    registerCategory("OTHER");
  }

  /** Tạo sản phẩm khi đăng bán hoặc đổi danh mục. */
  public final Item create(String id, String name, String description, long startingPrice,
      Seller owner) {
    return createItem(id, name, description, startingPrice, owner, Item.Source.NEW);
  }

  /** Dựng lại sản phẩm từ dữ liệu đã lưu khi khởi động hoặc hoàn tác giao dịch. */
  public final Item restore(String id, String name, String description, long startingPrice,
      Seller owner) {
    return createItem(id, name, description, startingPrice, owner, Item.Source.SAVED);
  }

  /** Mỗi factory con quyết định lớp sản phẩm cụ thể cho cả hai luồng. */
  protected abstract Item createItem(String id, String name, String description,
      long startingPrice, Seller owner, Item.Source source);

  /** Chuẩn hóa mã danh mục trước khi tra cứu factory. */
  public static synchronized ItemFactory forCategory(String category) {
    ItemFactory factory = REGISTRY.get(normalize(category));
    if (factory == null) {
      throw new IllegalArgumentException("Unknown category");
    }
    return factory;
  }

  /** Kiểm tra mã chính thức dùng trong yêu cầu và dữ liệu lưu của server. */
  public static synchronized boolean isCanonicalCategory(String category) {
    return REGISTRY.containsKey(category);
  }

  /** Đăng ký factory khi khởi động; item tạo ra phải trả về mã danh mục chính thức. */
  public static synchronized void register(ItemFactory factory, String category) {
    String canonical = normalize(category);
    if (REGISTRY.containsKey(canonical)) {
      throw new IllegalArgumentException("Category already registered: " + canonical);
    }
    REGISTRY.put(canonical, Objects.requireNonNull(factory));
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
    protected Item createItem(String id, String name, String description,
        long startingPrice, Seller owner, Item.Source source) {
      return new Electronics(id, name, description, startingPrice, owner, source);
    }
  }

  private static final class ArtFactory extends ItemFactory {
    @Override
    protected Item createItem(String id, String name, String description,
        long startingPrice, Seller owner, Item.Source source) {
      return new Art(id, name, description, startingPrice, owner, source);
    }
  }

  private static final class VehicleFactory extends ItemFactory {
    @Override
    protected Item createItem(String id, String name, String description,
        long startingPrice, Seller owner, Item.Source source) {
      return new Vehicle(id, name, description, startingPrice, owner, source);
    }
  }

  private static final class CategoryItemFactory extends ItemFactory {
    private final String category;

    CategoryItemFactory(String category) {
      this.category = category;
    }

    @Override
    protected Item createItem(String id, String name, String description,
        long startingPrice, Seller owner, Item.Source source) {
      return new CategoryItem(id, name, description, startingPrice, owner, source, category);
    }
  }

  private static final class CategoryItem extends Item {
    private final String category;

    CategoryItem(String id, String name, String description, long startingPrice,
        Seller owner, Source source, String category) {
      super(id, name, description, startingPrice, owner, source);
      this.category = category;
    }

    @Override
    public String getCategory() {
      return category;
    }
  }
}
