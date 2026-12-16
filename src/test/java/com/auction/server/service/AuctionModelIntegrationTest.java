package com.auction.server.service;

import static com.auction.shared.JsonProtocol.obj;
import static com.auction.shared.JsonProtocol.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.auction.server.exception.ApiException;
import com.auction.server.model.Art;
import com.auction.server.model.Auction;
import com.auction.server.model.AuctionStatus;
import com.auction.server.model.Electronics;
import com.auction.server.model.Item;
import com.auction.server.model.Seller;
import com.auction.server.model.User;
import com.google.gson.JsonObject;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class AuctionModelIntegrationTest {
  private static final String PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk"
      + "+A8AAQUBAScY42YAAAAASUVORK5CYII=";
  final AuctionContext context = new AuctionContext(
      Clock.fixed(Instant.parse("2026-11-10T01:00:00Z"), AuctionService.ZONE));
  final ProductLogic products = new ProductLogic(context);
  final AuthLogic auth = new AuthLogic(context, new WalletLogic(context));
  final User seller = auth.createUser("mai", "Seller123", "Mai", "mai@example.test", "SELLER", 0);

  @Test
  void editsTheOriginalItemAndRestoresItsTypeAndIdentityFromJson() {
    JsonObject input = obj("category", "ELECTRONICS", "name", "Laptop",
        "description", "Dell", "startingPrice", 100, "minBidStep", 10,
        "startTime", context.now().plusHours(1), "endTime", context.now().plusHours(2));
    JsonObject created = products.createAuction(seller, input);
    input.addProperty("auctionId", text(created, "id"));
    Auction listing = context.auction(input);
    Item original = assertInstanceOf(Electronics.class, listing.item());
    assertSame(seller, original.getSeller());

    input.addProperty("name", "Laptop Dell");
    input.addProperty("description", " ");
    assertThrows(ApiException.class, () -> products.updateAuction(seller, input));
    assertEquals("Laptop", original.getName());
    input.addProperty("description", "Updated");
    products.updateAuction(seller, input);
    assertSame(original, listing.item());
    assertEquals("Laptop Dell", original.getName());

    JsonObject disk = StateJsonMapper.snapshot(context);
    StateJsonMapper.restore(context, disk);
    assertEquals(disk, StateJsonMapper.snapshot(context));
    Item restored = context.auction(input).item();
    assertInstanceOf(Electronics.class, restored);
    assertNotSame(original, restored);
    assertEquals(original.getId(), restored.getId());
    assertSame(context.findUser(seller.getId()), restored.getSeller());

    input.addProperty("category", "ART");
    products.updateAuction(context.findUser(seller.getId()), input);
    assertInstanceOf(Art.class, context.auction(input).item());
    assertEquals(original.getId(), context.auction(input).item().getId());
  }

  @Test
  void categoryChangePreservesReplacesOrClearsImageAsRequested() {
    JsonObject input = obj("category", "ELECTRONICS", "name", "Camera",
        "description", "Sony", "startingPrice", 100, "minBidStep", 10, "imageBase64", PNG,
        "startTime", context.now().plusHours(1), "endTime", context.now().plusHours(2));
    input.addProperty("auctionId", text(products.createAuction(seller, input), "id"));
    Auction auction = context.auction(input);
    assertEquals(PNG, auction.item().imageBase64());

    input.remove("imageBase64");
    input.addProperty("category", "ART");
    input.addProperty("startingPrice", 250);
    products.updateAuction(seller, input);
    assertEquals(PNG, auction.item().imageBase64());
    assertEquals("png", auction.item().imageType());
    assertEquals(250, auction.currentPrice());

    input.addProperty("category", "OTHER");
    input.addProperty("imageBase64", "");
    products.updateAuction(seller, input);
    assertEquals("", auction.item().imageBase64());
    assertEquals("", auction.item().imageType());

    input.addProperty("category", "VEHICLE");
    input.addProperty("imageBase64", PNG);
    products.updateAuction(seller, input);
    assertEquals(PNG, auction.item().imageBase64());
    assertEquals("png", auction.item().imageType());
  }

  @Test
  void existingTokenResolvesLiveRoleLockAndExactBalanceAfterReload() {
    long balance = 9_007_199_254_740_993L;
    User buyer = auth.createUser("an", "Bidder123", "An", "an@example.test", "BIDDER", balance);
    User admin = auth.createUser("admin", "Admin123", "Admin", "a@example.test", "ADMIN", 0);
    String token = text(auth.login(obj("username", "an", "password", "Bidder123")), "token");
    assertSame(buyer, auth.authenticatedUser(token));
    assertFalse(buyer.can(User.Permission.SELL));
    JsonObject change = obj("userId", buyer.getId(), "role", "SELLER");
    auth.manageUser(admin, change, "LOCK_USER");
    assertTrue(buyer.isLocked());
    assertThrows(ApiException.class, () -> auth.authenticatedUser(token));
    auth.manageUser(admin, change, "UNLOCK_USER");
    auth.manageUser(admin, change, "CHANGE_USER_ROLE");
    StateJsonMapper.restore(context, StateJsonMapper.snapshot(context));
    User replacement = auth.authenticatedUser(token);
    assertInstanceOf(Seller.class, replacement);
    assertTrue(replacement.can(User.Permission.SELL));
    assertEquals(buyer.getId(), replacement.getId());
    assertEquals(balance, replacement.wallet().balance());
  }

  @Test
  void liveBiddingSettlementAndMapperPreserveExtendedJsonFields() {
    final WalletLogic wallets = new WalletLogic(context);
    final BiddingLogic bidding = new BiddingLogic(context, wallets);
    final SettlementLogic settlement = new SettlementLogic(context, wallets);
    final User buyer =
        auth.createUser("binh", "Bidder123", "Binh", "binh@example.test", "BIDDER", 1_000);
    final User rival =
        auth.createUser("other", "Seller123", "Other", "other@example.test", "SELLER", 0);
    LocalDateTime start = context.now();
    JsonObject create = obj("category", "ELECTRONICS", "name", "Camera",
        "description", "Sony", "startingPrice", 200, "minBidStep", 50,
        "startTime", start.plusMinutes(10), "endTime", start.plusHours(1));
    String auctionId = text(products.createAuction(seller, create), "id");

    // Quyền sở hữu, giá khởi điểm và ảnh được kiểm tra, cập nhật trực tiếp trên Item.
    create.addProperty("auctionId", auctionId);
    ApiException denied =
        assertThrows(ApiException.class, () -> products.updateAuction(rival, create));
    assertEquals("FORBIDDEN", denied.code());
    create.addProperty("startingPrice", 300);
    create.addProperty("imageBase64", PNG);
    products.updateAuction(seller, create);
    final JsonObject lookup = obj("auctionId", auctionId);
    Auction listing = context.auction(lookup);
    assertEquals(300, listing.item().getStartingPrice());
    assertEquals(300, listing.currentPrice());
    assertEquals("png", listing.item().imageType());

    // Mở phiên, đặt giá qua Auction.requireBidder(User, ...) và gắn thêm trường JSON mở rộng.
    settlement.refreshAuctions(start.plusMinutes(15));
    assertEquals(AuctionStatus.RUNNING, listing.status());
    assertThrows(ApiException.class,
        () -> bidding.placeBid(seller, obj("auctionId", auctionId, "amount", 400),
            start.plusMinutes(16)));
    bidding.placeBid(buyer, obj("auctionId", auctionId, "amount", 400), start.plusMinutes(16));

    assertSame(listing, context.auction(lookup));
    assertEquals(400, listing.currentPrice());
    assertEquals(1, listing.totalBids());
    JsonObject saved = StateJsonMapper.snapshot(context);
    saved.addProperty("customRootNote", "keep-root");
    saved.getAsJsonObject("users").getAsJsonObject(buyer.getId())
        .addProperty("tier", "VIP");
    JsonObject auctionJson = saved.getAsJsonObject("auctions").getAsJsonObject(auctionId);
    auctionJson.addProperty("warehouseCode", "HN-01");
    auctionJson.getAsJsonArray("bids").get(0).getAsJsonObject()
        .addProperty("clientSource", "desktop");

    StateJsonMapper.restore(context, saved);
    JsonObject roundTrip = StateJsonMapper.snapshot(context);
    assertEquals(saved, roundTrip);

    // Quyết toán sau khi khôi phục: trừ ví người thắng, cộng ví người bán đúng số tiền.
    settlement.refreshAuctions(start.plusHours(2));
    Auction settled = context.auction(lookup);
    assertEquals(AuctionStatus.PAID, settled.status());
    assertEquals(600, context.findUser(buyer.getId()).wallet().balance());
    assertEquals(400, context.findUser(seller.getId()).wallet().balance());
  }
}
