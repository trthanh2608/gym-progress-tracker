# Task 2.7.3A · Chuẩn bị migration MySQL

Runbook hiện hành để duyệt nâng cấp `gym_tracker` là [Task 2.7.3G · Cutover Windows](DEVELOPMENT_CUTOVER_WINDOWS.md). Các đề xuất khóa nhị phân V2/V3 bên dưới là tài liệu lịch sử của Task A.

## Kiến trúc đề xuất

| Thành phần | Phiên bản kiểm tra trong `pom.xml` và BOM của Spring Boot |
| --- | --- |
| Spring Boot · Spring Security | `3.3.0` · `6.5.11` |
| Hibernate ORM · MySQL Connector/J | `6.5.2.Final` · `8.3.0` |
| H2 trong profile `database-it` | `2.2.224` |
| Flyway được BOM quản lý | `10.10.0` cho `flyway-core`, `flyway-mysql` và Maven plugin. Dự án chưa khai báo các thành phần này. |

Đề xuất dùng Flyway như bước triển khai riêng có phê duyệt. Chốt phiên bản Flyway, module MySQL và driver sau khi xác nhận phiên bản MySQL đích. `10.10.0` là phiên bản dự án có thể quản lý sẵn để bắt đầu diễn tập. Chạy Flyway bằng tài khoản migration riêng. Trong cấu hình triển khai đã chuyển đổi, đặt `spring.flyway.enabled=false`, `spring.jpa.hibernate.ddl-auto=validate`, `spring.jpa.defer-datasource-initialization=false` và `spring.sql.init.mode=never`. Tài khoản ứng dụng chỉ cần quyền đọc và ghi dữ liệu cần thiết. Như vậy Flyway quản lý cấu trúc bảng, còn Hibernate kiểm tra cấu trúc khi ứng dụng khởi động. [Flyway hỗ trợ MySQL](https://documentation.red-gate.com/flyway/reference/database-driver-reference/mysql)

Hiện tại `application.yml` dùng `ddl-auto=update`, SQL init `always` và hoãn SQL init đến sau JPA. Repo hiện thiếu `schema.sql` và `data.sql`. Bản nháp nằm trong `migration-review/drafts/`, ngoài resources, với đuôi `.sql.draft`. Không có plugin, dependency, profile hay tác vụ khởi động nào được thêm vào Maven. Chỉ chuyển bản nháp đã duyệt vào vị trí Flyway đọc được trong bước triển khai riêng.

| Phiên bản dự kiến | Công việc |
| --- | --- |
| [V1](drafts/V1__legacy_schema.sql.draft) | Dựng sáu bảng từ mô hình JPA hiện tại cho cơ sở dữ liệu trống, với khóa chính và năm khóa ngoại. Bản nháp chọn InnoDB và `utf8mb4_0900_ai_ci` cho bảng có chuỗi để diễn tập. Cần xác nhận lựa chọn này trước khi phát hành. |
| [V2](drafts/V2__add_account_keys.sql.draft) | Thêm `username_key` và `email_key` kiểu `VARBINARY(2048)`, tạm cho phép `NULL` để điền khóa cho các tài khoản cũ. |
| [V3](drafts/V3__require_unique_account_keys.sql.draft) | Một lệnh `ALTER TABLE` yêu cầu cả hai khóa có giá trị và thêm hai chỉ mục `UNIQUE` độc lập `uq_users_username_key` và `uq_users_email_key`. |

### Cài mới và nâng cấp

- **Cơ sở dữ liệu mới.** Xác nhận schema trống rồi chạy `migrate` đến V1 và V2. Chạy bước kiểm tra khóa trước V3. Giữ ứng dụng dừng đến khi V3 thành công và bản ứng dụng có khả năng ghi khóa đã sẵn sàng.
- **Cơ sở dữ liệu đang có dữ liệu.** So sánh schema trên bản sao với điểm xuất phát V1, gồm kiểu và signedness của cột, khóa chính, khóa ngoại, quy tắc xóa/cập nhật, charset, collation và mọi khác biệt do `ddl-auto=update`. Tên khóa ngoại từ Hibernate có thể khác bản nháp. Ghi nhận khác biệt về tên, xử lý sai khác về cấu trúc theo kế hoạch riêng đã duyệt. Chỉ khi hai schema tương thích về cấu trúc mới chạy lệnh Flyway `baseline` rõ ràng với `baselineVersion=1`. Lệnh này ghi mốc vào `flyway_schema_history` và bỏ qua V1 khi nâng cấp. Giữ `baselineOnMigrate=false` và `cleanDisabled=true`. [Flyway baseline](https://documentation.red-gate.com/fd/baseline-277578867.html) · [Flyway baselineOnMigrate](https://documentation.red-gate.com/flyway/reference/configuration/flyway-namespace/flyway-baseline-on-migrate-setting)
- **Điểm dừng giữa V2 và V3.** Đóng băng các luồng ghi tài khoản, kể cả tác vụ ngoài API. Dùng Flyway `target=2` để dừng sau V2. Chạy tác vụ Java được duyệt để điền khóa cho từng `id`, theo lô có thể chạy lại và xác minh khóa lưu trữ khớp với khóa Java tính lại. Các tài khoản và dữ liệu tập giữ nguyên giá trị gốc. Xử lý va chạm sau khi xác minh chủ tài khoản và có phê duyệt riêng. Chỉ chạy `migrate` đến V3 sau khi các kiểm tra hoàn tất. Giữ luồng ghi đóng đến khi phiên bản ứng dụng đọc và ghi khóa mới đã qua kiểm tra.
- **Nếu có lỗi.** Dừng triển khai và giữ luồng ghi đóng. Kiểm tra `flyway info` và schema thực tế. MySQL có thể hoàn tác một lệnh DDL nguyên tử trên InnoDB, nhưng mỗi câu DDL tự kết thúc giao dịch. Vì vậy nếu V1 lỗi giữa chừng, các bảng từ những câu trước đó có thể đã tồn tại. Hãy diễn tập khôi phục hoặc sửa tiếp trên bản sao. Chỉ dùng `repair` sau khi đối chiếu trạng thái thật và được duyệt, vì lệnh này sửa lịch sử Flyway. Chuẩn bị trước phương án khôi phục và cách giữ dữ liệu được ghi sau thời điểm triển khai nếu đã mở lại hệ thống. [MySQL atomic DDL](https://dev.mysql.com/doc/refman/8.0/en/atomic-ddl.html) · [Lệnh Flyway](https://documentation.red-gate.com/flyway/reference/commands)

Các ràng buộc `NOT NULL` cho các cột hiển thị, thông tin xác thực, chủ sở hữu, ngày và số đo được xem xét sau khi rà soát dữ liệu theo [Task 2.7.2](../DATABASE_CONSTRAINTS.md). Giữ `exercises.muscle_group` tùy chọn và giữ năm khóa ngoại với hành vi xóa bị giới hạn. V3 chỉ siết hai khóa định danh tài khoản.

## Username, email và collation

`RegistrationRequest` hiện dùng Java `strip()` ở hai đầu. Username giữ kiểu chữ đã nhập sau khi cắt khoảng trắng. `RegistrationService` hạ chữ thường cho email theo `Locale.ROOT`. Đăng nhập cắt khoảng trắng của username, rồi tra bằng `findByUsernameIgnoreCase`. Giữ nguyên các cột hiển thị và cách lưu email hiện có. Các khóa phụ chỉ phục vụ tra cứu và phát hiện trùng.

Quy tắc ứng viên cho username là `strip()` → `toUpperCase(Locale.ROOT)` → UTF-8. Đối với email, áp dụng quy tắc này sau bước `strip()` và hạ chữ thường như luồng hiện tại. Dùng chung một hàm Java đã duyệt để tạo khóa trong đăng ký, đăng nhập theo username, kiểm tra trước và điền khóa cũ. `VARBINARY` so sánh byte, vì vậy collation không thay đổi kết quả. Kiểm tra chuỗi Unicode hợp lệ và độ dài byte sau chuyển đổi, gồm cả trường hợp chuyển một ký tự thành nhiều ký tự. Mức `2048` là kích thước bản nháp. Trước khi chốt cần kiểm tra giới hạn đầu vào của Java, chế độ SQL nghiêm ngặt và giới hạn chỉ mục theo page size và row format thực tế. Dùng chỉ mục trên toàn bộ khóa. [So sánh kiểu chuỗi nhị phân](https://dev.mysql.com/doc/refman/8.0/en/case-sensitivity.html) · [Giới hạn InnoDB](https://dev.mysql.com/doc/refman/8.0/en/innodb-limits.html)

| Ví dụ tổng hợp | Khóa ứng viên | `utf8mb4_0900_ai_ci` trên MySQL cô lập |
| --- | --- | --- |
| `Lifter` và `lifter` | Trùng sau khi đổi kiểu chữ | Coi là tương đương |
| `café` và `cafe` | Hai khóa khác nhau | Coi là tương đương |
| `café` và `cafe` + dấu sắc kết hợp | Hai khóa khác nhau khi giữ dạng Unicode gốc | Coi là tương đương |
| `Straße` và `STRASSE` | Trùng vì Java viết hoa `ß` thành `SS` | Coi là tương đương |
| `Lifter` và `Lifter` có dấu cách ASCII ở cuối | Trùng sau `strip()` | Phép so sánh trực tiếp phân biệt hai chuỗi với `NO PAD` |

Các ví dụ trên mô tả collation của fixture. Khi xác minh hệ thống đích, đối chiếu `UPPER(column) = UPPER(?)` với khóa Java trên collation thực của từng cột. Thử dấu tiếng Việt, chuỗi dấu kết hợp, ký tự `İ`/`ı`, `ß`, khoảng trắng Unicode, `NBSP` và giá trị sát giới hạn. `TRIM()` trong SQL và `strip()` trong Java có tập ký tự khác nhau. `strip()` giữ `NBSP`. Cần quyết định rõ chính sách Unicode trước khi thay đổi tập username/email được coi là trùng. Một chính sách dùng collation có thể phù hợp nếu thỏa yêu cầu và được kiểm chứng trên phiên bản MySQL đích. Chặn chuyển đổi khi một thông tin đăng nhập hợp lệ sẽ đổi tài khoản hoặc ngừng hoạt động. Trong lúc chuyển đổi giữ luồng ghi đóng để các lookup cũ và chỉ mục mới không tạo hai quy tắc khác nhau cho cùng một lần đăng ký. [Unicode, case folding và padding trong MySQL](https://dev.mysql.com/doc/refman/8.0/en/charset-unicode-sets.html)

## Kiểm tra dữ liệu chỉ đọc

| Tệp và kết quả | Cách đọc |
| --- | --- |
| [preflight_legacy.sql](preflight_legacy.sql) · phiên bản, SQL mode, schema, cột, chỉ mục, khóa ngoại | Đối chiếu với V1 trước khi baseline. `non_unique=0` là chỉ mục duy nhất. `sub_part` có giá trị nghĩa là chỉ mục dùng tiền tố. Xem cả collation cấp cột và quy tắc xóa của khóa ngoại. |
| `*.exact`, `*.old_lookup`, `*.sql_space_and_case` | Đếm nhóm trùng và tổng bản ghi trong các nhóm. Ba phép đo dùng lần lượt byte gốc, phép so sánh `UPPER` theo collation cột và `UPPER(TRIM())` so byte. Chạy kiểm tra chính xác bằng Java trên bản sao trước V2/V3, kể cả khi các phép đo SQL trả về 0. |
| `*_missing*`, `*_invalid*`, `*_suspect` | Số dòng cần xem lại. Kiểm tra email SQL là sàng lọc, sau đó dùng chính trình kiểm tra của ứng dụng. Kiểm tra mật khẩu chỉ xem hình dạng hash BCrypt và trả về số lượng. |
| `missing_reference`, `dangling_reference`, `parent_exists_without_resolved_owner` | Phân biệt cột khóa ngoại `NULL`, ID có giá trị nhưng thiếu dòng cha và set có workout nhưng workout thiếu owner hợp lệ. Dữ liệu này cần người có quyền xác minh trước khi sửa. |
| [preflight_keys.sql](preflight_keys.sql) · khóa sau V2 | Cả bốn số phải bằng 0 trước V3. Đối chiếu thêm giá trị khóa từng `id` với hàm Java, vì chỉ đếm trùng không phát hiện khóa bị điền sai. |

Chạy các truy vấn bằng tài khoản chỉ đọc trên bản sao được phép, chọn schema tường minh và dừng khi gặp lỗi. Với InnoDB và `REPEATABLE READ`, ảnh chụp dữ liệu nhất quán hữu ích khi so sánh nhiều bảng. Đầu ra chỉ gồm metadata và số đếm. Nếu cần xác minh từng trường hợp, nhóm theo khóa trong tiến trình được kiểm soát và chỉ đưa ID nội bộ vào báo cáo hạn chế truy cập. Không in username, email, khóa chuẩn hóa hoặc mật khẩu. Giữ các dòng mơ hồ để người có thẩm quyền xem xét. Mọi đổi tên, xác minh email hoặc sửa liên kết cần phê duyệt riêng.

## Trả về `409` khi có đăng ký đồng thời

`RegistrationService` hiện kiểm tra trùng rồi `save` trong một giao dịch. Khi hai yêu cầu cùng vượt qua kiểm tra, chỉ mục duy nhất phải phân xử ở bước ghi. Thiết kế cho 2.7.3B giữ xác thực dữ liệu và BCrypt, dùng lookup theo khóa cho phản hồi sớm, rồi gọi một bean ghi tài khoản `@Transactional` riêng qua proxy Spring. Bean ghi dùng `saveAndFlush`. Chỉ trả về `201` sau khi giao dịch thành công.

Bắt lỗi ở bên ngoài giao dịch ghi để nhận lỗi ở cả `flush` lẫn `commit` sau khi Spring đã xử lý rollback. Chỉ đổi sang `ConflictException` khi lỗi ghi đăng ký có mã MySQL `1062` và định danh đúng `uq_users_username_key` hoặc `uq_users_email_key` trong metadata. Giữ hai thông báo cố định `Username is already in use` và `Email is already in use`, với JSON `{status, message, error}` hiện tại. Xác minh tên chỉ mục mà Connector/J và Hibernate cung cấp trên MySQL đích. Với tên không xác định, vi phạm khác hoặc sự cố cơ sở dữ liệu, dùng lỗi máy chủ chung và log đã lọc kèm mã tương quan. SQLState `23000` quá rộng để xác định trùng tài khoản. Kiểm tra cả log mặc định của Hibernate vì thông báo driver có thể chứa dữ liệu đầu vào. [Mã lỗi Connector/J](https://dev.mysql.com/doc/connectors/en/connector-j-reference-error-sqlstates.html)

## Kiểm thử và điều kiện triển khai

### Đã chạy trong 2.7.3A

- `mvn compile` và `mvn -Pdatabase-it verify` chạy offline từ cache của workspace. Kết quả 446 bài kiểm thử backend chuẩn và 14 bài H2 cô lập, tất cả đạt. Maven chạy với JDK 21 và biên dịch theo target Java 17.
- [test_disposable_mysql.py](test_disposable_mysql.py) chạy trực tiếp các bản nháp trên MySQL Community 8.0.46 riêng biệt. Kiểm tra dựng schema mới, nâng cấp fixture đủ sáu bảng, giữ ID và số đo, kết quả preflight, so sánh collation, lỗi `1048`/`1062` và tên chỉ mục, ghi đồng thời theo từng khóa. V3 từ chối dữ liệu thiếu khóa (`1138`) và dữ liệu trùng (`1062`) với hai khóa vẫn nullable, hai chỉ mục chưa xuất hiện và các dòng vẫn còn. Đây là bằng chứng về SQL trên fixture, còn phiên bản/cấu hình schema thực chưa xác minh.

Chạy lại kiểm thử SQL tùy chọn trên Windows với Python 3 và bộ `mysqld.exe`/`mysql.exe` 8.0 có sẵn. Script tạo datadir mới dưới `backend/target`, mở đường truyền shared memory với tên ngẫu nhiên, tắt TCP và đọc lại datadir trước lệnh ghi. Script tự dừng tiến trình mẫu và dọn thư mục của nó.

```powershell
Set-Location .\backend
python migration-review/test_disposable_mysql.py --mysql-bin 'C:\Program Files\MySQL\MySQL Server 8.0\bin'
```

### Kịch bản Flyway và HTTP đã chuẩn bị, chưa chạy

Cần một bản Flyway đã duyệt cùng module MySQL và driver, MySQL cô lập hỗ trợ kết nối từ công cụ, và một bản sao kiểm thử phản ánh cấu trúc đích. Bộ kiểm tra shared memory ở trên dùng client MySQL gốc. Flyway chưa có trong môi trường và Connector/J cần kênh kết nối cô lập được hỗ trợ, ví dụ một dịch vụ MySQL thử nghiệm qua cổng loopback riêng trong môi trường thử. Xác minh URL, UUID máy chủ, schema và dữ liệu mẫu trước mọi bước ghi.

| Ca kiểm thử | Thao tác và điều kiện đạt |
| --- | --- |
| Schema mới và chạy lại | Trên schema trống, `migrate` với `target=2`, preflight, `migrate` đến V3 rồi `validate`. Kiểm tra lịch sử có V1, V2, V3 thành công, checksum và sáu bảng đúng. Chạy lại `migrate` hai lần và xác nhận lịch sử, dữ liệu và chỉ mục giữ nguyên. |
| Nâng cấp schema có dữ liệu | Tạo/khôi phục fixture V1 bằng nguồn độc lập với Flyway. Chụp ID, liên kết và số đo. Chạy `baseline` tại 1, sau đó V2, backfill và V3. Lịch sử phải ghi mốc baseline v1, V2 và V3. So sánh dữ liệu gốc trước/sau và xác nhận lần `migrate` kế tiếp không áp dụng phiên bản nào. |
| Lỗi và khôi phục | Trên hai bản sao riêng, lần lượt cố ý cho V3 gặp khóa trùng và khóa thiếu. `migrate` phải báo lỗi, fixture phải giữ nguyên. Kiểm tra trạng thái `info`, metadata và cách khôi phục. Trên một bản sao khác tạo lỗi ở giữa V1 để diễn tập nhận biết DDL đã áp dụng một phần. Chỉ thử `repair` sau khi chụp và kiểm tra trạng thái các bảng thật. |
| Hai đăng ký HTTP | Sau khi triển khai bản ứng dụng 2.7.3B lên MySQL thử nghiệm, đồng bộ hai yêu cầu sau lookup. Lần lượt cho chúng trùng username và trùng email. Mỗi lần phải có một `201`, một `409` đúng trường và đúng một hàng. Thử một lỗi toàn vẹn không liên quan để xác nhận lỗi chung không bị chuyển thành `409`. Kiểm tra log, đăng nhập tài khoản cũ, session/CSRF và đọc dữ liệu theo owner. |

### Trước khi được phép chạy migration thật

1. Có phê duyệt tường minh cho máy chủ, schema, thời điểm và người vận hành. Xác minh endpoint, UUID, tài khoản và quyền tối thiểu trước kết nối. Có bản sao lưu được bảo vệ và đã thực hành khôi phục.
2. Đã xác nhận schema, phiên bản, collation, SQL mode, engine, row format, giới hạn chỉ mục và khác biệt với V1 trên bản sao. Đã chạy preflight, xử lý từng va chạm có căn cứ, xác nhận bộ khóa chính xác và kiểm chứng đăng nhập cũ.
3. Đã duyệt Flyway, các bản migration, tác vụ Java và phiên bản ứng dụng tương thích. Kiểm thử MySQL/Flyway/HTTP ở trên đều đạt trên cấu hình tương đương đích, gồm chạy lặp và thử phục hồi. Đã ước lượng khóa bảng và thời gian thực hiện.
4. Có kế hoạch đóng/mở ghi, kiểm tra sau triển khai và điều kiện dừng. Hibernate chạy ở `validate`, SQL init ở `never`, `baselineOnMigrate=false`, `cleanDisabled=true`. Lịch sử Flyway và các chỉ mục phải đúng trước khi mở lại luồng ghi.

**Phạm vi 2.7.3B đề xuất.** Chốt quy tắc khóa và baseline từ bản sao đã duyệt, bổ sung writer/backfill và bộ phân loại `409`, rồi chạy các kịch bản Flyway và HTTP trên MySQL tương đương đích. Việc triển khai vào dữ liệu thật cần một quyết định riêng sau diễn tập. Ràng buộc chủ sở hữu và số đo nên làm theo đợt riêng sau khi xử lý dữ liệu cũ.
