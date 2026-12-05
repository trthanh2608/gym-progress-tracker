# Task 2.7.3E · Chuẩn bị backup và restore MySQL trên Windows

Đây là hướng dẫn để duyệt cho lần vận hành sau. Cần phê duyệt riêng trước khi đọc hoặc export `gym_tracker`, trước khi restore dữ liệu thật, và trước khi nâng cấp schema thật. Các bước diễn tập bằng dữ liệu tổng hợp dùng instance riêng. [Runbook nâng cấp Strategy B](CONTROLLED_UPGRADE.md)

## Backup logic chứa gì

`mysqldump` tạo tệp SQL chứa cấu trúc bảng và các lệnh chèn dữ liệu. Tệp có thể chứa ID, email, hash BCrypt và lịch sử tập luyện, nên phải bảo vệ như chính database. Quy trình này sao lưu **một schema ứng dụng** và các bảng bên trong, gồm `flyway_schema_history` nếu có. Tệp không tạo schema, không chọn schema bằng `USE` và không sao lưu user hoặc grant của server. Xem trước nếu schema chứa view, trigger, routine hoặc event. Dừng để duyệt phương án bao phủ các đối tượng đó trước khi dùng mẫu dưới. Mẫu chỉ dành cho các bảng InnoDB tương thích đã kiểm tra. [MySQL mysqldump](https://dev.mysql.com/doc/refman/8.0/en/mysqldump.html)

## Chuẩn bị công cụ và quyền truy cập

1. Xác định đường dẫn `bin` chứa đúng công cụ MySQL, rồi chạy `--version` cho `mysql.exe` và `mysqldump.exe`. Kiểm tra tương thích với phiên bản server đã được người vận hành xác nhận. Ở Workbench, xem phiên bản trong **Help → About**. Ưu tiên cặp công cụ và server đã được diễn tập. Nếu server, schema hoặc tài khoản chưa được phê duyệt, dừng trước khi kết nối.
2. Tạo thư mục backup và thư mục làm việc trên ổ được mã hóa, **ngoài repository**, giới hạn ACL cho người vận hành được phép. Cất dump, checksum và kết quả xác minh ở đó. Không đồng bộ thư mục lên dịch vụ chia sẻ, không đính kèm dump vào chat hay PR. `.gitignore` hiện bỏ qua `target/` và `.env`, còn các tệp SQL thông thường có thể được Git thấy. Xác minh đường dẫn trước khi chạy. Không thêm quy tắc bỏ qua toàn bộ `*.sql` vì repository có migration và preflight SQL được theo dõi.
3. Dùng tài khoản nguồn chỉ đủ quyền đọc và dump schema đã duyệt. Dùng tài khoản restore khác, có quyền tạo bảng và ghi **chỉ trong schema trống dùng một lần**. Không dùng root cho hai mẫu. Không mở hoặc sao chép mật khẩu từ cấu hình Spring. Nhập mật khẩu qua prompt `--password`. Giữ terminal riêng, tắt transcript và tránh chia sẻ thông báo lỗi thô. Chỉ ghi mã thoát và metadata cần thiết vào báo cáo.

Các giá trị trong `<...>` là chỗ cần điền từ phiếu vận hành đã được duyệt. Danh tính kỳ vọng gồm UUID, `@@hostname`, cổng, datadir, schema và `CURRENT_USER()`. Lấy các giá trị kỳ vọng từ người phê duyệt hoặc hồ sơ instance riêng trước khi chạy. Kết quả tự đọc từ kết nối chưa xác minh không đủ để tự phê duyệt điểm đến.

### Mẫu PowerShell chung

Chạy trong PowerShell mới sau khi được phép. Đóng cửa sổ khi hoàn tất để xóa thiết lập môi trường của phiên. `--no-defaults` ở đầu tham số tránh tệp cấu hình mặc định. `MYSQL_TEST_LOGIN_FILE` trỏ tới tên ngẫu nhiên chưa tồn tại để client không dùng login path đã lưu. Không dùng biến `MYSQL_PWD`. [MySQL option files](https://dev.mysql.com/doc/refman/8.0/en/option-files.html)

```powershell
$mysqlBin = '<THU_MUC_BIN_MYSQL>'
$vault = (Resolve-Path -LiteralPath '<THU_MUC_BACKUP_DA_MA_HOA_NGOAI_REPO>').Path
if (-not (Test-Path -LiteralPath $vault -PathType Container)) { throw 'Cần thư mục backup đã được bảo vệ.' }
$null = & git -C $vault rev-parse --is-inside-work-tree 2>$null
if ($LASTEXITCODE -eq 0) { throw 'Thư mục backup nằm trong Git. Chọn thư mục khác.' }
$mysql = Join-Path $mysqlBin 'mysql.exe'
$dump = Join-Path $mysqlBin 'mysqldump.exe'
& $mysql '--no-defaults' '--version'
if ($LASTEXITCODE -ne 0) { throw 'Không kiểm tra được mysql.exe.' }
& $dump '--no-defaults' '--version'
if ($LASTEXITCODE -ne 0) { throw 'Không kiểm tra được mysqldump.exe.' }
if (Test-Path Env:MYSQL_PWD) { throw 'Mở phiên không có MYSQL_PWD trước khi tiếp tục.' }
$env:MYSQL_TEST_LOGIN_FILE = Join-Path $vault ('unused-login-' + [Guid]::NewGuid() + '.cnf')

function New-DbArguments($Db) {
    foreach ($field in 'Host', 'Port', 'Schema', 'User', 'Uuid', 'ServerHost', 'DataDir', 'Principal') {
        if ([string]::IsNullOrWhiteSpace([string]$Db[$field]) -or $Db[$field] -match '[<>\r\n\t]') {
            throw "Thiếu giá trị đã duyệt cho $field."
        }
    }
    $portNumber = 0
    if (-not [int]::TryParse([string]$Db.Port, [ref]$portNumber) -or $portNumber -lt 1 -or $portNumber -gt 65535) {
        throw 'Cổng MySQL không hợp lệ.'
    }
    if ($Db.Schema -cnotmatch '^[a-zA-Z_][a-zA-Z0-9_]*$') { throw 'Tên schema ngoài mẫu đã duyệt.' }
    $arguments = @('--no-defaults', '--protocol=TCP', "--host=$($Db.Host)", "--port=$portNumber",
        "--user=$($Db.User)", '--password', '--connect-timeout=5', '--default-character-set=utf8mb4')
    if ($Db.LocalCopy) {
        if ($Db.Host -cne '127.0.0.1' -or $portNumber -eq 3306 -or $Db.Schema -cnotmatch '^gym_restore_[a-z0-9_]+$') {
            throw 'Bản phục hồi phải là schema riêng trên loopback và cổng riêng.'
        }
        return $arguments + '--ssl-mode=REQUIRED'
    }
    if (-not (Test-Path -LiteralPath $Db.CaFile -PathType Leaf)) { throw 'Thiếu CA nguồn đã duyệt.' }
    return $arguments + @('--ssl-mode=VERIFY_IDENTITY', "--ssl-ca=$($Db.CaFile)")
}

function Confirm-DbIdentity($Db, [string[]]$Arguments) {
    $identity = 'SELECT DATABASE(),@@server_uuid,@@hostname,@@port,@@datadir,CURRENT_USER()'
    $result = @(& $mysql @Arguments '--skip-reconnect' '--batch' '--raw' '--skip-column-names' `
        "--database=$($Db.Schema)" "--execute=$identity")
    if ($LASTEXITCODE -ne 0 -or $result.Count -ne 1) { throw 'Không xác minh được MySQL.' }
    $actual = $result[0] -split "`t"
    $expected = @($Db.Schema, $Db.Uuid, $Db.ServerHost, [string]$Db.Port, $Db.DataDir, $Db.Principal)
    if ($actual.Count -ne $expected.Count) { throw 'Kết quả nhận diện không hợp lệ.' }
    for ($index = 0; $index -lt $expected.Count; $index++) {
        if ($actual[$index] -cne $expected[$index]) { throw 'MySQL không khớp danh tính đã duyệt.' }
    }
}
```

## Tạo backup sau khi được cấp quyền

Kiểm tra engine và đối tượng trước. `--single-transaction` lấy snapshot nhất quán của bảng InnoDB, `--quick` đọc theo luồng. Trong lúc dump cần tránh mọi DDL trên nguồn. Nếu cần so số hàng và checksum chính xác với lúc dump, giữ luồng ghi tạm dừng trong cả lúc lấy manifest và xuất dump. Trường hợp có bảng không giao dịch, replication/GTID hoặc công cụ yêu cầu quyền bổ sung cần DBA xem xét riêng. Không mở rộng quyền để buộc lệnh chạy. Dùng `--result-file` để client ghi trực tiếp, tránh PowerShell đổi encoding qua `>`. [MySQL mysqldump trên Windows](https://dev.mysql.com/doc/refman/8.0/en/mysqldump.html)

```powershell
$source = @{
    Host = '<TEN_DNS_NGUON_DA_DUYET>'; Port = '<CONG_NGUON>'; Schema = '<SCHEMA_NGUON_DA_DUYET>'
    User = '<TAI_KHOAN_DUMP>'; Uuid = '<UUID_NGUON>'; ServerHost = '<MYSQL_HOSTNAME_NGUON>'
    DataDir = '<MYSQL_DATADIR_NGUON>'; Principal = '<CURRENT_USER_NGUON>'; CaFile = '<TEP_CA_DA_DUYET>'
    LocalCopy = $false
}
$sourceArgs = New-DbArguments $source
Confirm-DbIdentity $source $sourceArgs
$dumpPath = Join-Path $vault ('gym-backup-' + [Guid]::NewGuid() + '.sql')
if (Test-Path -LiteralPath $dumpPath) { throw 'Không ghi đè tệp backup.' }
& $dump @sourceArgs '--single-transaction' '--quick' '--skip-lock-tables' '--no-tablespaces' `
    '--set-gtid-purged=OFF' '--skip-add-drop-table' '--skip-add-locks' '--skip-disable-keys' `
    '--skip-triggers' '--skip-routines' '--skip-events' '--hex-blob' "--result-file=$dumpPath" $source.Schema
