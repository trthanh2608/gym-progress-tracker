# Task 2.7.3C.2 · Diễn tập Strategy B với Spring Boot

## Điều gì chạy ở đâu

`User` vẫn chỉ ánh xạ các cột hiện tại. MySQL tính `UPPER(username)` và `UPPER(email)` trong hai cột ảo `username_identity` và `email_identity`. Hai chỉ mục `UNIQUE` độc lập lưu giá trị trên toàn bộ khóa. Hibernate tiếp tục ghi username, email và hash BCrypt qua `UserRepository`. Không có cột khóa nào để Java điền hoặc sửa. [Chỉ mục trên cột sinh MySQL](https://dev.mysql.com/doc/refman/8.0/en/create-table-secondary-indexes.html)

Đường Flyway Strategy B dùng V1 đã diễn tập và [V2 Strategy B](strategy-b/V2__enforce_legacy_account_uniqueness.sql). Launcher tạo MySQL riêng, xác minh UUID, datadir, schema và loopback trước khi ghi. Bộ thử chỉ chép đúng hai tệp vào thư mục tạm, chạy Flyway tường minh rồi khởi động `GymTrackerApplication` với datasource đã xác minh, `ddl-auto=validate` và SQL init `never`. `baselineOnMigrate=false`, `cleanDisabled=true`. V2/V3 khóa nhị phân cũ giữ nguyên ở `drafts/`, ngoài vị trí quét. Suite lịch sử của chúng được giữ làm bằng chứng, ngoài lựa chọn mặc định của profile MySQL hiện tại.

Ứng dụng mặc định đặt `spring.flyway.enabled=false`. JAR ứng dụng không chứa Flyway hay SQL Strategy B. `ddl-auto=update` trong cấu hình phát triển là thiết lập có từ trước. Thay đổi này không thêm entity mapping hay schema update mới. Quyền chống trùng tại DB chỉ xuất hiện khi hai chỉ mục đã được cài đặt bằng migration được phê duyệt.

```powershell
Set-Location .\backend
python migration-review/test_disposable_mysql.py --mysql-bin 'C:\Program Files\MySQL\MySQL Server 8.0\bin' --flyway
mvn.cmd -Pdatabase-it verify
```

Profile `mysql-rehearsal` biên dịch và chạy các lớp kiểm thử trong `target/mysql-rehearsal-classes`. Maven và IDE có thể chạy cấu hình mặc định độc lập mà không trộn bytecode biên dịch có và thiếu dependency Flyway.

## Giao dịch đăng ký và thông báo lỗi

`RegistrationService` giữ kiểm tra DTO, BCrypt, thao tác cắt khoảng trắng hiện có, cách viết thường email và hai tra cứu trước khi ghi. Hai request đồng thời vẫn có thể cùng vượt qua các tra cứu. Chỉ mục của MySQL phân xử tại lệnh `INSERT`. `register` dùng `NOT_SUPPORTED` để giao dịch bên ngoài, nếu có, được tạm ngưng. Repository `saveAndFlush` làm chủ giao dịch ghi. Mã tạo `201` sau khi lời gọi này kết thúc thành công, và xử lý lỗi sau khi giao dịch đã rollback. [Giao dịch trong Spring](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/tx-propagation.html)

Chỉ lỗi JDBC có mã MySQL `1062`, SQLState `23000` và nhãn cuối khớp đúng `uq_users_username_identity` hoặc `uq_users_email_identity` mới thành `409` tương ứng. Không tìm tên chỉ mục trong phần giá trị bị trùng. Lỗi đọc hoặc ghi khác trong persistence đăng ký trả `500` với thông báo chung. JSON vẫn dùng `status`, `message` và `error`. Không trả tên chỉ mục, câu SQL, nội dung ngoại lệ hoặc BCrypt. Cấu hình diễn tập tắt log chi tiết ngoại lệ JDBC của Hibernate. Kiểm tra cấu hình log ở môi trường triển khai trước khi bật writer với dữ liệu thật. [Mã lỗi Connector/J](https://dev.mysql.com/doc/connectors/en/connector-j-reference-error-sqlstates.html)

`LoginAuthenticationProvider` và repository tiếp tục dùng truy vấn `UPPER(username) = UPPER(?)`. Trên fixture, cột nguồn, cột sinh và kết nối đều dùng `utf8mb4_0900_ai_ci`. `Alice`/`ALICE`, `Café`/`CAFE`/dấu kết hợp, `Straße`/`STRASSE` và `ia`/`ıa` vẫn trỏ về cùng ID cũ. Giá trị lưu và hiển thị được giữ nguyên. Cột sinh là `VARCHAR(255)` và nullable như cột nguồn. Các giá trị `NULL` có sẵn vẫn cần rà soát, vì `UNIQUE` cho phép nhiều `NULL`. Luồng đăng ký hiện tại yêu cầu username và email hợp lệ.

## Diễn tập và phục hồi

Đã chạy trên OpenJDK 17.0.21.1 với MySQL 8.0.46 cô lập. Profile hiện hành đạt 12 ca Strategy B ứng dụng thật và 7 ca so sánh tương thích. Lần chạy tập trung đạt 52 bài đăng ký và xác thực. Bộ đầy đủ đạt 452 bài backend và 14 bài H2. Maven compile và `git diff --check` đạt.

| Ca kiểm thử | Điều đã kiểm chứng |
| --- | --- |
| Tạo mới | V1 và V2 có lịch sử và checksum. Chạy lại thực thi 0 migration. Sửa checksum trong bản tạm bị `validate` từ chối. Spring Boot khởi động với Hibernate `validate`. |
| Nâng cấp | So sánh cột, khóa ngoại, chỉ mục, engine và collation với schema V1 tham chiếu trước baseline tường minh. Snapshot sáu bảng giữ nguyên ID, BCrypt, chuỗi hiển thị và chủ sở hữu. Ứng dụng thật đăng nhập các alias cũ và truy cập đúng Workout, Set, Nutrition và Body Weight. Kiểm tra session, CSRF, đăng xuất và chặn thao tác chéo owner. |
| Khóa duy nhất | Xác minh biểu thức, charset/collation, nullability và chỉ mục đủ độ dài. Lưu được các giá trị khác nhau ở cuối username 255 ký tự và email 254 ký tự. `EXPLAIN` trên schema có dữ liệu dùng cả chỉ mục username và email. |
| Đăng ký đồng thời | Sáu cặp HTTP qua controller, Security, BCrypt và JPA thật. Mỗi cặp có một `201`, một `409` và đúng một hàng, kể cả biến thể Unicode và chữ `ı`. Chỉ mục ngoài và `CHECK` lỗi trả `500` chung, không sinh tài khoản. |
| Từ chối schema hoặc dữ liệu | Schema khác collation bị từ chối trước baseline. Preflight phát hiện nhóm trùng theo `UPPER()` trước khi ghi lịch sử. Ca cố tình vượt preflight chỉ trên fixture xác minh V2 thất bại, giá trị cũ nguyên vẹn, chỉ mục và cột sinh chưa xuất hiện. |
| Phục hồi | V3 tổng hợp lỗi sau khi câu DDL đầu đã commit. Lịch sử báo lỗi trong khi cột đánh dấu vẫn còn. Khôi phục snapshot logic sang schema cô lập khác, phục hồi các giá trị gốc, xác minh checksum và chạy lại với 0 migration. Không chạy `repair` tự động. |

## Điều kiện trước triển khai

1. Xin phê duyệt đúng máy chủ và schema. Lấy backup và xác minh phục hồi trên bản sao được phép. Kiểm tra server, driver, charset, collation và `NO PAD` của hai cột và kết nối, đối chiếu với ứng dụng hiện hành. Nếu khác fixture, dừng và xác minh lại biểu thức, khóa và alias. [Preflight chỉ đọc](preflight_legacy.sql)
2. Đối chiếu cấu trúc với V1 và kiểm tra lịch sử Flyway. Bản V2 Strategy B chỉ dành cho đường migration chưa dùng V2/V3 cũ. Nếu một môi trường đã ghi các bản cũ, lập migration tiến riêng, giữ nguyên checksum đã áp dụng. Kiểm tra username/email thiếu, trống và nhóm trùng theo `UPPER()`. Xử lý trường hợp mơ hồ bằng phê duyệt riêng. Giữ tài khoản và liên kết hiện hữu trong khi rà soát.
3. Diễn tập trên bản sao có kích thước và cấu hình tương đương. Đo chi phí xây chỉ mục và thời gian khóa. Tạm dừng ghi tài khoản trong lúc preflight và DDL. Với schema cũ chỉ baseline tường minh sau khi đã duyệt V1. Dùng Flyway như bước triển khai riêng, giữ startup Flyway tắt, Hibernate `validate` và SQL init `never` trong cấu hình triển khai. Kiểm tra log, API và khả năng hồi phục trước khi mở ghi.
4. Khi DDL lỗi, giữ luồng ghi đóng. Đối chiếu `flyway_schema_history` với cột và chỉ mục thực tế trước khi chọn khôi phục hoặc sửa tiến. Khôi phục logic trong fixture không thay thế lần thử phục hồi backup thật. [MySQL atomic DDL](https://dev.mysql.com/doc/refman/8.0/en/atomic-ddl.html)

Bản ứng dụng đủ điều kiện diễn tập có kiểm soát trên bản sao tương đương môi trường đích. Điều này chưa xác minh cấu hình và dữ liệu của `gym_tracker`, chưa bổ sung quyền chạy migration ở đó.

## Tệp thay đổi

| Phạm vi | Tệp dưới `backend/` |
| --- | --- |
| Ứng dụng | `src/main/java/com/gymtracker/service/RegistrationService.java`, `src/main/java/com/gymtracker/exception/GlobalExceptionHandler.java`, `src/main/java/com/gymtracker/exception/RegistrationUnavailableException.java`, `src/main/resources/application.yml` |
| Migration và cấu hình diễn tập | `migration-review/identity-alternatives/B__generated_legacy_uniqueness.sql.draft` được chuyển thành `migration-review/strategy-b/V2__enforce_legacy_account_uniqueness.sql`, `migration-review/test_disposable_mysql.py`, `pom.xml`, `src/test/resources/mysql-rehearsal/strategy-b-application.yml` |
| Kiểm thử Spring và đơn vị | `src/test/java/com/gymtracker/controller/AuthControllerTest.java`, `src/test/java/com/gymtracker/controller/SessionAuthenticationTest.java`, `src/test/java/com/gymtracker/service/RegistrationServiceTest.java` |
| Kiểm thử MySQL cô lập | `src/test/java/com/gymtracker/mysqlrehearsal/GeneratedIdentityApplicationRehearsal.java`, `src/test/java/com/gymtracker/mysqlrehearsal/IdentityCompatibilityRehearsal.java`, `src/test/java/com/gymtracker/mysqlrehearsal/LegacyJpaAuth.java`, `src/test/java/com/gymtracker/mysqlrehearsal/MysqlFlywayRehearsal.java`, `src/test/java/com/gymtracker/mysqlrehearsal/RehearsalRegistration.java`, `src/test/java/com/gymtracker/mysqlrehearsal/VerifiedMysql.java` |
| Tài liệu | `DATABASE_TESTING.md`, `migration-review/IDENTITY_COMPATIBILITY.md`, `migration-review/STRATEGY_B_APPLICATION.md` |
