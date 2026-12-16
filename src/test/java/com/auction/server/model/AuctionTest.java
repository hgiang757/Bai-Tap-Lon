package com.auction.server.model;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.auction.server.exception.ApiException;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AuctionTest {
  private final LocalDateTime start = LocalDateTime.of(2026, 11, 12, 10, 0);

  private final Bidder participant = new Bidder("buyer", "buyer", "hash");

  private Auction auction(String status) {
    Seller seller = new Seller("seller", "mai", "hash");
    Item item = ItemFactory.forCategory("ELECTRONICS")
        .create("i", "Laptop", "Dell", 1_000_000, seller);
    return new Auction("auction", "seller", item, 100_000, AuctionStatus.valueOf(status),
        start, start.plusHours(1));
  }

  private BidTransaction bid(String name, long amount) {
    return new BidTransaction(name, "auction", name, amount, start, false);
  }

  private void rejects(String code, Runnable work) {
    assertEquals(code, assertThrows(ApiException.class, work::run).code());
  }

  @Test
  void minimumStepAppliesToFirstBidAndAllowsLargerJumps() {
    Auction auction = auction("RUNNING");
    assertEquals(1_100_000, auction.minimumNextBid());
    rejects("BID_TOO_LOW", () -> auction.requireMinimumBid(1_099_999));
    assertDoesNotThrow(() -> auction.requireMinimumBid(1_100_000));
    assertDoesNotThrow(() -> auction.requireMinimumBid(1_200_000));
  }

  @Test
  void participantRoleAndOwnershipAreEnforcedOnServer() {
    Auction auction = auction("RUNNING");
    User admin = new Admin("admin", "admin", "hash");
    User seller = auction.item().getSeller();
    final User other = new Seller("other", "other", "hash");
    rejects("FORBIDDEN", () -> auction.requireBidder(admin, start));
    rejects("FORBIDDEN", () -> auction.requireBidder(seller, start));
    assertDoesNotThrow(() -> auction.requireBidder(participant, start));
    assertDoesNotThrow(() -> auction.requireBidder(other, start));
  }

  @Test
  void startIsInclusiveAndEndIsExclusive() {
    Auction auction = auction("RUNNING");
    rejects(
        "AUCTION_NOT_STARTED", () -> auction.requireBidder(participant, start.minusNanos(1)));
    assertDoesNotThrow(() -> auction.requireBidder(participant, start));
    assertDoesNotThrow(
        () -> auction.requireBidder(participant, start.plusHours(1).minusNanos(1)));
    rejects("AUCTION_CLOSED", () -> auction.requireBidder(participant, start.plusHours(1)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"OPEN", "FINISHED", "PAID", "CANCELED"})
  void onlyRunningStatusAcceptsBids(String status) {
    rejects("AUCTION_CLOSED", () -> auction(status).requireBidder(participant, start));
  }

  @Test
  void acceptedBidsUpdateTheSameAuctionAndRejectedBidsLeaveItIntact() {
    final Auction auction = auction("RUNNING");
    Bidder buyer = new Bidder("buyer", "buyer", "hash");
    final Bidder rival = new Bidder("rival", "rival", "hash");
    assertFalse(auction.isLeading(""));
    auction.acceptBid(buyer, bid("buyer", 1_100_001));
    assertTrue(auction.isLeading("buyer"));
    rejects("BID_TOO_LOW", () -> auction.acceptBid(rival, bid("rival", 1_200_000)));
    assertEquals(1, auction.totalBids());
    assertEquals(1_100_001, auction.currentPrice());
    auction.acceptBid(rival, bid("rival", 1_200_001));
    assertFalse(auction.isLeading("buyer"));
    assertTrue(auction.isLeading("rival"));
    assertEquals(2, auction.totalBids());
    assertEquals(1_200_001, auction.heldBy("rival"));
    assertEquals(0, auction.heldBy("buyer"));
    assertThrows(UnsupportedOperationException.class, () -> auction.bids().clear());
  }

  @Test
  void rejectsMismatchedBidsBeforeChangingPrice() {
    Auction auction = auction("RUNNING");
    Bidder buyer = new Bidder("buyer", "buyer", "hash");
    var wrong = new BidTransaction("b", "elsewhere", "buyer", 1_100_000, start, false);
    assertThrows(ApiException.class, () -> auction.acceptBid(buyer, wrong));
    assertThrows(ApiException.class, () -> auction.acceptBid(buyer, bid("other", 1_100_000)));
    assertEquals(1_000_000, auction.currentPrice());
    assertTrue(auction.bids().isEmpty());
  }

  @Test
  void settledAuctionsKeepTheirWinnerButReleaseTheHold() {
    Auction paid = new Auction("auction", "seller", auction("RUNNING").item(),
        1, AuctionStatus.RUNNING, start, start.plusHours(1));
    paid.acceptBid(new Bidder("winner", "winner", "hash"), bid("winner", 9_000_000_000_001L));
    paid.markPaid(start.plusHours(1));
    assertTrue(paid.isLeading("winner"));
    assertEquals(0, paid.heldBy("winner"));
    assertEquals(9_000_000_000_002L, paid.minimumNextBid());
  }

  @Test
  void autoBidRequiresBothTheMinimumIncrementAndTheNextPrice() {
    Auction auction = auction("RUNNING");
    rejects("VALIDATION_ERROR", () -> auction.requireAutoBid(1_100_000, 99_999));
    rejects("VALIDATION_ERROR", () -> auction.requireAutoBid(1_099_999, 100_000));
    assertDoesNotThrow(() -> auction.requireAutoBid(1_100_000, 100_000));
  }

  @ParameterizedTest
  @ValueSource(strings = {"OPEN", "RUNNING", "FINISHED", "PAID", "CANCELED"})
  void editCancelAndSchedulerRulesRespectTypedStatus(String status) {
    Auction auction = auction(status);
    boolean active = status.equals("OPEN") || status.equals("RUNNING");
    assertEquals(active, auction.status().isActive());
    assertFalse(auction.hasExpired(start.plusHours(1).minusNanos(1)));
    assertEquals(active, auction.hasExpired(start.plusHours(1)));
    assertFalse(auction.shouldStart(start.minusNanos(1)));
    assertEquals(status.equals("OPEN"), auction.shouldStart(start));
    if (active) {
      assertDoesNotThrow(auction::requireCancelable);
    } else {
      rejects("CONFLICT", auction::requireCancelable);
    }
    if (status.equals("OPEN")) {
      assertDoesNotThrow(auction::requireEditable);
    } else {
      rejects("CONFLICT", auction::requireEditable);
    }
  }

  @Test
  void evenAnOpenAuctionCannotBeEditedOnceItHasBidHistory() {
    Auction restored = Auction.restore("auction", "seller", auction("OPEN").item(), 100_000,
        AuctionStatus.OPEN, start, start.plusHours(1), "buyer", List.of(bid("buyer", 1_100_000)),
        false, null, null);
    rejects("CONFLICT", restored::requireEditable);
  }
}
