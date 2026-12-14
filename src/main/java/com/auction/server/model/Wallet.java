package com.auction.server.model;

import java.io.Serializable;

/** Số dư theo đơn vị đồng; tiền giữ ở các phiên được WalletLogic tính riêng. */
public final class Wallet implements Serializable {
  private static final long serialVersionUID = 1L;
  private long balance;

  /** Khôi phục số dư nguyên từ dữ liệu đã lưu. */
  public Wallet(long balance) {
    if (balance < 0) {
      throw new IllegalArgumentException("Negative balance");
    }
    this.balance = balance;
  }

  /** Đọc tổng số dư trước khi trừ các khoản giữ. */
  public long balance() {
    return balance;
  }

  /** Ghi có một khoản dương vào ví. */
  public void deposit(long amount) {
    if (amount <= 0) {
      throw new IllegalArgumentException("Invalid amount");
    }
    balance = Math.addExact(balance, amount);
  }

  /** Ghi nợ khi số dư đủ; service đã kiểm tra các khoản giữ liên phiên. */
  public void withdraw(long amount) {
    if (amount <= 0 || amount > balance) {
      throw new IllegalArgumentException("Insufficient balance");
    }
    balance -= amount;
  }
}
