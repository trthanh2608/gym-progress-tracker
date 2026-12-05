# Task 2.7.3D · Diễn tập nâng cấp có kiểm soát

## Phạm vi và cách chạy lại

Phiên này dùng **dữ liệu tổng hợp** trên MySQL Community 8.0.46 dùng một lần. Không có bản sao lưu hay bản restore nào được cấp quyền. Vì vậy phiên bản MySQL, dữ liệu, collation, quyền và dung lượng của `gym_tracker` vẫn chưa được xác minh. Không kết nối, đọc, export, sao chép hay thay đổi cơ sở dữ liệu phát triển.

Mã ứng dụng từ 2.7.3C.2 đã có xử lý lỗi đăng ký theo hai chỉ mục Strategy B. Đăng nhập vẫn dùng `UPPER(username)`, entity `User` giữ mapping cũ. Flyway, các bản SQL di trú và cấu hình Spring Boot `validate` dùng cho diễn tập nằm ngoài runtime thông thường. Cấu hình mặc định tiếp tục tắt Flyway và vẫn chứa `ddl-auto=update` từ trước. Dùng launcher riêng để diễn tập. [Mã và hướng diễn tập Strategy B](STRATEGY_B_APPLICATION.md)

```powershell
Set-Location .\backend
python migration-review/test_disposable_mysql.py --mysql-bin 'C:\Program Files\MySQL\MySQL Server 8.0\bin' --flyway
mvn.cmd -Pdatabase-it verify
```

## Kiểm tra điểm đến trước khi ghi

