package com.auction.server.service;

import static com.auction.server.service.AuctionContext.requireRole;
import static com.auction.server.service.AuctionContext.required;
import static com.auction.shared.JsonProtocol.text;

import com.auction.server.model.Auction;
import com.auction.server.model.User;
import com.auction.server.model.User.Permission;
import com.google.gson.JsonObject;
import java.time.LocalDateTime;

/** Cập nhật trạng thái theo giờ máy chủ, quyết toán một lần và xử lý yêu cầu hủy phiên. */
final class SettlementLogic {
  private final AuctionContext context;
  private final WalletLogic wallets;

  SettlementLogic(AuctionContext context, WalletLogic wallets) {
    this.context = context;
    this.wallets = wallets;
  }

  // Dùng giờ máy chủ để mở và kết thúc phiên, sau đó quyết toán một lần.
  void refreshAuctions(LocalDateTime now) {
    for (Auction auction : context.auctions()) {
      if (auction.deleted()) {
        continue;
      }
      // Nếu cả giờ mở và giờ kết thúc đều đã qua, quyết toán ngay.
      if (auction.hasExpired(now)) {
        settle(auction);
      } else if (auction.shouldStart(now)) {
        auction.start(now);
        context.event("AUCTION_STARTED", auction, "");
      }
    }
  }

  boolean hasDueTransition(LocalDateTime now) {
    for (Auction auction : context.auctions()) {
      if (auction.deleted()) {
        continue;
      }
      if (auction.hasExpired(now) || auction.shouldStart(now)) {
        return true;
      }
    }
    return false;
  }

  private void stopRules(Auction auction) {
    String auctionId = auction.id();
    for (JsonObject rule : context.values("rules")) {
      if (auctionId.equals(text(rule, "auctionId"))) {
        rule.addProperty("active", false);
      }
    }
  }

  private void settle(Auction auction) {
    stopRules(auction);
    String winner = auction.highestBidderId();
    if (!winner.isEmpty() && !auction.settled()) {
      User buyer = context.findUser(winner);
      User seller = context.findUser(auction.sellerId());
      long amount = auction.currentPrice();
      buyer.wallet().withdraw(amount);
      seller.wallet().deposit(amount);
      auction.markPaid(context.now());
      wallets.log(buyer, "PAYMENT", amount, auction.id());
      wallets.log(seller, "SALE", amount, auction.id());
    } else {
      auction.markFinished();
    }
    context.event("AUCTION_FINISHED", auction, "");
  }

  JsonObject cancel(User user, JsonObject p) {
    requireRole(user, Permission.MANAGE);
    Auction a = context.auction(p);
    String reason = required(p, "reason", 1000);
    a.cancel(reason);
    stopRules(a);
    if (!a.highestBidderId().isEmpty()) {
      wallets.log(
          context.findUser(a.highestBidderId()),
          "BID_RELEASE",
          a.currentPrice(),
          a.id());
    }
    context.event("AUCTION_CANCELED", a, "");
    return context.snapshot(a);
  }
}
