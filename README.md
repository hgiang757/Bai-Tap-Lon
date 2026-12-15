# Digital Auction — Hệ thống đấu giá trực tuyến

Digital Auction là ứng dụng đấu giá dành cho nhiều người dùng. Người bán mở phiên cho sản phẩm, người mua trả giá trên giao diện JavaFX, còn quản trị viên quản lý tài khoản và phiên đấu giá. Một server xử lý mọi lượt đặt giá, cập nhật các client đang theo dõi và tất toán qua ví VND giả lập khi phiên kết thúc.

## Công nghệ và môi trường

| Thành phần | Công nghệ và yêu cầu |
| --- | --- |
| Build | JDK 25 và Apache Maven. Lệnh `mvn -version` phải hiển thị Java 25. Lần build đầu cần kết nối Internet để Maven tải thư viện. |
| Client | JavaFX 26.0.2, FXML và CSS. Máy chạy client cần có môi trường đồ họa. Maven tải JavaFX theo hệ điều hành. |
| Server | Java Socket qua TCP, trao đổi thông điệp JSON bằng Gson 2.13.2. Server lưu tài khoản, phiên, lượt đặt giá và giao dịch trong `data/state.json`. |
| Kiểm thử | JUnit Jupiter, JaCoCo và Checkstyle. GitHub Actions chạy cả kiểm thử JavaFX trên Linux với Xvfb. |

## Build

Để lấy nhánh `main` và đóng gói ứng dụng từ dòng lệnh, chạy các lệnh dưới đây. Nếu đã tải ZIP, giải nén và mở terminal tại thư mục chứa `pom.xml`, rồi bắt đầu từ lệnh `java -version`.

```shell
git clone --branch main https://github.com/hgiang757/Bai-Tap-Lon.git
cd Bai-Tap-Lon
java -version
mvn -version
mvn -B package -DskipTests
```

Maven tạo `target/digital-auction-1.0.0.jar`. Để chạy bộ kiểm thử, kiểm tra độ bao phủ dòng (ngưỡng 60%) và quy tắc mã nguồn, dùng `mvn -B verify`. Trên máy có giao diện đồ họa, dùng `mvn -B verify "-Dauction.ui.tests=true"` để chạy thêm kiểm thử giao diện.

## Chạy server và nhiều client trên Windows

### 1. Khởi động server

Mở PowerShell tại thư mục dự án. **Lần đầu**, khi chưa có `data/state.json`, đặt mật khẩu cho tài khoản quản trị `admin_hieu` trong chính cửa sổ sắp chạy server. Mật khẩu dài 8–128 ký tự, có ít nhất một chữ cái A–Z hoặc a–z và một chữ số.

```powershell
$env:AUCTION_ADMIN_PASSWORD = [System.Net.NetworkCredential]::new(
    '', (Read-Host 'Nhap mat khau cho admin_hieu' -AsSecureString)
).Password
```

Chạy lệnh sau và giữ cửa sổ mở. Ở những lần sau, chạy lại lệnh này từ cùng thư mục để server nạp dữ liệu đã lưu.

```powershell
.\Start-Server.cmd
```

Khi thấy dòng `Auction JSON server listening on`, server đã sẵn sàng. Mặc định server lắng nghe trên mọi giao diện mạng ở cổng TCP `8888`. Script tự chạy bước đóng gói Maven trước khi khởi động.

### 2. Mở các client

Mở **một cửa sổ PowerShell mới cho mỗi client**, vào thư mục dự án rồi chạy cùng một lệnh trong từng cửa sổ:

```powershell
.\Start-Client.cmd -ServerHost 127.0.0.1 -Port 8888
```

Nếu client chạy trên máy khác trong cùng mạng LAN, thay `127.0.0.1` bằng địa chỉ IPv4 của **máy server**. Nếu kết nối thất bại, kiểm tra dòng thông báo khởi động ở bước 1 và dùng `Test-NetConnection <IP-máy-server> -Port 8888` trên máy client để kiểm tra cổng.

### 3. Thử một phiên đấu giá

1. Trên client thứ nhất, đăng ký và đăng nhập bằng vai trò **Người bán**. Tạo sản phẩm, nhập giá khởi điểm, bước giá và giờ kết thúc, rồi chọn **Bắt đầu ngay**.
2. Trên hai client khác, đăng ký hai tài khoản **Người mua**. Mỗi người vào **Ví của tôi**, nạp tiền giả lập rồi mở cùng phiên vừa tạo.
3. Đặt giá từ một client với số tiền ít nhất bằng giá hiện tại cộng bước giá. Quan sát giá, người dẫn đầu và lịch sử cập nhật ở client còn lại. Nếu cả hai cùng trả một mức giá hợp lệ, server chỉ ghi nhận một lượt ở mức đó.

### Chạy trực tiếp bằng Java

Sau bước build, có thể dùng các lệnh sau trên Windows, Linux hoặc macOS. Hãy build trên hệ điều hành chạy client để có đúng thư viện JavaFX. Khi khởi tạo thư mục dữ liệu mới, cấp biến môi trường `AUCTION_ADMIN_PASSWORD` cho tiến trình server. Trên Bash, có thể nhập ẩn bằng `read -rs -p "Mat khau admin: " AUCTION_ADMIN_PASSWORD` rồi chạy `export AUCTION_ADMIN_PASSWORD`.

