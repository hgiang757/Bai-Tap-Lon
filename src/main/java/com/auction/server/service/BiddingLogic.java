package com.auction.server.service;

import static com.auction.server.service.AuctionContext.error;
import static com.auction.server.service.AuctionContext.money;
import static com.auction.server.service.AuctionContext.number;
import static com.auction.shared.JsonProtocol.obj;
import static com.auction.shared.JsonProtocol.text;

import com.auction.server.model.Auction;
import com.auction.server.model.BidTransaction;
import com.auction.server.model.User;
import com.google.gson.JsonObject;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/** Dùng chung quy tắc chấp nhận giá, giữ tiền và gia hạn cho đặt giá tay và tự động. */
final class BiddingLogic {
  private static final AntiSnipingPolicy ANTI_SNIPING = new AntiSnipingPolicy();
  private final AuctionContext context;
  private final WalletLogic wallets;

  BiddingLogic(AuctionContext context, WalletLogic wallets) {
    this.context = context;
    this.wallets = wallets;
  }

  private void validateBidder(User user, Auction a, LocalDateTime acceptedAt) {
    a.requireBidder(user, acceptedAt);
  }

  // Kiểm tra phiên, quyền, giá và số dư trước khi chấp nhận rồi xử lý đặt giá tự động.
  JsonObject placeBid(User user, JsonObject p, LocalDateTime acceptedAt) {
    Auction a = context.auction(p);
    validateBidder(user, a, acceptedAt);
    long amount = money(p, "amount");
    a.requireMinimumBid(amount);
    if (wallets.availableForAuction(user, a) < amount) {
      throw error("INSUFFICIENT_FUNDS", "Insufficient available funds");
    }
    acceptBid(a, user, amount, false, acceptedAt);
    processAutoBids(a, acceptedAt);
    return obj("auction", context.snapshot(a), "bids", StateJsonMapper.historyJson(context, a));
  }

  private void acceptBid(
      Auction a, User user, long amount, boolean automatic, LocalDateTime acceptedAt) {
    String previous = a.highestBidderId();
    long previousAmount = a.currentPrice();
    BidTransaction bid = new BidTransaction(context.id(), a.id(), user.getUsername(),
        amount, acceptedAt, automatic);
    a.acceptBid(user, bid);
    if (!previous.isEmpty()) {
      wallets.log(
          context.findUser(previous),
          "BID_RELEASE",
          previousAmount,
          a.id());
    }
    wallets.log(user, "BID_HOLD", amount, a.id());
    LocalDateTime end = a.endTime();
    LocalDateTime extended = ANTI_SNIPING.computeNewEndTime(end, acceptedAt);
    if (!end.equals(extended)) {
      a.extend(extended);
      context.event("AUCTION_EXTENDED", a, "");
    }
    context.event("BID_PLACED", a, "");
  }

  private String ruleKey(User user, Auction a) {
    return a.id() + ":" + user.getId();
  }

  JsonObject rule(User u, Auction a) {
    return context.collection("rules").getAsJsonObject(ruleKey(u, a));
  }

  JsonObject setAuto(User user, JsonObject p, LocalDateTime acceptedAt) {
    Auction a = context.auction(p);
    validateBidder(user, a, acceptedAt);
    long max = money(p, "maxBid");
    long increment = money(p, "increment");
    a.requireAutoBid(max, increment);
    if (wallets.availableForAuction(user, a) < max) {
      throw error("INSUFFICIENT_FUNDS", "Maximum exceeds available budget");
    }
    JsonObject r = obj(
        "id", context.id(),
        "auctionId", a.id(),
        "userId", user.getId(),
        "username", user.getUsername(),
        "maxBid", max,
        "increment", increment,
        "createdAt", acceptedAt,
        "order", number(context.auxiliary(), "version") + 1,
        "active", true,
        "limitReached", false,
        "autoCount", 0);
    JsonObject existing = rule(user, a);
    if (existing != null) {
      // Cập nhật cấu hình đặt giá và bảo toàn các trường mở rộng đã lưu.
      r.entrySet().forEach(field -> existing.add(field.getKey(), field.getValue()));
      r = existing;
    }
    context.collection("rules").add(ruleKey(user, a), r);
    context.event("AUTO_BID_CHANGED", a, user.getId());
    processAutoBids(a, acceptedAt);
    return r.deepCopy();
  }

