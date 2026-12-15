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

  private void validateBidder(User user, AuctionListing a, LocalDateTime acceptedAt) {
    a.terms.requireBidder(user, acceptedAt);
  }

  // Kiểm tra phiên, quyền, giá và số dư trước khi chấp nhận rồi xử lý đặt giá tự động.
  JsonObject placeBid(User user, JsonObject p, LocalDateTime acceptedAt) {
    AuctionListing a = context.auction(p);
    validateBidder(user, a, acceptedAt);
    long amount = money(p, "amount");
    a.terms.requireMinimumBid(amount);
    if (wallets.availableForAuction(user, a) < amount) {
      throw error("INSUFFICIENT_FUNDS", "Insufficient available funds");
    }
    acceptBid(a, user, amount, false, acceptedAt);
    processAutoBids(a, acceptedAt);
    return obj("auction", context.snapshot(a), "bids", StateJsonMapper.historyJson(a));
  }

  private void acceptBid(
      AuctionListing a, User user, long amount, boolean automatic, LocalDateTime acceptedAt) {
    Auction previousAuction = a.terms;
    String previous = previousAuction.highestBidderId();
    long previousAmount = previousAuction.currentPrice();
    BidTransaction bid = new BidTransaction(context.id(), a.terms.id(), user.getUsername(),
        amount, acceptedAt, automatic);
    a.accept(bid, user.getId());
    if (!previous.isEmpty()) {
      wallets.log(
          context.state.users.get(previous),
          "BID_RELEASE",
          previousAmount,
          a.terms.id());
    }
    wallets.log(user, "BID_HOLD", amount, a.terms.id());
    LocalDateTime end = a.terms.endTime();
    LocalDateTime extended = ANTI_SNIPING.computeNewEndTime(end, acceptedAt);
    if (!end.equals(extended)) {
      a.transition(a.terms.status(), a.terms.settled(), extended);
      context.event("AUCTION_EXTENDED", a, "");
    }
    context.event("BID_PLACED", a, "");
  }

  private String ruleKey(User user, AuctionListing a) {
    return a.terms.id() + ":" + user.getId();
  }

  JsonObject rule(User u, AuctionListing a) {
    return context.collection("rules").getAsJsonObject(ruleKey(u, a));
  }

  JsonObject setAuto(User user, JsonObject p, LocalDateTime acceptedAt) {
    AuctionListing a = context.auction(p);
    validateBidder(user, a, acceptedAt);
    long max = money(p, "maxBid");
    long increment = money(p, "increment");
    a.terms.requireAutoBid(max, increment);
    if (wallets.availableForAuction(user, a) < max) {
      throw error("INSUFFICIENT_FUNDS", "Maximum exceeds available budget");
    }
    JsonObject r = obj(
        "id", context.id(),
        "auctionId", a.terms.id(),
        "userId", user.getId(),
        "username", user.getUsername(),
        "maxBid", max,
        "increment", increment,
        "createdAt", acceptedAt,
        "order", number(context.state.auxiliary, "version") + 1,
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
  private void processAutoBids(AuctionListing a, LocalDateTime acceptedAt) {
    List<JsonObject> rules =
        context.values("rules").stream()
            .filter(r -> text(r, "auctionId").equals(a.terms.id()))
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
      AuctionListing a, JsonObject rule, List<JsonObject> rules, LocalDateTime acceptedAt) {
    Auction auction = a.terms;
    if (!rule.get("active").getAsBoolean() || auction.isLeading(text(rule, "userId"))) {
      return false;
    }
    User user = context.state.users.get(text(rule, "userId"));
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
    if (price == max && earlierRuleHasSameLimit(rules, rule, a, max)) {
      markLimitReached(rule);
      return false;
    }
    if (wallets.availableForAuction(user, a) < price) {
      return false;
    }
    acceptBid(a, user, price, true, acceptedAt);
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
      List<JsonObject> rules, JsonObject current, AuctionListing auction, long max) {
    for (JsonObject other : rules) {
      if (other == current
          || !other.get("active").getAsBoolean()
          || number(other, "maxBid") != max) {
        continue;
      }
      User user = context.state.users.get(text(other, "userId"));
      if (wallets.availableForAuction(user, auction) >= max
          && number(other, "order") < number(current, "order")) {
        return true;
      }
    }
    return false;
  }
}
