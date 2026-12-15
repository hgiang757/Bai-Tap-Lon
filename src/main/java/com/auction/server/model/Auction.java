package com.auction.server.model;

import com.auction.server.exception.ApiException;
import com.auction.server.exception.AuctionClosedException;
import com.auction.server.exception.InvalidBidException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Một phiên giữ sản phẩm và lịch sử của mình. AuctionService đồng bộ các thao tác ghi. */
public final class Auction {
  private final String id;
  private final String sellerId;
  private final List<BidTransaction> bids = new ArrayList<>();
  private Item item;
  private long currentPrice;
  private long minBidStep;
  private AuctionStatus status;
  private LocalDateTime startTime;
  private LocalDateTime endTime;
  private String highestBidderId = "";
  private boolean deleted;
  private LocalDateTime paidAt;
  private String cancellationReason;

  /** Khởi tạo phiên với giá khởi điểm của sản phẩm. */
  public Auction(String id, String sellerId, Item item, long minBidStep,
      AuctionStatus status, LocalDateTime startTime, LocalDateTime endTime) {
    this.id = id;
    this.sellerId = sellerId;
    configure(item, minBidStep, status, startTime, endTime);
  }

  private void configure(Item product, long step, AuctionStatus phase,
      LocalDateTime start, LocalDateTime end) {
    if (product.getStartingPrice() <= 0 || step <= 0 || !end.isAfter(start)) {
      throw new ApiException("VALIDATION_ERROR", "Invalid auction price, step or time");
    }
    item = product;
    currentPrice = product.getStartingPrice();
    minBidStep = step;
    status = phase;
    startTime = start;
    endTime = end;
  }

  /** Nạp lịch sử đã được kiểm tra, không đặt lại giá hay phát lại sự kiện. */
  public static Auction restore(String id, String sellerId, Item item, long step,
      AuctionStatus status, LocalDateTime start, LocalDateTime end, String leader,
      List<BidTransaction> history, boolean deleted, LocalDateTime paidAt, String reason) {
    Auction auction = new Auction(id, sellerId, item, step, status, start, end);
    auction.bids.addAll(history);
    if (!history.isEmpty()) {
      auction.currentPrice = history.getLast().amount();
    }
    auction.highestBidderId = leader;
    auction.deleted = deleted;
    auction.paidAt = paidAt;
    auction.cancellationReason = reason;
    return auction;
  }

  /** Áp dụng thông tin sản phẩm và lịch mới trước khi phiên bắt đầu. */
  public void updateProduct(Item product, long step, AuctionStatus phase,
      LocalDateTime start, LocalDateTime end) {
    requireEditable();
    if (!item.getId().equals(product.getId()) || !phase.isActive()
        || product.getSeller() == null || !sellerId.equals(product.getSeller().getId())) {
      throw new ApiException("CONFLICT", "Invalid product or auction status");
    }
    configure(product, step, phase, start, end);
  }

  /** Trả về giá hiện tại cộng với bước giá tối thiểu. */
  public long minimumNextBid() {
    return currentPrice + minBidStep;
  }

  /** Kiểm tra quyền đặt giá trực tiếp trên đối tượng tài khoản và đồng hồ máy chủ. */
  public void requireBidder(User bidder, LocalDateTime time) {
    if (deleted || !bidder.isActive() || !bidder.can(User.Permission.PARTICIPATE)
        || sellerId.equals(bidder.getId()) || item.isOwnedBy(bidder)) {
      throw new ApiException("FORBIDDEN", "Cannot bid on this product");
    }
    if (startTime.isAfter(time)) {
      throw new ApiException("AUCTION_NOT_STARTED", "Auction has not started");
    }
    if (status != AuctionStatus.RUNNING || !time.isBefore(endTime)) {
      throw new AuctionClosedException("Auction is closed");
    }
  }

  /** Lớp dịch vụ kiểm tra định dạng, giới hạn giá và số dư khả dụng. */
  public void requireMinimumBid(long amount) {
    if (amount < minimumNextBid()) {
      throw new InvalidBidException("Bid must reach current price plus minimum step");
    }
  }

  /** Từ chối giá trần hoặc bước giá thấp hơn mức tối thiểu của phiên. */
  public void requireAutoBid(long maximum, long increment) {
    if (increment < minBidStep || maximum < minimumNextBid()) {
      throw new ApiException("VALIDATION_ERROR", "Invalid auto-bid step or maximum");
    }
  }

  /** Chỉ cho sửa sản phẩm của phiên sắp mở và chưa có lượt đặt giá. */
  public void requireEditable() {
    if (deleted || status != AuctionStatus.OPEN || !bids.isEmpty()) {
      throw new ApiException("CONFLICT", "Only upcoming auctions without bids are editable");
    }
  }

  /** Chỉ cho hủy phiên khi phiên còn hiệu lực. */
  public void requireCancelable() {
    if (deleted || !status.isActive()) {
      throw new ApiException("CONFLICT", "Auction cannot be canceled");
    }
  }

  /** Kiểm tra tài khoản có đang dẫn đầu phiên hay không. */
  public boolean isLeading(String userId) {
    return !highestBidderId.isEmpty() && highestBidderId.equals(userId);
  }

