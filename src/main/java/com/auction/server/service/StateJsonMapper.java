package com.auction.server.service;

import static com.auction.shared.JsonProtocol.number;
import static com.auction.shared.JsonProtocol.text;

import com.auction.server.dao.AuctionJsonMapper;
import com.auction.server.model.BidTransaction;
import com.auction.server.model.Item;
import com.auction.server.model.ItemFactory;
import com.auction.server.model.Seller;
import com.auction.server.model.User;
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
      var terms = AuctionJsonMapper.auction(data);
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

  private static void readBid(AuctionListing listing, JsonObject data) {
    var bid = new BidTransaction(text(data, "id"), text(data, "auctionId"),
        text(data, "bidderUsername"), number(data, "amount"),
        LocalDateTime.parse(text(data, "timestamp")), data.get("auto").getAsBoolean());
    // data thuộc bản sao của file, nên có thể tách riêng các trường mở rộng ngay tại đây.
    AuctionJsonMapper.bid(bid).keySet().forEach(data::remove);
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
      out.add("bids", listing.history());
    } else {
      out.addProperty("hasImage", !item.imageBase64().isEmpty());
      out.addProperty("minNextBid", terms.minimumNextBid());
    }
    return out;
  }
}
