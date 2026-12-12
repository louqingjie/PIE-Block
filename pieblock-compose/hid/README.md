# hid — USB-HID ISP 烧录协议、状态机与传输抽象（Kotlin/JVM）

把 Flutter 端的 `packages/pieblock_hid`（`lib/src/protocol.dart`、`flasher.dart`、
`transport.dart` 及其测试）移植到 `asia.pieblock.hid`。**Dart 实现是行为基准**：
帧/报告逐字节、烧录事件序列与错误文案逐字对齐，测试用脚本化假设备 +
`src/test/resources/golden/m2.json` 对拍。真实板卡与原生库构建不在本模块当前
里程碑的验收范围内。

## 目录

```
hid/
├── build.gradle.kts                     # 由根协调者维护（JNA + kotlin.test，勿改）
├── src/main/kotlin/asia/pieblock/hid/
│   ├── HidProtocol.kt                   # 协议常量、异常、帧/报告、HEX→写块、expectAck
│   ├── Hex.kt                           # HexImage、Intel HEX 解析与应用区布局校验
│   ├── HidTransport.kt                  # 传输接口
│   ├── JnaHidTransport.kt               # JNA 传输骨架（C ABI 六个导出符号）
│   └── HidFlasher.kt                    # 烧录状态机 + 后台任务（取消/90s 超时）
├── src/test/kotlin/asia/pieblock/hid/
│   ├── GoldenM2Test.kt                  # m2.json 对拍（packets/reports/blocks/flasher/HEX）
│   ├── HidProtocolTest.kt               # 协议层单元测试
│   ├── HidFlasherTest.kt                # 状态机/重试/探活/取消/超时
│   ├── JnaHidTransportTest.kt           # 库路径解析与平台映射（不加载真实库）
│   ├── TestJson.kt / TestSupport.kt     # 测试内 JSON、脚本化假设备
└── src/test/resources/golden/m2.json    # golden（见下节）
```

## 公共 API

### `HidProtocol`（object，`HidProtocol.kt`）

| 成员 | 说明 |
|---|---|
| `HID_VID = 0x34BF`、`HID_PID = 0x1001` | STC32G ROM USB-ISP 设备标识（Dart `hidVid/hidPid`） |
| `FLASH_BLOCK_SIZE = 128` | ISP 写块大小 |
| `CODE_BASE = 0xFE0000`、`VECTOR_BASE = 0xFF0000` | 用户区 / 向量区基址 |
| `HID_REPORT_GAP_MILLIS = 1L` | 帧内相邻 HID 报告间隔（Dart `hidReportGap`） |
| `HID_REPORT_PAYLOAD = 64` | 单份报告本体长度（另加 1 字节 report ID 槽） |
| `INFO_PAYLOAD` / `UNLOCK_PAYLOAD` / `ERASE_PAYLOAD` / `RESET_PAYLOAD` | 固定命令 payload |
| `buildPacket(payload: ByteArray): ByteArray` | `46 B9 6A` + 2 字节大端长度 + payload + 2 字节和校验 + `16` |
| `splitReports(packet: ByteArray): List<ByteArray>` | 拆报告：首字节 report ID 槽 `0x00`、64 字节步长、不足补零（整 64 字节时为 65 字节报告） |
| `buildWriteBlocks(image: HexImage): List<FlashBlock>` | HEX→ISP 写块：用户区首块 `0x32`、后续 `0x12`，向量区 `0x02`；同块空白补零、按地址升序 |
| `expectAck(transport, payload, label, command, commandOffset=0, timeoutMilliseconds=3000, reportGapMillis=1, sleeper=Thread.sleep)` | 发帧并校验 ACK（帧头 `46 B9 68`、命令字节、写块 `0x54` 状态） |

异常（与 Dart 对应）：`HidNoResponseException(label)`（可原样重发的设备静默，
`toString()` = `"<label>：设备无响应"`）、`HidStateException(text)`（等价 Dart
`StateError`，界面文案只取 `text`）、`HidFormatException(message)`（等价 Dart
`FormatException`，`toString()` 保留 `FormatException: ` 前缀）。

### `HexImage` / `HexValidationResult` / `IntelHexValidator`（`Hex.kt`）

- `HexImage(bytes: Map<Int, Int>)`：地址→字节值，带 `minAddress`/`maxAddress`。
  与 `toolchain` 模块的 `asia.pieblock.toolchain.HexImage`（`Map<Long, Int>`）等价，
  因为模块边界约定 hid 不依赖 toolchain，接线时由调用方做类型转换（见“后续接线”）。
- `IntelHexValidator.parse(path)` / `validateApplication(path)`：Intel HEX 解析
  （记录类型 0/1/2/3/4/5）与应用区布局校验，文案逐字对齐 Dart；`HidFlasher.start()`
  的“校验固件”阶段使用它，也可由调用方注入 toolchain 版校验器。

