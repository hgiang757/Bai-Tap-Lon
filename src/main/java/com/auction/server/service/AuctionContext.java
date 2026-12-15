package com.auction.server.service;

import static com.auction.shared.JsonProtocol.isString;
import static com.auction.shared.JsonProtocol.obj;

import com.auction.server.exception.ApiException;
import com.auction.server.model.Admin;
import com.auction.server.model.Auction;
import com.auction.server.model.Bidder;
import com.auction.server.model.Seller;
import com.auction.server.model.User;
import com.auction.server.model.User.Permission;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Giữ trạng thái đối tượng dùng chung và các sự kiện chờ phát. Mọi yêu cầu và lần cập nhật
 * theo lịch đều chạy dưới khóa của {@code AuctionService}. Khi giao dịch được hoàn tác,
 * lớp dịch vụ khôi phục các đối tượng ở đây để các lớp nghiệp vụ dùng đúng trạng thái hiện hành.
 */
final class AuctionContext {
  static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  static final long MAX_MONEY = 9_000_000_000_000L;
  private Map<String, User> users = new LinkedHashMap<>();
  private Map<String, Auction> auctions = new LinkedHashMap<>();
  private Map<String, JsonObject> accountMetadata = new LinkedHashMap<>();
  private Map<String, JsonObject> auctionMetadata = new LinkedHashMap<>();
  private Map<String, JsonObject> bidExtras = new LinkedHashMap<>();
  private JsonObject auxiliary = obj("schemaVersion", 1, "version", 0L,
      "rules", new JsonObject(), "commands", new JsonObject(), "transactions", new JsonArray());
  List<JsonObject> events = new ArrayList<>();
  final Clock clock;

  AuctionContext(Clock clock) {
    this.clock = clock;
  }

  AuctionContext(Clock clock, JsonObject auxiliary) {
    this.clock = clock;
    this.auxiliary = auxiliary;
  }

  // Chỉ thay dữ liệu khi mapper đã dựng xong toàn bộ. Giữ đồng hồ và sự kiện của giao dịch.
  void replaceData(AuctionContext restored) {
    users = restored.users;
    auctions = restored.auctions;
    accountMetadata = restored.accountMetadata;
    auctionMetadata = restored.auctionMetadata;
    bidExtras = restored.bidExtras;
    auxiliary = restored.auxiliary;
  }

  User findUser(String id) {
    return users.get(id);
  }

  Collection<User> users() {
    return Collections.unmodifiableCollection(users.values());
  }

  Collection<Auction> auctions() {
    return Collections.unmodifiableCollection(auctions.values());
  }

  void addAuction(Auction auction, JsonObject metadata) {
    auctions.put(auction.id(), auction);
    auctionMetadata.put(auction.id(), metadata);
  }

  JsonObject metadata(Auction auction) {
    return auctionMetadata.get(auction.id());
  }

  JsonObject metadata(User user) {
    return accountMetadata.get(user.getId());
  }

  void rememberBidExtras(String id, JsonObject extra) {
    if (!extra.isEmpty()) {
      bidExtras.put(id, extra);
    }
  }

  JsonObject bidExtras(String id) {
    JsonObject extra = bidExtras.get(id);
    return extra == null ? null : extra.deepCopy();
  }

  JsonObject auxiliary() {
    return auxiliary;
  }

  User addAccount(String role, String id, String name, String hash, String email,
      long balance, JsonObject metadata) {
    User account = switch (role) {
      case "BIDDER" -> new Bidder(id, name, hash, email, balance);
      case "SELLER" -> new Seller(id, name, hash, email, balance);
      case "ADMIN" -> new Admin(id, name, hash, email, balance);
      default -> throw new IllegalArgumentException("Unknown role: " + role);
    };
    users.put(id, account);
    accountMetadata.put(id, metadata);
    return account;
  }

  User changeRole(User account, String role) {
    User replacement = addAccount(role, account.getId(), account.getUsername(),
        account.getPasswordHash(), account.getEmail(), account.wallet().balance(),
        accountMetadata.get(account.getId()));
    if (account.isLocked()) {
      replacement.lock();
    }
    for (Auction a : auctions.values()) {
      if (a.sellerId().equals(account.getId())) {
        a.item().setSeller(replacement instanceof Seller s ? s : null);
      }
    }
    return replacement;
  }

  static long number(JsonObject object, String field) {
    try {
      return com.auction.shared.JsonProtocol.number(object, field);
    } catch (IllegalArgumentException e) {
      throw new ApiException("VALIDATION_ERROR", "Expected integer: " + field, e);
    }
  }

  static ApiException error(String code, String message) {
    return new ApiException(code, message);
  }

  static String required(JsonObject p, String key, int max) {
    var value = p.get(key);
    if (!isString(value)) {
      throw error("VALIDATION_ERROR", "Invalid " + key);
    }
    String s = value.getAsString().strip();
    if (s.isEmpty() || s.length() > max) {
      throw error("VALIDATION_ERROR", "Invalid " + key);
    }
    return s;
  }

  static long money(JsonObject p, String key) {
    long n = number(p, key);
    if (n <= 0 || n > MAX_MONEY) {
      throw error("VALIDATION_ERROR", "Invalid money: " + key);
    }
    return n;
  }

  static void requireRole(User user, Permission permission) {
    if (!user.can(permission)) {
      throw error("FORBIDDEN", "Requires " + (permission == Permission.SELL ? "SELLER" : "ADMIN"));
    }
  }

  JsonObject collection(String name) {
    return auxiliary.getAsJsonObject(name);
  }

  List<JsonObject> values(String name) {
    JsonObject records = collection(name);
    List<JsonObject> result = new ArrayList<>(records.size());
    for (var value : records.asMap().values()) {
      result.add(value.getAsJsonObject());
    }
    // Danh sách chỉ đọc, còn từng đối tượng vẫn là dữ liệu gốc trong context.
    return List.copyOf(result);
  }

  LocalDateTime now() {
    return LocalDateTime.ofInstant(clock.instant(), ZONE);
  }

  String id() {
    return UUID.randomUUID().toString();
  }

  Auction auction(JsonObject p) {
    Auction a = auctions.get(required(p, "auctionId", 100));
    if (a == null || a.deleted()) {
      throw error("NOT_FOUND", "Auction not found");
    }
    return a;
  }

  JsonObject snapshot(Auction auction) {
    return StateJsonMapper.listingJson(this, auction, false);
  }

  void event(String type, Auction auction, String userId) {
    long version = number(auxiliary, "version") + 1;
    auxiliary.addProperty("version", version);
    if (auction != null) {
      metadata(auction).addProperty("version", version);
    }
    JsonObject emitted =
        obj(
            "type",
            "event",
            "event",
            type,
            "eventId",
            id(),
            "version",
            version,
            "serverTime",
            now(),
            "auctionId",
            auction == null ? "" : auction.id(),
            "userId",
            userId,
            "auction",
            auction == null ? JsonNull.INSTANCE : snapshot(auction));
    if (type.equals("BID_PLACED")) {
      emitted.add("bid", StateJsonMapper.bidJson(auction.bids().getLast()));
    }
    events.add(emitted);
  }
}
