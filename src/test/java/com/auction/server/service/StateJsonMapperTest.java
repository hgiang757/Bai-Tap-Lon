package com.auction.server.service;

import static com.auction.shared.JsonProtocol.obj;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.auction.server.model.Auction;
import com.auction.server.model.BidTransaction;
import com.auction.server.model.Seller;
import com.auction.server.model.User;
import com.auction.server.model.UserFactory;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.Clock;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StateJsonMapperTest {
  private AuctionContext restoredContext(JsonObject saved) {
    AuctionContext context = new AuctionContext(Clock.systemUTC());
    StateJsonMapper.restore(context, saved);
    return context;
  }

  private JsonObject savedState() {
    final JsonObject listing = JsonParser.parseString(
        """
        {"id":"a1","sellerId":"s1","currentPrice":1200000,"minBidStep":100000,
         "itemId":"i1","name":"Laptop","description":"Dell","category":"ELECTRONICS",
         "startingPrice":1000000,"imageType":"png","imageBase64":"legacy-image",
         "status":"RUNNING","startTime":"2026-11-12T10:00","endTime":"2026-11-12T11:00",
         "settled":false,"deleted":false,"highestBidderId":"b1","highestBidderUsername":"an",
         "totalBids":1,"version":17,"futureField":{"preserve":true},
         "bids":[{"id":"old-bid","auctionId":"a1","bidderUsername":"an","amount":1200000,
                  "timestamp":"2026-11-12T10:10","auto":false,"extra":{"source":"desktop"}}]}
        """).getAsJsonObject();
    AuctionContext state = new AuctionContext(Clock.systemUTC());
    User seller = UserFactory.create("SELLER", "s1", "mai", "hash", "mai@example.test", 0);
    User an = UserFactory.create("BIDDER", "b1", "an", "hash", "an@example.test", 2_000_000);
    User chi = UserFactory.create("BIDDER", "b2", "chi", "hash", "chi@example.test", 2_000_000);
    state.addAccount(seller, obj());
    state.addAccount(an, obj());
    state.addAccount(chi, obj());
    JsonObject saved = StateJsonMapper.snapshot(state);
    saved.getAsJsonObject("auctions").add("a1", listing);
    return saved;
  }

  @Test
  void changingRolePreservesLockedAccountAndMetadataAfterRestore() {
    AuctionContext state = restoredContext(savedState());
    User buyer = state.findUser("b2");
    buyer.lock();
    state.metadata(buyer).addProperty("fullName", "Chi");
    JsonObject expected = StateJsonMapper.accountJson(state, buyer);
    expected.addProperty("role", "SELLER");

    User seller = state.changeRole(buyer, "SELLER");
    assertSame(seller, state.findUser("b2"));
    assertInstanceOf(Seller.class, seller);
    AuctionContext restored = restoredContext(StateJsonMapper.snapshot(state));
    User account = restored.findUser("b2");
    assertInstanceOf(Seller.class, account);
    assertEquals(expected, StateJsonMapper.accountJson(restored, account));
  }

  @Test
  void restoresLegacyTextAndKeepsStartingPriceSeparateFromWinningBid() {
    JsonObject saved = savedState();
    JsonObject data = saved.getAsJsonObject("auctions").getAsJsonObject("a1");
    data.addProperty("name", "x".repeat(201));
    data.addProperty("description", "");
    AuctionContext context = restoredContext(saved);
    Auction auction = context.auction(obj("auctionId", "a1"));
    assertEquals(1_000_000, auction.item().getStartingPrice());
    assertEquals(1_200_000, auction.currentPrice());
    assertEquals(saved, StateJsonMapper.snapshot(context));
  }

  @Test
  void readsLegacyAuctionWithoutMutatingHistoryImagesOrExtensionFields() {
    JsonObject saved = savedState();
    final JsonObject before = saved.deepCopy();
    AuctionContext state = restoredContext(saved);
    Auction auction = state.auction(obj("auctionId", "a1"));
    assertEquals("a1", auction.id());
    assertEquals("s1", auction.sellerId());
    assertEquals(1_300_000, auction.minimumNextBid());
    assertDoesNotThrow(() -> auction.requireBidder(state.findUser("b2"), auction.startTime()));
    assertEquals(before, saved);
    assertEquals(before, StateJsonMapper.snapshot(state));
  }

  @Test
  void acceptedBidSurvivesReloadAndPreservesExistingFields() {
    JsonObject expected = savedState();
    AuctionContext state = restoredContext(expected);
    Auction listing = state.auction(obj("auctionId", "a1"));
    BidTransaction bid = new BidTransaction(
        "new-bid", "a1", "chi", 1_300_001, LocalDateTime.of(2026, 11, 12, 10, 30), false);
    listing.acceptBid(state.findUser("b2"), bid);

    JsonObject auction = expected.getAsJsonObject("auctions").getAsJsonObject("a1");
    auction.addProperty("highestBidderId", "b2");
    auction.addProperty("highestBidderUsername", "chi");
    auction.addProperty("currentPrice", 1_300_001);
    auction.addProperty("totalBids", 2);
    auction.getAsJsonArray("bids").add(StateJsonMapper.bidJson(bid));
    JsonObject saved = StateJsonMapper.snapshot(state);
    assertEquals(expected, saved);
    Auction restored = restoredContext(saved).auction(obj("auctionId", "a1"));
    assertEquals(saved, StateJsonMapper.snapshot(restoredContext(saved)));
    assertEquals(listing.bids(), restored.bids());
  }

  @Test
  void failedRestoreLeavesLiveAuctionAndPendingEventsIntact() {
    JsonObject saved = savedState();
    AuctionContext context = restoredContext(saved);
    JsonObject lookup = obj("auctionId", "a1");
    Auction original = context.auction(lookup);
    context.event("BID_PLACED", original, "");
    final JsonObject before = StateJsonMapper.snapshot(context);
    saved.getAsJsonObject("auctions").getAsJsonObject("a1").addProperty("category", "INVALID");
    assertThrows(IllegalArgumentException.class, () -> StateJsonMapper.restore(context, saved));
    assertSame(original, context.auction(lookup));
    assertEquals(before, StateJsonMapper.snapshot(context));
    assertEquals(1, context.events.size());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void writesExactLegacyBidFieldsAndIntegerMoney(boolean automatic) {
    LocalDateTime time = LocalDateTime.of(2026, 11, 12, 10, 30);
    BidTransaction bid =
        new BidTransaction("bid-id", "auction-id", "người_mua", 1_200_000, time, automatic);
    JsonObject expected = obj(
        "id", "bid-id",
        "auctionId", "auction-id",
        "bidderUsername", "người_mua",
        "amount", 1_200_000,
        "timestamp", "2026-11-12T10:30",
        "auto", automatic);
    assertEquals(expected, StateJsonMapper.bidJson(bid));
  }
}