### `HidFlasher`（`HidFlasher.kt`）

```kotlin
class HidFlasher(
    transportFactory: () -> HidTransport = { desktopTransport() },
    hexValidator: (Path) -> HexValidationResult = { IntelHexValidator.validateApplication(it) },
    timeout: Duration = Duration.ofSeconds(90),       // 生产用默认 90s，测试可缩短
) {
    fun detectDeviceCount(): Int                      // 异常按 0（Dart detectDeviceCount）
    fun start(hexPath: Path, expectedSha256: String,
              onEvent: (FlashEvent) -> Unit = {}): FlashOperation
    companion object {
        const val DEFAULT_WRITE_ATTEMPTS = 3
        val DEFAULT_RETRY_BACKOFF = Duration.ofMillis(50)
        val DEFAULT_PROBE_TIMEOUT = Duration.ofMillis(800)
        val DEFAULT_REPORT_GAP = Duration.ofMillis(1)
        val DEFAULT_TIMEOUT = Duration.ofSeconds(90)

        fun desktopTransport(): HidTransport           // 加载 JNA 原生库
        fun flashWithTransport(                        // 核心状态机（同步，Dart 同名 API）
            image: HexImage, transport: HidTransport,
            onEvent: (FlashEvent) -> Unit = {},
            reportGap: Duration = DEFAULT_REPORT_GAP,
            writeAttempts: Int = DEFAULT_WRITE_ATTEMPTS,
            retryBackoff: Duration = DEFAULT_RETRY_BACKOFF,
            probeTimeout: Duration = DEFAULT_PROBE_TIMEOUT,
            sleeper: (Long) -> Unit = ::sleepMillis,
        ): FlashResult
    }
}
```

- `FlashStage`（`wireName` 与 Dart 枚举名一致）：`PREPARING`、`CONNECTING`、
  `ERASING`、`PROGRAMMING`、`RESETTING`、`DONE`、`CANCELED`。
- `FlashEvent(stage, message, current, total)`、`FlashResult(success, stage, message, canceled)`。
- `FlashOperation(result: CompletableFuture<FlashResult>, cancel(), awaitResult(timeout))`：
  `start()` 的后台任务句柄；取消返回 `CANCELED` + `已取消烧录`，90s 超时返回
  `CANCELED` + `烧录超过 90 秒，已自动取消`（自定义超时按毫秒显示）。

### `HidTransport` / `JnaHidTransport`

`HidTransport` 是同步接口（JVM 无 Dart 事件循环，与 TUI 的 Rust 移植同构）：

```kotlin
interface HidTransport {
    fun countDevices(): Int
    fun open(): Boolean
    fun write(report: ByteArray): Boolean
    fun read(timeoutMilliseconds: Int): ByteArray   // 超时/失败返回空数组
    fun cancel()
    fun close()
}
```

`JnaHidTransport.load(libraryPath: String? = null)` 通过 JNA 映射
`packages/pieblock_hid/src/pieblock_hid.h` 的六个 C 导出符号：
`pb_hid_count` / `pb_hid_open` / `pb_hid_write` / `pb_hid_read` / `pb_hid_cancel` /
`pb_hid_close`。库路径解析顺序：显式参数 → 环境变量 `PIEBLOCK_HID_DLL` →
平台默认名（Windows `pieblock_hid.dll`、Linux `libpieblock_hid.so`）；macOS 及
未知平台抛 `UnsupportedOperationException("USB-HID 烧录不支持当前平台（<os>）")`。
**不硬编码任何用户目录**，库文件不随本模块构建。

## 行为契约（与 Dart 逐项对齐）

成功路径的事件序列（`flashWithTransport`，golden `success`）：

```
connecting 正在连接主控板引导程序…
connecting 帧内报告间隔 1ms
erasing    正在擦除主控板程序区…
programming 正在写入固件 i/N（current=i, total=N）
resetting  写入完成，正在复位主控板…
done       烧录完成，主控板已运行新程序
result     success=true, stage=done, message=烧录完成
```

- 设备数不为 1：连接阶段直接失败（`未找到处于 ISP 模式的主控板` /
  `检测到多块主控板，请只连接一块`），**不调用 `open()`、不关闭句柄**（Dart 同）。
- `open()` 失败：`无法打开 USB-HID 设备`，在 `try/finally` 之前返回，也不关闭
  （外层 `start()` 的 `finally` 会关闭；与 Dart 行为一致，见“未覆盖/风险”）。
- 写块无响应：同址原样重发，最多 3 次（`写入 0xNNNN 无响应，正在重发（第 k/3 次）`），
  退避 50ms；按地址写块幂等。
