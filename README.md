# PDSwitch

面向 Xiaomi 15 的 Android 充电监控和公版 PPS 开关。使用 Kotlin、Jetpack Compose 和 Material 3，支持 Android 12 及以上系统。包名为 `com.rana.xiaomipdswitch`，可与原版 Xiaomi PD 控制台并存。

## Material 3 界面

跟随系统深浅模式和动态配色，支持自适应图标与单色主题图标。底部导航提供概览、充电详情和操作日志。未获得 Root 时，系统广播仍可提供电量、电池温度和电池电压。

| 概览 | 充电详情 |
| --- | --- |
| ![概览](docs/screenshots/md3-home.png) | ![详情](docs/screenshots/md3-details.png) |

## 使用

1. 安装 PDSwitch，在 KernelSU 的「超级用户」页搜索 PDSwitch 并授权。新包名需要单独授权。
2. 返回应用后自动读取数据。点击右上角可手动重新检测，失败原因见「操作日志」。
3. 首页显示 USB 输入功率、电压、电流、电量和电池温度。「充电详情」显示 PD 版本、UCSI 范围、合同上限和适配器信息。其中「电池」显示充放电方向、电池侧功率、健康度和循环次数等。
4. 开启公版 PPS 时会先显示确认框。确认后写入 1，关闭时写入 0。每次写入后立即读回验证。读回结果代表节点值，实际握手请查看充电详情和实时功率。

首页右上角显示适配器类型，「充电详情 → 协议与适配器」列出厂商 SVID 和适配器 ID。`0x2717` 表示小米厂商标识，其他可识别的厂商标识结合系统报告的 PPS 状态显示为「第三方 PPS」或「第三方适配器」。无法识别时首页保留「USB 已连接」。适配器 ID 用于区分同厂商设备，不能单独判定品牌。以上标识不能验证真伪或确认私有快充已启用。

小米直充时，USB 电流可能只有 0–3 mA。充电期间若电荷泵总电流（`/sys/class/xm_power/charger/chargerpump/ibus_total`，单位 mA）高于 USB 读数且在 10 mA 以上、10 A 以内，应用使用电荷泵电流和 USB 电压计算功率。两路不相加，电荷泵读数可能不包含其他支路。

没有有效电荷泵读数，且 USB 电流不超过 10 mA 或不可用时，应用尝试读取 USB 实时功率（`power_now`）。若仍无读数且 USB 在线、电压有效、电池正在充入，则按电池侧功率估算输入功率和电流。估算值未计入手机耗电和转换损耗，通常偏低。

**注意** 启用公版 PPS 可能影响小米澎湃秒充并增加发热。仅在了解设备和固件行为时使用。拔线或重启后请重新检查状态，应用不会自动重新写入。

## 实现

- `MainActivity.kt` 使用 Compose 渲染页面。前台读取完成后间隔 1 秒刷新，未获授权时隔 2 秒重试，离开前台停止轮询。
- `PowerViewModel.kt` 管理快照和最近 40 条日志，串行处理读写请求。
- `Charging.kt` 使用一次 `su -c` 批量读取 sysfs。无法读取的指标显示为「—」。按下列顺序选取首个读到 0 或 1 的节点，全部无效时禁用开关。不同机型提供的遥测字段可能不同。

| 平台 | 节点 |
| --- | --- |
| 高通 | `/sys/class/qcom-battery/pd_verifed` |
| 联发科 | `/sys/class/Charging_Adapter/pd_adapter/usbpd_verifed` |
| 玄戒 O1 | `/sys/class/subpmic-battery/pd_verifed` |

## 构建和测试

使用 JDK 17 或 21、Android SDK Platform 35 和随附的 Gradle Wrapper。首次构建需要下载依赖。

```bash
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew testDebugUnitTest assembleDebug assembleRelease
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.rana.xiaomipdswitch/.MainActivity
```

Debug 和 Release 均使用本机调试密钥签名，仅供本地测试。单元测试使用模拟节点输出，不会修改手机。

图标采用 Google [Material Symbols Rounded · battery_android_bolt](https://github.com/google/material-design-icons/blob/master/symbols/android/battery_android_bolt/materialsymbolsrounded/battery_android_bolt_fill1_24px.xml)，调整了填充色和主题着色，随 APK 附带 [Apache 2.0 许可证](app/src/main/assets/material_symbols_license.txt)。
