package com.auction.server.service;

import static com.auction.shared.JsonProtocol.isString;
import static com.auction.shared.JsonProtocol.obj;
import static com.auction.shared.JsonProtocol.text;

import com.auction.server.dao.AuctionJsonMapper;
import com.auction.server.exception.ApiException;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Giữ bản chụp trạng thái dùng chung và các sự kiện chờ phát. Mọi yêu cầu và lần cập nhật
 * theo lịch đều chạy dưới khóa của {@code AuctionService}. Khi giao dịch được hoàn tác,
 * lớp dịch vụ thay bản chụp ở đây để các lớp nghiệp vụ dùng đúng trạng thái hiện hành.
 */
final class AuctionContext {
  static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  static final long MAX_MONEY = 9_000_000_000_000L;
  JsonObject state;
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

  static void requireRole(JsonObject user, String role) {
    if (!text(user, "role").equals(role)) {
      throw error("FORBIDDEN", "Requires " + role);
    }
  }

  JsonObject collection(String name) {
    return state.getAsJsonObject(name);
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

  JsonObject auction(JsonObject p) {
    JsonObject a = collection("auctions").getAsJsonObject(required(p, "auctionId", 100));
    if (a == null || a.get("deleted").getAsBoolean()) {
      throw error("NOT_FOUND", "Auction not found");
    }
    return a;
  }

  JsonObject snapshot(JsonObject a) {
    JsonObject copy = a.deepCopy();
    copy.remove("bids");
    copy.remove("imageBase64");
    copy.addProperty("hasImage", !text(a, "imageBase64").isEmpty());
    copy.addProperty("minNextBid", AuctionJsonMapper.auction(a).minimumNextBid());
    return copy;
  }

  void event(String type, JsonObject auction, String userId) {
    long version = number(state, "version") + 1;
    state.addProperty("version", version);
    if (auction != null) {
      auction.addProperty("version", version);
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
            auction == null ? "" : text(auction, "id"),
            "userId",
            userId,
            "auction",
            auction == null ? JsonNull.INSTANCE : snapshot(auction));
    if (type.equals("BID_PLACED")) {
      JsonArray bids = auction.getAsJsonArray("bids");
      emitted.add("bid", bids.get(bids.size() - 1).deepCopy());
    }
    events.add(emitted);
  }
}
