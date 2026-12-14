package com.auction.server.service;

import static com.auction.server.service.AuctionContext.requireRole;
import static com.auction.server.service.AuctionContext.required;
import static com.auction.shared.JsonProtocol.text;

import com.auction.server.model.Auction;
import com.auction.server.model.AuctionStatus;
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
    for (AuctionListing data : context.state.auctions.values()) {
      if (data.deleted()) {
        continue;
      }
      Auction auction = data.terms;
      // Nếu cả giờ mở và giờ kết thúc đều đã qua, quyết toán ngay.
      if (auction.hasExpired(now)) {
        settle(data);
      } else if (auction.shouldStart(now)) {
        data.transition(AuctionStatus.RUNNING, false, auction.endTime());
        context.event("AUCTION_STARTED", data, "");
      }
    }
  }

  boolean hasDueTransition(LocalDateTime now) {
    for (AuctionListing data : context.state.auctions.values()) {
      if (data.deleted()) {
        continue;
      }
      Auction auction = data.terms;
      if (auction.hasExpired(now) || auction.shouldStart(now)) {
        return true;
      }
    }
    return false;
  }

  private void stopRules(AuctionListing auction) {
    String auctionId = auction.terms.id();
    for (JsonObject rule : context.values("rules")) {
      if (auctionId.equals(text(rule, "auctionId"))) {
        rule.addProperty("active", false);
      }
    }
  }

  private void settle(AuctionListing a) {
    stopRules(a);
    Auction auction = a.terms;
    String winner = auction.highestBidderId();
    if (!winner.isEmpty() && !auction.settled()) {
      User buyer = context.state.users.get(winner);
      User seller = context.state.users.get(auction.sellerId());
      long amount = auction.currentPrice();
      buyer.wallet().withdraw(amount);
      seller.wallet().deposit(amount);
      a.markPaid(context.now(), auction.endTime());
      wallets.log(buyer, "PAYMENT", amount, auction.id());
      wallets.log(seller, "SALE", amount, auction.id());
    } else {
      a.markFinished(auction.endTime());
    }
    context.event("AUCTION_FINISHED", a, "");
  }

  JsonObject cancel(User user, JsonObject p) {
    requireRole(user, Permission.MANAGE);
    AuctionListing a = context.auction(p);
    String reason = required(p, "reason", 1000);
    a.cancel(reason);
    stopRules(a);
    if (!a.terms.highestBidderId().isEmpty()) {
      wallets.log(
          context.state.users.get(a.terms.highestBidderId()),
          "BID_RELEASE",
          a.terms.currentPrice(),
          a.terms.id());
    }
    context.event("AUCTION_CANCELED", a, "");
    return context.snapshot(a);
  }
}
