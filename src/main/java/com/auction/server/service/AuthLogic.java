package com.auction.server.service;

import static com.auction.server.service.AuctionContext.error;
import static com.auction.server.service.AuctionContext.requireRole;
import static com.auction.server.service.AuctionContext.required;
import static com.auction.shared.JsonProtocol.isString;
import static com.auction.shared.JsonProtocol.obj;
import static com.auction.shared.JsonProtocol.text;

import com.auction.server.exception.AuthenticationException;
import com.auction.server.model.Auction;
import com.auction.server.model.User;
import com.auction.server.model.User.Permission;
import com.auction.server.model.UserFactory;
import com.google.gson.JsonObject;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Quản lý thông tin xác thực, phiên đăng nhập, đăng ký và quản trị tài khoản trong giao dịch. */
final class AuthLogic {
  private static final int MAX_SESSIONS = 10_000;

  private final AuctionContext context;
  private final WalletLogic wallets;
  private final Map<String, Session> sessions = new HashMap<>();

  private record Session(String userId, Instant expires) {}

  AuthLogic(AuctionContext context, WalletLogic wallets) {
    this.context = context;
    this.wallets = wallets;
  }

  void logout(String token) {
    sessions.remove(token);
  }

  static void validatePassword(String password) {
    if (password == null
        || password.length() < 8
        || password.length() > 128
        || !password.matches("(?s).*[A-Za-z].*")
        || !password.matches("(?s).*[0-9].*")) {
      throw error("VALIDATION_ERROR", "Password requires 8-128 characters, letters and digits");
    }
  }

  User authenticatedUser(String token) {
    Session s = sessions.get(token);
    if (s == null || !context.clock.instant().isBefore(s.expires())) {
      sessions.remove(token);
      throw error("UNAUTHENTICATED", "Session expired");
    }
    User u = context.findUser(s.userId());
    if (u == null || !u.isActive()) {
      throw error("UNAUTHENTICATED", "Account unavailable");
    }
    return u;
  }

  JsonObject publicUser(User u) {
    JsonObject result = StateJsonMapper.accountJson(context, u);
    result.remove("passwordHash");
    return result;
  }

  User createUser(
      String username, String password, String fullName, String email, String role, long balance) {
    String hash = Passwords.hash(password);
    User account = UserFactory.create(role, context.id(), username, hash, email, balance);
    context.addAccount(account, obj("fullName", fullName, "createdAt", context.now()));
    return account;
  }

  JsonObject login(JsonObject payload) {
    // Trường username chấp nhận cả tên tài khoản và email.
    String loginName = required(payload, "username", 254);
    String password = extractPassword(payload);
    User user = findUserByUsernameOrEmail(loginName);

    // Trả cùng một lỗi để tránh tiết lộ tài khoản nào tồn tại hoặc đang bị khóa.
    if (!canLogin(user, password)) {
      throw new AuthenticationException("Invalid credentials or account locked");
    }

    ensureSessionCapacity();
    return createSessionFor(user);
  }

  private static String extractPassword(JsonObject payload) {
    var value = payload.get("password");
    return isString(value) ? value.getAsString() : "";
  }

  private User findUserByUsernameOrEmail(String loginName) {
    for (User user : context.users()) {
      if (user.getUsername().equalsIgnoreCase(loginName)
          || user.getEmail().equalsIgnoreCase(loginName)) {
        return user;
      }
    }
    return null;
  }

  private static boolean canLogin(User user, String password) {
    if (user == null || !user.isActive()) {
      return false;
    }
    if (password.isEmpty() || password.length() > 128) {
      return false;
    }
    return Passwords.verify(password, user.getPasswordHash());
  }

  private void ensureSessionCapacity() {
    // Chỉ quét các phiên hết hạn khi cần chỗ cho một phiên mới.
    if (sessions.size() < MAX_SESSIONS) {
      return;
    }
    sessions.values().removeIf(session -> !context.clock.instant().isBefore(session.expires()));
    if (sessions.size() >= MAX_SESSIONS) {
      throw error("SERVER_BUSY", "Too many sessions");
    }
  }

  private JsonObject createSessionFor(User user) {
    String token = context.id() + context.id();
    Instant expiresAt = context.clock.instant().plus(Duration.ofHours(12));
    sessions.put(token, new Session(user.getId(), expiresAt));
    return obj("token", token, "expiresAt", expiresAt, "user", publicUser(user));
  }

