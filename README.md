# 九号背屏桥（Ninebot Rear Card）

免 Root 的独立 Android 数据提供方 App + 配套 [背屏卡片桥（rear-card-bridge）](https://github.com/finall1008/rear-card-bridge) 背屏卡片模块，用于将「九号出行」的车辆电量、预计续航、充电状态、停放位置与车模图同步到小米背屏。

## 原理说明

- 九号出行 6.x 的核心业务 HTTPS 接口采用了应用层自定义加密信封（`{"a":"..."}`），且多端登录存在互踢风险。
- 本项目无需 Root、无需破解接口、不踢主号：通过 Android 标准 `AppWidgetHost` 托管九号出行原生桌面小组件（`MiddleDeviceAppWidget` / `MiniDeviceAppWidget`），在本地进程内解析 `RemoteViews` 视图树，再通过 `rear-card-bridge` 的 `DATA_PROVIDER` 协议把结构化快照提供给背屏卡片。

## 目录结构

```text
ninebot-rear-card/
├── app/                      # 免 Root Android Data Provider App (dev.finall.ninebotrearcard)
├── module/                   # rear-card-bridge 背屏卡片模块源码 (dev.finall.ninebot.vehicle)
│   ├── module.json
│   ├── icon.png              # 512x512 卡片图标
│   ├── card/                 # QuickJS + Canvas (912x596, 右侧安全区绘制)
│   ├── background/           # 桥内定时刷新 & provider_updated 推送唤醒
│   └── webroot/              # 设置网页
├── tools/card-build/         # 模块构建工具（编译 card/**/*.js 的 async/await 并打包 ZIP）
├── scripts/build-module.sh   # 本地一键构建模块 ZIP
└── .github/workflows/release.yml
```

## 构建与签名

Debug 与 Release 均使用与 `rear-card-bridge` 相同的本地 `signing/release.jks`（`signing/` 已加入 `.gitignore`，不提交 Git）。

```sh
# 1. 构建并测试 Android Data Provider App
./gradlew :app:testDebugUnitTest :app:assembleRelease

# 2. 安装模块构建工具依赖并打包背屏卡片模块 ZIP
npm --prefix tools/card-build ci
bash scripts/build-module.sh
```

## CI 自动发版与商店上架

推送 `v*` tag（需与 `module/module.json` 的 `version` 一致，例如 `v0.1.2`）时，`.github/workflows/release.yml` 自动完成：
1. 校验 tag 与模块版本、跑通 `card-build` 测试与 Android 单元测试；
2. 还原签名 keystore 构建 `app-release.apk` 并用 `apksigner` 验签；
3. 生成模块 ZIP 与 Release APK，自动创建 GitHub Release；
4. 调用 `finall1008/rear-card-modules` 的 `scripts/publish-module.py` 自动更新背屏卡片商店目录。

所需 Repository Secrets：`RELEASE_JKS_BASE64`、`RELEASE_KEY_ALIAS`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_PASSWORD`、`MODULE_STORE_TOKEN`。

## 手机上使用步骤（免 Root）

1. 从 [Releases](https://github.com/finall1008/ninebot-rear-card/releases) 安装 `ninebot-rear-card-v*.apk`（应用名「九号背屏桥」）。
2. 打开「九号背屏桥」，点击 **中号卡片（推荐）** 或 **小号卡片**，在系统弹窗允许绑定九号小组件。
3. 确认主界面已解析出车辆名称、电量、续航与位置（若使用隐藏应用列表 HMA，需确保 `dev.finall.ninebotrearcard` 与 `dev.finall.rearcardbridge` 互不隐藏）。
4. 在「背屏卡片桥」的商店搜索安装「九号车辆状态」（或导入 Release 中的 `ninebot-rear-card-*.zip`），绑定背屏载体并到系统背屏设置应用，开启统一后台刷新。