if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $dumpPath -PathType Leaf) -or
    (Get-Item -LiteralPath $dumpPath).Length -eq 0) { throw 'Dump không đạt. Cách ly tệp dở và dừng.' }
Get-FileHash -LiteralPath $dumpPath -Algorithm SHA256
```

Ghi SHA-256, kích thước, thời gian UTC, phiên bản client/server, danh tính đã duyệt và manifest vào hồ sơ hạn chế truy cập. SHA-256 xác nhận tệp restore đúng tệp đã tạo. Nó chưa xác nhận dữ liệu đã nạp đủ vào MySQL.

Sau khi được cấp quyền, Workbench có thể **Server → Data Export**, chọn đúng một schema, xuất cấu trúc và dữ liệu ra **Export to Self-Contained File** trong thư mục bảo vệ. Kiểm tra **Advanced Options** có thể tạo dump cùng phạm vi và các bảo đảm nhất quán như mẫu CLI, gồm loại bỏ lệnh tạo schema, drop bảng và đối tượng ngoài phạm vi. Dùng mẫu CLI nếu không xác nhận được các tùy chọn hoặc kết quả. [MySQL Workbench Data Export](https://dev.mysql.com/doc/workbench/en/wb-admin-export-import-management.html)

## Restore vào instance khác

Yêu cầu người vận hành chuẩn bị riêng một tiến trình MySQL dùng một lần với datadir, UUID và cổng khác nguồn. Tạo trước schema trống theo charset/collation nguồn đã duyệt và giới hạn tài khoản restore vào đúng schema đó. Giữ ứng dụng dừng và hướng kết nối qua loopback. Launcher hiện tại chỉ nhận dữ liệu tổng hợp, chưa là công cụ nạp bản backup được cấp quyền. Cơ sở dữ liệu gốc là nguồn phục hồi khi có lỗi. Restore đè ở đó có thể ghi dở hoặc làm mất điểm quay lại.

Chỉ nhận dump do quy trình đã duyệt tạo. Kiểm tra SHA-256 từ hồ sơ độc lập. Rà soát tệp trong vùng bảo mật, dừng nếu thấy lệnh chọn/tạo/xóa schema, đổi quyền, thay đổi global, trigger/routine/event hoặc thao tác ngoài phạm vi. Việc rà soát không thay quyền hạn vật lý của tài khoản và instance riêng. Mẫu sau dành cho `mysql.exe` MySQL 8.0.46 và tệp cục bộ có tên đơn giản. Dùng dấu `/` cho lệnh `source` trên Windows. Không dùng `--force`. [Chạy mysql ở chế độ batch](https://dev.mysql.com/doc/refman/8.0/en/batch-mode.html)

```powershell
$copy = @{
    Host = '127.0.0.1'; Port = '<CONG_RIENG_CUA_INSTANCE_TAM>'; Schema = '<gym_restore_ten_phien>'
    User = '<TAI_KHOAN_RESTORE>'; Uuid = '<UUID_INSTANCE_TAM>'; ServerHost = '<MYSQL_HOSTNAME_TAM>'
    DataDir = '<MYSQL_DATADIR_TAM>'; Principal = '<CURRENT_USER_RESTORE>'; LocalCopy = $true
}
$approvedSha256 = '<SHA256_TU_HO_SO_DA_DUYET>'
if ($approvedSha256 -notmatch '^[a-fA-F0-9]{64}$' -or
    (Get-FileHash -LiteralPath $dumpPath -Algorithm SHA256).Hash -ine $approvedSha256) { throw 'Sai checksum của dump.' }
