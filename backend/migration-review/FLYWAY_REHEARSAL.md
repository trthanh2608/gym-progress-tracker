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

## Task 2.7.3C · Kiểm tra tương thích định danh

Kết quả [Task 2.7.3C.1](IDENTITY_COMPATIBILITY.md) xác minh một phương án thay thế trên MySQL cô lập. Phần bên dưới giữ nguyên bối cảnh của bản thử khóa nhị phân và lý do bản thử đó dừng lại.

### Cách luồng cũ và bản thử so sánh tài khoản

`RegistrationRequest` áp dụng `String.strip()` cho hai trường khi nhận dữ liệu. Username lưu kiểu chữ sau khi cắt khoảng trắng. Email được `RegistrationService` viết thường với `Locale.ROOT` trước khi lưu. `LoginAuthenticationProvider` cắt khoảng trắng username và gọi `findByUsernameIgnoreCase`. Spring Data JPA tạo phép so sánh `UPPER(username) = UPPER(?)`. Hai kiểm tra trùng khi đăng ký cũng dùng `IgnoreCase`. Kết quả còn phụ thuộc charset và collation của cột trong MySQL. [Quy tắc collation của MySQL](https://dev.mysql.com/doc/refman/8.0/en/charset-unicode-sets.html)

Khóa **ứng viên** trong `RehearsalRegistration` dùng `strip()` → `toUpperCase(Locale.ROOT)` → UTF-8 cho username. Email đi qua `strip()` → `toLowerCase(Locale.ROOT)` → `toUpperCase(Locale.ROOT)` → UTF-8 để dùng cùng cách từ email nhận vào và email đã lưu. Đây là phép chuyển chữ hoa của Java, không phải Unicode case folding. Bản thử giữ dấu và dạng biểu diễn Unicode, từ chối chuỗi rỗng, UTF-16 lỗi và khóa dài hơn 2048 byte. `VARBINARY(2048)` là kích thước trong V2/V3 thử nghiệm. Giới hạn `@Size` hiện tại là 255 đơn vị UTF-16 cho username và 254 cho email. Giữ riêng giới hạn đầu vào và giới hạn byte của khóa, vì cả đổi kiểu chữ và mã hóa có thể tăng số byte. [Java 17 String](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/lang/String.html)

| Ví dụ Java 17 | Kết quả khóa ứng viên |
| --- | --- |
| `Alice`, `alice`, `ALICE`, `Alice` có khoảng trắng ở hai đầu | Cùng byte `ALICE`. `strip()` bỏ dấu cách ASCII, tab và `U+2003` ở hai đầu, giữ `NBSP` (`U+00A0`). |
| `cafe`, `café`, `cafe` + `U+0301` | Ba khóa khác nhau. Dạng dựng sẵn và dạng dấu kết hợp giữ nguyên biểu diễn. |
| `Straße`, `STRASSE` | Cùng byte `STRASSE`. `String.toUpperCase(Locale.ROOT)` biến `ß` thành hai ký tự `SS` ngay trong JVM, trước khi có truy vấn MySQL. |
| `Straẞe` và `Straße` | Khác khóa username vì `ẞ` giữ nguyên khi viết hoa. Khóa email của hai dạng bằng nhau vì bước viết thường đổi `ẞ` thành `ß` trước. |
| `İ`, `i`, `ı` | Khóa username `İ` tách khỏi `i`, còn `ı` và `i` đều thành `I`. Email chứa `İ` có thể có thêm dấu chấm kết hợp do bước viết thường. |

### Bằng chứng chặn chuyển đổi

Trên MySQL 8.0.46 cô lập với `utf8mb4_0900_ai_ci`, bộ thử dùng `RegistrationService`, `LoginAuthenticationProvider`, JPA repository và bộ lọc Spring Security thật. Tài khoản BCrypt tổng hợp `Café` đăng nhập được bằng `CAFE` và dạng dấu kết hợp. Luồng cũ cũng từ chối username `cafe` và email khác dấu đã được coi là trùng. Sau khi baseline, điền khóa thử nghiệm và chạy V3, nguyên mẫu khóa nhị phân vẫn cho `CAFÉ` đăng nhập đúng ID, nhưng trả `401` cho hai cách đăng nhập cũ. Nó cho phép một email khác dấu mà luồng JPA cũ đã từ chối. Kiểm tra trước và sau xác nhận ID, giá trị hiển thị, BCrypt và các dòng theo dõi mẫu vẫn giữ nguyên qua migration.

Trong fixture, số nhóm trùng theo lookup cũ và số khóa trùng sau backfill đều bằng 0. Con số đó chỉ so các tài khoản hiện có với nhau. Nó không phát hiện một cách viết mà người dùng từng đăng nhập được nay trả `401`. Cần kiểm chứng quan hệ tương đương trên cấu hình MySQL đích hoặc có quyết định rõ ràng chấp nhận thay đổi cách đăng nhập. Task này giữ nguyên mã ứng dụng và chưa chốt khóa Java ở trên làm quy tắc cho tài khoản thật.

Đã chạy trên Microsoft OpenJDK `17.0.21.1`. Kết quả đạt 8 ca MySQL/Flyway, 46 bài đăng ký/xác thực chạy tập trung, 446 bài backend và 14 bài H2. Maven compile và `git diff --check` đạt.

### Điều kiện tiếp tục và chạy migration đã duyệt

1. Giữ hành vi định danh hiện hành làm tiêu chí mặc định. Trên bản sao được phép, kiểm tra phiên bản MySQL, charset/collation của cả hai cột, các trường hợp `UPPER` và hành vi đăng nhập theo ID. Dùng dữ liệu tổng hợp để kiểm tra các cách viết tương đương cả khi chúng chưa là bản ghi. Nếu muốn tách dấu bằng khóa Java, cần phê duyệt thay đổi hành vi và quy trình hỗ trợ tài khoản bị ảnh hưởng. Đừng tự rơi về lookup cũ khi lookup mới thất bại, vì hai cách có thể trỏ tới hai tài khoản.
2. Chỉ sau khi có chính sách thống nhất, triển khai một hàm tạo khóa dùng chung trong đăng ký, đăng nhập và backfill. Ghi tài khoản mới trong giao dịch riêng qua repository, bắt lỗi sau khi giao dịch kết thúc và chỉ ánh xạ lỗi `1062` kèm đúng một trong hai tên chỉ mục sang `409`. Dùng lỗi máy chủ chung cho lỗi khác. Dùng profile đã di trú có kiểm tra đầy đủ cột và chỉ mục trước khi khởi động, Hibernate `ddl-auto=validate` và SQL init `mode=never`.
3. Trước khi thay đổi cấu trúc, duyệt backup có thể khôi phục, preflight chỉ đọc và baseline tường minh. Giữ Flyway là bước chạy riêng, với `baselineOnMigrate=false`, `cleanDisabled=true` và startup migration tắt. Tạm dừng toàn bộ luồng ghi tài khoản từ trước V2 đến sau khi writer mới và V3 đã đồng bộ. Khóa ghi cũng tránh trường hợp tài khoản được thêm sau khi kiểm tra trùng nhưng trước khi đặt chỉ mục.
4. Cơ chế backfill được duyệt phải xác minh UUID máy chủ, schema đích và cấu trúc V2 trước khi ghi. Tính và kiểm tra hết ID theo chính sách đã duyệt, từ chối định danh lỗi, nhóm trùng và cách đăng nhập không tương thích. Điền theo lô có điểm tiếp tục theo ID. Gặp khóa đã điền thì tính lại và yêu cầu khớp, gặp khác biệt thì dừng. Chỉ cập nhật hai cột khóa. Báo số lượng và ID nội bộ cho người có quyền, giữ username/email/hash ngoài log. So sánh lại toàn bảng và các liên kết, rồi mới cho V3 chạy. Giữ mọi trường hợp mơ hồ cho quy trình xác minh thủ công.
5. Nếu một câu DDL đã commit rồi Flyway báo lỗi, giữ luồng ghi đóng, đối chiếu lịch sử với cột và chỉ mục thực tế, rồi chọn khôi phục đã diễn tập hoặc sửa tiến có phê duyệt. `repair` không thuộc quy trình tự động. Chạy lại bài kiểm tra cấu trúc, phiên bản/checksum, đăng nhập cũ, đua đăng ký qua JPA, session/CSRF và quyền sở hữu trước khi mở ghi.

Cấu hình mặc định đang có từ trước dùng `ddl-auto=update` và SQL init `always`. Phiên này không thêm mapping, cấu hình khởi động hay migration tự động. Chỉ dùng launcher cô lập cho kiểm thử. Trước khi chạy ứng dụng trong chế độ yêu cầu giữ nguyên schema, cấu hình `ddl-auto=validate`, SQL init `never` và tắt Flyway startup. V1–V3 đã được diễn tập trong fixture. Bản ứng dụng dùng khóa định danh mới chưa sẵn sàng để diễn tập triển khai.