  /** Trả về số tiền đang giữ của tài khoản khi phiên chưa quyết toán. */
  public long heldBy(String userId) {
    return !settled() && isLeading(userId) ? currentPrice : 0;
  }

  /** Kiểm tra phiên đang hoạt động đã tới hạn kết thúc hay chưa. */
  public boolean hasExpired(LocalDateTime time) {
    return status.isActive() && !time.isBefore(endTime);
  }

  /** Kiểm tra phiên sắp mở đã tới giờ bắt đầu hay chưa. */
  public boolean shouldStart(LocalDateTime time) {
    return status == AuctionStatus.OPEN && !time.isBefore(startTime);
  }

  /** Kiểm tra trước khi thay đổi giá, người dẫn đầu và lịch sử trong cùng một lần gọi. */
  public void acceptBid(User bidder, BidTransaction bid) {
    requireBidder(bidder, bid.timestamp());
    requireMinimumBid(bid.amount());
    if (!id.equals(bid.auctionId()) || !bidder.getUsername().equals(bid.bidderUsername())) {
      throw new InvalidBidException("Bid does not match auction or bidder");
    }
    currentPrice = bid.amount();
    highestBidderId = bidder.getId();
    bids.add(bid);
  }

  /** Mở phiên khi thời gian hiện tại nằm trong khoảng đấu giá. */
  public void start(LocalDateTime now) {
    if (!deleted && shouldStart(now) && !hasExpired(now)) {
      status = AuctionStatus.RUNNING;
    }
  }

  /** Chỉ cho phép kéo dài phiên đang chạy. */
  public void extend(LocalDateTime end) {
    if (status != AuctionStatus.RUNNING || !end.isAfter(endTime)) {
      throw new ApiException("CONFLICT", "Invalid auction extension");
    }
    endTime = end;
  }

  /** Ghi nhận thời điểm chuyển tiền thành công cho phiên có người thắng. */
  public void markPaid(LocalDateTime time) {
    if (settled() || highestBidderId.isEmpty()) {
      throw new ApiException("CONFLICT", "Auction has no unpaid winner");
    }
    paidAt = Objects.requireNonNull(time);
    status = AuctionStatus.PAID;
  }

  /** Kết thúc phiên không có người đặt giá. */
  public void markFinished() {
    if (settled() || !highestBidderId.isEmpty()) {
      throw new ApiException("CONFLICT", "Auction cannot finish without payment");
    }
    status = AuctionStatus.FINISHED;
  }

  /** Hủy phiên còn hiệu lực và lưu lý do. */
  public void cancel(String reason) {
    requireCancelable();
    cancellationReason = reason;
    status = AuctionStatus.CANCELED;
  }

  /** Ẩn phiên chưa mở hoặc lưu trữ phiên đã hủy. */
  public void markDeleted() {
    if (status != AuctionStatus.CANCELED) {
      requireEditable();
    }
    deleted = true;
  }

  /** Sao chép các lượt gần nhất theo thứ tự đặt giá. */
  public List<BidTransaction> recentBids(int limit) {
    return List.copyOf(bids.subList(Math.max(0, bids.size() - limit), bids.size()));
  }

  /** Trả về lịch sử chỉ đọc, mọi lượt mới phải qua acceptBid. */
  public List<BidTransaction> bids() {
    return Collections.unmodifiableList(bids);
  }

  /** Lấy tên người dẫn đầu từ lượt cuối, để trống nếu chưa có lượt nào. */
  public String highestBidderUsername() {
    return bids.isEmpty() ? "" : bids.getLast().bidderUsername();
  }

  /** Số lượt luôn khớp với kích thước lịch sử. */
  public long totalBids() {
    return bids.size();
  }

  /** Phiên đã kết thúc hoặc hủy không còn giữ tiền. */
  public boolean settled() {
    return !status.isActive();
  }

  /** Mã phiên dùng để tra cứu trong ngữ cảnh máy chủ. */
  public String id() {
    return id;
  }

  /** Mã người bán vẫn được giữ khi tài khoản đổi vai trò. */
  public String sellerId() {
    return sellerId;
  }

  /** Trả về sản phẩm đang gắn với phiên. */
  public Item item() {
    return item;
  }

  /** Giá khởi điểm hoặc mức giá hợp lệ gần nhất. */
  public long currentPrice() {
    return currentPrice;
  }

  /** Mức tăng tối thiểu cho mỗi lượt. */
  public long minBidStep() {
    return minBidStep;
  }

  /** Trạng thái hiện tại của phiên. */
  public AuctionStatus status() {
    return status;
  }

  /** Thời điểm bắt đầu nhận giá. */
  public LocalDateTime startTime() {
    return startTime;
  }

  /** Hạn nhận giá đã tính cả các lần gia hạn. */
  public LocalDateTime endTime() {
    return endTime;
  }

  /** Mã người đang dẫn đầu hoặc chuỗi rỗng. */
  public String highestBidderId() {
    return highestBidderId;
  }

  /** Cho biết phiên đã bị ẩn khỏi danh sách hay chưa. */
  public boolean deleted() {
    return deleted;
  }

  /** Thời điểm thanh toán, có thể trống khi chưa thanh toán. */
  public LocalDateTime paidAt() {
    return paidAt;
  }

  /** Lý do hủy nếu có. */
  public String cancellationReason() {
    return cancellationReason;
  }
}