- 写块阶段失败（含无响应、写报告失败）：先用只读 `info` 探活（800ms），再输出
  「仍在 ISP 模式 → 直接重试」或「已无响应 → 断电重新上电」两种指引；`info` 探活
  不改变设备状态。
- 连接/擦除阶段静默同样走探活指引，文案带阶段名（如
  `烧录中断：擦除程序区（erase）无响应，请断电重新上电后重试`）。
- 状态机进入 `try` 后所有路径（成功/失败/中断）都在 `finally` 关闭传输层；
  恢复文案不出现 `Bad state: ` 等运行时前缀（Dart `_errorText` 语义）。
- 帧内报告之间保留 1ms（golden 显式用 0ms 以得到确定性字节流，事件里会标出
  实际生效值；生产默认 1ms）。

## Golden 与测试

golden 由 **`pieblock-compose/tools/golden/bin/export_m2.dart`** 用 Dart 真实实现
导出（`hid` 与 `toolchain` 共用同一份 `m2.json` 内容）：

```bash
cd pieblock-compose/tools/golden
dart pub get
dart run bin/export_m2.dart        # 或 dart run bin/refresh_all.dart --check
```

覆盖（`src/test/resources/golden/m2.json`，带 `description`/`source` 头字段）：

| 节 | 数量 | hid 测试用途 |
|---|---|---|
| `hexParse` / `hexValidate` | 13 / 13 | 内置 `IntelHexValidator` 逐字对拍（正式 golden 归 toolchain） |
| `packets` | 3 | `buildPacket` + `splitReports` 逐字节（含 141 字节帧拆 65/65/64） |
| `blocks` | 3 | HEX→写块命令/地址/128 字节数据逐字节 |
| `flasher` | 9 | 假设备场景：`success`、`zero_devices`、`two_devices`、`retry_block`、`interrupted_dead`、`interrupted_alive`、`write_failure`、`bad_ack_command`、`short_frame`，对拍事件序列/结果/全部写报告字节流/关闭状态 |

> 注：上游冻结快照 `tui/parity/golden/m2/m2.json` 的 `flasher` 为空，
> `pieblock-compose/tools/golden/bin/export_m2.dart` 已重新导出 9 场景，并用每个
> 场景的 `inputScript` 字段记录**喂给假设备的原始响应脚本**（`null` 表示设备不回
> 包），测试据此回放；`responses` 只是运行后的剩余脚本，不用于回放。若读取的是没有
> `inputScript` 的旧快照，测试回退到 `GoldenM2Test.flasherInputScripts()` 里的镜像表
> （标 TODO）。golden 资源缺失时，测试会回退读上游仓库快照并打印 TODO（其 flasher
> 为空则跳过该节）。

运行：

```bash
cd pieblock-compose
./gradlew --no-daemon :hid:test --console=plain
```

当前结果：4 个测试类、37 个用例全部通过（GoldenM2Test 5、HidFlasherTest 16、
HidProtocolTest 11、JnaHidTransportTest 5）。测试不依赖 Dart/Flutter 运行时，
CI 无需 Flutter。

## 原生依赖（JNA 骨架）

- C ABI 头文件：`packages/pieblock_hid/src/pieblock_hid.h`；
  Windows 实现 `pieblock_hid.cpp`（hid.lib/setupapi.lib），Linux 实现
  `pieblock_hid_hidraw.cpp`（hidraw + poll/eventfd 取消）。
- 库由现有 CMake 工程构建：`windows/CMakeLists.txt`、`linux/CMakeLists.txt`
  分别产出 `pieblock_hid.dll` / `libpieblock_hid.so`（本任务不构建、不要求真机）。
- 加载方式：
  - 显式路径：`JnaHidTransport.load("/path/to/libpieblock_hid.so")`
    （测试/开发机推荐，不依赖当前目录）；
  - 环境变量：`PIEBLOCK_HID_DLL=/path/to/lib...`（与 Dart `NativeHidTransport` 同名）；
  - 平台默认名：Windows `pieblock_hid.dll`、Linux `libpieblock_hid.so`（交给
    系统加载器/`LD_LIBRARY_PATH`，仓库不写死用户目录）。
- 库缺失时 `JnaHidTransport.load` 抛 `UnsatisfiedLinkError`；
  `HidFlasher.detectDeviceCount()` 会吞掉并返回 0（Device 页“未找到主控板”）。
- 权限：Linux 需要 udev 规则（Flutter 端已有 `udev_rule_native.dart`，
  Kotlin 桌面壳后续接入）；Windows 首次烧录失败可尝试管理员权限。
- 相关排障文档：`docs/pitfall/HID烧录写块无响应.md`、
  `docs/guides/Flutter编译与烧录指南.md`。

## 后续接线（app / toolchain）

