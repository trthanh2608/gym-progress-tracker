# Task 2.7.3B · Diễn tập Flyway và đăng ký

## Cách chạy và phạm vi cô lập

BOM của Spring Boot `3.3.0` chọn `flyway-core` và `flyway-mysql` `10.10.0`. [Tài liệu module MySQL của Flyway](https://documentation.red-gate.com/flyway/reference/database-driver-reference/mysql)

Hai thư viện này chỉ thuộc `scope=test` trong profile Maven `mysql-rehearsal`. JVM kiểm thử gọi Flyway trực tiếp, đặt `baselineOnMigrate=false` và `cleanDisabled=true`. Lớp kiểm thử chỉ nạp Spring MVC và Security đã khai báo, vì vậy Hibernate, Boot Flyway auto-configuration, SQL init và datasource phát triển đều nằm ngoài luồng thử nghiệm. Các bản nháp `.sql.draft` chỉ được sao chép vào thư mục tạm do lần chạy tạo ra. `application.yml`, entity `User`, repository và luồng đăng ký của ứng dụng hiện tại vẫn dùng cấu hình và mã cũ.

Điều kiện chạy là Windows, Python 3, Maven, JDK từ 17 và bộ `mysqld.exe`/`mysql.exe` MySQL 8.0 có sẵn. Maven cần tải dependency vào cache workspace lần đầu. Có thể thêm `--offline` khi cache đã đủ.

```powershell
Set-Location .\backend
python migration-review/test_disposable_mysql.py --mysql-bin 'C:\Program Files\MySQL\MySQL Server 8.0\bin' --flyway
mvn.cmd -Pdatabase-it verify
```

Launcher tạo datadir mới dưới `backend/target`, khởi tạo máy chủ bằng shared memory với TCP tắt rồi cấp thông tin đăng nhập ngẫu nhiên cho các schema fixture. Sau đó nó khởi động lại đúng máy chủ đó trên `127.0.0.1` với cổng ngẫu nhiên. Connector/J dùng TLS. Mỗi kết nối JDBC kiểm tra tên schema, UUID, datadir, địa chỉ bind, cổng và phiên bản trước khi trả kết nối cho Flyway hoặc mã ghi dữ liệu. Launcher không nhận URL JDBC tùy ý. Chạy trực tiếp profile qua Maven mà thiếu nhận diện do launcher cung cấp sẽ thất bại trước khi mở kết nối. Khi xong, launcher dừng tiến trình của nó và dọn thư mục thử nghiệm.

## Chính sách định danh được thử

Luồng hiện tại cắt khoảng trắng username/email bằng `String.strip()`, giữ kiểu chữ username và hạ email bằng `Locale.ROOT` trước khi lưu. Bản thử giữ cách hiển thị này. Khóa username lấy giá trị đã cắt, viết hoa `Locale.ROOT`, mã hóa UTF-8 và kiểm tra giới hạn byte. Khóa email dùng cùng cách sau bước viết thường theo quy tắc hiện tại. Bảng `users` của fixture lưu hai khóa bằng `VARBINARY`, với hai chỉ mục duy nhất độc lập. Tra cứu đăng nhập và kiểm tra trùng dùng đúng khóa mà giao dịch ghi tạo ra.

- `Alice`, `alice`, `ALICE` và các biến thể có dấu cách ASCII ở hai đầu dùng chung khóa. `String.strip()` giữ ký tự `NBSP`.
- `cafe` và `café` có khóa khác nhau. Collation `utf8mb4_0900_ai_ci` của fixture coi chúng bằng nhau khi so sánh `UPPER(username)`. Nếu chuyển trực tiếp một hệ thống dùng collation đó sang khóa nhị phân, một biệt danh đăng nhập cũ có thể ngừng hoạt động. Đăng ký một tên khác dấu trong giai đoạn chuyển tiếp cũng có thể khiến cách tra cũ trả nhiều hàng.
- `Straße` và `STRASSE` trùng vì Java đổi `ß` thành `SS`. `İ` và `i` khác khóa. Dạng dựng sẵn và dạng dấu kết hợp được giữ riêng theo bytes. Cần chốt chính sách với dữ liệu đích, gồm dấu tiếng Việt và Unicode, trước khi dùng khóa mới cho tài khoản thật. [Quy tắc Unicode và collation của MySQL](https://dev.mysql.com/doc/refman/8.0/en/charset-unicode-sets.html)

## Giao dịch đăng ký và lỗi HTTP

Bộ thử dùng controller, DTO, validation, Spring Security, xác thực BCrypt và JSON lỗi hiện tại qua MockMvc. Adapter thử nghiệm thay persistence của `UserRepository` bằng JDBC. Hai yêu cầu cùng qua bước kiểm tra có sẵn, sau đó dừng tại một hàng rào đồng bộ khi đã mở hai giao dịch trên hai kết nối riêng. Chỉ mục MySQL quyết định giao dịch nào ghi được. Phản hồi `201` được tạo sau khi commit. Giao dịch thua được hoàn tác trước khi trả `409`.

Adapter phân loại lỗi `1062` với SQLState `23000` và chính xác tên chỉ mục `uq_users_username_key` hoặc `uq_users_email_key` trong thông báo của driver tại MySQL thử nghiệm. Khi một chỉ mục khác từ chối dữ liệu, HTTP trả `500` chung. Hai phản hồi đều được kiểm tra bằng JSON cố định và giữ BCrypt cho bản ghi thành công. Cách trích tên chỉ mục đã thử trên driver `8.3.0` và MySQL `8.0.46`. Khi tích hợp JPA, ưu tiên metadata Hibernate nếu có và kiểm tra cách driver bọc lỗi ở cả `flush` và `commit`. Nếu không xác minh được tên chỉ mục, giữ phản hồi lỗi máy chủ chung. [Mã lỗi Connector/J](https://dev.mysql.com/doc/connectors/en/connector-j-reference-error-sqlstates.html)

## Kiểm thử và khôi phục

Đã chạy với MySQL `8.0.46`, Flyway `10.10.0` và Connector/J `8.3.0`. Kết quả đạt 7 ca MySQL và 46 bài đăng ký/xác thực chạy tập trung. Lần chạy đầy đủ đạt 446 bài backend và 14 bài H2. Maven compile và kiểm tra khoảng trắng Git cũng đạt. Maven chạy trên JDK 21 với đích biên dịch Java 17.

| Ca kiểm thử | Điều kiện đạt |
| --- | --- |
| Tạo mới | Flyway áp dụng V1–V3, ghi ba dòng SQL có checksum. Sáu bảng, hai khóa duy nhất và năm khóa ngoại hoạt động. Hai lần gọi lại `migrate` thực hiện 0 migration. `validate` từ chối bản V3 tạm đã bị sửa và lịch sử thật giữ nguyên. |
| Nâng cấp fixture | So sánh bảng, cột, chỉ mục và khóa ngoại với schema tham chiếu V1. Xác nhận Flyway từ chối schema có dữ liệu khi chưa baseline. Baseline rõ ràng tại V1, chạy V2, điền khóa, chạy V3 và đối chiếu toàn bộ thông tin cũ ở sáu bảng, gồm hash BCrypt. Đăng nhập `ALICE` trả lại đúng tài khoản `Alice` cũ. |
| Khóa trùng hoặc thiếu | Báo cáo preflight phát hiện dữ liệu. V3 thất bại và ghi dòng lịch sử `success=false`. Cả hai cột vẫn nullable, chỉ mục duy nhất chưa hình thành và các dòng hiện có giữ nguyên. |
| DDL chỉ áp dụng một phần | V4 tổng hợp thêm một cột bằng câu DDL đầu tiên. Câu thứ hai thất bại. Lịch sử ghi V4 thất bại nhưng metadata vẫn thấy cột mới. |
| Khôi phục | Tạo schema đích mới từ V1–V3, nạp lại snapshot logic sáu bảng đã chụp trước V4 và đối chiếu toàn bộ dòng, khóa ngoại và checksum. `validate` đạt và chạy lại thực hiện 0 migration. Snapshot này kiểm tra phục hồi logic trong fixture. Bản sao lưu và thời gian phục hồi của môi trường triển khai thật cần một lần diễn tập riêng. |
| Đăng ký đồng thời | Một `201` và một `409` cho từng cuộc đua username/email, hai kết nối khác nhau, đúng một hàng mới và mật khẩu BCrypt. Chỉ mục khác gây lỗi `500` đã được lọc. |

Khi migration lỗi, người vận hành giữ luồng ghi đóng, kiểm tra `flyway_schema_history`, rồi so cột và chỉ mục thật với trạng thái mong đợi. MySQL có thể giữ câu DDL đã hoàn tất ngay cả khi cả phiên bản bị đánh dấu lỗi. Chọn phương án khôi phục hoặc sửa tiếp đã được phê duyệt trên bản sao, kiểm tra lại toàn bộ dữ liệu và lịch sử. `repair` chỉ được xem xét thủ công sau khi cấu trúc thật và trạng thái dự kiến đã khớp. Bộ thử chủ động giữ schema lỗi để kiểm tra và khôi phục sang schema khác. [MySQL atomic DDL](https://dev.mysql.com/doc/refman/8.0/en/atomic-ddl.html) · [Flyway validate và checksum](https://documentation.red-gate.com/flyway/reference/commands/validate)

## Checklist trước khi nâng cấp `gym_tracker`

1. Có phê duyệt đúng máy chủ, schema, tài khoản vận hành và thời gian. Xác nhận UUID, version MySQL, bản ứng dụng, driver, Flyway, charset/collation, SQL mode, engine và giới hạn chỉ mục.
2. Lấy bản sao lưu bảo vệ và chứng minh có thể khôi phục. So sánh cấu trúc bản sao với V1. Chạy preflight chỉ đọc và kiểm tra collision bằng hàm Java đã duyệt. Giải quyết tài khoản trùng và xác minh chủ sở hữu, các liên kết và dòng thiếu. Ghi nhận phê duyệt riêng cho baseline và từng thay đổi dữ liệu cũ.
3. Diễn tập mới, nâng cấp, chạy lặp, DDL lỗi và khôi phục trên bản sao tương đương đích. Tính thời gian bảo trì và chốt cách dừng ghi từ trước V2 đến khi ứng dụng và V3 đã đồng bộ. Dùng tài khoản migration riêng.
4. Triển khai writer và lookup dùng chung khóa, chạy backfill có thể tiếp tục theo lô, đối chiếu từng khóa với dữ liệu gốc rồi mới cho phép V3. Đặt Hibernate `ddl-auto=validate`, SQL init `never`, Flyway tự khởi động `false`, `baselineOnMigrate=false` và `cleanDisabled=true`.
5. Kiểm tra checksum, lịch sử, khóa ngoại, dữ liệu mẫu thật đã được phép kiểm tra và các luồng đăng ký, đăng nhập, session/CSRF. Chạy hai đăng ký đồng thời, xác nhận `201`/`409`. Chỉ mở lại ghi khi mọi kiểm tra đạt và có phương án phục hồi đã diễn tập.

**Task 2.7.3C.** Chốt quy tắc định danh phù hợp với tài khoản cũ từ bản sao đã duyệt. Thêm hai mapping và writer vào mã ứng dụng, dùng lookup theo khóa trong đăng nhập và đưa việc phân loại `409` ra ngoài biên giao dịch. Chuẩn bị backfill phiên bản triển khai có điểm dừng, baseline được duyệt và cách cấu hình Hibernate/Flyway rõ ràng. Thử qua cổng HTTP thật và qua Hibernate trên MySQL tương đương môi trường đích. Giữ việc nâng cấp database đang dùng là một quyết định phê duyệt riêng.