```shell
# Terminal 1 — server
java -jar target/digital-auction-1.0.0.jar

# Terminal 2 trở đi — mỗi terminal một client, sau khi server đã lắng nghe
java "-Dauction.host=127.0.0.1" "-Dauction.port=8888" -cp target/digital-auction-1.0.0.jar com.auction.client.App
```

## Chức năng đã hoàn thành

| Chức năng | Hành vi của hệ thống |
| --- | --- |
| Tài khoản và quản trị | Đăng ký người mua hoặc người bán, đăng nhập và phân quyền. Quản trị viên có thể khóa, mở khóa, đổi vai trò, xóa tài khoản đủ điều kiện và hủy phiên kèm lý do. |
| Quản lý sản phẩm | Người bán đăng sản phẩm kèm ảnh, đặt giá khởi điểm, bước giá và lịch đấu. Chủ phiên có thể sửa hoặc xóa phiên sắp bắt đầu khi chưa có lượt đặt giá. |
| Đấu giá thời gian thực | Client xem danh sách phiên, lịch sử và biểu đồ giá. Server kiểm tra trạng thái phiên, bước giá và số dư khi xử lý từng lệnh, rồi gửi cập nhật qua socket cho các client đang theo dõi. |
| Đặt giá tự động và gia hạn | Người mua đặt giá trần và bước tăng cho chế độ tự động. Một lượt đặt giá hợp lệ trong 30 giây cuối kéo dài hạn kết thúc thêm 60 giây. |
| Ví và tất toán | Người dùng nạp, rút tiền giả lập và xem lịch sử giao dịch. Server giữ số tiền người dẫn đầu đã cam kết, giải phóng khi bị vượt giá và chuyển tiền từ người thắng sang người bán khi kết thúc phiên. |
| Lỗi kết nối và khôi phục | Client có thể đối soát lệnh sau khi mất kết nối. Server nhận diện lệnh gửi lại bằng `commandId` để tránh ghi nhận hai lần và nạp lại dữ liệu đã lưu khi khởi động lại. |
| Trợ lý trong phòng đấu giá | Xem tóm tắt phiên từ dữ liệu server. Để hỏi đáp bằng AI, cấu hình Gemini hoặc Ollama trên máy server. Trên Windows, dùng `.\Gemini.cmd -ConfigureGemini` ở bước 1 để nhập khóa Gemini và khởi động server. Các chức năng đấu giá dùng được khi chưa cấu hình AI. |

## Cấu trúc thư mục

| Đường dẫn | Nội dung |
| --- | --- |
| `src/main/java/com/auction/client/` | Ứng dụng JavaFX, controller, điều hướng và dịch vụ kết nối server. |
| `src/main/resources/com/auction/client/` | Các màn hình FXML, giao diện CSS và thông tin liên hệ. |
| `src/main/java/com/auction/server/` | `network/` nhận kết nối TCP, `service/` xử lý nghiệp vụ, `model/` định nghĩa đối tượng, `dao/` đọc ghi dữ liệu, `assistant/` xử lý hỏi đáp. |
| `src/main/java/com/auction/shared/` | Giao thức JSON, quy ước trao đổi ảnh và tin nhắn trợ lý dùng chung. |
| `src/test/` | Kiểm thử nghiệp vụ, socket, giao diện JavaFX, tích hợp client–server và script khởi động Windows. |
| `pom.xml`, `config/`, `.github/workflows/` | Cấu hình Maven, Checkstyle và quy trình kiểm thử tự động. |

### Trạng thái trên server

Khi khởi động, `StateJsonMapper` khôi phục tài khoản và phiên đấu giá từ `state.json` vào `AuctionContext`. Mỗi tài khoản giữ một `Wallet`. Mỗi `Auction` giữ sản phẩm do `ItemFactory` tạo, giá hiện tại, thời gian, trạng thái và lịch sử `BidTransaction`. Khi người bán sửa sản phẩm cùng danh mục, server cập nhật trực tiếp `Item` đang gắn với phiên. Khi đổi danh mục, factory tạo đối tượng thuộc lớp phù hợp và giữ mã sản phẩm.

`AuctionService` xử lý yêu cầu dưới khóa giao dịch chung. Khi đặt giá, `BiddingLogic` kiểm tra quyền của tài khoản, luật của phiên và số dư khả dụng. `Auction.acceptBid()` cập nhật giá, người dẫn đầu và lịch sử trên chính phiên đang có trong RAM. `AuctionRepository` lưu bản chụp JSON trước khi server phát sự kiện cho client. Nếu ghi đĩa thất bại, mapper dựng lại các đối tượng từ bản chụp trước giao dịch. Server thay dữ liệu trong cùng `AuctionContext` và bỏ các sự kiện chưa phát. Quy tắc đặt giá tự động, lịch sử giao dịch ví và kết quả lệnh đã xử lý vẫn dùng JSON trong RAM.

## Video demo

Nhóm sẽ bổ sung liên kết video tại đây.
