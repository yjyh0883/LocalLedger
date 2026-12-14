# LocalLedger 版本与 API 速查（Pinned Versions）

以 `gradle/libs.versions.toml`、`shared/build.gradle.kts` 与 `androidApp/build.gradle.kts` 为准，编写代码时严格遵循下列已验证版本与 API，避免试错旧版本写法。

## 工具链与编译目标
- **AGP**: `8.10.1`
- **Kotlin**: `2.1.20`（`:shared` 已开启 `-Xexpect-actual-classes`）
- **KSP**: `2.1.20-2.0.1`
- **JVM Target**: `JavaVersion.VERSION_17` / `JvmTarget.JVM_17`
- **Android SDK**: `compileSdk = 36`、`targetSdk = 36`、`minSdk = 26`

## 核心库与注意事项

### 1. Room KMP (`2.7.1`) + SQLite Bundled (`2.5.1`)
- `AppDatabase` 必须保留 `@ConstructedBy(AppDatabaseConstructor::class)` 与：
  ```kotlin
  @Suppress("KotlinNoActualForExpect")
  expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
      override fun initialize(): AppDatabase
  }
  ```
- Schema 导出目录配置为 `shared/schemas`（`exportSchema = true`）。
- 升级数据库版本时注意增量编写 `Migration`，勿整文件读取历史 `1.json`。

### 2. Compose Multiplatform (`1.8.1`) + Material Icons (`1.7.3`)
- `:shared` 仅引入了 `compose.runtime`、`compose.foundation`、`compose.material3`、`compose.ui` 与 `compose-material-icons-core`（`1.7.3`）。
- **注意**：当前未引入 `material-icons-extended`，请勿直接引用扩展图标（如 `Icons.Filled.ReceiptLong` 等非 core 图标），优先使用 `core` 图标或自定义矢量/字符徽标。

### 3. Kotlinx 生态
- `kotlinx-coroutines-core` / `kotlinx-coroutines-test`: `1.10.1`
- `kotlinx-serialization-json`: `1.8.0`
- `kotlinx-datetime`: `0.6.2`（使用 `Clock.System.now()`、`TimeZone.currentSystemDefault()`、`Instant.toLocalDateTime(tz)`、`LocalDateTime.toInstant(tz)`）。

### 4. 跨端边界（`PlatformBridge`）
- 所有平台能力（语音听写、SAF 文件读写、生物识别、剪贴板、本地偏好开关）统一通过 `com.localledger.platform.PlatformBridge` 扩展。
- 新增接口方法时，必须同步更新同文件中的 `NoOpPlatformBridge` 以及 `androidApp` 侧的 `AndroidPlatformBridge`，保证 `jvmTest` 与 Android 双端编译通过。
