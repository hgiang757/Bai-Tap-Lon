package com.auction.server.service;

import static com.auction.shared.JsonProtocol.isString;
import static com.auction.shared.JsonProtocol.obj;

import com.auction.server.exception.ApiException;
import com.auction.server.model.User;
import com.auction.server.model.User.Permission;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Giữ trạng thái đối tượng dùng chung và các sự kiện chờ phát. Mọi yêu cầu và lần cập nhật
 * theo lịch đều chạy dưới khóa của {@code AuctionService}. Khi giao dịch được hoàn tác,
 * lớp dịch vụ khôi phục các đối tượng ở đây để các lớp nghiệp vụ dùng đúng trạng thái hiện hành.
 */
final class AuctionContext {
  static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  static final long MAX_MONEY = 9_000_000_000_000L;
  AuctionState state = new AuctionState();
  List<JsonObject> events = new ArrayList<>();
  final Clock clock;

  AuctionContext(Clock clock) {
    this.clock = clock;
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
    return state.auxiliary.getAsJsonObject(name);
  }

  List<JsonObject> values(String name) {
    JsonObject records = collection(name);
    List<JsonObject> result = new ArrayList<>(records.size());
    for (var value : records.asMap().values()) {
      result.add(value.getAsJsonObject());
    }
    // Danh sách chỉ đọc, còn từng đối tượng vẫn là dữ liệu gốc trong state.
    return List.copyOf(result);
  }

  LocalDateTime now() {
    return LocalDateTime.ofInstant(clock.instant(), ZONE);
  }

  String id() {
    return UUID.randomUUID().toString();
  }

  AuctionListing auction(JsonObject p) {
    AuctionListing a = state.auctions.get(required(p, "auctionId", 100));
    if (a == null || a.deleted()) {
      throw error("NOT_FOUND", "Auction not found");
    }
    return a;
  }

  JsonObject snapshot(AuctionListing auction) {
    return StateJsonMapper.listingJson(auction, false);
  }

  void event(String type, AuctionListing auction, String userId) {
    long version = number(state.auxiliary, "version") + 1;
    state.auxiliary.addProperty("version", version);
    if (auction != null) {
      auction.metadata.addProperty("version", version);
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
            auction == null ? "" : auction.terms.id(),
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
