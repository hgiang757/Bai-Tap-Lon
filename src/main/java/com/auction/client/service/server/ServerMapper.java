package com.auction.client.service.server;

import com.auction.client.model.Auction;
import com.auction.client.model.AuctionStatus;
import com.auction.client.model.AutoBid;
import com.auction.client.model.Bid;
import com.auction.client.model.Item;
import com.auction.client.model.Transaction;
import com.auction.client.model.TransactionType;
import com.auction.client.model.User;
import com.auction.client.model.UserRole;
import com.google.gson.JsonObject;
import java.time.LocalDateTime;

final class ServerMapper {
  private ServerMapper() {}

  static String text(JsonObject json, String key) {
    return !json.has(key) || json.get(key).isJsonNull() ? "" : json.get(key).getAsString();
  }

  static long longValue(JsonObject json, String key) {
    return json.get(key).getAsLong();
  }

  static LocalDateTime time(JsonObject json, String key) {
    return LocalDateTime.parse(text(json, key));
  }

  static User user(JsonObject json) {
    return new User(
        text(json, "id"),
        text(json, "username"),
        text(json, "fullName"),
        text(json, "email"),
        UserRole.valueOf(text(json, "role")),
        longValue(json, "balance"));
  }

  static Auction auction(JsonObject json) {
    Item item =
        new Item(
            text(json, "itemId"),
            text(json, "name"),
            text(json, "description"),
            text(json, "category"),
            longValue(json, "startingPrice"),
            text(json, "sellerUsername"));
    String highestBidder = text(json, "highestBidderUsername");
    Auction auction =
        new Auction(
            text(json, "id"),
            item,
            text(json, "sellerUsername"),
            longValue(json, "currentPrice"),
            highestBidder.isBlank() ? null : highestBidder,
            AuctionStatus.valueOf(text(json, "status")),
            time(json, "startTime"),
            time(json, "endTime"),
            longValue(json, "minBidStep"));
    auction.setTotalBids((int) longValue(json, "totalBids"));
    auction.setCancellationReason(text(json, "cancellationReason"));
    return auction;
  }

  static Bid bid(JsonObject json) {
    return new Bid(
        text(json, "id"),
        text(json, "auctionId"),
        text(json, "bidderUsername"),
        longValue(json, "amount"),
        time(json, "timestamp"),
        json.get("auto").getAsBoolean());
  }

  static AutoBid auto(JsonObject json) {
    AutoBid rule =
        new AutoBid(
            text(json, "id"),
            text(json, "auctionId"),
            text(json, "username"),
            longValue(json, "maxBid"),
            longValue(json, "increment"),
            time(json, "createdAt"));
    rule.restoreState(
        json.get("active").getAsBoolean(),
        json.get("limitReached").getAsBoolean(),
        (int) longValue(json, "autoCount"));
    return rule;
  }

  static Transaction transaction(JsonObject json) {
    return new Transaction(
        text(json, "id"),
        text(json, "username"),
        TransactionType.valueOf(text(json, "type")),
        longValue(json, "amount"),
        longValue(json, "balanceAfter"),
        time(json, "timestamp"),
        text(json, "status"),
        text(json, "note"),
        text(json, "auctionId"));
  }
}
