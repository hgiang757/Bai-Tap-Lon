package com.auction.server.service;

import static com.auction.server.service.AuctionContext.error;
import static com.auction.server.service.AuctionContext.money;
import static com.auction.server.service.AuctionContext.requireRole;
import static com.auction.server.service.AuctionContext.required;
import static com.auction.shared.JsonProtocol.isString;
import static com.auction.shared.JsonProtocol.obj;
import static com.auction.shared.JsonProtocol.text;

import com.auction.server.exception.ApiException;
import com.auction.server.model.Auction;
import com.auction.server.model.Item;
import com.auction.server.model.ItemFactory;
import com.auction.server.model.Seller;
import com.auction.server.model.User;
import com.auction.server.model.User.Permission;
import com.auction.shared.ProductImage;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Locale;

/** Quản lý sản phẩm, kiểm tra dữ liệu và xử lý ảnh theo lược đồ đấu giá hiện có. */
final class ProductLogic {
  private final AuctionContext context;

  ProductLogic(AuctionContext context) {
    this.context = context;
  }

  JsonArray listAuctions(JsonObject p, String sellerId) {
    JsonArray list = new JsonArray();
    String status = text(p, "status");
    String query = text(p, "search").toLowerCase(Locale.ROOT);
    String category = text(p, "category");
    for (AuctionListing a : context.state.auctions.values()) {
      if (a.deleted()
          || (sellerId != null && !sellerId.equals(a.terms.sellerId()))) {
        continue;
      }
      if ((!status.isEmpty() && !status.equals(a.terms.status().name()))
          || (!category.isEmpty() && !category.equals(a.item.getCategory()))) {
        continue;
      }

      // Từ khóa có thể khớp tên sản phẩm hoặc tên người bán.
      Seller itemSeller = a.item.getSeller();
      String sellerName =
          itemSeller != null ? itemSeller.getUsername() : text(a.metadata, "sellerUsername");
      String searchable = a.item.getName() + " " + sellerName;
      if (searchable.toLowerCase(Locale.ROOT).contains(query)) {
        list.add(context.snapshot(a));
      }
    }
    return list;
  }

  private static Seller requireSeller(User user) {
    requireRole(user, Permission.SELL);
    if (user instanceof Seller seller) {
      return seller;
    }
    throw error("FORBIDDEN", "Requires SELLER");
  }

  Seller owner(User user, AuctionListing a) {
    Seller seller = requireSeller(user);
    if (!a.item.isOwnedBy(seller)) {
      throw error("FORBIDDEN", "Not your product");
    }
    return seller;
  }

  void editable(AuctionListing a) {
    a.terms.requireEditable();
  }

  // Sản phẩm và phiên: kiểm tra danh mục, giá, thời gian, ảnh và quyền sở hữu.
  private record ImageInput(String encoded, String type) {}

  private record ProductInput(String name, String description, String category, long startingPrice,
      long minBidStep, LocalDateTime start, LocalDateTime end, String status, ImageInput image) {
    Auction newAuction(String id, String sellerId, Item item) {
      return new Auction(id, sellerId, item.getStartingPrice(), minBidStep, status, start, end);
    }
  }

  private ProductInput validateProduct(JsonObject p) {
    final String category = required(p, "category", 30);
    if (!ItemFactory.isCanonicalCategory(category)) {
      throw error("VALIDATION_ERROR", "Unknown category");
    }
    final String name = productText(p, "name");
    final String description = productText(p, "description");
    final long startingPrice = money(p, "startingPrice");
    final long minBidStep = money(p, "minBidStep");
    boolean immediate = startNow(p);
    LocalDateTime end = dateTime(p, "endTime");
    LocalDateTime scheduled = immediate ? null : dateTime(p, "startTime");
    final ImageInput image = readImage(p);

    LocalDateTime now = context.now();
    LocalDateTime start = immediate ? now : scheduled;
    if (!end.isAfter(start)) {
      throw error("VALIDATION_ERROR", "End must be after start");
    }
    if (!immediate && start.isBefore(now)) {
      throw error("VALIDATION_ERROR", "Start time has passed");
    }
    if (Duration.between(start, end).compareTo(Duration.ofDays(365)) > 0) {
      throw error("VALIDATION_ERROR", "Auction duration exceeds 365 days");
    }
    String status = start.isAfter(now) ? "OPEN" : "RUNNING";
    return new ProductInput(name, description, category, startingPrice, minBidStep, start, end,
        status, image);
  }