  JsonObject register(JsonObject payload) {
    String username = required(payload, "username", 30);
    String email = required(payload, "email", 254);
    String password = extractPassword(payload);
    String role = required(payload, "role", 10);
    if (!Set.of("BIDDER", "SELLER").contains(role)) {
      throw error("FORBIDDEN", "Public registration cannot create admin");
    }
    if (!username.matches("[\\p{L}\\p{N}_][\\p{L}\\p{N}_ .-]{1,28}[\\p{L}\\p{N}_]")
        || !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
      throw error("VALIDATION_ERROR", "Invalid username or email");
    }
    validatePassword(password);
    if (usernameOrEmailExists(username, email)) {
      throw error("CONFLICT", "Username or email already exists");
    }
    String fullName = required(payload, "fullName", 120);
    return publicUser(createUser(username, password, fullName, email, role, 0));
  }

  private boolean usernameOrEmailExists(String username, String email) {
    // Duyệt cả tài khoản đã xóa để tránh cấp lại tên đăng nhập hoặc email.
    for (User user : context.users()) {
      if (user.getUsername().equalsIgnoreCase(username)
          || user.getEmail().equalsIgnoreCase(email)) {
        return true;
      }
    }
    return false;
  }

  JsonObject manageUser(User actor, JsonObject payload, String action) {
    requireRole(actor, Permission.MANAGE);
    String userId = required(payload, "userId", 100);
    User user = context.findUser(userId);
    if (user == null || user.isDeleted()) {
      throw error("NOT_FOUND", "User not found");
    }
    if (userId.equals(actor.getId())) {
      throw error("FORBIDDEN", "Cannot modify your own admin account");
    }

    switch (action) {
      case "LOCK_USER" -> user.lock();
      case "UNLOCK_USER" -> user.unlock();
      case "DELETE_USER" -> {
        requireNoActiveAuctionObligations(userId);
        requireEmptyWallet(user);
        user.delete();
      }
      case "CHANGE_USER_ROLE" -> {
        String role = required(payload, "role", 10);
        if (!Set.of("ADMIN", "BIDDER", "SELLER").contains(role)) {
          throw error("VALIDATION_ERROR", "Unknown role");
        }
        // Chỉ tắt đặt giá tự động và phát sự kiện khi vai trò thực sự thay đổi.
        if (role.equals(user.getRoleName())) {
          return publicUser(user);
        }
        requireNoActiveAuctionObligations(userId);
        if (role.equals("ADMIN")) {
          // Quản trị viên không có quyền rút tiền từ ví người tham gia.
          requireEmptyWallet(user);
        }
        user = context.changeRole(user, role);
      }
      default -> throw error("UNKNOWN_ACTION", action);
    }

    // Khóa, xóa hoặc đổi vai trò đều tắt đặt giá tự động. Mở khóa giữ nguyên các quy tắc.
    if (!action.equals("UNLOCK_USER")) {
      deactivateAutoBidRules(userId);
    }
    context.event("USER_CHANGED", null, userId);
    return publicUser(user);
  }

  private static void requireEmptyWallet(User user) {
    if (user.wallet().balance() > 0) {
      throw error("WALLET_BALANCE_NOT_ZERO", "Withdraw the remaining balance first");
    }
  }

  private void requireNoActiveAuctionObligations(String userId) {
    // Bên mua có tiền đang giữ hoặc bên bán có phiên sắp mở, đang chạy.
    if (wallets.heldBalance(userId) > 0) {
      throw error("CONFLICT", "Account has active auction obligations");
    }
    for (Auction auction : context.auctions()) {
      // Phiên sắp mở đã xóa vẫn có thể mang trạng thái OPEN trong file cũ.
      if (!auction.deleted()
          && auction.sellerId().equals(userId)
          && auction.status().isActive()) {
        throw error("CONFLICT", "Account has active auction obligations");
      }
    }
  }

  private void deactivateAutoBidRules(String userId) {
    for (JsonObject rule : context.values("rules")) {
      if (text(rule, "userId").equals(userId)) {
        rule.addProperty("active", false);
      }
    }
  }
}
