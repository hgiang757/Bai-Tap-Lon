package com.auction.client.service.server;

import static com.auction.client.service.server.ServerMapper.auction;
import static com.auction.client.service.server.ServerMapper.auto;
import static com.auction.client.service.server.ServerMapper.bid;
import static com.auction.client.service.server.ServerMapper.longValue;
import static com.auction.client.service.server.ServerMapper.text;
import static com.auction.client.service.server.ServerMapper.time;
import static com.auction.client.service.server.ServerMapper.transaction;
import static com.auction.client.service.server.ServerMapper.user;
import static com.auction.shared.JsonProtocol.obj;

import com.auction.client.model.AdminUser;
import com.auction.client.model.Auction;
import com.auction.client.model.AuctionStatus;
import com.auction.client.model.AutoBid;
import com.auction.client.model.Bid;
import com.auction.client.model.Item;
import com.auction.client.model.ItemCategory;
import com.auction.client.model.Transaction;
import com.auction.client.model.User;
import com.auction.client.model.UserRole;
import com.auction.client.service.AuctionAdminService;
import com.auction.client.service.AuctionClientService;
import com.auction.client.service.AuctionRoomSnapshot;
import com.auction.client.service.AutoBidService;
import com.auction.client.service.BidResult;
import com.auction.client.service.ProductService;
import com.auction.client.service.UserAdminService;
import com.auction.client.service.WalletService;
import com.auction.client.service.WalletSnapshot;
import com.auction.client.util.AuctionTime;
import com.auction.client.util.Validators;
import com.auction.shared.AssistantChat;
import com.auction.shared.AssistantChat.Reply;
import com.auction.shared.JsonProtocol;
import com.auction.shared.ProductImage;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** All six adapters share one authenticated transport; never falls back to mock. */
public final class ServerServices
    implements AuctionClientService,
        WalletService,
        AutoBidService,
        ProductService,
        UserAdminService,
        AuctionAdminService,
        AutoCloseable {
  private static final Logger LOGGER = Logger.getLogger(ServerServices.class.getName());
  private final JsonTransport transport;
  private final Path directory;
  private final Object writes = new Object();
  private final Object subscriptions = new Object();
  private final Object imageCache = new Object();
  private final Map<String, CopyOnWriteArrayList<Consumer<Bid>>> bidListeners =
      new ConcurrentHashMap<>();
  private final List<Consumer<String>> changes = new CopyOnWriteArrayList<>();
  private final ScheduledExecutorService heartbeat =
      Executors.newSingleThreadScheduledExecutor(
          r -> {
            Thread t = new Thread(r, "auction-heartbeat");
            t.setDaemon(true);
            return t;
          });
  private volatile String token = "";
  private volatile User currentUser;
  private volatile long subscribedGeneration = -1;
  private volatile Duration clockOffset = Duration.ZERO;
  private volatile boolean connected;
  private volatile boolean closed;

  /** Configures the shared server adapter, client cache and connection heartbeat. */
  public ServerServices() {
    this(
        System.getProperty("auction.host", "127.0.0.1"),
        Integer.getInteger("auction.port", 8888),
        Path.of(
            System.getProperty(
                "auction.client.data",
                Path.of(System.getProperty("user.home"), ".digital-auction", "server")
                    .toString())));
  }

  /** Configures the shared server adapter, client cache and connection heartbeat. */
  public ServerServices(String host, int port, Path directory) {
    this.directory = directory.resolve(host.replaceAll("[^A-Za-z0-9_-]", "_") + "-" + port);
    transport =
        new JsonTransport(host, port, Integer.getInteger("auction.timeout", 8000), this::onEvent);
    heartbeat.scheduleWithFixedDelay(
        () -> {
          if (token.isEmpty() || closed) {
            return;
          }
          try {
            read("PING", obj());
          } catch (RuntimeException e) {
            if (connected) {
              connected = false;
              changed("DISCONNECTED");
            }
          }
        },
        5,
        5,
        TimeUnit.SECONDS);
  }

  private JsonObject response(String action, String command, JsonObject payload) {
    return response(action, command, payload, token, null);
  }

  private JsonObject response(
      String action, String command, JsonObject payload, String session, Duration replyTimeout) {
    // Authentication must also work while the previous server session is expired.
    if (!session.isEmpty() && !action.equals("LOGIN") && !action.equals("REGISTER")) {
      synchronized (subscriptions) {
        if (!session.equals(token)) {
          throw new ServerError("UNAUTHENTICATED", "");
        }
        long generation = transport.generation();
        if (generation != subscribedGeneration) {
          unwrap(transport.call("SUBSCRIBE_FEED", session, "", obj()), session);
          subscribedGeneration = generation;
          changed("RECONNECTED");
        }
      }
    }
    JsonObject response = transport.call(action, session, command, payload, replyTimeout);
    if (response.has("serverTime")) {
      if (!JsonProtocol.isString(response.get("serverTime"))) {
        transport.disconnect();
        throw new IllegalStateException("Phản hồi chứa giờ máy chủ không hợp lệ.");
      }
      try {
        clockOffset = Duration.between(
            LocalDateTime.now(AuctionTime.ZONE),
            LocalDateTime.parse(text(response, "serverTime")));
      } catch (DateTimeParseException e) {
        transport.disconnect();
        throw new IllegalStateException("Phản hồi chứa giờ máy chủ không hợp lệ.", e);
      }
    }
    connected = true;
    return response;
  }

  private JsonElement unwrap(JsonObject response, String session) {
    if (!response.get("success").getAsBoolean()) {
      String code = text(response, "errorCode");
      if (code.equals("UNAUTHENTICATED")) {
        boolean expired = false;
        synchronized (subscriptions) {
          if (!session.isEmpty() && session.equals(token)) {
            token = "";
            currentUser = null;
            subscribedGeneration = -1;
            expired = true;
          }
        }
        if (expired) {
          changed("SESSION_EXPIRED");
        }
      }
      throw new ServerError(code, text(response, "message"));
    }
    return response.get("result");
  }

  private JsonElement read(String action, JsonObject payload) {
    String session = token;
    return unwrap(response(action, "", payload, session, null), session);
  }

  @Override
  public Reply askAssistant(User viewer, String auctionId, String question) {
    String session;
    synchronized (subscriptions) {
      if (viewer == null || viewer != currentUser || token.isEmpty()) {
        throw new ServerError("UNAUTHENTICATED", "");
      }
      session = token;
    }
    JsonElement result =
        unwrap(
                response(
                    AssistantChat.ACTION,
                    "",
                    obj("auctionId", auctionId, "question", question),
                    session,
                    Duration.ofSeconds(35)),
                session);
    if (!session.equals(token)) {
      throw new ServerError("UNAUTHENTICATED", "");
    }
    if (result.isJsonObject()) {
      JsonObject reply = result.getAsJsonObject();
      var bids = reply.get("hasBids");
      try {
        long price = JsonProtocol.number(reply, "currentPrice");
        if (price > 0 && JsonProtocol.isString(reply.get("answer"))
            && !text(reply, "answer").isBlank() && JsonProtocol.isString(reply.get("marketSummary"))
            && bids != null && bids.isJsonPrimitive() && bids.getAsJsonPrimitive().isBoolean()) {
          return new Reply(text(reply, "answer"), price, bids.getAsBoolean(),
              text(reply, "marketSummary"));
        }
      } catch (IllegalArgumentException e) {
        throw new ServerError("AI_RESPONSE_INVALID", "", e);
      }
    }
    throw new ServerError("AI_RESPONSE_INVALID", "");
  }

  private Path pendingFile() {
    User user = currentUser;
    if (user == null) {
      throw new ServerError("UNAUTHENTICATED", "");
    }
    return directory.resolve("pending-" + user.getId() + ".json");
  }

  private JsonObject loadPending() {
    try {
      Path file = pendingFile();
      if (Files.notExists(file)) {
        return null;
      }
      JsonObject command = JsonProtocol.parseObject(Files.readString(file));
      if (!JsonProtocol.isString(command.get("action"))
          || text(command, "action").isBlank()
          || !JsonProtocol.isString(command.get("commandId"))
          || !text(command, "commandId").matches("[a-zA-Z0-9_-]{8,100}")
          || !command.has("payload")
          || !command.get("payload").isJsonObject()) {
        throw new JsonParseException("Incomplete pending command");
      }
      return command;
    } catch (IOException | JsonParseException e) {
      throw new IllegalStateException("Không đọc được lệnh đang chờ đối soát.", e);
    }
  }

  private record CommandLock(FileChannel channel, FileLock lock) implements AutoCloseable {
    @Override
    public void close() throws IOException {
      try {
        lock.release();
      } finally {
        channel.close();
      }
    }
  }

  private CommandLock lockPending() {
    try {
      Path file = pendingFile();
      Files.createDirectories(file.getParent());
      var channel =
          FileChannel.open(
              file.resolveSibling(file.getFileName() + ".lock"),
              StandardOpenOption.CREATE,
              StandardOpenOption.WRITE);
      try {
        var lock = channel.tryLock();
        if (lock == null) {
          throw new ServerError("CONFLICT", "Tài khoản này đang gửi lệnh từ một cửa sổ khác.");
        }
        return new CommandLock(channel, lock);
      } catch (IOException | RuntimeException e) {
        channel.close();
        throw e;
      }
    } catch (OverlappingFileLockException e) {
      throw new ServerError("CONFLICT", "Một cửa sổ khác đang đối soát lệnh.");
    } catch (IOException e) {
      throw new IllegalStateException("Không khóa được sổ lệnh cục bộ; thao tác chưa gửi.", e);
    }
  }

  private void storePending(JsonObject command) {
    try {
      Path file = pendingFile();
      Files.createDirectories(file.getParent());
      Path temp = file.resolveSibling(file.getFileName() + ".tmp");
      try (var channel =
          FileChannel.open(
              temp,
              StandardOpenOption.CREATE,
              StandardOpenOption.TRUNCATE_EXISTING,
              StandardOpenOption.WRITE)) {
        var bytes = ByteBuffer.wrap(command.toString().getBytes(StandardCharsets.UTF_8));
        while (bytes.hasRemaining()) {
          channel.write(bytes);
        }
        channel.force(true);
      }
      Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      throw new IllegalStateException("Không lưu được mã lệnh; thao tác chưa được gửi.", e);
    }
  }

  private void clearPending() {
    try {
      Files.deleteIfExists(pendingFile());
    } catch (IOException e) {
      throw new IllegalStateException("Không xóa được lệnh đã đối soát; vui lòng tải lại.", e);
    }
  }

  private JsonObject replay(JsonObject command) {
    RuntimeException last = null;
    for (int attempt = 0; attempt < 2; attempt++) {
      try {
        return response(
            text(command, "action"),
            text(command, "commandId"),
            command.getAsJsonObject("payload"));
      } catch (ServerError e) {
        throw e;
      } catch (IllegalStateException e) {
        last = e;
        transport.disconnect();
        subscribedGeneration = -1;
      }
    }
    throw last;
  }

  private JsonElement write(String action, JsonObject payload) {
    synchronized (writes) {
      try (var ignored = lockPending()) {
        JsonObject previous = loadPending();
        if (previous != null) {
          resolve(previous);
          throw new IllegalStateException(
              "Lệnh trước đã được đối soát. Hãy tải lại dữ liệu rồi thực hiện thao tác mới.");
        }
        JsonObject command = obj("action", action, "commandId", UUID.randomUUID().toString());
        command.add("payload", payload.deepCopy());
        storePending(command);
        JsonObject result = replay(command);
        if (!result.get("success").getAsBoolean()
            && text(result, "errorCode").equals("UNAUTHENTICATED")) {
          return unwrap(result, token);
        }
        clearPending();
        return unwrap(result, token);
      } catch (IOException e) {
        throw new IllegalStateException("Không đóng được sổ lệnh.", e);
      }
    }
  }

  private void resolve(JsonObject pending) {
    JsonObject result = replay(pending);
    if (!result.get("success").getAsBoolean()
        && text(result, "errorCode").equals("UNAUTHENTICATED")) {
      unwrap(result, token);
    }
    clearPending();
    changed("COMMAND_RESOLVED");
  }

  @Override
  public boolean recoverPendingCommands() {
    synchronized (writes) {
      try (var ignored = lockPending()) {
        JsonObject pending = loadPending();
        if (pending != null) {
          resolve(pending);
        }
        return true;
      } catch (IOException e) {
        throw new IllegalStateException("Không đóng được sổ lệnh.", e);
      }
    }
  }

  @Override
  public boolean login(String username, String password, UserRole ignored) {
    synchronized (writes) {
      try {
        JsonObject result =
            read("LOGIN", obj("username", username, "password", password)).getAsJsonObject();
        synchronized (subscriptions) {
          token = text(result, "token");
          currentUser = user(result.getAsJsonObject("user"));
          subscribedGeneration = -1;
        }
        read("GET_ME", obj());
        changed("SIGNED_IN");
        return true;
      } catch (ServerError e) {
        if (e.code().equals("AUTHENTICATION_FAILED")) {
          return false;
        }
        throw e;
      }
    }
  }

  @Override
  public boolean register(
      String username, String password, String fullName, String email, UserRole role) {
    JsonObject p =
        obj(
            "username",
            username,
            "password",
            password,
            "fullName",
            fullName,
            "email",
            email,
            "role",
            role);
    String command = UUID.randomUUID().toString();
    try {
      unwrap(response("REGISTER", command, p), token);
      return login(username, password, null);
    } catch (ServerError e) {
      if (e.code().equals("CONFLICT")) {
        return false;
      }
      throw e;
    } catch (IllegalStateException e) {
      // Resolve a lost registration response by authenticating that account.
      if (login(username, password, null)) {
        return true;
      }
      throw e;
    }
  }

  @Override
  public User getCurrentUser() {
    return currentUser;
  }

  @Override
  public void logout() {
    synchronized (writes) {
      try {
        if (!token.isEmpty()) {
          read("LOGOUT", obj());
        }
      } catch (IllegalStateException ignored) {
        /* Local logout must remain available when the server is offline. */
      } finally {
        synchronized (subscriptions) {
          token = "";
          currentUser = null;
          bidListeners.clear();
          transport.disconnect();
          subscribedGeneration = -1;
        }
        changed("SIGNED_OUT");
      }
    }
  }

  @Override
  public LocalDateTime serverNow() {
    return LocalDateTime.now(AuctionTime.ZONE).plus(clockOffset);
  }

  private List<Auction> auctions(JsonElement data) {
    List<Auction> out = new ArrayList<>();
    for (JsonElement a : data.getAsJsonArray()) {
      out.add(auction(a.getAsJsonObject()));
    }
    return out;
  }

  @Override
  public List<Auction> getAuctions(AuctionStatus filter) {
    return auctions(read("LIST_AUCTIONS", filter == null ? obj() : obj("status", filter.name())));
  }

  @Override
  public Auction getAuctionById(String id) {
    return auction(read("GET_AUCTION", obj("auctionId", id)).getAsJsonObject());
  }

  @Override
  public AuctionRoomSnapshot getRoomSnapshot(String id) {
    JsonObject o = read("GET_ROOM_SNAPSHOT", obj("auctionId", id)).getAsJsonObject();
    List<Bid> bids = new ArrayList<>();
    for (JsonElement b : o.getAsJsonArray("bids")) {
      bids.add(bid(b.getAsJsonObject()));
    }
    return new AuctionRoomSnapshot(auction(o.getAsJsonObject("auction")), bids);
  }

  @Override
  public List<Bid> getBidHistory(String id) {
    List<Bid> out = new ArrayList<>();
    for (JsonElement b : read("GET_BID_HISTORY", obj("auctionId", id)).getAsJsonArray()) {
      out.add(bid(b.getAsJsonObject()));
    }
    return out;
  }

  @Override
  public BidResult placeBid(String id, double amount) {
    try {
      JsonObject result =
          write("PLACE_BID", obj("auctionId", id, "amount", integer(amount))).getAsJsonObject();
      JsonArray history = result.getAsJsonArray("bids");
      Bid manual = null;
      for (JsonElement v : history) {
        Bid b = bid(v.getAsJsonObject());
        if (!b.isAuto()
            && b.getBidderUsername().equals(currentUser.getUsername())
            && b.getAmount() == amount) {
          manual = b;
        }
      }
      return BidResult.ok(
          "Đặt giá thành công.",
          longValue(result.getAsJsonObject("auction"), "currentPrice"),
          manual);
    } catch (ServerError e) {
      return BidResult.fail(e.getMessage());
    }
  }

  private long integer(double value) {
    if (!Double.isFinite(value)
        || value <= 0
        || value != Math.rint(value)
        || value > Validators.MAX_MONEY) {
      throw new ServerError(
          "VALIDATION_ERROR", "Số tiền phải là số nguyên dương trong giới hạn cho phép.");
    }
    return (long) value;
  }

  private void self(String username) {
    if (currentUser == null || !currentUser.getUsername().equalsIgnoreCase(username)) {
      throw new ServerError("FORBIDDEN", "");
    }
  }

  @Override
  public List<Auction> listProducts(String seller) {
    self(seller);
    return auctions(read("LIST_MY_PRODUCTS", obj()));
  }

  @Override
  public void saveProduct(Auction auction, String imagePath) {
    if (currentUser == null) {
      throw new ServerError("UNAUTHENTICATED", "");
    }
    requireProduct(auction);
    boolean editing = false;
    for (Auction existing : listProducts(currentUser.getUsername())) {
      if (existing.getId().equals(auction.getId())) {
        editing = true;
        break;
      }
    }
    saveProduct(auction, imagePath, false, editing);
  }

  @Override
  public void saveProduct(Auction a, String imagePath, boolean startNow, boolean editing) {
    requireProduct(a);
    self(a.getSellerUsername());
    JsonObject p =
        obj(
            "name",
            a.getItemName(),
            "description",
            a.getItem().getDescription(),
            "category",
            productCategory(a.getItemCategory()),
            "startingPrice",
            integer(a.getStartingPrice()),
            "minBidStep",
            integer(a.getMinBidStep()),
            "startNow",
            startNow,
            "endTime",
            a.getEndTime());
    if (!startNow && a.getStartTime() != null) {
      p.addProperty("startTime", a.getStartTime().toString());
    }
    if (editing) {
      p.addProperty("auctionId", a.getId());
    }
    if (imagePath != null) {
      try {
        byte[] bytes =
            imagePath.isBlank() ? new byte[0] : ProductImage.read(Path.of(imagePath));
        p.addProperty("imageBase64", Base64.getEncoder().encodeToString(bytes));
      } catch (IOException | InvalidPathException | SecurityException e) {
        throw new IllegalStateException("Không đọc được ảnh sản phẩm dưới 5 MB.", e);
      }
    }
    write(editing ? "UPDATE_PRODUCT_AUCTION" : "CREATE_PRODUCT_AUCTION", p);
  }

  private static void requireProduct(Auction auction) {
    if (auction == null || auction.getItem() == null) {
      throw new ServerError("VALIDATION_ERROR", "Invalid product");
    }
  }

  private static String productCategory(String value) {
    for (ItemCategory category : ItemCategory.values()) {
      if (category.name().equalsIgnoreCase(value) || category.getLabel().equalsIgnoreCase(value)) {
        return category.name();
      }
    }
    throw new ServerError("VALIDATION_ERROR", "Unknown category");
  }

  @Override
  public void deleteProduct(String seller, String id) {
    self(seller);
    write("DELETE_PRODUCT_AUCTION", obj("auctionId", id));
  }

  @Override
  public String getImagePath(String id) {
    JsonObject image = read("GET_IMAGE", obj("auctionId", id)).getAsJsonObject();
    String data = text(image, "imageBase64");
    if (data.isEmpty()) {
      return null;
    }
    try {
      Path cache = directory.resolve("images");
      Files.createDirectories(cache);
      byte[] bytes = Base64.getDecoder().decode(data);
      String hash =
          HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
      Path file = cache.resolve(hash + ".img");
      synchronized (imageCache) {
        if (!Files.exists(file)) {
          Path temporary = Files.createTempFile(cache, "image-", ".tmp");
          try {
            Files.write(temporary, bytes);
            Files.move(
                temporary,
                file,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
          } finally {
            Files.deleteIfExists(temporary);
          }
        }
      }
      return file.toString();
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("Máy chủ trả về dữ liệu ảnh không hợp lệ.", e);
    } catch (IOException | NoSuchAlgorithmException e) {
      throw new IllegalStateException("Không lưu được ảnh tải từ server.", e);
    }
  }

  @Override
  public List<Item> getSellerItems(String seller) {
    List<Auction> products = listProducts(seller);
    List<Item> items = new ArrayList<>(products.size());
    for (Auction product : products) {
      items.add(product.getItem());
    }
    return List.copyOf(items);
  }

  @Override
  public boolean createItemAndAuction(Item item, int minutes, double step) {
    LocalDateTime start = serverNow().plusSeconds(1);
    saveProduct(
        new Auction(
            UUID.randomUUID().toString(),
            item,
            currentUser.getUsername(),
            item.getStartingPrice(),
            null,
            AuctionStatus.OPEN,
            start,
            start.plusMinutes(minutes),
            step),
        null);
    return true;
  }

  @Override
  public boolean updateItem(Item item) {
    Auction existing = findProductByItemId(item.getId());
    existing.setItem(item);
    saveProduct(existing, null);
    return true;
  }

  @Override
  public boolean deleteItem(String id) {
    Auction existing = findProductByItemId(id);
    deleteProduct(currentUser.getUsername(), existing.getId());
    return true;
  }

  private Auction findProductByItemId(String itemId) {
    for (Auction product : listProducts(currentUser.getUsername())) {
      if (product.getItem().getId().equals(itemId)) {
        return product;
      }
    }
    throw new NoSuchElementException("Item not found: " + itemId);
  }

  @Override
  public WalletSnapshot getSnapshot(String username) {
    self(username);
    JsonObject o = read("GET_MY_WALLET_SNAPSHOT", obj()).getAsJsonObject();
    List<Transaction> history = new ArrayList<>();
    for (JsonElement e : o.getAsJsonArray("transactions")) {
      history.add(transaction(e.getAsJsonObject()));
    }
    return new WalletSnapshot(
        longValue(o, "balance"), longValue(o, "held"), longValue(o, "available"), history);
  }

  @Override
  public long getBalance(String u) {
    return getSnapshot(u).balance();
  }

  @Override
  public long getHeldAmount(String u) {
    return getSnapshot(u).held();
  }

  @Override
  public long getAvailable(String u) {
    return getSnapshot(u).available();
  }

  @Override
  public List<Transaction> getTransactions(String u) {
    return getSnapshot(u).transactions();
  }

  @Override
  public void deposit(String u, long amount) {
    self(u);
    write("DEPOSIT_SIMULATED", obj("amount", amount));
  }

  @Override
  public void withdraw(String u, long amount) {
    self(u);
    write("WITHDRAW_SIMULATED", obj("amount", amount));
  }

  @Override
  public AutoBid registerAutoBid(String id, long max, long increment) {
    return auto(
        write("SET_MY_AUTO_BID", obj("auctionId", id, "maxBid", max, "increment", increment))
            .getAsJsonObject());
  }

  @Override
  public void cancelAutoBid(String id) {
    write("CANCEL_MY_AUTO_BID", obj("auctionId", id));
  }

  @Override
  public AutoBid getMyAutoBid(String id) {
    JsonElement r = read("GET_MY_AUTO_BID", obj("auctionId", id));
    return r.isJsonNull() ? null : auto(r.getAsJsonObject());
  }

  @Override
  public List<AdminUser> listUsers() {
    List<AdminUser> out = new ArrayList<>();
    for (JsonElement v : read("LIST_USERS", obj()).getAsJsonArray()) {
      JsonObject o = v.getAsJsonObject();
      AdminUser u = new AdminUser(user(o), time(o, "createdAt"));
      u.setLocked(o.get("locked").getAsBoolean());
      out.add(u);
    }
    return out;
  }

  @Override
  public void setLocked(String actor, String id, boolean locked) {
    write(locked ? "LOCK_USER" : "UNLOCK_USER", obj("userId", id));
  }

  @Override
  public void setRole(String actor, String id, UserRole role) {
    write("CHANGE_USER_ROLE", obj("userId", id, "role", role));
  }

  @Override
  public void deleteUser(String actor, String id) {
    write("DELETE_USER", obj("userId", id));
  }

  @Override
  public List<Auction> listAuctions() {
    return auctions(read("ADMIN_LIST_AUCTIONS", obj()));
  }

  @Override
  public void cancelAuction(String id, String reason) {
    write("CANCEL_AUCTION", obj("auctionId", id, "reason", reason));
  }

  @Override
  public void deleteAuction(String id) {
    write("DELETE_AUCTION", obj("auctionId", id));
  }

  @Override
  public void registerBidListener(String id, Consumer<Bid> listener) {
    bidListeners.computeIfAbsent(id, k -> new CopyOnWriteArrayList<>()).add(listener);
  }

  @Override
  public void unregisterBidListener(String id, Consumer<Bid> listener) {
    var list = bidListeners.get(id);
    if (list != null) {
      list.remove(listener);
    }
  }

  @Override
  public void addChangeListener(Consumer<String> listener) {
    changes.add(listener);
  }

  @Override
  public void removeChangeListener(Consumer<String> listener) {
    changes.remove(listener);
  }

  private void changed(String type) {
    for (var listener : changes) {
      try {
        listener.accept(type);
      } catch (RuntimeException e) {
        LOGGER.log(Level.WARNING, "Lỗi listener sự kiện " + type, e);
      }
    }
  }

  private void onEvent(JsonObject e) {
    String type = text(e, "event");
    if (type.equals("USER_CHANGED")) {
      String session = token;
      try {
        User refreshed = user(unwrap(response("GET_ME", "", obj(), session, null), session)
            .getAsJsonObject());
        synchronized (subscriptions) {
          if (!session.equals(token)) {
            return;
          }
          currentUser = refreshed;
        }
      } catch (ServerError ignored) {
        return;
      }
    }
    if (type.equals("BID_PLACED") && e.has("bid")) {
      Bid b = bid(e.getAsJsonObject("bid"));
      for (var listener :
          bidListeners.getOrDefault(b.getAuctionId(), new CopyOnWriteArrayList<>())) {
        try {
          listener.accept(b);
        } catch (RuntimeException error) {
          // One broken view must not suppress other observers or the change event.
          LOGGER.log(Level.WARNING, "Lỗi listener lượt đặt giá.", error);
        }
      }
    }
    changed(type);
  }

  @Override
  public void close() {
    closed = true;
    heartbeat.shutdownNow();
    transport.close();
    changes.clear();
    bidListeners.clear();
  }
}
