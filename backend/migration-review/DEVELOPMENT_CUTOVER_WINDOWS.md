# Task 2.7.3G · Kế hoạch cutover `gym_tracker` trên Windows

**Trạng thái NO-GO cho thực thi.** Đây là runbook để duyệt. Task G không kết nối với `gym_tracker`, không tạo bản sao dữ liệu thật và không cấp quyền chạy các lệnh bên dưới. Tất cả giá trị `<...>` phải đến từ phiếu vận hành đã được duyệt. Dừng nếu còn placeholder hoặc một kết quả không khớp.

Task F.5 đã diễn tập thành công trên bản phái sinh độc lập. Baseline V1 tường minh, Strategy B V2, Flyway `validate` và lần chạy lại với 0 migration đều đạt. Sáu bảng và 37 dòng của snapshot đó giữ nguyên, kể cả ID, byte định danh, byte mật khẩu và quyền sở hữu. Số đếm của lần cutover phải lấy từ snapshot mới. Một lỗi định dạng thông tin đăng nhập vẫn còn và preflight mặc định vẫn chặn lỗi đó.

## 1. Phiếu vận hành và cấu hình khởi động

Ghi lại người phê duyệt, người chạy lệnh, người xác nhận độc lập, thời gian đóng/mở ghi, thời hạn dừng, thời gian phục hồi tối đa, commit và SHA-256 của JAR đã duyệt. Ghi hostname dùng cho TLS, tên máy MySQL, cổng, server UUID, datadir, phiên bản, schema, charset/collation và `CURRENT_USER()` dự kiến cho từng vai trò. Lấy danh tính kỳ vọng từ hồ sơ instance đã duyệt.

| Vai trò | Quyền và cách dùng |
| --- | --- |
| Đọc/preflight và backup | Chỉ cấp quyền cần để đọc và xuất schema đã duyệt. Không dùng tài khoản ứng dụng. |
| Quan sát khóa | Dùng tài khoản quan sát riêng có đủ quyền thấy giao dịch và Performance Schema. Chỉ xuất metadata cần thiết. |
| Flyway | Giới hạn quyền DDL vào schema đã duyệt. Chỉ cấp quyền cần thiết trên bảng lịch sử. Lần diễn tập dùng thêm `UPDATE` riêng trên `flyway_schema_history` cho khóa hàng của Flyway. Xác minh quyền và cách cấp quyền đã duyệt trước cutover. |
| Ứng dụng | Tài khoản riêng, chỉ có quyền đọc/ghi nghiệp vụ cần thiết. Giữ các quyền tạo/sửa schema, sửa lịch sử Flyway và cấp quyền ngoài tài khoản này. |
| Phục hồi | Tài khoản riêng chỉ dùng tại instance phục hồi đã xác minh, có datadir và UUID độc lập. |

