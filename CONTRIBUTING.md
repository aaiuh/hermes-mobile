# 参与开发

## 环境

- JDK 17（`javac --release 11` 编译，产物兼容 Android 8.0+）
- Android SDK：build-tools + 一个 platform（`android-34` 或更新）
- 不需要 Gradle / Maven

工具链两种给法：

```bash
# A. 一体化工具链目录（含 jdk/ 与 android-build/sdk/）
export HERMES_ANDROID_TOOLCHAIN=/path/to/toolchain

# B. 用已有环境（CI 走这条）
export JAVA_HOME=/path/to/jdk17
export ANDROID_SDK_ROOT=/path/to/android-sdk
```

签名口令（不入库）：

```bash
export HERMES_KS_PASS='你的口令'
# 或写进 android/.keystore.env：HERMES_KS_PASS=…（该文件已 gitignore）
```

## 构建

```bash
VERSION=0.1 bash android/build.sh
```

## 自测

离线协议自测会在本地起 HTTP / WebSocket 服务，不依赖真实网关：

```bash
mkdir -p build/host
javac -nowarn -d build/host $(find core/src host -name '*.java')
java -cp build/host ProtocolTest
```

真机/模拟器冒烟（需要一台真实网关，覆盖认证、会话、附件、定时任务、审批与流式）：

```bash
# 1) 起隔离网关（独立 HOME、独立端口，不碰生产）
python3 cache/scratch/gw_up.py start      # 脚本在 profile 的 cache/scratch 下
# 2) 编译并用真实接口逐项验证
javac -nowarn -d build/smoke $(find core/src host -name '*.java')
java -cp build/smoke SmokeTest <base> <user> <pass> [--turn]
```

`--turn` 会再跑一回合真实模型（慢、耗额度），验证流式与审批应答。

静态检查（应与 CI 一致，0 警告）：

```bash
javac -Xlint:all --release 11 -classpath "$ANDROID_SDK_ROOT/platforms/android-34/android.jar" \
  -d /tmp/lint $(find core/src android/src -name '*.java')
```

## 提交规范

- 一次提交一件事，提交信息用「版本: 内容」或一句话说明
- 改行为必须同步更新 README
- 涉及界面/网络的改动，先跑 `ProtocolTest`

## 版本号

`versionName` 为 `0.x`（0.1 → 0.2 → 0.3…）；`versionCode = 主版本 × 100 + 次版本`（0.1 → 1、0.2 → 2）。

## 许可证

提交即表示同意以 **MIT License** 发布，详见根目录 `LICENSE`。

## 发版（CI 构建）

正式包由 GitHub Actions 的 `Release` 工作流构建并发布：

```bash
# 1. 改 android/AndroidManifest.xml 的 versionName / versionCode
# 2. 更新 README（功能与版本号），提交并推送
# 3. 打 tag 推送，CI 自己构建 + 验签 + 上传 Release
git tag v1.2 && git push origin v1.2
```

工作流做的事：还原 Secrets 里的签名密钥 → 构建 → 校验包名/版本/minSdk → **校验证书指纹等于线上那把**（换签名必须同步改 `release.yml` 的 `EXPECTED_CERT_SHA256`）→ 上传 APK 到 `v1.2` Release（已存在则覆盖资产）。

需要的仓库 Secrets：

| Secret | 内容 |
|---|---|
| `ANDROID_KS_BASE64` | 签名库 `.jks` 的 base64（`base64 -w0 release.jks`） |
| `ANDROID_KS_PASS` | 签名库口令 |

`workflow_dispatch`（手动运行）只构建 + 校验、不发布，适合试跑。本机仍可用 `scripts/release.sh` 出包做对照，但**发布以 CI 产物为准**。

`scripts/verify-apk.sh` 会检查包名、版本号、minSdk 与签名，CI 与本机都跑它。
