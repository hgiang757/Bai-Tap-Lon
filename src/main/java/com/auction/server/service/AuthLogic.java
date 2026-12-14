package com.auction.server.service;

import static com.auction.server.service.AuctionContext.error;
import static com.auction.server.service.AuctionContext.number;
import static com.auction.server.service.AuctionContext.requireRole;
import static com.auction.server.service.AuctionContext.required;
import static com.auction.shared.JsonProtocol.isString;
import static com.auction.shared.JsonProtocol.obj;
import static com.auction.shared.JsonProtocol.text;

import com.auction.server.exception.AuthenticationException;
import com.auction.server.model.Admin;
import com.auction.server.model.Bidder;
import com.auction.server.model.Seller;
import com.auction.server.model.User;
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

  JsonObject authenticatedUser(String token) {
    Session s = sessions.get(token);
    if (s == null || !context.clock.instant().isBefore(s.expires())) {
      sessions.remove(token);
      throw error("UNAUTHENTICATED", "Session expired");
    }
    JsonObject u = context.collection("users").getAsJsonObject(s.userId());
    if (u == null || u.get("locked").getAsBoolean() || u.get("deleted").getAsBoolean()) {
      throw error("UNAUTHENTICATED", "Account unavailable");
    }
    return u;
  }

  JsonObject publicUser(JsonObject u) {
    JsonObject result = u.deepCopy();
    result.remove("passwordHash");
    return result;
  }

  JsonObject createUser(
      String username, String password, String fullName, String email, String role, long balance) {
    String hash = Passwords.hash(password);
    User account =
        switch (role) {
          case "ADMIN" -> new Admin(context.id(), username, hash);
          case "SELLER" -> new Seller(context.id(), username, hash);
          case "BIDDER" -> new Bidder(context.id(), username, hash);
          default -> throw error("VALIDATION_ERROR", "Unknown role");
        };
    JsonObject u = obj(
        "id", account.getId(),
        "username", account.getName(),
        "fullName", fullName,
        "email", email,
        "role", account.getRoleName(),
        "passwordHash", account.getPasswordHash(),
        "balance", balance,
        "locked", false,
        "deleted", false,
        "createdAt", context.now());
    context.collection("users").add(text(u, "id"), u);
    return u;
  }

  JsonObject login(JsonObject payload) {
    // Trường username chấp nhận cả tên tài khoản và email.
    String loginName = required(payload, "username", 254);
    String password = extractPassword(payload);
    JsonObject user = findUserByUsernameOrEmail(loginName);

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

  private JsonObject findUserByUsernameOrEmail(String loginName) {
    for (JsonObject user : context.values("users")) {
      if (text(user, "username").equalsIgnoreCase(loginName)
          || text(user, "email").equalsIgnoreCase(loginName)) {
        return user;
      }
    }
    return null;
  }

  private static boolean canLogin(JsonObject user, String password) {
    if (user == null || user.get("locked").getAsBoolean() || user.get("deleted").getAsBoolean()) {
      return false;
    }
    if (password.isEmpty() || password.length() > 128) {
      return false;
    }
    return Passwords.verify(password, text(user, "passwordHash"));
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

  private JsonObject createSessionFor(JsonObject user) {
    String token = context.id() + context.id();
    Instant expiresAt = context.clock.instant().plus(Duration.ofHours(12));
    sessions.put(token, new Session(text(user, "id"), expiresAt));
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
    for (JsonObject user : context.values("users")) {
      if (text(user, "username").equalsIgnoreCase(username)
          || text(user, "email").equalsIgnoreCase(email)) {
        return true;
      }
    }
    return false;
  }

  JsonObject manageUser(JsonObject actor, JsonObject payload, String action) {
    requireRole(actor, "ADMIN");
    String userId = required(payload, "userId", 100);
    JsonObject user = context.collection("users").getAsJsonObject(userId);
    if (user == null || user.get("deleted").getAsBoolean()) {
      throw error("NOT_FOUND", "User not found");
    }
    if (userId.equals(text(actor, "id"))) {
      throw error("FORBIDDEN", "Cannot modify your own admin account");
    }

    switch (action) {
      case "LOCK_USER" -> user.addProperty("locked", true);
      case "UNLOCK_USER" -> user.addProperty("locked", false);
      case "DELETE_USER" -> {
        requireNoActiveAuctionObligations(userId);
        if (number(user, "balance") > 0) {
          throw error("WALLET_BALANCE_NOT_ZERO", "Withdraw the remaining balance before deletion");
        }
        user.addProperty("deleted", true);
      }
      case "CHANGE_USER_ROLE" -> {
        requireNoActiveAuctionObligations(userId);
        String role = required(payload, "role", 10);
        if (!Set.of("ADMIN", "BIDDER", "SELLER").contains(role)) {
          throw error("VALIDATION_ERROR", "Unknown role");
        }
        user.addProperty("role", role);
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

  private void requireNoActiveAuctionObligations(String userId) {
    // Bên mua có tiền đang giữ hoặc bên bán có phiên sắp mở, đang chạy.
    if (wallets.heldBalance(userId) > 0) {
      throw error("CONFLICT", "Account has active auction obligations");
    }
    for (JsonObject auction : context.values("auctions")) {
      if (text(auction, "sellerId").equals(userId)
          && Set.of("OPEN", "RUNNING").contains(text(auction, "status"))) {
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
