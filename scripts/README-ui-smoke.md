# Hermes Mobile UI 冒烟测试

`scripts/ui_smoke.py` 是纯 Python 标准库编写的黑盒 UI 自动化脚本。它只通过 `adb` 驱动已安装的 App，用 `uiautomator dump` 读取控件文本与 `bounds`，点击 bounds 中心；不依赖坐标写死、App 私有 API、网关 SDK 或第三方 Python 包。

## 覆盖步骤

1. 可选 `--apk` 安装，并确认包已安装。
2. 登录页填服务器/账号/密码；若已登录则直接进入主界面。
3. 主界面顶栏、底栏统计/缓存/上下文/推理强度、输入框与屏幕边界。
4. 侧栏：搜索、新建会话、机器人、会话分区。
5. 设置弹层：思考过程、Markdown、主题、字号、提示音、常用语、退出登录。
6. 主题深色 ↔ 浅色往返，验证 Activity recreate 后设置恢复。
7. 模型选择弹层：异步轮询模型目录，选择模型并恢复原模型。
8. 推理强度八档列表，选择并恢复原档位。

每一步输出 `PASS` / `FAIL`；环境问题输出 `WARN`。只有失败会使进程非零退出。模型目录不可用会记为环境警告；`storage_unavailable`、会话创建失败等网关问题不会把仍然可用的主界面误判为 UI 失败。

## 运行

默认假设设备已启动。服务器、账号、密码优先从环境变量读取：

```bash
export HERMES_UI_BASE_URL='http://10.0.0.5:9209'
export HERMES_UI_USER='test'
export HERMES_UI_PASSWORD='<test password>'
export ANDROID_SDK_ROOT=/path/to/android-sdk
export ANDROID_AVD_HOME=/path/to/avd

python3 scripts/ui_smoke.py \
  --adb "$ANDROID_SDK_ROOT/platform-tools/adb" \
  --apk dist/Hermes-0.1.apk
```

也支持 `--base-url`、`--user`、`--password`、`--serial`。密码不建议放在命令行（会进入 shell 历史/进程列表）。测试输入只接受可打印 ASCII；中文不能用 `adb input text` 可靠输入。

脚本默认临时设置 `wm size 1080x1920`、`wm density 420`，结束时恢复原 override；可用 `--no-display-override` 跳过。`--model <子串>` 可指定要测试的模型，之后仍尝试恢复原模型。

## 可选启动模拟器

```bash
python3 scripts/ui_smoke.py --avd smoke34 \
  --avd-home /path/to/scratch/avd \
  --android-sdk /path/to/android-sdk \
  --base-url "$HERMES_UI_BASE_URL" \
  --user "$HERMES_UI_USER"
```

没有在线设备时才启动 AVD；已有设备时复用。脚本使用无头参数，并只停止自己启动的模拟器。

`/dev/kvm` 不可访问时，脚本**不会自动修改系统权限**。它会让管理员临时执行：

```bash
sudo chgrp <当前用户组> /dev/kvm
# 测试结束后恢复原来的组，通常为：
sudo chgrp kvm /dev/kvm
```

本机 `/dev` 是 devtmpfs，ACL 可能显示存在但 `open()` 仍失败，因此使用组权限。若只是本地验证且接受很慢的启动，可显式传 `--software-emulator`，脚本会加 `-accel off`，不改任何系统权限。

## 证据与退出码

默认证据目录：

```text
workspace/tmp/ui-smoke-<YYYYMMDD-HHMMSS>/
  xml/                每步 uiautomator XML（密码脱敏）
  screenshots/        每步 screencap
  summary.json        步骤结果、警告、失败数
  emulator.log        仅当脚本启动模拟器时
```

可用 `--artifacts-dir <目录>` 改位置。失败时会额外保存 `<step>-FAIL.xml/.png`。退出码：`0` 全部步骤通过（允许环境警告），`1` 有失败，`130` 用户中断。

## 注意

- 不改 `android/src`、`core/src`、Manifest、版本号或 CHANGELOG。
- 不自动卸载、清 App 数据或覆盖安装降级包；`adb install -r` 失败会明确报错。
- 模型切换会调用网关的模型设置接口；脚本默认选一个非当前模型，再尝试恢复原模型。请优先使用隔离测试网关。
- `--keep-going` 可在失败后继续跑独立步骤，但最终仍非零退出。
