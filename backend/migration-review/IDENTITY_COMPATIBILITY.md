# Task 2.7.3C.1 · Giữ tương thích định danh tài khoản MySQL

## Hành vi hiện tại đã quan sát

Kiểm thử dùng `RegistrationService`, `LoginAuthenticationProvider`, Spring Data JPA và bộ lọc Spring Security thật trên MySQL 8.0.46 cô lập. Hibernate `StatementInspector` thu câu lệnh với dấu `?`, không thu giá trị truyền vào. Hai phép tra cứu thực tế có dạng sau. [Spring Data JPA IgnoreCase](https://docs.spring.io/spring-data/jpa/reference/jpa/query-methods.html)

```sql
select u1_0.id,u1_0.email,u1_0.password,u1_0.username from users u1_0
where upper(u1_0.username)=upper(?)

select u1_0.id from users u1_0 where upper(u1_0.email)=upper(?) limit ?
```

| Thành phần của fixture | Kết quả đọc từ MySQL qua Connector/J 8.3.0 |
| --- | --- |
| `users.username` | Charset `utf8mb4`, collation `utf8mb4_0900_ai_ci` |
| `users.email` | Charset `utf8mb4`, collation `utf8mb4_0900_ai_ci` |
| Kết nối và kết quả `COLLATION(UPPER(?))` | Charset kết nối `utf8mb4`, collation `utf8mb4_0900_ai_ci` |
| Đặc tính collation | `NO PAD`. So sánh phân biệt chuỗi có và không có khoảng trắng cuối. Trong fixture, collation bỏ qua dấu và kiểu chữ. |

Đây là cấu hình **đã đo trên fixture**, cấu hình của `gym_tracker` vẫn chưa được kiểm tra. `UPPER()` và so sánh theo collation là hai bước riêng. Trong ứng dụng, `String.strip()` xử lý khoảng trắng ở hai đầu dữ liệu nhập trước khi truy vấn. Email khi đăng ký còn được viết thường bằng `Locale.ROOT`. Database giữ nguyên giá trị đã lưu trong suốt quá trình thử migration. [Unicode, `UPPER()` và `NO PAD` trong MySQL](https://dev.mysql.com/doc/refman/8.0/en/charset-unicode-sets.html)

| Giá trị trong DB | Dữ liệu nhập | Kết quả qua đăng nhập HTTP hiện tại |
| --- | --- | --- |
| `Alice` | `Alice`, `alice`, `ALICE` | Cùng ID |
| `Alice` | Dấu cách ASCII, tab hoặc `U+2003` ở hai đầu | Cùng ID sau `strip()`. Gọi riêng repository với `Alice ` hoặc ` Alice` không khớp. |
| `Alice` | `Alice` + NBSP (`U+00A0`) | `401`. Java `strip()` giữ NBSP và phép so sánh với `Alice` không khớp. |
| `Café` | `Café`, `CAFE`, `CAFÉ`, `cafe` | Cùng ID |
| `Café` | `Cafe` + dấu sắc kết hợp `U+0301` | Cùng ID. `Café` dạng dựng sẵn và dạng dấu kết hợp có byte khác nhau. |
| `Straße` | `Straße`, `STRASSE`, `Straẞe` | Cùng ID. Trên MySQL thử nghiệm, `UPPER('Straße')` vẫn chứa `ß`, và collation coi kết quả tương đương với `STRASSE`. Bản thử khóa Java cũ cho ra `STRASSE` từ `Straße` ngay trong JVM. |
| `ia` | `ia`, `IA`, `ıa` (`U+0131`), `İa` (`U+0130`) | Cùng ID. Đặc biệt `username = 'ıa'` không tìm thấy `ia`, trong khi hai giá trị có cùng kết quả `UPPER()` là `IA`. |
| `Ångström` | `A` và `o` với dấu kết hợp tương ứng | Cùng ID |

Với email, lookup hiện hành cũng coi `café@example.test`, `CAFE@example.test` và dạng dấu kết hợp là trùng. `UPPER(email)` còn coi `ia@example.test` và `ıa@example.test` là trùng dù phép so sánh trực tiếp phân biệt chúng.

## So sánh hai phương án

| Tiêu chí | A · `UNIQUE` trên hai cột hiển thị | B · `UNIQUE` trên hai cột sinh bởi MySQL |
| --- | --- | --- |
| Định nghĩa trùng | So sánh trực tiếp `username` và `email` theo collation cột | So sánh `UPPER(username)` và `UPPER(email)` với collation tường minh trùng collation cột nguồn |
| Case, dấu, Unicode và khoảng trắng | Chặn các trường hợp thường gặp đã thử như `Café` / `CAFE` / dạng dấu kết hợp. Cho phép cặp `ia` / `ıa`. Giữ `NO PAD` và dữ liệu gốc. | Chặn các nhóm `IgnoreCase` trong fixture, gồm `ia` / `ıa`. Giữ `NO PAD`, dữ liệu gốc và bước `strip()` ở API. Không áp dụng NFC/NFD hay thêm `TRIM()` vào dữ liệu lưu. |
| Tương thích đăng nhập cũ | Mọi alias trong fixture còn hoạt động ngay sau khi thêm chỉ mục. Khi hai hàng `ia` / `ıa` cùng tồn tại, repository `IgnoreCase` trả lỗi nhiều kết quả. | Mọi alias trong fixture giữ đúng ID và MySQL chặn hàng thứ hai mà cùng lookup sẽ trả về. |
| Đăng ký và đăng nhập | Không cần ghi cột phụ. Muốn loại bỏ mơ hồ phải đổi lookup hoặc bổ sung ràng buộc khác. Đổi lookup thành so sánh trực tiếp sẽ làm mất các alias hiện có như `ıa`. | Không cần ghi cột phụ hoặc backfill Java. Giữ truy vấn JPA hiện tại. Lần tích hợp sau chỉ cần xử lý xung đột ghi từ đúng hai chỉ mục mới thành `409`, rồi kiểm chứng qua HTTP. |
| Chi phí migration và dữ liệu cũ | Một lệnh thêm hai chỉ mục. Chặn nhóm trùng theo cột gốc nhưng có thể bỏ lọt nhóm trùng theo `UPPER()`. | Một lệnh thêm hai cột `VIRTUAL` và hai chỉ mục. MySQL tính khóa hiện có khi xây chỉ mục. Cần kiểm tra phiên bản, charset/collation của cả cột và kết nối, kích thước chỉ mục, thời gian khóa và tài nguyên DDL trên bản sao đích. |
| Chỉ mục và lookup | `EXPLAIN` trên phép chiếu và điều kiện của login báo `type=ALL`, `key=NULL`, tức quét bảng trong fixture. | Cùng phép chiếu và điều kiện báo `type=const`, dùng `uq_users_username_identity`. Điều kiện trực tiếp `username_identity = UPPER(?)` cũng dùng chỉ mục. Kết quả trên bảng nhỏ chưa đại diện cho hiệu năng tải thật. |

Với MySQL InnoDB, chỉ mục phụ có thể đặt `UNIQUE` trên cột ảo. Optimizer chỉ thay thế biểu thức truy vấn bằng cột sinh khi biểu thức và kiểu kết quả phù hợp. [Chỉ mục trên cột sinh](https://dev.mysql.com/doc/refman/8.0/en/create-table-secondary-indexes.html) · [Tối ưu truy vấn trên cột sinh](https://dev.mysql.com/doc/refman/8.0/en/generated-column-index-optimizations.html)

## Kết quả dữ liệu và đua ghi trên MySQL

- Sau mỗi `ALTER`, các tài khoản tổng hợp vẫn đăng nhập được bằng toàn bộ alias hợp lệ ở trên. Đối chiếu đủ sáu bảng xác nhận ID, username, email, BCrypt, WorkoutLog, ExerciseSet, Nutrition và Body Weight giữ nguyên liên kết và giá trị.
- Cả A và B trả lỗi MySQL `1062` cho bản ghi username hoặc email trùng chính xác, khác case, khác dấu hay khác dạng dấu kết hợp trong các cặp đã thử. Mỗi cuộc đua case dùng hai giao dịch với `CONNECTION_ID()` khác nhau và chỉ ghi được một hàng. Hai giao dịch đều thấy chưa có bản ghi trùng trước lệnh `INSERT`.
- Cặp `ia`/`ıa` cho thấy giới hạn của A. Cả hai giao dịch ghi thành công cho username và, trong cuộc đua riêng, cho email. Lookup username thật sau đó gặp `IncorrectResultSizeDataAccessException`. Với B, mỗi cuộc đua chỉ ghi được một hàng. Hai cách viết username sau đó cùng đăng nhập vào đúng ID đã ghi.
- Tạo chỉ mục khi có sẵn trùng username hoặc email thất bại với `1062` ở cả hai nhánh. Trên fixture của B, dữ liệu lỗi gồm cặp khác nhau trực tiếp nhưng trùng sau `UPPER()`. Sau từng `ALTER` lỗi, snapshot dữ liệu gốc giống trước và không có chỉ mục hay cột sinh nào mới xuất hiện. Kiểm tra này áp dụng cho đúng câu `ALTER` đã thử. Nhiều câu DDL trong một migration vẫn có thể để lại thay đổi từng phần. [MySQL atomic DDL](https://dev.mysql.com/doc/refman/8.0/en/atomic-ddl.html)
- Đây là đua ghi qua hai kết nối JDBC thật, chưa phải kiểm thử HTTP `409` của ứng dụng với chỉ mục B. Ca HTTP `201`/`409` từ 2.7.3B chạy riêng với writer thử nghiệm và V2/V3 cũ.

Chạy lại bằng launcher cô lập đã mô tả trong [hướng dẫn diễn tập Flyway](FLYWAY_REHEARSAL.md). Trên OpenJDK `17.0.21.1`, profile `mysql-rehearsal` chạy đạt 7 ca so sánh định danh mới, 8 ca MySQL/Flyway trước đó và 46 bài đăng ký/xác thực tập trung. Bộ đầy đủ đạt 446 bài backend và 14 bài H2. Maven compile và `git diff --check` đạt. Các ca A và B chạy DDL bản nháp trực tiếp bằng JDBC ở fixture riêng. Chúng chưa ghi lịch sử Flyway cho bản nháp thay thế.

## Hợp đồng và điểm tiếp tục cho 2.7.3C

[Diễn tập ứng dụng 2.7.3C.2](STRATEGY_B_APPLICATION.md) dùng khóa sinh và writer JPA thật. Phần này ghi lại quyết định và điều kiện đã đặt ra ở 2.7.3C.1.

**Hiện tại:** định danh đăng nhập là giá trị nhập đã `strip()` và so sánh dưới biểu thức `UPPER()` của MySQL; email giữ bước viết thường khi đăng ký và dùng `UPPER()` của MySQL để phát hiện trùng. Cách MySQL đánh đồng chữ có dấu, kiểu chữ hoặc dạng Unicode phụ thuộc phiên bản và collation được xác minh. Cột lưu giá trị gốc giữ nguyên, kể cả biểu diễn Unicode. Tài khoản đã có vẫn phải đăng nhập bằng những cách viết trước đây trả đúng ID.

**Đề xuất:** dùng B trên cấu hình đã xác minh. Chỉ mục bắt buộc ngăn đúng những cặp mà truy vấn `IgnoreCase` coi là một. Không thêm thay đổi có chủ đích cho alias hợp lệ. Việc từ chối tạo tài khoản mơ hồ là thay đổi mong muốn. Các cột gốc và cột sinh trong bản nháp vẫn có thể `NULL`. Kiểm tra trước các bản ghi thiếu, rỗng, đăng nhập không được hoặc trùng, rồi giải quyết thủ công. Unique index của MySQL cho phép nhiều `NULL`, và giá trị đó vốn không định danh được tài khoản đăng nhập.

| Bản nháp | Vai trò |
| --- | --- |
| [A · chỉ mục cột gốc](identity-alternatives/A__direct_display_uniqueness.sql.draft) | Đối chứng, loại khỏi hướng triển khai vì vẫn tạo được tài khoản mơ hồ. |
| [B · chỉ mục theo biểu thức đăng nhập](strategy-b/V2__enforce_legacy_account_uniqueness.sql) | Ứng viên thay thế V2/V3 cho đường migration chưa phát hành, được đưa vào đường diễn tập có phiên bản trong 2.7.3C.2. Giữ V1 làm điểm xuất phát đã duyệt. Cột sinh tường minh `utf8mb4_0900_ai_ci` chỉ dùng khi metadata nguồn, kết nối và thử nghiệm trên bản sao xác nhận tương thích. |
| [V2 cũ](drafts/V2__add_account_keys.sql.draft) và [V3 cũ](drafts/V3__require_unique_account_keys.sql.draft) | Giữ làm bằng chứng diễn tập trước. Không ghi đè migration đã áp dụng ở bất kỳ môi trường nào. Nếu phát hiện lịch sử đã chứa V2/V3 cũ, thiết kế migration tiến với phiên bản mới cho trạng thái đó. |

1. Có thể tiếp tục **2.7.3C trong môi trường cô lập** với B. Trên bản sao được phép, xác nhận metadata cột/kết nối và baseline. Chạy preflight chỉ đọc với nhóm `UPPER(username)` và `UPPER(email)` theo đúng collation. Đối chiếu alias bằng ID, kể cả alias chưa tồn tại như một hàng riêng. Kiểm tra cả giá trị trống, `NULL`, khoảng trắng lưu sẵn và liên kết lịch sử. Không tự xóa, gộp hoặc đổi tên tài khoản. [Preflight hiện có](preflight_legacy.sql)
2. Chốt migration thay thế, đo khóa bảng trên bản sao đủ kích thước, xác minh index trên toàn bộ giá trị và diễn tập phục hồi. Chỉ dùng Flyway tường minh với `baselineOnMigrate=false`, Hibernate `validate` và SQL init `never`. Giữ luồng ghi tài khoản tạm dừng trong khi rà trùng và xây chỉ mục. Cấu hình khác fixture là điều kiện dừng để đối chiếu lại biểu thức, độ dài và collation.
3. Trên bản ứng dụng thử nghiệm tiếp theo, giữ lookup cũ và để MySQL tạo khóa. Ánh xạ lỗi `1062` đúng tên `uq_users_username_identity` / `uq_users_email_identity` thành `409` sau khi giao dịch ghi kết thúc. Kiểm thử HTTP đồng thời, login, session/CSRF, Hibernate và quyền sở hữu. Cần phê duyệt riêng trước mọi truy cập hoặc thay đổi `gym_tracker`.
