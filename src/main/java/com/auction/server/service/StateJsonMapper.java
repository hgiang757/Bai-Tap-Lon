package com.auction.server.service;

import static com.auction.shared.JsonProtocol.number;
import static com.auction.shared.JsonProtocol.obj;
import static com.auction.shared.JsonProtocol.text;

import com.auction.server.model.Auction;
import com.auction.server.model.AuctionStatus;
import com.auction.server.model.BidTransaction;
import com.auction.server.model.Item;
import com.auction.server.model.ItemFactory;
import com.auction.server.model.Seller;
import com.auction.server.model.User;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.time.LocalDateTime;
import java.util.List;

/** Chuyển giữa các đối tượng đang chạy và JSON schemaVersion=1, kể cả trường mở rộng. */
final class StateJsonMapper {
  private StateJsonMapper() {}

  static AuctionState restore(JsonObject saved) {
    AuctionState state = new AuctionState(saved.deepCopy());
    var accounts = state.auxiliary.remove("users").getAsJsonObject();
    for (var entry : accounts.entrySet()) {
      readAccount(state, entry.getValue().getAsJsonObject());
    }
    var listings = state.auxiliary.remove("auctions").getAsJsonObject();
    for (var entry : listings.entrySet()) {
      JsonObject data = entry.getValue().getAsJsonObject();
      Auction terms = readAuction(data);
      User owner = state.users.get(terms.sellerId());
      Item item = ItemFactory.forCategory(text(data, "category")).create(text(data, "itemId"),
          text(data, "name"), text(data, "description"), owner instanceof Seller s ? s : null);
      item.setImage(text(data, "imageBase64"), text(data, "imageType"));
      item.restoreStartingPrice(number(data, "startingPrice"));
      var listing = new AuctionListing(terms, item, data);
      for (var bid : data.remove("bids").getAsJsonArray()) {
        readBid(listing, bid.getAsJsonObject());
      }
      for (String key : List.of("id", "sellerId", "itemId", "name", "description", "category",
          "startingPrice", "currentPrice", "minBidStep", "startTime", "endTime", "highestBidderId",
          "totalBids", "status", "settled", "imageType", "imageBase64")) {
        data.remove(key);
      }
      state.auctions.put(terms.id(), listing);
    }
    return state;
  }

  // Đọc riêng trạng thái và luật của phiên. Sản phẩm và lịch sử thuộc AuctionListing.
  private static Auction readAuction(JsonObject data) {
    return new Auction(
        text(data, "id"),
        text(data, "sellerId"),
        number(data, "currentPrice"),
        number(data, "minBidStep"),
        AuctionStatus.valueOf(text(data, "status")),
        LocalDateTime.parse(text(data, "startTime")),
        LocalDateTime.parse(text(data, "endTime")),
        text(data, "highestBidderId"),
        number(data, "totalBids"),
        data.get("settled").getAsBoolean());
  }

  private static void readBid(AuctionListing listing, JsonObject data) {
    var bid = new BidTransaction(text(data, "id"), text(data, "auctionId"),
        text(data, "bidderUsername"), number(data, "amount"),
        LocalDateTime.parse(text(data, "timestamp")), data.get("auto").getAsBoolean());
    // data thuộc bản sao của file, nên có thể tách riêng các trường mở rộng ngay tại đây.
    bidJson(bid).keySet().forEach(data::remove);
    listing.restoreBid(bid, data);
  }

  private static void readAccount(AuctionState state, JsonObject data) {
    boolean locked = data.get("locked").getAsBoolean();
    boolean deleted = data.get("deleted").getAsBoolean();
    User account = state.addAccount(text(data, "role"), text(data, "id"), text(data, "username"),
        text(data, "passwordHash"), text(data, "email"), number(data, "balance"), data);
    for (String key : List.of("id", "username", "passwordHash", "email", "role",
        "balance", "locked", "deleted")) {
      data.remove(key);
    }
    if (locked) {
      account.lock();
    }
    if (deleted) {
      account.delete();
    }
  }

  // Cả file lưu và sự kiện BID_PLACED đều dùng tên trường "auto" cho automatic.
  static JsonObject bidJson(BidTransaction bid) {
    return obj(
        "id", bid.id(),
        "auctionId", bid.auctionId(),
        "bidderUsername", bid.bidderUsername(),
        "amount", bid.amount(),
        "timestamp", bid.timestamp(),
        "auto", bid.automatic());
  }

  static JsonArray historyJson(AuctionListing listing) {
    JsonArray history = new JsonArray();
    for (BidTransaction bid : listing.bids()) {
      JsonObject json = bidJson(bid);
      JsonObject extra = listing.bidExtras(bid.id());
      if (extra != null) {
        extra.entrySet().forEach(e -> json.add(e.getKey(), e.getValue()));
      }
      history.add(json);
    }
    return history;
  }

  static JsonObject accountJson(AuctionState state, User user) {
    JsonObject out = state.accountMetadata.get(user.getId()).deepCopy();
    out.addProperty("id", user.getId());
    out.addProperty("username", user.getUsername());
    out.addProperty("email", user.getEmail());
    out.addProperty("passwordHash", user.getPasswordHash());
    out.addProperty("role", user.getRoleName());
    out.addProperty("balance", user.wallet().balance());
    out.addProperty("locked", user.isLocked());
    out.addProperty("deleted", user.isDeleted());
    return out;
  }

  static JsonObject snapshot(AuctionState state) {
    JsonObject out = state.auxiliary.deepCopy();
    JsonObject accounts = new JsonObject();
    state.users.forEach((id, user) -> accounts.add(id, accountJson(state, user)));
    JsonObject listings = new JsonObject();
    state.auctions.forEach((id, listing) -> listings.add(id, listingJson(listing, true)));
    out.add("users", accounts);
    out.add("auctions", listings);
    return out;
  }

  static JsonObject listingJson(AuctionListing listing, boolean full) {
    JsonObject out = listing.metadata.deepCopy();
    var terms = listing.terms;
    Item item = listing.item;
    out.addProperty("id", terms.id());
    out.addProperty("sellerId", terms.sellerId());
    out.addProperty("itemId", item.getId());
    out.addProperty("name", item.getName());
    out.addProperty("description", item.getDescription());
    out.addProperty("category", item.getCategory());
    out.addProperty("startingPrice", item.getStartingPrice());
    out.addProperty("currentPrice", terms.currentPrice());
    out.addProperty("minBidStep", terms.minBidStep());
    out.addProperty("startTime", terms.startTime().toString());
    out.addProperty("endTime", terms.endTime().toString());
    out.addProperty("highestBidderId", terms.highestBidderId());
    out.addProperty("totalBids", terms.totalBids());
    out.addProperty("status", terms.status().name());
    out.addProperty("settled", terms.settled());
    out.addProperty("imageType", item.imageType());
    if (full) {
      out.addProperty("imageBase64", item.imageBase64());
      out.add("bids", historyJson(listing));
    } else {
      out.addProperty("hasImage", !item.imageBase64().isEmpty());
      out.addProperty("minNextBid", terms.minimumNextBid());
    }
    return out;
  }
}
