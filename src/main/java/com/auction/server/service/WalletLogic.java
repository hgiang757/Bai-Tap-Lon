package com.auction.server.service;

import static com.auction.server.service.AuctionContext.MAX_MONEY;
import static com.auction.server.service.AuctionContext.error;
import static com.auction.server.service.AuctionContext.money;
import static com.auction.server.service.AuctionContext.number;
import static com.auction.shared.JsonProtocol.obj;
import static com.auction.shared.JsonProtocol.text;

import com.auction.server.model.User;
import com.auction.server.model.User.Permission;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** Tính tiền đang giữ, số dư khả dụng và ghi lịch sử ví trong giao dịch của dịch vụ. */
final class WalletLogic {
  private final AuctionContext context;

  WalletLogic(AuctionContext context) {
    this.context = context;
  }

  // Tiền khả dụng = tổng số dư - tiền giữ ở các phiên đang dẫn đầu.
  JsonObject wallet(User user) {
    long total = user.wallet().balance();
    long held = heldBalance(user.getId());
    return obj(
        "balance", total,
        "held", held,
        "available", total - held,
        "version", number(context.state.auxiliary, "version"));
  }

  long heldBalance(String userId) {
    long totalHeld = 0;
    for (AuctionListing listing : context.state.auctions.values()) {
      var auction = listing.terms;
      // heldBy trả về giá đang giữ nếu người dùng dẫn đầu phiên chưa quyết toán.
      totalHeld += auction.heldBy(userId);
    }
    return totalHeld;
  }

  long availableForAuction(User user, AuctionListing listing) {
    String userId = user.getId();
    var auction = listing.terms;
    long available = user.wallet().balance() - heldBalance(userId);

    // Khi nâng giá ở phiên mình đang dẫn, người dùng được dùng lại khoản đã giữ ở phiên này.
    if (auction.isLeading(userId)) {
      available += auction.currentPrice();
    }
    return available;
  }

  void log(User user, String type, long amount, String auctionId) {
    String userId = user.getId();
    JsonObject transaction = obj(
        "id", context.id(),
        "username", user.getUsername(),
        "userId", userId,
        "type", type,
        "amount", amount,
        "balanceAfter", user.wallet().balance(),
        "timestamp", context.now(),
        "status", "Thành công",
        "note", "",
        "auctionId", auctionId);
    context.state.auxiliary.getAsJsonArray("transactions").add(transaction);
    context.event("WALLET_CHANGED", null, userId);
  }

  JsonArray history(User user) {
    String userId = user.getId();
    JsonArray transactions = context.state.auxiliary.getAsJsonArray("transactions");
    JsonArray userHistory = new JsonArray();

    // Duyệt từ cuối để giao dịch mới nhất xuất hiện trước.
    for (int i = transactions.size() - 1; i >= 0; i--) {
      JsonObject transaction = transactions.get(i).getAsJsonObject();
      if (text(transaction, "userId").equals(userId)) {
        userHistory.add(transaction.deepCopy());
      }
    }
    return userHistory;
  }

  JsonObject transfer(User user, JsonObject p, boolean deposit) {
    if (!user.can(Permission.PARTICIPATE)) {
      throw error("FORBIDDEN", "Admin cannot use participant wallet");
    }
    long amount = money(p, "amount");
    long balance = user.wallet().balance();
    if (deposit && amount < 10_000) {
      throw error("VALIDATION_ERROR", "Minimum deposit is 10000 VND");
    }
    if (!deposit && amount > balance - heldBalance(user.getId())) {
      throw error("INSUFFICIENT_FUNDS", "Insufficient available funds");
    }
    if (deposit && balance > MAX_MONEY - amount) {
      throw error("WALLET_LIMIT_EXCEEDED", "Wallet limit exceeded");
    }
    if (deposit) {
      user.wallet().deposit(amount);
    } else {
      user.wallet().withdraw(amount);
    }
    log(user, deposit ? "DEPOSIT" : "WITHDRAW", amount, "");
    return wallet(user);
  }
}