$copyArgs = New-DbArguments $copy
$sourceDir = $source.DataDir.Replace('\', '/').TrimEnd([char]'/')
$copyDir = $copy.DataDir.Replace('\', '/').TrimEnd([char]'/')
if ($copy.Uuid -ieq $source.Uuid -or $copyDir -ieq $sourceDir -or
    $copy.Port -eq $source.Port -or $copy.Schema -ieq $source.Schema) { throw 'Restore đòi hỏi instance và schema riêng.' }
Confirm-DbIdentity $copy $copyArgs

$empty = @'
SELECT (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE())
     + (SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE())
     + (SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema=DATABASE())
     + (SELECT COUNT(*) FROM information_schema.events WHERE event_schema=DATABASE())
'@
$tableCount = @(& $mysql @copyArgs '--skip-reconnect' '--batch' '--skip-column-names' `
    "--database=$($copy.Schema)" "--execute=$empty")
if ($LASTEXITCODE -ne 0 -or $tableCount.Count -ne 1 -or $tableCount[0] -cne '0') {
    throw 'Schema đích có đối tượng hoặc chưa kiểm tra được.'
}
$inputPath = (Resolve-Path -LiteralPath $dumpPath).Path.Replace('\', '/')
if ($inputPath -cnotmatch '^[a-zA-Z]:/[a-zA-Z0-9_ ./-]+\.sql$') { throw 'Dùng đường dẫn cục bộ đơn giản cho source.' }
Confirm-DbIdentity $copy $copyArgs
& $mysql @copyArgs '--skip-reconnect' '--local-infile=0' '--skip-system-command' '--batch' `
    "--database=$($copy.Schema)" "--execute=source $inputPath"
if ($LASTEXITCODE -ne 0) { throw 'Restore lỗi. Cách ly schema dở và tạo bản sao trống mới sau khi xử lý.' }
```

**Workbench:** tạo connection mới tới cổng của instance tạm. Chạy truy vấn danh tính ở đúng connection và đối chiếu với hồ sơ. Xác minh schema trống, rồi vào **Server → Data Import → Import from Self-Contained File**, chọn **Default Target Schema** là schema tạm. Dùng đúng dump đã kiểm tra SHA-256. Kiểm tra lỗi và đối chiếu lại như bên dưới. Không lưu mật khẩu trong connection dùng chung hoặc mở tệp dump trong cửa sổ có lịch sử/chia sẻ. [MySQL Workbench Data Export and Import](https://dev.mysql.com/doc/workbench/en/wb-admin-export-import-management.html)

Phép đếm của client chỉ thấy đối tượng mà tài khoản có quyền xem. Bằng chứng đích trống còn cần hồ sơ tạo mới schema do người vận hành xác nhận.

## Xác minh restore trước migration

| Kiểm tra | Bằng chứng cần lưu |
| --- | --- |
| Danh tính và tệp | UUID/cổng/datadir/schema tách biệt, quyền đúng, SHA-256 của tệp và mã thoát `0`. |
| Cấu trúc | Chạy [preflight hiện có](preflight_legacy.sql) trên bản sao để xem bảng, kiểu, nullable, engine, khóa chính, khóa ngoại, chỉ mục, charset/collation cột và kết nối. Sáu bảng ứng dụng là `users`, `exercises`, `workout_logs`, `exercise_sets`, `nutrition_logs`, `body_weight_logs`. Kiểm tra cả `flyway_schema_history` nếu nguồn có. Đối chiếu cấu trúc với metadata nguồn đã ghi và V1 đã diễn tập. |
| Dữ liệu trước migration | Chạy [manifest chỉ đọc](restore_manifest.sql) trên bản sao. So số hàng chính xác và checksum từng bảng với manifest đã lấy lúc nguồn đóng ghi. So tên bảng sau khi bỏ tiền tố schema, không sửa giá trị kết quả. Checksum quét hàng bao gồm giá trị tài khoản, hash, owner và số đo mà không in chúng. Checksum bảng không chống va chạm như SHA-256 và có thể đổi theo phiên bản hoặc định dạng dòng. Cần cùng cấu hình đã kiểm tra. Nếu thiếu hoặc khác, dừng để điều tra. Khi cần mức chứng minh cao hơn, người được phép có thể so digest theo thứ tự khóa chính trong tiến trình riêng chỉ xuất giá trị tổng hợp. [MySQL CHECKSUM TABLE](https://dev.mysql.com/doc/refman/8.0/en/checksum-table.html) |
| Tính toàn vẹn và đăng nhập | Dùng số đếm `missing_reference`, `dangling_reference` và owner của set qua workout trong preflight. Quan hệ có định nghĩa FK vẫn cần kiểm tra dữ liệu vì dump có thể tạm tắt `FOREIGN_KEY_CHECKS` trong phiên nạp. Kiểm tra BCrypt và login trên tài khoản thử nghiệm được duyệt. Giữ username, email, hash và mật khẩu ngoài báo cáo. |
| Flyway nếu có lịch sử | So số đếm, `installed_rank`, `version`, `type`, `script`, `checksum`, `success` với hồ sơ nguồn. Chỉ chạy truy vấn khi metadata xác nhận bảng tồn tại. Không in `installed_by`. `validate` dùng đúng phiên bản Flyway và đúng migration đã ghi. Schema cũ chưa có lịch sử vẫn cần đối chiếu với V1 và phê duyệt riêng trước baseline tường minh. |

Mẫu chạy báo cáo trên bản sao ở dưới. Khi cần manifest nguồn để so sánh, dùng cùng hàm với `$source` và `$sourceArgs` sau khi được quyền đọc. Lấy manifest lúc đã đóng ghi, trước khi chạy dump, và giữ luồng ghi đóng tới khi dump xong.

```powershell
function Read-DbReport($Db, [string[]]$Arguments, [string]$ReportPath) {
    Confirm-DbIdentity $Db $Arguments
    $absoluteReport = (Resolve-Path -LiteralPath $ReportPath).Path.Replace('\', '/')
    if ($absoluteReport -cnotmatch '^[a-zA-Z]:/[a-zA-Z0-9_ ./-]+\.sql$') { throw 'Đường dẫn báo cáo không hợp lệ.' }
    & $mysql @Arguments '--skip-reconnect' '--local-infile=0' '--skip-system-command' '--batch' `
        "--database=$($Db.Schema)" "--execute=source $absoluteReport"
    if ($LASTEXITCODE -ne 0) { throw 'Báo cáo không hoàn tất.' }
}
$review = (Resolve-Path -LiteralPath '<REPOSITORY>\backend\migration-review').Path
Read-DbReport $copy $copyArgs (Join-Path $review 'restore_manifest.sql')
Read-DbReport $copy $copyArgs (Join-Path $review 'preflight_legacy.sql')
```

```sql
-- Chỉ khi flyway_schema_history đã được xác nhận có trong metadata.
SELECT installed_rank, version, type, script, checksum, success
FROM flyway_schema_history
ORDER BY installed_rank;
```

Kiểm tra sau restore và trước V2. Sau V2, cột sinh và chỉ mục là thay đổi mong đợi, nên so cấu trúc với schema Strategy B và so các cột gốc với bằng chứng đã ghi. Dùng quy trình kiểm tra alias hiện tại đã diễn tập, gồm chữ hoa/thường, dấu, Unicode dạng kết hợp, `Straße`/`STRASSE` và `ia`/`ıa`. Collation của nguồn hoặc kết nối khác fixture là điểm dừng để xác minh lại `UPPER()`. [Kết quả tương thích định danh](IDENTITY_COMPATIBILITY.md)

## Quyết định GO / NO-GO

GO chỉ khi tất cả các dòng sau có bằng chứng và chữ ký người có thẩm quyền. Nếu chưa đủ, giữ môi trường nguyên trạng và dùng quy trình xử lý lỗi của Task D.

| Cổng quyết định | Bằng chứng GO | NO-GO |
| --- | --- | --- |
| Quyền và điểm đến | Phê duyệt xác định server, schema, thời gian, tài khoản và log nhận diện khớp. | Điểm đến hoặc phạm vi quyền chưa rõ. |
| Backup và phục hồi | SHA-256 được kiểm tra, restore vào instance khác thành công, metadata và manifest khớp, thời gian phục hồi đạt yêu cầu. | Không restore được hoặc chưa giải thích được sai khác. |
| Cấu trúc và ngữ nghĩa | V1 khớp bảng, cột, PK, FK, chỉ mục, engine. Collation schema, cột và kết nối đã đo. Các alias đăng nhập cho đúng cùng ID. | Schema bất ngờ, collation chưa biết hoặc lookup trả khác ID. |
| Preflight dữ liệu | Không còn nhóm trùng theo `UPPER()`, null/định danh lỗi cần xử lý, owner mơ hồ hoặc quan hệ gãy. Có bằng chứng rà soát dữ liệu nghi vấn. | Bất kỳ lỗi nào chưa giải quyết. Không tự gộp, xóa hoặc đổi owner. |
| Lịch sử Flyway và baseline | Không có lịch sử và baseline V1 được duyệt rõ ràng, hoặc lịch sử hiện có khớp đúng đường migration và `validate` đạt. | Checksum sai, lịch sử khóa nhị phân cũ chưa có kế hoạch tiến, hoặc DDL từng phần chưa được xác minh. |
| Cửa sổ và phục hồi | Có cách đóng ghi từ mọi luồng, đo khóa trên bản sao tương đương, người phụ trách và quy trình phục hồi đã thử. | Không dừng ghi được, thiếu kế hoạch hoặc chưa thử phục hồi. |
| Mở ghi sau nâng cấp | Migration, metadata, Hibernate `validate` và smoke test login, đăng ký, session/CSRF và ownership đã đạt. | Có lỗi trước khi mở ghi hoặc chưa đối soát ghi mới nếu phát sinh lỗi sau mở. |

## Cấu hình khởi động và dọn dẹp

`application.yml` hiện tắt Flyway, nhưng `ddl-auto=update` cho phép Hibernate tự đổi schema khi khởi động và SQL init đang `always`. Khi chuyển sang Flyway, Hibernate có thể áp dụng thay đổi mà lịch sử Flyway không ghi nhận. Dùng cấu hình triển khai riêng chỉ sau khi kiểm tra host, port, UUID, schema, datadir, tài khoản và phiên bản cần có. Chạy Flyway riêng bằng phê duyệt tường minh, `baselineOnMigrate=false`, `cleanDisabled=true`. Cấu hình app được duyệt dùng các giá trị dưới đây. `validate` làm app dừng khi bảng hoặc cột entity cần bị thiếu hoặc không tương thích. Cần kiểm tra chỉ mục và Flyway history riêng vì `validate` không thay thế các cổng đó. Cấu hình mặc định và hành vi khởi động hiện tại vẫn giữ nguyên. [Spring Boot database initialization](https://docs.spring.io/spring-boot/3.3/how-to/data-initialization.html)

```yaml
spring:
  flyway:
    enabled: false
  jpa:
    hibernate:
      ddl-auto: validate
    defer-datasource-initialization: false
  sql:
    init:
      mode: never
```

Sau diễn tập, chốt các số đếm và trạng thái GO/NO-GO. Xác minh UUID, tiến trình và đường dẫn tuyệt đối của datadir tạm, rồi dừng đúng tiến trình đó. Dọn riêng thư mục và tài khoản của instance dùng một lần theo phê duyệt. Không dùng lệnh xóa database qua connection cũ, wildcard hoặc đường dẫn chưa resolve. Giữ backup và bản ghi cần thiết theo chính sách lưu giữ. Gỡ các tài khoản tạm và bản dump thử khi hết hạn. [Quy trình xử lý lỗi và khôi phục](CONTROLLED_UPGRADE.md)

## Kiểm tra trong phiên chuẩn bị

Đã kiểm tra `mysql.exe`, `mysqldump.exe` và `mysqld.exe` 8.0.46. Thử các cờ dump/import và tệp SQL có dấu cách trong tên giữa hai instance Windows mới, khác UUID và datadir, qua shared memory riêng. Tệp dump tổng hợp có SHA-256 giữ nguyên. Sáu số hàng và checksum, năm FK và hàng lịch sử giả đều khớp. Lỗi SQL tổng hợp làm client trả mã khác 0 và dừng trước câu sau. Các instance và dump thử được dọn sau kiểm tra. Phần kiểm tra xác nhận công cụ Windows, nội dung backup tổng hợp và hành vi import. Chưa chạy Workbench, chưa xác minh CA/mật khẩu của nguồn thật, chưa tạo backup thật và chưa chạy migration thật.
