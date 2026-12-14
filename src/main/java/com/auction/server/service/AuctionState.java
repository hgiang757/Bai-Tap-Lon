package com.auction.server.service;

import static com.auction.shared.JsonProtocol.obj;

import com.auction.server.model.Admin;
import com.auction.server.model.Bidder;
import com.auction.server.model.Seller;
import com.auction.server.model.User;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.LinkedHashMap;
import java.util.Map;

/** Dữ liệu dùng chung dưới khóa AuctionService. JSON đầy đủ chỉ tồn tại ở biên lưu/khôi phục. */
final class AuctionState {
  final Map<String, User> users = new LinkedHashMap<>();
  final Map<String, AuctionListing> auctions = new LinkedHashMap<>();
  final Map<String, JsonObject> accountMetadata = new LinkedHashMap<>();
  final JsonObject auxiliary;

  AuctionState() {
    this(obj("schemaVersion", 1, "version", 0L, "rules", new JsonObject(),
        "commands", new JsonObject(), "transactions", new JsonArray()));
  }

  AuctionState(JsonObject auxiliary) {
    this.auxiliary = auxiliary;
  }

  User addAccount(String role, String id, String name, String hash, String email,
      long balance, JsonObject metadata) {
    User account = switch (role) {
      case "BIDDER" -> new Bidder(id, name, hash, email, balance);
      case "SELLER" -> new Seller(id, name, hash, email, balance);
      case "ADMIN" -> new Admin(id, name, hash, email, balance);
      default -> throw new IllegalArgumentException("Unknown role: " + role);
    };
    users.put(id, account);
    accountMetadata.put(id, metadata);
    return account;
  }

  User changeRole(User account, String role) {
    if (role.equals(account.getRoleName())) {
      return account;
    }
    User replacement = addAccount(role, account.getId(), account.getUsername(),
        account.getPasswordHash(), account.getEmail(), account.wallet().balance(),
        accountMetadata.get(account.getId()));
    if (account.isLocked()) {
      replacement.lock();
    }
    for (AuctionListing a : auctions.values()) {
      if (a.terms.sellerId().equals(account.getId())) {
        a.item.setSeller(replacement instanceof Seller s ? s : null);
      }
    }
    return replacement;
  }
}
