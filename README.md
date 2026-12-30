# Xiaomi PD 控制台

一个针对小米手机（高通平台）的小工具：通过 KernelSU 临时 root 读取充电相关 sysfs 节点，展示当前 PD 握手电压、输入电流、充电功率、电池状态，并允许切换 `/sys/class/qcom-battery/pd_verifed`（`0` / `1`）以启用或恢复公版 PPS。

> 面向设备：Xiaomi 15（`dada` / 24129PN74C），HyperOS `OS3.0.307.0.WOCCNXM`，内核 `6.6.118-android15-8-gc44b714366cc-abogki519650608-4k`
> 纯 Java + Android SDK，无任何第三方依赖，APK 约 35 KB。

## 截图

| 充电状态 | 公版 PPS 开关 |
|---|---|
| ![main](docs/screenshots/main-top.png) | ![pps](docs/screenshots/main-pps.png) |

## 功能

- **Root 状态**：通过 `su -c id` 检测；KernelSU **没有自动授权弹窗**，首次使用需在 KernelSU 管理器中手动打开本应用的「超级用户」开关（见下方步骤）。
- **充电信息**（全部通过一次 `su -c` 批量读取，避免普通 App 的 SELinux 限制）：
  - PD 握手电压（VBUS，`/sys/class/power_supply/usb/voltage_now`）
  - 输入电流 / 输入功率（`usb/current_now`）
  - PD 协议与档位（`ucsi-source-psy-.../usb_type`，如 `C [PD] PD_PPS`）
  - PD 修订版本（`/sys/class/usb_power_delivery/pd0/revision`）
  - 当前合同上限（`usb/voltage_max`、`usb/current_max`）
  - UCSI 档位范围、QCOM 实时类型（`real_type` / `usb_real_type`）
  - 电池电压、电池电流（充入/放出）、电池侧功率、电量、温度、状态
  - SOH、循环次数、`authentic`、`soc_decimal`
  - `power_max`、`quick_charge_type`、`tx_adapter`
- **公版 PPS 开关**：
  - 「设为 1 · 启用公版 PPS」：`echo 1 > <pd_verifed> && cat <pd_verifed>`，写入后立即读回验证
  - 「设为 0 · 恢复默认」：同上
  - 自动识别三种平台节点：
    - 高通：`/sys/class/qcom-battery/pd_verifed`
    - 联发科：`/sys/class/Charging_Adapter/pd_adapter/usbpd_verifed`
    - 玄戒 O1：`/sys/class/subpmic-battery/pd_verifed`
- **自动刷新**：页面在前台时每 1 秒刷新一次（未授权 root 时每 2 秒重试）；切后台自动停止。
- **操作日志**：记录 su 授权、写入与读回结果。

## 首次授权步骤（KernelSU）

1. 安装并打开本 App，页面会显示「未获得 Root」。
2. 打开 **KernelSU 管理器 → 超级用户**，搜索「PD 控制台」（包名 `com.kokoro.xiaomipd`）。
3. 点进应用详情页（默认是「App Profile」页），打开上方 **「超级用户」** 开关。
4. 回到本 App，点右上角 **「检测 su」**（或重新打开 App），状态变为「Root 已授权」并开始显示实时数据。

> 注意：KernelSU 采用“主动授权”，应用执行 `su` 时不会弹窗；未授权前执行 `su` 会直接得到 `Permission denied`，这是正常现象。
> 临时 root（LSPrivilege + `ksud late-load`）重启后失效，本 App 的 root 状态也随之失效，需要重新提权并授权（KernelSU 会记住 UID 授权，若 UID 未变通常无需再次手动开关）。

## 构建

需要 JDK 17+、Android SDK（platform `android-35`、build-tools `35.0.0`）。Gradle Wrapper 已包含在仓库中。

```bash
export ANDROID_HOME=$HOME/Library/Android/sdk   # 或你的 Android SDK 路径
./gradlew assembleDebug        # 产出 app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease      # 产出 app/build/outputs/apk/release/app-release.apk（debug 签名）
```

安装：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.kokoro.xiaomipd/.MainActivity
```

## 设计说明

- 普通 App（`untrusted_app`）在 HyperOS 上被 SELinux 禁止读取 `/sys/class/power_supply/*`、`/sys/class/qcom-battery/*` 等节点，因此 App 把全部读取拼成一条 `su -c` 命令批量执行：
  ```sh
  id; printf '\n@@<path>\n'; cat '<path>' 2>/dev/null; ...
  ```
  再按 `@@<path>` 标记解析成键值表。
- 写入同样走 `su -c "echo <0|1> > '<path>' && cat '<path>'"`，以读回值作为成功判据。
- 没有使用 AndroidX / Compose，界面全部代码构建（`LinearLayout` + `GradientDrawable`），因此无外部依赖、离线可构建。

## 文件结构

```
XiaomiPD/
├── app/
│   ├── build.gradle
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/kokoro/xiaomipd/MainActivity.java
│       └── res/values/strings.xml
├── docs/screenshots/
├── build.gradle
├── settings.gradle
├── gradle.properties
├── gradlew / gradlew.bat / gradle/wrapper/
└── README.md
```

## 免责声明

- 修改 `pd_verifed=1` 会让手机接受公版 PPS 高压通路，同时**小米 MiPPS 澎湃秒充失效**；公版 PPS 缺少小米私有协议的温控优化，充电发热/安全风险自行承担。
- 该值在拔电或重启后通常会自动复位；不同固件版本行为可能不同。
- 仅用于自有设备的调试与研究。