**Khởi động hiện tại.** `application.yml` dùng cấu hình JDBC phát triển cục bộ với `useSSL=false`, `allowPublicKeyRetrieval=true`, tắt Flyway, đặt Hibernate `update`, bật SQL init `always` và hoãn SQL init đến sau Hibernate. Khi schema có Strategy B, entity `User` vẫn ánh xạ các cột gốc. Hai cột sinh được MySQL tính. `RegistrationService` vẫn lưu BCrypt, kiểm tra trùng qua `IgnoreCase` và chuyển lỗi trùng ở hai chỉ mục Strategy B thành `409` an toàn. Đăng nhập vẫn tra cứu username theo `IgnoreCase`. Hibernate `update` có thể tự ghi DDL khi mapping và schema lệch. SQL init có thể chạy script nếu một bản phát hành thêm script vào classpath. Hiện nguồn ứng dụng không có script khởi tạo. Flyway chỉ là dependency kiểm thử và các bản SQL migration nằm ngoài tài nguyên ứng dụng. [Spring Boot database initialization](https://docs.spring.io/spring-boot/3.3/how-to/data-initialization.html)

**Khởi động được đề xuất.** Chọn riêng profile [`cutover`](../src/main/resources/application-cutover.yml). Profile dùng Hibernate `validate`, SQL init `never`, Flyway tắt, `baseline-on-migrate=false`, `clean-disabled=true` và tắt ghi SQL/giá trị tham số Hibernate. Profile yêu cầu đích JDBC và tài khoản riêng, với `sslMode=VERIFY_IDENTITY`. Cài đặt tin cậy CA theo cấu hình JVM đã duyệt. Xác minh tên kết nối khớp chứng chỉ MySQL. Fixture kiểm thử profile dùng datasource MySQL cô lập có sẵn. Xác minh CA và tên host thật vẫn là điều kiện trước khi đưa vào dùng. Hibernate kiểm tra mapping cần thiết để khởi động. Kiểm tra chỉ mục, collation và lịch sử Flyway vẫn phải chạy riêng. [Connector/J server authentication](https://dev.mysql.com/doc/connector-j/en/connector-j-server-authentication.html)

## 2. Xử lý lỗi credential trước khi chốt lịch

Lần phục hồi F.2 và diễn tập F.5 ghi nhận một giá trị không rỗng có định dạng chưa nhận diện và năm giá trị đúng mẫu BCrypt. Luồng `LoginAuthenticationProvider` chỉ xác thực giá trị đúng mẫu BCrypt, trả lỗi `401` chung cho giá trị còn lại và dùng hash giả trong nhánh từ chối. Không dùng phép kiểm tra định dạng để suy đoán giá trị gốc. Strategy B V2 chỉ thêm cột sinh và chỉ mục. Giá trị mật khẩu gốc đã được đối soát byte-for-byte trong F.5.

| Phương án | Điều kiện và việc cần phê duyệt riêng |
| --- | --- |
| A · Khôi phục do chủ tài khoản xác nhận | Xác minh quyền sở hữu qua kênh đã thiết lập. Cấp token ngẫu nhiên mật mã, thời hạn ngắn, dùng một lần, chỉ lưu bản băm. Kiểm tra và tiêu thụ token cùng giao dịch đặt lại mật khẩu. Lưu BCrypt theo chính sách đăng ký, giới hạn tần suất, giữ phản hồi chung, thu hồi phiên cũ theo phạm vi được duyệt và lưu dấu vết mà không ghi mật khẩu hay token. |
| B · Xử lý tài khoản thử chỉ dùng cho phát triển | Xác minh độc lập bằng hồ sơ tạo tài khoản, người quản lý fixture và các quan hệ dữ liệu. Sau phê duyệt riêng, nếu cần giữ tài khoản thì cấp credential BCrypt bằng quy trình được duyệt. Nếu ngừng dùng, chốt cách giữ dữ liệu và quan hệ trước khi lập kế hoạch thay đổi. Gắn nhãn hoặc khóa đăng nhập vẫn để lại lỗi định dạng nếu dòng còn giữ credential cũ. |

Ưu tiên **A** vì hiện chưa có bằng chứng tài khoản là fixture. B phù hợp khi chứng minh được mục đích thử nghiệm và quyền xử lý. Sau bất kỳ phương án nào, yêu cầu preflight mặc định trả 0 lỗi. Ngoại lệ của F.5 chỉ phục vụ một bản phái sinh đã duyệt. [OWASP Forgot Password](https://cheatsheetseries.owasp.org/cheatsheets/Forgot_Password_Cheat_Sheet.html)

## 3. Chuẩn bị phục hồi độc lập

Giữ bản DPAPI `CurrentUser` hiện có cùng checksum của nó. Bản đó đã giải mã được trên máy và hồ sơ Windows hiện tại. Mất hồ sơ hoặc chuyển máy có thể làm mất khả năng giải mã. Bản sao ciphertext trên thiết bị khác vẫn phụ thuộc vào khả năng khôi phục DPAPI. [Microsoft DPAPI](https://learn.microsoft.com/en-us/windows/win32/api/dpapi/nf-dpapi-cryptprotectdata)

Sau khi có phê duyệt riêng, dùng định dạng mã hóa có xác thực và khóa khôi phục độc lập, ví dụ `age` với recipient X25519 và công cụ có phiên bản đã duyệt. Dùng recipient công khai để tạo backup. Giữ private key trong kho khôi phục chuyên dụng, có kiểm soát truy cập, độc lập với hồ sơ máy nguồn và tách khỏi nơi lưu ciphertext. Cất checksum SHA-256 và thông tin nhận dạng bản backup trong hồ sơ vận hành đã xác thực. Giữ khóa, credential, dump và bản ghi riêng tư ngoài Git, log và chat. [age](https://github.com/FiloSottile/age) · [Đặc tả age](https://age-encryption.org/v1)

Thử giải mã bằng phương tiện khôi phục được duyệt trên hệ thống dùng một lần độc lập với máy và hồ sơ nguồn. Cả datadir, tmpdir, redo/undo và log của đích phải ở vùng lưu trữ đã xác minh mã hóa và giới hạn quyền. Trên máy đó, đối chiếu SHA-256 của ciphertext với hồ sơ vận hành rồi giải mã bằng `age --decrypt --identity <PRIVATE_KEY_DUOC_CAP_TAM> --output <SQL_TAM_DA_MA_HOA> <BACKUP_AGE>` hoặc stream thẳng bằng công cụ đã diễn tập. Xác nhận giải mã thoát 0. Nạp vào schema trống thuộc MySQL độc lập, kiểm tra lỗi, cấu trúc và từng digest nội dung. Ghi thời gian từ lúc nhận artifact đến lúc restore và đối soát xong. Thử dữ liệu giả trước. Tại cutover, chứng minh khả năng phục hồi của **đúng** bản backup mới. Dùng [hướng dẫn xác minh backup và restore](BACKUP_RESTORE_WINDOWS.md).

## 4. Chốt đích và đóng ghi

Mở phiên PowerShell điều hành riêng. Chuẩn bị một thư mục làm việc hạn chế ACL trên ổ đã xác minh bật bảo vệ, ngoài Git. Xác minh mã hóa bằng lệnh chỉ đọc, ví dụ `Get-BitLockerVolume -MountPoint '<O_DA_DUYET>'` từ PowerShell quản trị. Dừng nếu quyền đọc trạng thái bị từ chối hoặc trạng thái ổ không đạt. Kho khóa phục hồi nằm riêng. Không bật transcript cho các bước dùng secret.

Mẫu kiểm tra TLS và danh tính cho các bước sau. Dùng binary đã duyệt theo đường dẫn tuyệt đối. Xác minh với từng tài khoản trước thao tác được giao. Dùng chuỗi datadir giống định dạng đã ghi trong hồ sơ instance. So chính xác cả cổng và tên máy MySQL vì tên DNS dùng để kiểm tra TLS có thể khác tên nội bộ MySQL.

```powershell
$mysql = '<DUONG_DAN_MYSQL_EXE_DA_DUYET>'
$dump = '<DUONG_DAN_MYSQLDUMP_EXE_DA_DUYET>'
$review = '<THU_MUC_MIGRATION_REVIEW_TAI_COMMIT_DA_DUYET>'
$workspace = '<THU_MUC_RIENG_DA_MA_HOA_NGOAI_GIT>'
$dbHost = '<TEN_DNS_KHOP_CHUNG_CHI>'
$dbPort = <CONG_DA_DUYET>
$schema = 'gym_tracker'
$ca = '<CHUNG_CHI_CA_DA_DUYET>'
$expectedServer = @('<UUID>', '<MYSQL_HOSTNAME>', "$dbPort", '<DATADIR_THEO_MYSQL>', '<VERSION>', $schema)
$env:MYSQL_TEST_LOGIN_FILE = Join-Path $workspace ('unused-login-' + [guid]::NewGuid().ToString('N') + '.cnf')
if (Test-Path Env:MYSQL_PWD) { throw 'Dừng và mở phiên không có MYSQL_PWD.' }
$transport = @('--no-defaults', '--protocol=TCP', "--host=$dbHost", "--port=$dbPort",
    '--ssl-mode=VERIFY_IDENTITY', "--ssl-ca=$ca", '--connect-timeout=5')

function Assert-CutoverTarget([string]$account, [string]$principal) {
    $sql = 'SELECT @@server_uuid,@@hostname,@@port,@@datadir,VERSION(),DATABASE(),CURRENT_USER()'
    $actual = @(& $mysql @transport "--user=$account" '--password' "--database=$schema" `
        '--batch' '--raw' '--skip-column-names' '--skip-reconnect' "--execute=$sql")
    if ($LASTEXITCODE -ne 0 -or $actual.Count -ne 1 -or
        $actual[0] -cne (($expectedServer + $principal) -join "`t")) {
        throw 'Dừng vì danh tính MySQL hoặc tài khoản không khớp hồ sơ.'
    }
}
```

Đóng các đường ghi trước backup. Đưa ứng dụng vào bảo trì, dừng đúng tiến trình hoặc dịch vụ backend đã ghi trong phiếu, dừng tác vụ định kỳ, trình chạy nền, Workbench và các client có quyền ghi. Cho request đang chạy kết thúc. Kiểm tra ingress, lần chạy job cuối và danh sách phiên còn lại. Giữ quyền vào cổng smoke test chỉ cho người vận hành. Nếu còn luồng có thể ghi, dừng.

Sau khi đối chiếu tài khoản quan sát, chạy các truy vấn chỉ đọc bên dưới. Thay `<SCHEMA_DA_DUYET>` bằng tên trong phiếu. Xem mọi giao dịch còn mở, kể cả phiên có schema mặc định khác hoặc trống. Người vận hành xác nhận giao dịch nào có thể chạm tới đích. Chạy lại trước baseline và V2. Dừng nếu còn giao dịch liên quan, có khóa đang chờ/đang chặn DDL, hoặc dữ liệu quan sát thiếu. Thống nhất trước timeout cho metadata lock, row lock và cửa sổ thao tác. Nếu phải hủy một phiên, DBA xác minh đúng ID, tác động và phê duyệt trước. [MySQL INNODB_TRX](https://dev.mysql.com/doc/refman/8.0/en/information-schema-innodb-trx-table.html) · [MySQL metadata locks](https://dev.mysql.com/doc/refman/8.0/en/performance-schema-metadata-locks-table.html)

```sql
SELECT TRX_MYSQL_THREAD_ID, TRX_STATE, TIMESTAMPDIFF(SECOND, TRX_STARTED, NOW()) AS age_seconds
FROM information_schema.innodb_trx
ORDER BY TRX_STARTED;

SELECT ENABLED FROM performance_schema.setup_instruments
WHERE NAME = 'wait/lock/metadata/sql/mdl';
SHOW GLOBAL STATUS LIKE 'Performance_schema_metadata_lock_lost';

SELECT ml.OBJECT_TYPE, ml.OBJECT_NAME, ml.LOCK_TYPE, ml.LOCK_STATUS, t.PROCESSLIST_ID
FROM performance_schema.metadata_locks ml
LEFT JOIN performance_schema.threads t ON t.THREAD_ID = ml.OWNER_THREAD_ID
WHERE ml.OBJECT_SCHEMA = '<SCHEMA_DA_DUYET>'
   OR (ml.OBJECT_TYPE = 'SCHEMA' AND ml.OBJECT_NAME = '<SCHEMA_DA_DUYET>');
```

## 5. Backup sát thời điểm cutover và preflight mặc định

Trong khi đóng ghi, xác nhận cả sáu bảng dùng InnoDB và kiểm kê view, trigger, routine, event cùng Flyway history. Mẫu dump từ Task E chỉ áp dụng khi danh sách đối tượng khớp phạm vi đã duyệt. Dừng nếu có bảng không giao dịch hoặc đối tượng ngoài phạm vi, rồi duyệt lại cách backup. Dùng `--single-transaction` và ghi manifest cùng cửa sổ đóng ghi. Các cờ dump, kiểm tra mã thoát và restore riêng được mô tả đầy đủ trong [runbook backup Windows](BACKUP_RESTORE_WINDOWS.md#tạo-backup-sau-khi-được-cấp-quyền).

Nếu dùng tệp trung gian như mẫu Task E, chỉ tạo trong workspace đã xác minh mã hóa, có ACL riêng và tên mới. Ưu tiên công cụ streaming đã diễn tập có thể giữ nguyên byte và kiểm tra mã thoát của cả hai tiến trình. Workspace, tệp recipient và vị trí lưu đều lấy từ hồ sơ đã duyệt. Giữ ciphertext đến khi việc phục hồi hoàn tất. Dọn đúng tệp tạm do phiên này tạo sau khi kiểm tra artifact.

```powershell
$age = '<DUONG_DAN_AGE_EXE_DA_DUYET>'
$recipients = '<TEP_RECIPIENT_CONG_KHAI_DA_DUYET>'
$capture = '<SQL_TAM_TREN_O_MA_HOA_NGOAI_GIT>'
$ciphertext = '<BACKUP_MOI_DA_MA_HOA_NGOAI_GIT>'
if ((Test-Path -LiteralPath $capture) -or (Test-Path -LiteralPath $ciphertext)) {
    throw 'Dừng vì tên tệp backup đã tồn tại.'
}
$backupUser = '<TAI_KHOAN_BACKUP>'
Assert-CutoverTarget $backupUser '<CURRENT_USER_DU_KIEN_CUA_BACKUP>'
& $dump @transport "--user=$backupUser" '--password' '--single-transaction' '--quick' `
    '--skip-lock-tables' '--no-tablespaces' '--set-gtid-purged=OFF' '--skip-add-drop-table' `
    '--skip-add-locks' '--skip-disable-keys' '--skip-triggers' '--skip-routines' '--skip-events' `
    '--hex-blob' '--default-character-set=utf8mb4' "--result-file=$capture" $schema
if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $capture -PathType Leaf)) {
    throw 'Dừng vì mysqldump không hoàn tất.'
}
& $age -R $recipients -o $ciphertext $capture
if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $ciphertext -PathType Leaf)) {
    throw 'Dừng vì mã hóa backup không hoàn tất.'
}
Get-FileHash -LiteralPath $ciphertext -Algorithm SHA256
```

Lưu SHA-256 của artifact và manifest cấu trúc/số dòng/nội dung ở hồ sơ hạn chế truy cập. Xác minh SHA-256 trên hệ thống phục hồi độc lập, giải mã bằng khóa khôi phục, restore sang schema trống và so với manifest trước khi baseline. Với đối soát nội dung, đọc từng bảng theo thứ tự khóa chính, tính SHA-256 theo cùng quy tắc trên nguồn và bản phục hồi. Mã hóa cột gốc bằng byte (ví dụ `HEX(CAST(col AS BINARY))`), dùng biểu diễn tách trường và giá trị `NULL` nhất quán, kiểm tra đúng thứ tự cột và số dòng. Giữ dữ liệu trung gian trong tiến trình đã duyệt và chỉ xuất digest cùng số đếm. [`restore_manifest.sql`](restore_manifest.sql) có CHECKSUM TABLE để đối chiếu bổ sung trước V2. Sau V2, chỉ so cột gốc của `users`; checksum cả bảng có thể đổi vì cột sinh. Chuẩn bị và diễn tập công cụ đối soát đầy đủ trước cửa sổ cutover.

Chạy đúng [`preflight_legacy.sql`](preflight_legacy.sql) bằng tài khoản chỉ đọc đã xác minh. Dùng hàm `Read-DbReport` trong runbook backup hoặc dùng lệnh MySQL dưới đây với đường dẫn đã resolve và dấu gạch chéo thuận. Kiểm tra exit code trước khi đọc số đếm. So V1 theo bảng, engine, cột, kiểu, nullability, PK, FK, chỉ mục, charset/collation nguồn và kết nối, `NO PAD` của cột định danh, cùng lịch sử Flyway trống. Tất cả phát hiện phải bằng 0, gồm định danh trùng hoặc thiếu, credential sai định dạng, owner thiếu, mồ côi và dữ liệu đo sai. Dừng nếu có cột sinh/chỉ mục từ lần chạy cũ. Giữ nguyên bộ lọc và tuyệt đối không bật ngoại lệ fixture.

```powershell
$reader = '<TAI_KHOAN_PREFLIGHT>'
$principal = '<CURRENT_USER_DU_KIEN_CUA_READER>'
$preflight = (Resolve-Path -LiteralPath (Join-Path $review 'preflight_legacy.sql')).Path.Replace('\','/')
if ($preflight -cnotmatch '^[a-zA-Z]:/[a-zA-Z0-9_ ./-]+\.sql$') {
    throw 'Dừng vì đường dẫn preflight không hợp lệ.'
}
Assert-CutoverTarget $reader $principal
& $mysql @transport "--user=$reader" '--password' "--database=$schema" `
    '--batch' '--raw' '--skip-reconnect' '--local-infile=0' '--skip-system-command' "--execute=source $preflight"
if ($LASTEXITCODE -ne 0) { throw 'Dừng vì preflight lỗi.' }
```

## 6. Baseline V1 tường minh và chỉ nâng cấp lên Strategy B V2

**Cổng trước DDL:** xác nhận phê duyệt thực thi, đúng danh tính và quyền, không còn luồng ghi cạnh tranh, backup mới phục hồi độc lập thành công, preflight sạch, V1 khớp, chưa có Flyway history và còn đủ thời gian phục hồi. Ghi xác nhận của người kiểm tra độc lập. Bất kỳ điều kiện thiếu nào đều là NO-GO.

Stage đúng hai tệp vào thư mục mới chỉ chứa migration đã duyệt. Sao `drafts/V1__legacy_schema.sql.draft` thành `V1__legacy_schema.sql` và `strategy-b/V2__enforce_legacy_account_uniqueness.sql` giữ nguyên tên. So SHA-256 theo **byte của tệp đã stage** với hồ sơ release, ngay trước baseline và V2. Dừng khi có tệp dư hoặc hash lệch. Bỏ toàn bộ V2/V3 nhị phân lịch sử khỏi thư mục. [Strategy B V2](strategy-b/V2__enforce_legacy_account_uniqueness.sql)

Dùng Flyway CLI hoặc runner riêng đã duyệt và chạy thử với dữ liệu giả, tương thích phiên bản Flyway và Connector/J đã kiểm chứng. Khi dùng CLI, chốt tệp cấu hình riêng không chứa secret, đường dẫn migration tuyệt đối và precedence của bản CLI. Loại bỏ cấu hình và biến `FLYWAY_*` kế thừa khỏi phiên trước khi người vận hành cấp `FLYWAY_PASSWORD` riêng qua secret store. Xác minh user và URL cho Flyway khớp kết nối vừa kiểm tra. Chỉ giữ secret trong tiến trình cần dùng và xóa ngay sau đó. Không in môi trường hoặc chạy công cụ ở chế độ debug. [Flyway configuration precedence](https://documentation.red-gate.com/flyway/reference/configuration-precedence)

Mẫu này cần điều chỉnh chính xác theo cấu hình CLI đã diễn tập. Dùng hostname TLS đã xác minh, tài khoản migration, timeout kết nối, timeout khóa có giới hạn và schema đã chốt. Không thêm callback nào chưa duyệt. Nếu phải cấp thêm quyền khóa hàng sau baseline, chỉ cấp trên bảng lịch sử theo phê duyệt và kiểm tra lại quyền trước V2.

```powershell
$flyway = '<FLYWAY_CMD_DA_DUYET>'
$flywayConf = '<FLYWAY_CONF_DA_DUYET_KHONG_CHUA_SECRET>'
$stage = (Resolve-Path -LiteralPath '<THU_MUC_CHI_CON_HAI_MIGRATION_DA_DUYET>').Path
$approvedHashes = @{
    'V1__legacy_schema.sql' = '<SHA256_V1_DA_DUYET>'
    'V2__enforce_legacy_account_uniqueness.sql' = '<SHA256_V2_DA_DUYET>'
}
function Assert-ApprovedFiles {
    $files = @(Get-ChildItem -LiteralPath $stage -Force)
    if ($files.Count -ne $approvedHashes.Count) { throw 'Dừng vì số tệp migration không khớp.' }
    foreach ($file in $files) {
        if ($file.PSIsContainer -or $file.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint) -or
            !$approvedHashes.ContainsKey($file.Name) -or
            (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash -ine $approvedHashes[$file.Name]) {
            throw 'Dừng vì tệp migration hoặc SHA-256 không khớp.'
        }
    }
}
$migrationUser = '<TAI_KHOAN_MIGRATION>'
$migrationPrincipal = '<CURRENT_USER_DU_KIEN_CUA_MIGRATION>'
$metadataWaitSeconds = <TIMEOUT_METADATA_LOCK_DA_DUYET>
$rowWaitSeconds = <TIMEOUT_ROW_LOCK_DA_DUYET>
$jdbc = "jdbc:mysql://${dbHost}:${dbPort}/${schema}?sslMode=VERIFY_IDENTITY&connectTimeout=5000"
$fw = @("-configFiles=$flywayConf", "-url=$jdbc", "-user=$migrationUser", "-schemas=$schema",
    "-defaultSchema=$schema", ('-locations=filesystem:' + $stage.Replace('\','/')),
    '-createSchemas=false', '-baselineOnMigrate=false', '-baselineVersion=1', '-cleanDisabled=true',
    '-lockRetryCount=0', "-initSql=SET SESSION lock_wait_timeout=$metadataWaitSeconds, innodb_lock_wait_timeout=$rowWaitSeconds")

try {
    # Secret store chỉ cấp FLYWAY_PASSWORD cho phiên này. Chốt manifest và khóa trước mỗi lệnh.
    Assert-ApprovedFiles
    Assert-CutoverTarget $migrationUser $migrationPrincipal
    & $flyway @fw '-target=1' baseline
    if ($LASTEXITCODE -ne 0) { throw 'Dừng sau lỗi baseline.' }
    # Dùng phiên quan sát riêng để xác minh đúng một dòng V1 BASELINE thành công, write freeze và khóa.
    if ((Read-Host 'Sau khi xác nhận cả ba điều kiện, nhập BASELINE-VERIFIED để cho phép V2') -cne 'BASELINE-VERIFIED') {
        throw 'Dừng trước V2.'
    }
    Assert-ApprovedFiles
    Assert-CutoverTarget $migrationUser $migrationPrincipal
    & $flyway @fw '-target=2' migrate
    if ($LASTEXITCODE -ne 0) { throw 'Dừng sau lỗi V2. Kiểm tra DDL và lịch sử thực tế.' }
    Assert-CutoverTarget $migrationUser $migrationPrincipal
    & $flyway @fw '-target=2' validate
    if ($LASTEXITCODE -ne 0) { throw 'Dừng vì Flyway validate lỗi.' }
} finally {
    Remove-Item Env:FLYWAY_PASSWORD -ErrorAction SilentlyContinue
}
```

Theo dõi metadata lock từ phiên quan sát, giữ số liệu tổng hợp và ghi thời lượng V2. Giữ đóng ghi khi hết timeout hoặc nếu không rõ trạng thái câu DDL. Số đo 64 ms của bản phái sinh nhỏ trong F.5 không dùng làm cam kết downtime. [Flyway baseline](https://documentation.red-gate.com/flyway/reference/commands/baseline) · [Flyway connection init SQL](https://documentation.red-gate.com/flyway/reference/configuration/environments-namespace/environment-init-sql-setting)

## 7. Đối soát sau V2, khởi động và mở ghi

1. Đọc metadata trong đúng schema. Xác nhận `username_identity` và `email_identity` là cột `VIRTUAL GENERATED` kiểu `VARCHAR(255)`, nullable, `utf8mb4_0900_ai_ci` và biểu thức lần lượt `UPPER(username)` và `UPPER(email)`. Hai index `uq_users_username_identity` và `uq_users_email_identity` phải là UNIQUE, mỗi index một cột sinh tương ứng, không dùng prefix và đang visible. Đọc `information_schema.columns`, `statistics` và collation để kiểm chứng. So các cột gốc, PK và FK với manifest.
2. Kiểm tra `flyway_schema_history` bằng tài khoản đọc. Phải có đúng V1 loại `BASELINE` và V2 loại `SQL`, cả hai thành công. Kiểm tra tên script V2 và checksum lịch sử so với giá trị đã duyệt cho artifact đó. SHA-256 của tệp và checksum do Flyway ghi là hai phép kiểm tra khác nhau. Giữ kết quả `validate` đạt. Dùng `info` để xác nhận không còn migration chờ trong bộ tệp đã duyệt.
3. So số dòng và digest của các cột gốc ở sáu bảng với manifest trước DDL. Giữ nguyên ID, byte username/email/credential và các quan hệ workout, ExerciseSet, nutrition và body weight. Chạy lại các kiểm tra dữ liệu chỉ đọc và xác nhận không phát sinh lỗi. Dừng nếu có bất kỳ khác biệt dữ liệu hoặc quan hệ.
4. Đối chiếu SHA-256 của JAR. Dùng `jar tf` để kiểm tra không có migration SQL, Flyway runtime hay lớp diễn tập. Giữ proxy/firewall chỉ cho người vận hành. Làm sạch override kế thừa (`SPRING_*`, `FLYWAY_*`, JVM options và cấu hình bên ngoài ngoài danh sách đã duyệt). Dùng tài khoản runtime đã đối chiếu với `Assert-CutoverTarget`. Cấp năm biến `GYM_CUTOVER_DB_HOST`, `GYM_CUTOVER_DB_PORT`, `GYM_CUTOVER_DB_SCHEMA`, `GYM_CUTOVER_DB_USER`, `GYM_CUTOVER_DB_PASSWORD` trong tiến trình/service riêng. Kiểm tra đủ biến, kiểm tra host/cổng/schema/user khớp phiếu. Cấp password từ kho secret, không nhập vào dòng lệnh. Khởi động chỉ với profile `cutover`.

   ```powershell
   foreach ($name in @('GYM_CUTOVER_DB_HOST','GYM_CUTOVER_DB_PORT','GYM_CUTOVER_DB_SCHEMA',
       'GYM_CUTOVER_DB_USER','GYM_CUTOVER_DB_PASSWORD')) {
       if ([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($name))) {
           throw "Dừng vì thiếu biến $name"
       }
   }
   & '<JAVA_EXE_DA_DUYET>' -jar '<JAR_DA_XAC_MINH>' --spring.profiles.active=cutover `
       '--spring.config.location=classpath:/application.yml'
   ```

   Xác nhận ứng dụng đã nạp profile đúng, Hibernate `validate` hoàn tất, SQL init và Flyway startup tắt. Xác minh TLS và host MySQL, tuyến ứng dụng và cookie `Secure` qua HTTPS. Chạy ứng dụng trong phiên/service dành riêng và đóng phiên điều hành khi hoàn tất để loại bỏ secret. Giữ write freeze.
5. Smoke test chỉ đọc trên tuyến hạn chế. Kiểm tra GET catalog trả `200`, private API khi chưa đăng nhập trả `401`, và luồng CSRF/login/`me`/logout với tài khoản kiểm thử đã có và được duyệt. Kiểm tra GET workout, set, nutrition, body weight và progress chỉ trả dữ liệu đúng owner. Dùng hai tài khoản thử đã duyệt để kiểm tra chéo một tài nguyên không thuộc owner. Ghi status và kết quả, giữ nội dung phản hồi và credential ngoài log. Bài thử đăng ký/trùng danh tính và các lệnh ghi chỉ chạy ở fixture tổng hợp đã xác minh.
6. Người vận hành và người phê duyệt đối chiếu lại bằng chứng. Chỉ khôi phục lưu lượng và job ghi khi mọi cổng đạt. Ghi thời điểm mở ghi. Theo dõi lỗi đăng nhập/đăng ký, lỗi SQL, lock waits và sai khác về owner. Nếu có hồi quy, đóng ghi lại trước khi xử lý.

Mẫu truy vấn xác nhận chỉ mục và lịch sử. Dùng phiên đã kiểm tra danh tính. Chỉ đọc bảng lịch sử khi metadata xác nhận bảng đã tồn tại.

```sql
SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLLATION_NAME, EXTRA, GENERATION_EXPRESSION
FROM information_schema.columns
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'
  AND COLUMN_NAME IN ('username_identity', 'email_identity');

SELECT INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME, SUB_PART, INDEX_TYPE, IS_VISIBLE
FROM information_schema.statistics
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'
  AND INDEX_NAME IN ('uq_users_username_identity', 'uq_users_email_identity');

SELECT installed_rank, version, type, script, checksum, execution_time, success
FROM flyway_schema_history
ORDER BY installed_rank;
```

## 8. Điểm dừng và cách phục hồi

| Phát hiện | Dừng và phục hồi |
| --- | --- |
| SHA-256, giải mã, restore hoặc đối soát backup lỗi | Hủy cửa sổ trước DDL. Giữ nguyên artifact, điều tra và chuẩn bị lại backup với phê duyệt. Chỉ đặt lịch lại khi đã phục hồi được bản mới trên hệ thống riêng. |
| Trùng username/email hoặc định dạng credential sai | Dừng trước baseline. Ghi số đếm, chuyển xử lý qua người có thẩm quyền, giữ ID và quan hệ gốc. Chạy lại preflight sau mọi thay đổi được duyệt. |
| Sai UUID, schema, TLS, quyền, cấu trúc V1, hash migration hoặc history checksum | Dừng trước lệnh kế tiếp. Đối chiếu hồ sơ, commit, hai tệp đã stage và history. Không chỉnh SQL đã áp dụng hay chạy `repair` để làm biến mất sai khác. |
| Baseline lỗi hoặc lock timeout | Giữ đóng ghi và ghi lại mã lỗi, history, giao dịch và khóa đang giữ. Xác minh đã có dòng baseline hay DDL nào hay chưa. Chỉ tiếp tục sau khi nguyên nhân được giải quyết và có xác nhận mới. |
| V2 lỗi hoặc nghi DDL commit một phần | Giữ đóng ghi. Kiểm kê cột sinh, hai index và history thực tế. MySQL DDL có thể đã commit dù phiên sau đó lỗi. Không dùng rollback giao dịch hoặc `repair` tự động. Dùng backup đã kiểm chứng để phục hồi vào instance riêng rồi đối soát trước khi đề xuất chuyển đích, hoặc duyệt một migration sửa tiến riêng. |
| Hibernate validate lỗi, đăng nhập hồi quy, hoặc digest/owner không khớp | Không mở ghi. Dừng ứng dụng cutover, giữ bản backup và bằng chứng tổng hợp. Xác minh mapping, TLS, session, schema, digest và quan hệ trước khi đề xuất đổi phiên bản ứng dụng hoặc phục hồi. Phiên bản ứng dụng cũ cũng cần cấu hình khởi động an toàn và kiểm thử trên đích phục hồi. |
| Lỗi sau khi mở ghi | Đóng ghi lại, đánh dấu khoảng thời gian đã nhận ghi mới và bảo toàn nguồn bằng chứng được duyệt. Lập kế hoạch đối soát hoặc phát lại các thay đổi mới trước khi chọn phục hồi. Tránh phục hồi đè lên schema đang có giao dịch mới. |

Chỉ chuyển sang bản phục hồi hoặc mở lại bản cũ sau khi đã xác minh đúng đích, cấu trúc, dữ liệu và khả năng khởi động, với quyết định riêng của người có thẩm quyền. Giữ bản sao lỗi và log hạn chế truy cập đến khi kết luận xong. [Quy trình phục hồi](BACKUP_RESTORE_WINDOWS.md) · [MySQL atomic DDL](https://dev.mysql.com/doc/refman/8.0/en/atomic-ddl.html)
