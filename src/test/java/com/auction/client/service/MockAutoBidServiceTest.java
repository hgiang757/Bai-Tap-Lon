package com.auction.client.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.auction.client.fixture.MockAuctionClientService;
import com.auction.client.fixture.MockAutoBidService;
import com.auction.client.fixture.MockDataStore;
import com.auction.client.fixture.MockWalletService;
import com.auction.client.model.Auction;
import com.auction.client.model.Bid;
import com.auction.client.model.Item;
import com.auction.client.model.UserRole;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Kiểm tra cạnh tranh giá tự động và ví dùng chung. */
class MockAutoBidServiceTest {
  private final MockDataStore store = MockDataStore.createForTesting();
  private final MockWalletService wallet = new MockWalletService(store);
  private final MockAuctionClientService alice = new MockAuctionClientService(store);
  private final MockAuctionClientService bob = new MockAuctionClientService(store);
  private final MockAutoBidService autoAlice = new MockAutoBidService(store, () -> alice);
  private final MockAutoBidService autoBob = new MockAutoBidService(store, () -> bob);
  private Auction auction;
  private String id;

  @BeforeEach
  void setup() {
    assertTrue(alice.register("alice", "x", "Alice", "alice@example.vn", UserRole.BIDDER));
    assertTrue(bob.register("bob", "x", "Bob", "bob@example.vn", UserRole.BIDDER));
    assertTrue(
        alice.createItemAndAuction(
            new Item("i-auto", "Sản phẩm", "Mô tả", "Khác", 1000, "seller"), 60, 100));
    auction =
        alice.getAuctions(null).stream()
            .filter(a -> a.getItem().getId().equals("i-auto"))
            .findFirst()
            .orElseThrow();
    id = auction.getId();
  }

  @Test
  void earlierRegistrationWinsEqualMaximumAndNeverExceedsIt() {
    autoAlice.registerAutoBid(id, 1400, 100);
    autoBob.registerAutoBid(id, 1400, 100);
    assertEquals("alice", auction.getHighestBidderUsername());
    assertTrue(auction.getCurrentPrice() <= 1400);
    var history = alice.getBidHistory(id);
    assertTrue(history.stream().allMatch(Bid::isAuto));
    for (int i = 1; i < history.size(); i++) {
      assertEquals(100, history.get(i).getAmount() - history.get(i - 1).getAmount());
    }
    assertEquals((long) auction.getCurrentPrice(), wallet.getHeldAmount("alice"));
    assertEquals(0, wallet.getHeldAmount("bob"));
    assertFalse(autoBob.getMyAutoBid(id).isActive());
  }

  @Test
  void noSelfOutbiddingAndStopsAtCeiling() {
    var rule = autoAlice.registerAutoBid(id, 1400, 200);
    assertEquals(1, rule.getAutoCount());
    assertEquals(1200, auction.getCurrentPrice());
    assertEquals(1, alice.getBidHistory(id).size());
    assertTrue(bob.placeBid(id, 1300).isSuccess());
    assertEquals(1400, auction.getCurrentPrice());
    assertFalse(autoAlice.getMyAutoBid(id).isActive());
    assertEquals(2, autoAlice.getMyAutoBid(id).getAutoCount());
    assertTrue(bob.placeBid(id, 1500).isSuccess());
    assertEquals("bob", auction.getHighestBidderUsername());
    assertEquals(0, wallet.getHeldAmount("alice"));
    assertEquals(1500, wallet.getHeldAmount("bob"));
  }

  @Test
  void notifiesListenersOnOtherServiceInstances() {
    var received = new ArrayList<Bid>();
    java.util.function.Consumer<Bid> listener = received::add;
    bob.registerBidListener(id, listener);
    autoAlice.registerAutoBid(id, 2000, 100);
    assertEquals(1, received.size());
    assertTrue(received.get(0).isAuto());
    bob.unregisterBidListener(id, listener);
    assertTrue(bob.placeBid(id, 1200).isSuccess());
    assertEquals(1, received.size());
  }

  @Test
  void validatesLimitsAndCancellation() {
    assertEquals(
        "Giá tối đa phải lớn hơn giá hiện tại ít nhất một bước giá.",
        assertThrows(AutoBidException.class, () -> autoAlice.registerAutoBid(id, 1000, 100))
            .getMessage());
    assertEquals(
        "Bước giá phải từ 100 ₫ trở lên.",
        assertThrows(AutoBidException.class, () -> autoAlice.registerAutoBid(id, 2000, 10))
            .getMessage());
    assertEquals(
        "Số tiền có thể sử dụng không đủ cho giá tối đa.",
        assertThrows(AutoBidException.class, () -> autoAlice.registerAutoBid(id, 60_000_000, 100))
            .getMessage());
    autoAlice.registerAutoBid(id, 2000, 100);
    autoAlice.cancelAutoBid(id);
    assertFalse(autoAlice.getMyAutoBid(id).isActive());
    auction.setEndTime(java.time.LocalDateTime.now().minusSeconds(1));
    assertEquals(
        "Phiên đã kết thúc.",
        assertThrows(AutoBidException.class, () -> autoBob.registerAutoBid(id, 2000, 100))
            .getMessage());
  }

  @Test
  void concurrentManualBidsRemainMonotonicAndHoldOneWinner() throws Exception {
    autoAlice.registerAutoBid(id, 10_000, 100);
    var pool = Executors.newFixedThreadPool(8);
    var jobs = new ArrayList<Future<?>>();
    try {
      for (int i = 0; i < 80; i++) {
        long price = 1100L + i * 100;
        jobs.add(pool.submit(() -> bob.placeBid(id, price)));
      }
      for (var job : jobs) {
        job.get();
      }
    } finally {
      pool.shutdownNow();
    }
    var history = alice.getBidHistory(id);
    for (int i = 1; i < history.size(); i++) {
      assertTrue(history.get(i).getAmount() > history.get(i - 1).getAmount());
    }
    assertEquals(history.size(), auction.getTotalBids());
    assertEquals(
        history.get(history.size() - 1).getBidderUsername(), auction.getHighestBidderUsername());
    assertEquals(
        (long) auction.getCurrentPrice(),
        wallet.getHeldAmount("alice") + wallet.getHeldAmount("bob"));
    assertTrue(wallet.getHeldAmount("alice") == 0 || wallet.getHeldAmount("bob") == 0);
  }
}
