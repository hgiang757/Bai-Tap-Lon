package com.auction.server.service;

import com.auction.server.dao.AuctionJsonMapper;
import com.auction.server.model.Auction;
import com.auction.server.model.AuctionStatus;
import com.auction.server.model.BidTransaction;
import com.auction.server.model.Item;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Phiên trong RAM: giữ cùng sản phẩm khi luật đấu giá trả về bản chụp giá kế tiếp. */
final class AuctionListing {
  Auction terms;
  Item item;
  final JsonObject metadata;
  private final List<BidTransaction> bids = new ArrayList<>();
  private final Map<String, JsonObject> bidExtras = new HashMap<>();

  AuctionListing(Auction terms, Item item, JsonObject metadata) {
    this.terms = terms;
    this.item = item;
    this.metadata = metadata;
  }

  void accept(BidTransaction bid, String bidderId) {
    terms = terms.withBid(bidderId, bid.amount());
    bids.add(bid);
    metadata.addProperty("highestBidderUsername", bid.bidderUsername());
  }

  void transition(AuctionStatus status, boolean settled, LocalDateTime end) {
    terms = new Auction(terms.id(), terms.sellerId(), terms.currentPrice(), terms.minBidStep(),
        status, terms.startTime(), end, terms.highestBidderId(), terms.totalBids(), settled);
  }

  void markPaid(LocalDateTime paidAt, LocalDateTime end) {
    metadata.addProperty("paidAt", paidAt.toString());
    transition(AuctionStatus.PAID, true, end);
  }

  void markFinished(LocalDateTime end) {
    transition(AuctionStatus.FINISHED, true, end);
  }

  void cancel(String reason) {
    terms.requireCancelable();
    transition(AuctionStatus.CANCELED, true, terms.endTime());
    metadata.addProperty("cancellationReason", reason);
  }

  void markDeleted() {
    metadata.addProperty("deleted", true);
  }

  void restoreBid(BidTransaction bid, JsonObject extra) {
    bids.add(bid);
    if (!extra.isEmpty()) {
      bidExtras.put(bid.id(), extra);
    }
  }

  List<BidTransaction> recentBids(int limit) {
    return List.copyOf(bids.subList(Math.max(0, bids.size() - limit), bids.size()));
  }

  JsonArray history() {
    JsonArray out = new JsonArray();
    for (BidTransaction bid : bids) {
      JsonObject json = AuctionJsonMapper.bid(bid);
      JsonObject extra = bidExtras.get(bid.id());
      if (extra != null) {
        extra.deepCopy().entrySet().forEach(e -> json.add(e.getKey(), e.getValue()));
      }
      out.add(json);
    }
    return out;
  }

  JsonObject latestBid() {
    return AuctionJsonMapper.bid(bids.getLast());
  }

  boolean deleted() {
    return metadata.get("deleted").getAsBoolean();
  }
}
