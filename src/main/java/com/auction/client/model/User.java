package com.auction.client.model;

/** Entity đại diện cho người dùng (Bidder hoặc Seller). */
public class User {
  private final String id;
  private final String username;
  private final String fullName;
  private final String email;
  private UserRole role;
  private double balance;

  /** Creates a client user data object for mapping or display. */
  public User(
      String id, String username, String fullName, String email, UserRole role, double balance) {
    this.id = id;
    this.username = username;
    this.fullName = fullName;
    this.email = email;
    this.role = role;
    this.balance = balance;
  }

  public String getId() {
    return id;
  }

  public String getUsername() {
    return username;
  }

  public String getEmail() {
    return email;
  }

  public UserRole getRole() {
    return role;
  }

  public void setRole(UserRole role) {
    this.role = role;
  }

  public double getBalance() {
    return balance;
  }

  public void setBalance(double balance) {
    this.balance = balance;
  }

  @Override
  public String toString() {
    return "User{"
        + "id='"
        + id
        + '\''
        + ", username='"
        + username
        + '\''
        + ", fullName='"
        + fullName
        + '\''
        + ", role="
        + role
        + ", balance="
        + balance
        + '}';
  }
}