1. **烧录页/CLI**：`HidFlasher()` 默认走 JNA；`detectDeviceCount()` 用于设备区；
   点击烧录时 `start(pieproj 构建产物的 hex 路径, 该产物 LF 规范化 SHA-256, onEvent)`
   在后台线程跑，事件回调里把 `FlashEvent` 投递到 UI 线程（Compose 侧建议
   `withContext(Dispatchers.Main)` 或 `Channel`），进度用 `current/total`，
   “取消”调用 `FlashOperation.cancel()`。
2. **HEX 哈希**：与 `toolchain`/构建产物约定一致——Intel HEX 是纯文本，Windows
   CRLF / Linux LF 统一去 CR 后算 SHA-256（`HidFlasher.normalizedHexSha256` 与
   Dart `_normalizedHexSha` 一致）。
3. **HEX 校验**：当前用内置 `IntelHexValidator`（逐字对齐 Dart，golden 已对拍）。
   toolchain 模块就绪后可注入：
   ```kotlin
   HidFlasher(hexValidator = { path ->
       val result = asia.pieblock.toolchain.IntelHexValidator.validateApplication(path.toString())
       HexValidationResult(result.ok, result.message,
           result.image?.let { HexImage(it.bytes.mapKeys { entry -> entry.key.toInt() }) })
   })
   ```
   长期更干净的做法是由根协调者给 `hid/build.gradle.kts` 加
   `implementation(project(":toolchain"))` 并统一 `HexImage` 类型（跨模块签名变更
   需先在共享任务板登记）。
4. **Android**：Flutter 端另有 `lib/src/hid/android_hid_transport.dart`（MethodChannel
   接 `UsbHidBridge.kt`）；Kotlin/JVM 桌面模块不含 Android 传输，Android 壳后续单独接。
5. **原生库打包**：桌面发布时把平台库放进应用 bundle（Windows 与 exe 同目录、
   Linux 进 `lib/`），JNA 默认名即可命中；开发机用 `PIEBLOCK_HID_DLL` 指向已构建库。

## 未覆盖项与风险

1. **真实硬件/原生库**：本机没有 STC32G 主控板，也没有为本机构建原生库；JNA 层
   只验证了符号映射、路径解析与失败行为，`pb_hid_*` 真机读写未验证（与 Flutter 端
   的“真机烧录需硬件”同属外部阻塞）。
2. **“20 字节小端状态回传”**：Dart/Rust/Python 参考实现、`pieblock_hid` C ABI 与
   golden 中都没有该结构（HID 设备响应是 `46 B9 68` 帧；命令状态通过 ACK 字节读取：
   info `01`、unlock `05`、erase `03`、写块 `02 54`）。仓库里唯一出现「20 字节状态
   回传」字样的地方是 M3E 概念稿的**模拟**状态行
   （`m3e-demo/src/main/kotlin/asia/pieblock/demo/ui/WizardScreen.kt:1239`，与真实
   协议无关）；另外 20 字节小端载荷是步兵/工程 NRF 十路 IO 遥测（README.md 第 12 行），
   不在 HID 链路。本模块按参考实现实现 ACK 状态读取，未臆造 20 字节小端状态包；
   若后续确实需要设备状态包，需要先在 `docs/` 记录协议来源再扩展。
3. **取消/超时时序**：用阻塞假设备覆盖（`startCancel`、`startTimeout`），真实
   Windows overlapped I/O / Linux poll+eventfd 的中断时序未验证。
4. **Dart 行为保留项**：`open()` 失败时 Dart 在 `try/finally` 外直接返回、不关闭
   句柄；本模块照抄该行为（`start()` 外层会 close，旧的 Dart 测试也未覆盖这个路径）。
5. **线程 vs isolate**：Dart 用 isolate 隔离崩溃；JVM 用后台线程 +
   `CompletableFuture`，事件在后台线程回调，取消是“传输层打断 + 结果提前完成”，
   不保证后台线程立即退出（测试里用 `joinWorker()` 收尾）。
6. **未移植的 Dart 能力**：`HidFlasher.desktopTransport` 之外的 `_cancelNative`
   静态兜底路径（原用于没有活动传输层时 cancel），JVM 侧统一走活动传输层；
   `useIsolate` 参数在 JVM 无意义，已省略。
7. **Android MethodChannel 传输**未包含（见后续接线）；macOS 不支持（与 Dart 一致）。
8. **HEX 解析重复实现**：`IntelHexValidator` 与 toolchain 模块存在临时重复，
   golden 覆盖 hexParse/hexValidate/fixture 用例；接线后以注入方式替换，避免长期分叉。
9. **golden 输入脚本兼容**：当前 golden 已用 `inputScript` 记录原始脚本，测试优先
   使用；旧快照（无该字段）回退镜像表，属于兼容路径，可随团队清理旧快照后删除。