  private static LocalDateTime dateTime(JsonObject p, String field) {
    try {
      LocalDateTime value = LocalDateTime.parse(required(p, field, 40));
      if (value.getYear() < 1 || value.getYear() > 9999) {
        throw error("VALIDATION_ERROR", "Invalid " + field);
      }
      return value;
    } catch (DateTimeParseException e) {
      throw new ApiException("VALIDATION_ERROR", "Invalid " + field, e);
    }
  }

  private static boolean startNow(JsonObject p) {
    var value = p.get("startNow");
    if (value == null) {
      return false;
    }
    if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
      throw error("VALIDATION_ERROR", "Invalid startNow");
    }
    return value.getAsBoolean();
  }

  private static ImageInput readImage(JsonObject p) {
    var value = p.get("imageBase64");
    if (value == null) {
      return null;
    }
    if (!isString(value)) {
      throw error("VALIDATION_ERROR", "Invalid image encoding");
    }
    String encoded = value.getAsString();
    String format = "";
    if (encoded.length() > (ProductImage.MAX_BYTES + 2) / 3 * 4) {
      throw error("VALIDATION_ERROR", "Image must be smaller than 5 MB");
    }
    if (!encoded.isEmpty()) {
      try {
        format = ProductImage.format(Base64.getDecoder().decode(encoded));
      } catch (IllegalArgumentException e) {
        throw new ApiException("VALIDATION_ERROR", "Invalid image encoding", e);
      } catch (IOException e) {
        throw new ApiException("VALIDATION_ERROR", "Invalid image", e);
      }
    }
    return new ImageInput(encoded, format);
  }

  private static String productText(JsonObject payload, String field) {
    var value = payload.get(field);
    return isString(value) ? value.getAsString().strip() : "";
  }

  private Item createItem(ProductInput fields, String id, Seller owner) {
    String category = fields.category();
    Item item = ItemFactory.forCategory(category).create(id, fields.name(),
        fields.description(), owner);
    if (!category.equals(item.getCategory())) {
      throw error("VALIDATION_ERROR", "Item factory returned a different category");
    }
    return item;
  }

  private void updateDetails(Item item, ProductInput input) {
    item.updateDetails(input.name(), input.description(), input.startingPrice());
    if (input.image() != null) {
      item.setImage(input.image().encoded(), input.image().type());
    }
  }

  JsonObject createAuction(User user, JsonObject p) {
    Seller seller = requireSeller(user);
    ProductInput fields = validateProduct(p);
    String id = context.id();
    Item item = createItem(fields, context.id(), seller);
    updateDetails(item, fields);
    Auction terms = fields.newAuction(id, seller.getId(), item);
    AuctionListing listing = new AuctionListing(terms, item,
        obj("sellerUsername", item.getSeller().getUsername(),
            "highestBidderUsername", "", "deleted", false));
    context.state.auctions.put(id, listing);
    context.event("AUCTION_CREATED", listing, "");
    return context.snapshot(listing);
  }

  JsonObject updateAuction(User user, JsonObject p) {
    AuctionListing listing = context.auction(p);
    Seller seller = owner(user, listing);
    editable(listing);
    ProductInput fields = validateProduct(p);
    Item item = listing.item;
    // Chỉ đổi instance khi đổi loại sản phẩm; ID và ảnh cũ vẫn thuộc cùng sản phẩm.
    if (!item.getCategory().equals(fields.category())) {
      Item replacement = createItem(fields, item.getId(), seller);
      replacement.setImage(item.imageBase64(), item.imageType());
      item = replacement;
    }
    updateDetails(item, fields);
    listing.item = item;
    listing.terms = fields.newAuction(listing.terms.id(), seller.getId(), item);
    context.event("AUCTION_UPDATED", listing, "");
    return context.snapshot(listing);
  }
}
