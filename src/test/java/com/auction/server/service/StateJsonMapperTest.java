package com.auction.server.service;

import static com.auction.shared.JsonProtocol.obj;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.auction.server.model.Auction;
import com.auction.server.model.BidTransaction;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StateJsonMapperTest {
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
    AuctionState state = new AuctionState();
    state.addAccount("SELLER", "s1", "mai", "hash", "mai@example.test", 0, obj());
    state.addAccount("BIDDER", "b1", "an", "hash", "an@example.test", 2_000_000, obj());
    state.addAccount("BIDDER", "b2", "chi", "hash", "chi@example.test", 2_000_000, obj());
    JsonObject saved = StateJsonMapper.snapshot(state);
    saved.getAsJsonObject("auctions").add("a1", listing);
    return saved;
  }

  @Test
  void readsLegacyAuctionWithoutMutatingHistoryImagesOrExtensionFields() {
    JsonObject saved = savedState();
    final JsonObject before = saved.deepCopy();
    AuctionState state = StateJsonMapper.restore(saved);
    Auction auction = state.auctions.get("a1").terms;
    assertEquals("a1", auction.id());
    assertEquals("s1", auction.sellerId());
    assertEquals(1_300_000, auction.minimumNextBid());
    assertDoesNotThrow(() -> auction.requireBidder(state.users.get("b2"), auction.startTime()));
    assertEquals(before, saved);
    assertEquals(before, StateJsonMapper.snapshot(state));
  }

  @Test
  void acceptedBidSurvivesReloadAndPreservesExistingFields() {
    JsonObject expected = savedState();
    AuctionState state = StateJsonMapper.restore(expected);
    AuctionListing listing = state.auctions.get("a1");
    BidTransaction bid = new BidTransaction(
        "new-bid", "a1", "chi", 1_300_001, LocalDateTime.of(2026, 11, 12, 10, 30), false);
    listing.accept(bid, "b2");

    JsonObject auction = expected.getAsJsonObject("auctions").getAsJsonObject("a1");
    auction.addProperty("highestBidderId", "b2");
    auction.addProperty("highestBidderUsername", "chi");
    auction.addProperty("currentPrice", 1_300_001);
    auction.addProperty("totalBids", 2);
    auction.getAsJsonArray("bids").add(StateJsonMapper.bidJson(bid));
    JsonObject saved = StateJsonMapper.snapshot(state);
    assertEquals(expected, saved);
    AuctionListing restored = StateJsonMapper.restore(saved).auctions.get("a1");
    assertEquals(listing.terms, restored.terms);
    assertEquals(listing.bids(), restored.bids());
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