  // Mỗi vòng chọn một lượt đặt giá hợp lệ theo thứ tự đăng ký.
  private void processAutoBids(Auction a, LocalDateTime acceptedAt) {
    List<JsonObject> rules =
        context.values("rules").stream()
            .filter(r -> text(r, "auctionId").equals(a.id()))
            .sorted(Comparator.comparingLong(r -> number(r, "order")))
            .toList();
    Map<JsonObject, Integer> priority = new IdentityHashMap<>();
    for (int i = 0; i < rules.size(); i++) {
      priority.put(rules.get(i), i);
    }
    PriorityQueue<JsonObject> registered =
        new PriorityQueue<>(Comparator.comparingInt(priority::get));
    registered.addAll(rules);
    for (int round = 0; round < 10_000; round++) {
      boolean placed = false;
      // Lấy cấu hình theo độ ưu tiên vì bộ lặp của hàng đợi không bảo đảm thứ tự đó.
      // Chỉ số giữ thứ tự cũ khi các cấu hình đã lưu có cùng độ ưu tiên.
      PriorityQueue<JsonObject> candidates = new PriorityQueue<>(registered);
      while (!candidates.isEmpty()) {
        JsonObject r = candidates.remove();
        if (!tryAutoBid(a, r, rules, acceptedAt)) {
          continue;
        }
        placed = true;
        break;
      }
      if (!placed) {
        return;
      }
    }
    // Hoàn tác giao dịch nếu chưa xử lý hết lượt cạnh tranh tự động.
    throw error("AUTO_BID_LIMIT", "Too many auto-bid rounds; increase the increment");
  }

  // Một quy tắc chỉ đặt được một lượt mỗi vòng. Vòng sau sẽ đọc lại giá mới.
  private boolean tryAutoBid(
      Auction auction, JsonObject rule, List<JsonObject> rules, LocalDateTime acceptedAt) {
    if (!rule.get("active").getAsBoolean() || auction.isLeading(text(rule, "userId"))) {
      return false;
    }
    User user = context.findUser(text(rule, "userId"));
    long minimum = auction.minimumNextBid();
    long max = number(rule, "maxBid");
    if (minimum > max) {
      markLimitReached(rule);
      return false;
    }
    if (!user.isActive() || !user.can(User.Permission.PARTICIPATE)) {
      rule.addProperty("active", false);
      return false;
    }
    long price = Math.min(max, auction.currentPrice() + number(rule, "increment"));
    if (price == max && earlierRuleHasSameLimit(rules, rule, auction, max)) {
      markLimitReached(rule);
      return false;
    }
    if (wallets.availableForAuction(user, auction) < price) {
      return false;
    }
    acceptBid(auction, user, price, true, acceptedAt);
    rule.addProperty("autoCount", number(rule, "autoCount") + 1);
    if (price == max) {
      markLimitReached(rule);
    }
    return true;
  }

  private static void markLimitReached(JsonObject rule) {
    rule.addProperty("active", false);
    rule.addProperty("limitReached", true);
  }

  // Khi cùng giá trần, ưu tiên quy tắc đăng ký trước nếu ví vẫn đủ tiền.
  private boolean earlierRuleHasSameLimit(
      List<JsonObject> rules, JsonObject current, Auction auction, long max) {
    for (JsonObject other : rules) {
      if (other == current
          || !other.get("active").getAsBoolean()
          || number(other, "maxBid") != max) {
        continue;
      }
      User user = context.findUser(text(other, "userId"));
      if (wallets.availableForAuction(user, auction) >= max
          && number(other, "order") < number(current, "order")) {
        return true;
      }
    }
    return false;
  }
}
