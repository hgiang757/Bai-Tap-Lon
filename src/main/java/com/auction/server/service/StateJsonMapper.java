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
import com.auction.server.model.UserFactory;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Chuyển giữa các đối tượng đang chạy và JSON schemaVersion=1, kể cả trường mở rộng. */
final class StateJsonMapper {
  private StateJsonMapper() {}

  static void restore(AuctionContext context, JsonObject saved) {
    // Dựng riêng để lỗi đọc một bản ghi không làm mất dữ liệu đang dùng.
    JsonObject data = saved.deepCopy();
    AuctionContext restored = new AuctionContext(context.clock, data);
    for (var account : data.remove("users").getAsJsonObject().entrySet()) {
      readAccount(restored, account.getValue().getAsJsonObject());
    }
    for (var auction : data.remove("auctions").getAsJsonObject().entrySet()) {
      readAuction(restored, auction.getValue().getAsJsonObject());
    }
    context.replaceData(restored);
  }

  private static void readAuction(AuctionContext context, JsonObject data) {
    String sellerId = text(data, "sellerId");
    User owner = context.findUser(sellerId);
    Item item = ItemFactory.forCategory(text(data, "category")).create(text(data, "itemId"),
        text(data, "name"), text(data, "description"), owner instanceof Seller s ? s : null);
    item.setImage(text(data, "imageBase64"), text(data, "imageType"));
    item.restoreStartingPrice(number(data, "startingPrice"));

    List<BidTransaction> history = new ArrayList<>();
    for (var bid : data.remove("bids").getAsJsonArray()) {
      history.add(readBid(context, bid.getAsJsonObject()));
    }
    Auction auction = Auction.restore(text(data, "id"), sellerId, item, number(data, "minBidStep"),
        AuctionStatus.valueOf(text(data, "status")), LocalDateTime.parse(text(data, "startTime")),
        LocalDateTime.parse(text(data, "endTime")), text(data, "highestBidderId"), history,
        data.get("deleted").getAsBoolean(),
        data.has("paidAt") ? LocalDateTime.parse(text(data, "paidAt")) : null,
        data.has("cancellationReason") ? text(data, "cancellationReason") : null);

    // Chỉ giữ các trường bổ sung để không có bản sao dữ liệu nghiệp vụ trong metadata.
    for (String key : List.of("id", "sellerId", "itemId", "name", "description", "category",
        "startingPrice", "currentPrice", "minBidStep", "startTime", "endTime", "highestBidderId",
        "highestBidderUsername", "totalBids", "status", "settled", "imageType", "imageBase64",
        "deleted", "paidAt", "cancellationReason")) {
      data.remove(key);
    }
    context.addAuction(auction, data);
  }

  private static BidTransaction readBid(AuctionContext context, JsonObject data) {
    var bid = new BidTransaction(text(data, "id"), text(data, "auctionId"),
        text(data, "bidderUsername"), number(data, "amount"),
        LocalDateTime.parse(text(data, "timestamp")), data.get("auto").getAsBoolean());
    // data thuộc bản sao của file, nên có thể tách riêng các trường mở rộng ngay tại đây.
    bidJson(bid).keySet().forEach(data::remove);
    context.rememberBidExtras(bid.id(), data);
    return bid;
  }

  private static void readAccount(AuctionContext context, JsonObject data) {
    boolean locked = data.get("locked").getAsBoolean();
    boolean deleted = data.get("deleted").getAsBoolean();
    User account = UserFactory.create(text(data, "role"), text(data, "id"), text(data, "username"),
        text(data, "passwordHash"), text(data, "email"), number(data, "balance"));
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
    context.addAccount(account, data);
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

  static JsonArray historyJson(AuctionContext context, Auction auction) {
    JsonArray history = new JsonArray();
    for (BidTransaction bid : auction.bids()) {
      JsonObject json = bidJson(bid);
      JsonObject extra = context.bidExtras(bid.id());
      if (extra != null) {
        extra.entrySet().forEach(e -> json.add(e.getKey(), e.getValue()));
      }
      history.add(json);
    }
    return history;
  }

  static JsonObject accountJson(AuctionContext context, User user) {
    JsonObject out = context.metadata(user).deepCopy();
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

  static JsonObject snapshot(AuctionContext context) {
    JsonObject out = context.auxiliary().deepCopy();
    JsonObject accounts = new JsonObject();
    context.users().forEach(user -> accounts.add(user.getId(), accountJson(context, user)));
    JsonObject listings = new JsonObject();
    for (Auction auction : context.auctions()) {
      listings.add(auction.id(), listingJson(context, auction, true));
    }
    out.add("users", accounts);
    out.add("auctions", listings);
    return out;
  }

  static JsonObject listingJson(AuctionContext context, Auction auction, boolean full) {
    JsonObject out = context.metadata(auction).deepCopy();
    Item item = auction.item();
    out.addProperty("id", auction.id());
    out.addProperty("sellerId", auction.sellerId());
    out.addProperty("itemId", item.getId());
    out.addProperty("name", item.getName());
    out.addProperty("description", item.getDescription());
    out.addProperty("category", item.getCategory());
    out.addProperty("startingPrice", item.getStartingPrice());
    out.addProperty("currentPrice", auction.currentPrice());
    out.addProperty("minBidStep", auction.minBidStep());
    out.addProperty("startTime", auction.startTime().toString());
    out.addProperty("endTime", auction.endTime().toString());
    out.addProperty("highestBidderId", auction.highestBidderId());
    out.addProperty("highestBidderUsername", auction.highestBidderUsername());
    out.addProperty("deleted", auction.deleted());
    if (auction.paidAt() != null) {
      out.addProperty("paidAt", auction.paidAt().toString());
    }
    if (auction.cancellationReason() != null) {
      out.addProperty("cancellationReason", auction.cancellationReason());
    }
    out.addProperty("totalBids", auction.totalBids());
    out.addProperty("status", auction.status().name());
    out.addProperty("settled", auction.settled());
    out.addProperty("imageType", item.imageType());
    if (full) {
      out.addProperty("imageBase64", item.imageBase64());
      out.add("bids", historyJson(context, auction));
    } else {
      out.addProperty("hasImage", !item.imageBase64().isEmpty());
      out.addProperty("minNextBid", auction.minimumNextBid());
    }
    return out;
  }
}
