package com.auction.client.model;

import com.auction.client.util.FormatUtil;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Entity đại diện cho một lượt đặt giá (Bid) của người tham gia. */
public class Bid {
  private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");

  private final String id;
  private final String auctionId;
  private final String bidderUsername;
  private final double amount;
  private final LocalDateTime timestamp;
  private final boolean auto;

  /** Creates a client bid data object for mapping or display. */
  public Bid(
      String id, String auctionId, String bidderUsername, double amount, LocalDateTime timestamp) {
    this(id, auctionId, bidderUsername, amount, timestamp, false);
  }

  /** Tạo lượt đặt giá với cờ tự động. */
  public Bid(
      String id,
      String auctionId,
      String bidderUsername,
      double amount,
      LocalDateTime timestamp,
      boolean auto) {
    this.id = id;
    this.auctionId = auctionId;
    this.bidderUsername = bidderUsername;
    this.amount = amount;
    this.timestamp = timestamp;
    this.auto = auto;
  }

  /** Lượt giá do hệ thống tự đặt. */
  public boolean isAuto() {
    return auto;
  }

  public String getId() {
    return id;
  }

  public String getAuctionId() {
    return auctionId;
  }

  public String getBidderUsername() {
    return bidderUsername;
  }

  public double getAmount() {
    return amount;
  }

  public LocalDateTime getTimestamp() {
    return timestamp;
  }

  public String getFormattedTime() {
    return timestamp != null ? timestamp.format(FORMATTER) : "";
  }

  @Override
  public String toString() {
    return "["
        + getFormattedTime()
        + "] "
        + bidderUsername
        + ": "
        + FormatUtil.formatCurrency(amount);
  }
}