- Launcher tạo datadir dưới `backend/target` và MySQL mới với mật khẩu ngẫu nhiên. Kênh quản trị là Windows shared memory có tên ngẫu nhiên, tách khỏi JDBC và xác minh cả server lẫn schema trước mỗi thao tác quản trị. Sau cấp quyền, JDBC kết nối TLS tới đúng `127.0.0.1` và cổng ngẫu nhiên. Cổng mặc định `3306`, URL tùy ý và schema ngoài danh sách fixture bị từ chối.
- Mỗi kết nối và mỗi `execute*` qua JDBC kiểm tra `DATABASE()`, UUID server, datadir thật, địa chỉ bind, cổng, phiên bản MySQL, tên shared memory và `CURRENT_USER()`. Kiểm tra cũng chạy trước commit hoặc chuyển autocommit có thể làm giao dịch commit. Thử với marker sai, marker thiếu và yêu cầu đổi sang `gym_tracker` đều bị chặn. Các thao tác ghi qua Flyway, Spring Boot và công cụ đo dùng datasource này.
- `SHOW GRANTS` phải khớp chính xác quyền `SELECT`, `INSERT`, `UPDATE`, `DELETE`, `CREATE`, `REFERENCES`, `INDEX`, `ALTER` trên các schema fixture có tên đầy đủ. Không cấp quyền ghi toàn cục, quyền chuyển tiếp hay `PROCESS`. Chỉ tiến trình launcher có kênh bootstrap quản trị của server dùng một lần. [MySQL SHOW GRANTS](https://dev.mysql.com/doc/refman/8.0/en/show-grants.html) · [Phạm vi quyền MySQL](https://dev.mysql.com/doc/refman/8.0/en/grant.html)

## Đối chiếu schema và preflight

Trước khi baseline, đối chiếu V1 tham chiếu với schema dựng từ tệp legacy độc lập. So các bảng, engine, cột, kiểu, nullability, auto increment, chỉ mục và quan hệ khóa ngoại. Hibernate xác minh schema thực khi Spring Boot khởi động. Chỉ chạy V1 và V2 Strategy B. Fixture dùng `utf8mb4` và `utf8mb4_0900_ai_ci` cho database, kết nối, `username` và `email`. `username` và `email` dùng `NO PAD`. Kiểm tra metadata xác nhận hai khóa sinh V2 là nullable và chỉ mục không dùng tiền tố. Schema giả đổi collation sang `utf8mb4_bin` bị chặn trước baseline. Dữ liệu thật có thể khác về phiên bản, charset, collation, nullability, chế độ SQL, chỉ mục hoặc lịch sử Flyway. Các khác biệt đó chưa thể kiểm tra trong phiên này.

Trước V2, fixture đo vận hành có sáu bảng ứng dụng và một bảng lịch sử Flyway, tổng 37 cột, 13 thành phần chỉ mục và năm khóa ngoại. InnoDB dùng page size 16 KiB và kết nối dùng `REPEATABLE-READ`. SQL mode đo được là `ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,NO_ZERO_IN_DATE,NO_ZERO_DATE,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION`.

Tệp [preflight chỉ đọc](preflight_legacy.sql) xuất cấu hình, metadata và số đếm. Nó không xuất username, email, khóa định danh hay hash. Báo cáo kiểm tra nhóm trùng theo `UPPER()`, giá trị `NULL` hoặc nghi vấn, thiếu owner, tham chiếu mồ côi, ngày hoặc số đo lỗi, cột sinh và chỉ mục đã có. Điều kiện SQL về hình dạng email và khoảng trắng là phép sàng lọc. Với dữ liệu thật cần đối chiếu thêm validation Java và trường hợp đăng nhập tương đương.

Fixture sạch có số lỗi bằng 0. Fixture lỗi có một nhóm username và một nhóm email trùng theo `UPPER()`, mỗi nhóm hai hàng. Có một username `NULL`, một email `NULL`, hai username và hai email thiếu hoặc lỗi, một workout thiếu owner, một nutrition mồ côi, một set lỗi và một số cân nặng lỗi. Fixture mồ côi cố tình thiếu một khóa ngoại để kiểm tra bộ đếm. Tất cả bị chặn trước baseline. Snapshot trước/sau preflight giống nhau. Bộ thử cũng kiểm tra báo cáo thấy hai cột sinh và hai chỉ mục sau V2.

### Ngoại lệ cho lỗi xác thực trong diễn tập tổng hợp

Task 2.7.3F.2 xác nhận cả 37 dòng trong bản phục hồi khớp snapshot và cấu trúc khớp V1. Preflight tìm thấy một giá trị mật khẩu khác rỗng có định dạng chưa nhận diện, với năm giá trị còn lại đúng mẫu BCrypt. Kết quả định dạng chưa xác định được nguồn gốc hoặc nội dung của giá trị. Luồng xác thực hiện tại từ chối giá trị này. [V2 Strategy B](strategy-b/V2__enforce_legacy_account_uniqueness.sql) chỉ thêm hai cột sinh từ `UPPER(username)` và `UPPER(email)` cùng các chỉ mục duy nhất.

`requireCleanLegacy()` vẫn chặn mọi số liệu preflight khác 0. Các điểm dừng bắt buộc gồm danh tính MySQL hoặc bản phục hồi chưa xác minh, schema V1 không khớp, kiểu cột hoặc collation sai, định danh trùng hoặc không hợp lệ, thiếu quyền sở hữu, bản ghi mồ côi, dữ liệu bắt buộc sai và lịch sử migration không tương thích.

Task 2.7.3F.4 thêm một ca kiểm thử riêng cho phép **đúng một** kết quả `users.credential_missing_or_invalid_shape` đã có trong bản tổng hợp tham chiếu. Phạm vi được duyệt chỉ gồm instance và schema dùng một lần do launcher tạo và xác minh. Ca kiểm thử nằm trong `src/test`. Để bật riêng cho lần chạy tổng hợp đã duyệt, chạy từ `backend` với cờ sau.

```powershell
python migration-review/test_disposable_mysql.py --mysql-bin 'C:\Program Files\MySQL\MySQL Server 8.0\bin' --flyway --credential-anomaly
```

Bỏ `--credential-anomaly` để dùng mặc định nghiêm ngặt. Launcher loại bỏ biến phê duyệt kế thừa và chỉ cấp mã phê duyệt tổng hợp cho lệnh có cờ trên. Ca kiểm thử từ chối nếu thiếu mã, đích không thuộc launcher, bản đối chiếu không khớp, số lỗi khác một hoặc có thêm bất kỳ phát hiện nào. Luồng xác thực, quy trình đặt lại mật khẩu và chính sách triển khai giữ nguyên.

- Trước V2, so schema với V1 dựng độc lập, xác minh lịch sử trống và đối chiếu dữ liệu bản phục hồi tổng hợp với bản tham chiếu đã chốt. Giá trị phát hiện vẫn có mặt trong báo cáo preflight.
- Sau V2, so ID và byte lưu trữ của username, email và mật khẩu theo từng ID. So mọi dòng theo dõi, gồm chủ sở hữu. Kiểm tra lại khóa, chỉ mục sinh, lịch sử và phát hiện preflight. Giữ giá trị gốc trong tiến trình kiểm thử, chỉ báo cáo số đếm và kết quả khớp.
- Kiểm tra đăng nhập trước và sau với luồng JPA và Spring Security hiện tại. Tài khoản BCrypt giả vẫn đăng nhập được. Tài khoản giả sai định dạng vẫn nhận `401`, kể cả khi gửi đúng chuỗi được lưu trong fixture.
- Khi có sai khác, dừng và loại bỏ bản sao dùng một lần sau khi lưu bằng chứng tổng hợp. Không sửa bản backup hoặc tự khôi phục mật khẩu để làm sạch báo cáo.

Lệnh trên chỉ xây dựng dữ liệu giả. Một lần diễn tập tương lai với dữ liệu thật cần duyệt riêng bản phái sinh và danh tính đích, xác minh lưu trữ mã hóa, SHA-256 của backup, đối chiếu bản phục hồi, khóa các luồng ghi khác và chốt bằng chứng cho đúng bản ghi đã duyệt. Kiểm tra đăng nhập bằng tài khoản thử được phép. Giữ lỗi xác thực có sẵn trong báo cáo và quy trình khôi phục tài khoản riêng. Việc duyệt một bản phái sinh không cấp quyền nâng cấp `gym_tracker`.

## Nâng cấp, ứng dụng và khôi phục

1. **Fresh và legacy.** Cài mới lấy V1 rồi V2. Schema có dữ liệu cần khớp cấu trúc V1, preflight sạch và baseline V1 tường minh trước khi áp dụng V2. Kiểm tra `flyway_schema_history`, giá trị checksum và lần chạy lặp với 0 migration. Bộ thử tạo thư mục migration riêng, giữ `baselineOnMigrate=false` và `cleanDisabled=true`.
2. **HTTP thật.** Khởi động Tomcat nhúng của `GymTrackerApplication` trên một cổng loopback ngẫu nhiên. JDBC chỉ tới MySQL đã xác minh. Kiểm tra login BCrypt, alias Unicode, cookie đổi ID khi đăng nhập, CSRF, đăng xuất và không tái sử dụng được cookie cũ. Hai cuộc đua HTTP khác nhau theo username và email phải tạo một `201`, một `409` và đúng một hàng mỗi lần. Phản hồi lỗi chỉ có nội dung an toàn. Workout, ExerciseSet, Nutrition, Body Weight và Progress chỉ trả dữ liệu đúng owner. Hai số đo Progress riêng là 23.5 và 35.25 để phát hiện trả nhầm dữ liệu. Test truyền cookie `Secure` tường minh trên HTTP loopback. TLS của ứng dụng cần kiểm tra ở môi trường triển khai.
3. **Hỏng có kiểm soát.** Fixture bẩn bị chặn khi rà trùng. Một ca riêng cố ý vượt preflight trên dữ liệu giả để xác nhận MySQL từ chối V2 và Flyway ghi thất bại. Ở ca lỗi sau V2, lệnh DDL đầu của V3 tổng hợp đã commit, lệnh sau lỗi, marker còn tồn tại. Đối chiếu cả lịch sử và cấu trúc mới biết trạng thái thật. [MySQL atomic DDL](https://dev.mysql.com/doc/refman/8.0/en/atomic-ddl.html)
4. **Khôi phục snapshot logic.** Tạo schema riêng từ cùng V1/V2, nạp snapshot trước khi gây lỗi, đối chiếu toàn bộ sáu bảng, số hàng, PK, FK, index, cấu trúc, hash BCrypt, ID và owner. Xây lại lịch sử Flyway và so thứ tự, phiên bản, checksum và trạng thái thành công. Kiểm tra lại bằng `validate` và chạy lặp. Đây là khôi phục dữ liệu logic tổng hợp. Chưa xác minh bản backup thật hoặc mục tiêu thời gian phục hồi cho môi trường đích. Không chạy `repair` hoặc tự rollback trên database thật.

## Đo vận hành

Hai schema giống nhau, mỗi schema có 2.005 tài khoản tổng hợp. Đo đường V2 Flyway một lần khi rảnh và một lần dưới tranh chấp. V2 tạo cả hai chỉ mục trong cùng câu `ALTER TABLE`. Số thời gian V2 của Flyway là thời gian cho **cả câu ALTER**, gồm đợi khóa nếu có. Phép đo không tách riêng thời gian dựng từng chỉ mục.

Ca tranh chấp giữ một giao dịch đọc `users` chưa commit, đợi thấy `Waiting for table metadata lock` trên chính kết nối của tài khoản thử nghiệm, rồi gửi thêm một truy vấn đọc và một lệnh ghi. Giữ thêm khoảng 300 ms trước khi commit giao dịch chặn. Các phiên đo có `lock_wait_timeout=8` giây và có giới hạn JDBC, HTTP, future và JUnit. Đo qua datasource kiểm tra an toàn nên các thời gian có thêm chi phí kiểm tra. Kết quả dùng để nhận diện hành vi hàng đợi, không dự báo độ trễ hoặc số liệu tải thực tế. [MySQL metadata locking](https://dev.mysql.com/doc/refman/8.0/en/metadata-locking.html) · [MySQL online DDL limitations](https://dev.mysql.com/doc/refman/8.0/en/innodb-online-ddl-limitations.html)

| Đo trên 2.005 tài khoản giả | Khi rảnh | Khi có giao dịch giữ khóa |
| --- | ---: | ---: |
| Tổng thời gian gọi Flyway V2 | 259 ms | 601 ms |
| `ALTER TABLE` tạo cả hai khóa, theo số đo Flyway | 208 ms | 540 ms |
| Truy vấn đọc đến sau | — | 356 ms, quan sát thấy đợi khóa |
| Lệnh ghi đến sau | — | 358 ms, quan sát thấy đợi khóa |

Giao dịch đọc ban đầu giữ 539 ms. Trạng thái đợi DDL được quan sát ở mốc 230 ms sau khi bắt đầu giữ khóa. Cả đọc và ghi hoàn tất sau khi thả khóa, và bảng có đúng một hàng mới từ lệnh ghi thử nghiệm. Chi phí V1, tạo fixture và preflight ở ca rảnh là 6.608 ms, được đo riêng khỏi V2.

Lần chạy cuối trên OpenJDK 17.0.21.1 đạt 23 ca MySQL cô lập, gồm 4 ca mới, và 52 bài đăng ký/xác thực tập trung. Bộ đầy đủ đạt 452 bài backend và 14 bài H2. Maven compile và `git diff --check` đạt.

## Runbook cho đợt nâng cấp tương lai

Đây là tài liệu để duyệt. Chưa có bước nào bên dưới được thực hiện trên `gym_tracker`.

Xem [Task 2.7.3E](BACKUP_RESTORE_WINDOWS.md) để chuẩn bị dump, xác minh restore và thu bằng chứng GO/NO-GO trên Windows.

1. Xác nhận phê duyệt, danh tính server, hostname, cổng, UUID, datadir và schema đích. Xác định tài khoản vận hành riêng với quyền vừa đủ. Dừng trước khi mở kết nối nếu không đối chiếu được thông tin.
2. Lấy backup được bảo vệ. Khôi phục nó vào instance tách biệt và kiểm tra số hàng, tài khoản, hash, quan hệ, metadata và lịch sử. Ghi lại thời gian phục hồi và đường dẫn an toàn. Dừng khi chưa chứng minh backup khôi phục được.
3. Diễn tập với bản sao tương đương. Đến cửa sổ nâng cấp đã duyệt, chặn toàn bộ ghi vào schema từ ứng dụng và công cụ khác, đợi giao dịch đang mở kết thúc và xác nhận điểm khôi phục cuối cùng. Giữ DBA truy cập theo quyền đã duyệt.
4. Đo lại phiên bản, charset, collation của schema, cả hai cột và kết nối, SQL mode, engine, page size, nullability và cấu trúc. Dừng nếu khác ngữ nghĩa `UPPER()` hoặc cấu trúc đã duyệt.
5. Chạy preflight chỉ đọc. Kiểm tra mọi nhóm trùng, định danh không hợp lệ, owner thiếu, bản ghi mồ côi và chỉ mục/cột sinh có sẵn. Giữ đầu ra giới hạn ở metadata và số đếm. Dừng khi còn điểm chưa giải quyết.
6. Xem xét các trường hợp với người có thẩm quyền. Giữ định danh, hash và liên kết gốc cho tới khi có phê duyệt riêng. Không tự gộp, xóa hay đổi owner. Chạy lại preflight sau mọi sửa đã được duyệt.
7. So toàn bộ cấu trúc với V1 và đọc lịch sử Flyway. Baseline tường minh ở V1 chỉ dùng cho schema tương thích chưa có lịch sử. Nếu V2/V3 khóa nhị phân hoặc checksum khác đã có trong lịch sử, dừng và thiết kế migration tiến riêng.
8. Chạy Flyway riêng tới V2 đã duyệt của Strategy B, với `baselineOnMigrate=false` và `cleanDisabled=true`. Theo dõi metadata lock và dừng theo ngưỡng đã diễn tập. Dùng ngưỡng đã đo trên bản sao tương đương, không dùng số mili giây fixture làm cam kết.
9. Xác nhận phiên bản, checksum, trạng thái migrate và chạy lại không áp dụng thêm. Kiểm tra collation, biểu thức, độ dài, hai unique index đầy đủ, PK, FK và số hàng. Giữ luồng ghi đóng nếu có sai khác.
10. Khởi động bản ứng dụng được duyệt với `ddl-auto=validate`, `spring.sql.init.mode=never` và Flyway startup tắt. Dừng nếu Hibernate không validate hoặc app chọn sai datasource.
11. Smoke-test đăng nhập cũ, alias, đăng ký và xung đột, session/CSRF, workout, set, nutrition, body weight và progress. Dùng tài khoản kiểm thử được cấp quyền và quy trình làm sạch riêng. Dừng nếu bất kỳ kiểm tra nào sai.
12. Mở lại ghi khi có xác nhận của người vận hành. Theo dõi lỗi đăng ký, lock waits, lịch sử migration và quyền sở hữu sau khi mở.
13. Nếu thất bại, giữ ghi đóng, lưu lịch sử và metadata hiện trạng qua kênh đã duyệt. Lỗi trước DDL cần xử lý điều kiện dừng rồi kiểm tra lại. Lỗi sau DDL cần đối chiếu thay đổi đã commit với plan, rồi chọn sửa tiến đã diễn tập hoặc phục hồi vào instance riêng để kiểm chứng trước khi chuyển. Lỗi sau khi mở ghi cần giữ các giao dịch mới và kế hoạch đối soát. Không chạy `repair`, rollback hoặc ghi đè database tự động.

## Tệp thay đổi

| Phạm vi | Tệp dưới `backend/` |
| --- | --- |
| Launcher, quyền và profile | `migration-review/test_disposable_mysql.py`, `pom.xml`, `src/test/java/com/gymtracker/mysqlrehearsal/VerifiedMysql.java` |
| Preflight và diễn tập | `migration-review/preflight_legacy.sql`, `src/test/java/com/gymtracker/mysqlrehearsal/UpgradePreflight.java`, `src/test/java/com/gymtracker/mysqlrehearsal/StrategyBUpgradeRehearsal.java`, `src/test/java/com/gymtracker/mysqlrehearsal/GeneratedIdentityApplicationRehearsal.java`, `src/test/java/com/gymtracker/mysqlrehearsal/MigratedApplicationHttpRehearsal.java` |
| Tài liệu | `DATABASE_TESTING.md`, `migration-review/CONTROLLED_UPGRADE.md` |
