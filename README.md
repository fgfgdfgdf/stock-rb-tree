<h1 align="center">红黑树</h1>

<p align="center">
  <b>记录股票持仓，按历史分红估算每年现金分红与成本息率的 Android 离线应用</b>
</p>

<p align="center">
  <a href="https://kotlinlang.org"><img src="https://img.shields.io/badge/Kotlin-2.2-7F52FF?style=flat-square" alt="Kotlin 2.2" /></a>
  <a href="https://developer.android.com"><img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=flat-square" alt="Android 7.0+" /></a>
  <a href="https://developer.android.com/jetpack/compose"><img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square" alt="Jetpack Compose Material 3" /></a>
  <img src="https://img.shields.io/badge/dependencies-0-brightgreen?style=flat-square" alt="dependencies 0" />
  <img src="https://img.shields.io/badge/storage-SQLite-003B57?style=flat-square" alt="storage SQLite" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue?style=flat-square" alt="license MIT" /></a>
</p>

> 本项目为 [db-gen-stock](https://github.com/fgfgdfgdf/db-gen-stock) 仓库提供 Android 客户端，内置其生成的分红 SQLite 数据库，也可在应用内在线更新。

## 项目介绍

红黑树是一款自用型 Android 离线应用：记录个人股票持仓，基于历史分红数据估算每年现金分红与成本息率，帮助你算清楚"每年能拿到多少股息、成本息率是多少"。

名称取意：股息是红色，背景是深色；二叉树有开花结果之意——积攒红利、股息复投，终成茂盛的财富之树。

- **平台**：Android 7.0 及以上（minSdk 24）
- **技术**：Kotlin 2.2 + Jetpack Compose（Material 3），单 Activity，无第三方框架；数据存储直接使用平台 SQLite
- **权限**：仅 `INTERNET`（用于股票库在线更新，不采集、不上传任何数据）
- **原则**：精简、高效、无臃肿设计

## 运行截图

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/home.png" width="260" alt="首页" /><br /><sub>首页：总览 + 持仓卡片（含「即将分红」标识）</sub></td>
    <td align="center"><img src="docs/screenshots/detail.png" width="260" alt="详情页" /><br /><sub>详情页：顶部总览 + 即将分红 + 按年历史股息</sub></td>
    <td align="center"><img src="docs/screenshots/settings.png" width="260" alt="设置页" /><br /><sub>设置页：估算口径、导出导入、数据来源、关于</sub></td>
  </tr>
</table>

## 估算口径

- 取除息日（`ex_date`）落在最近 N × 365 天内的分红记录；
- 近 N 年平均每股年分红 = `sum(cash_per_10) / 10 ÷ 实际覆盖年数（1 ~ N）`；
- 预计年分红 = 每股年分红 × 持股数；
- 成本息率 = 预计年分红 ÷（成本价 × 持股数）。

```
近 N 年平均每股年分红 = Σ(每 10 股派息) / 10 ÷ 实际覆盖年数
预计年分红           = 每股年分红 × 持股数
成本息率             = 预计年分红 ÷（成本价 × 持股数）
```

均为税前口径，不考虑送股 / 转增导致的股数变化与红利税。一年一次分红与中报 + 年报两次分红的股票均适用同一口径；界面展示统一按"每手"折算（每手 = 100 股，每手金额 = 每 10 股派息 × 10）。

## 项目结构

```
.
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── assets/databases/        # 内置股票库：list.db（股票列表）+ type_*.db（9 个行业分红库）
│       │   ├── java/com/carry/stock/
│       │   │   ├── MainActivity.kt      # 入口，挂载主题与首页
│       │   │   ├── data/                # 持仓库、股票库读取、备份编解码、在线更新
│       │   │   └── ui/                  # 页面、组件与主题 token
│       │   └── res/                     # 图标、字符串、主题资源
│       └── test/                        # 备份编解码、仓库地址解析单元测试
├── docs/                                # 需求、开发流程、交付规范、screenshots/ 运行截图
├── gradle/                              # 版本目录与 Gradle Wrapper
├── build.gradle.kts
├── settings.gradle.kts
└── gradle.properties
```

## 数据说明

| | 个人数据 | 股票数据 |
| --- | --- | --- |
| 文件 | `holdings.db`（应用私有目录） | `assets/databases/list.db` + `type_*.db`（按行业拆分，共 9 个） |
| 读写 | 读写，由应用自管 | 只读（`OPEN_READONLY`） |
| 来源 | 用户输入 | 随安装包内置；也可在设置页从 GitHub 仓库在线更新 |
| 表 | `holdings(id, code, name, cost_price, shares)` | `stock_list(code, name, type, db_file, updated_at)`、`dividend(code, report_date, plan_no, ex_date, ..., cash_per_10, ...)` |

- 持仓只保存股票代码，估值时实时查询股票库；
- 内置股票库覆盖消费、能源、金融、医疗、制造、材料、地产、科技、运输 9 个行业共 1120 只 A 股，按 `list.db` 中 `stock_list.db_file` 路由到对应的 `type_*.db`；
- 股票库缺失或持仓对应股票不受支持时不会崩溃，估值按 0 处理；
- 个人数据与股票数据物理隔离，替换股票库文件不影响已有持仓；
- 启动时比较内置库与本地库的 `updated_at`：本地缺失或内置库更新（App 升级）时才拷贝内置库，网络更新过的股票库不会被覆盖。
- 在线更新时先只下载 `list.db`，比较其中的 `kv.data_version`（最新分红数据时间）：相同则“已是最新”不再下载行业库，有变化才拉取全部 `type_*.db` 并原子替换。

## 常见问题

### 数据不全怎么办？

应用内置的股票库只是打包时的数据快照，分红数据由 [db-gen-stock](https://github.com/fgfgdfgdf/db-gen-stock) 每日自动生成，可能比内置版本更新。

打开 **设置 → 数据来源下载地址 → 立即更新** 即可：应用会先只下载 `list.db` 检查是否有新数据，有更新时再拉取各行业库并替换本地数据；没有更新会提示「已是最新」，更新失败则保留原有股票库，不影响已有持仓。也可以手动把最新 db 文件放进 `app/src/main/assets/databases/` 后重新打包。

### 想要的股票不存在怎么办？

股票池由数据仓库的 [`config.toml`](https://github.com/fgfgdfgdf/db-gen-stock/blob/main/config.toml) 维护，当前内置 1120 只 A 股。如需新增，请向 `db-gen-stock` 仓库提交 Pull Request：在 `config.toml` 对应行业分类下添加一条记录：

```toml
[[stocks]]
code = "600000.SH"    # 证券代码，需带交易所后缀 .SH / .SZ / .BJ
name = "浦发银行"      # 证券简称
type = "type_finance" # 所属行业库，需使用已有分类
```

现有行业分类：`type_finance` 金融、`type_healthcare` 医药生物、`type_consumer` 消费、`type_energy` 能源与公用事业、`type_materials` 材料、`type_manufacturing` 制造、`type_tech` 科技与传媒、`type_transport` 交通运输、`type_realestate` 地产与建筑。

合并后等待数据仓库的下一次自动生成，再在应用内点击「立即更新」即可。如果不想等合并，也可以 fork `db-gen-stock`，按相同目录结构（`db/list.db` + `db/type_*.db`）维护自己的数据仓库，在 **设置 → 数据来源下载地址** 中改成自己的仓库地址后更新。

## 构建与运行

环境要求：Android Studio（支持 AGP 9.5）、JDK 25、Android SDK 37。

```bash
git clone git@github.com:fgfgdfgdf/stock-rb-tree.git
cd stock-rb-tree
```

用 Android Studio 打开项目，等待 Gradle 同步完成后直接运行；或使用命令行构建：

```bash
./gradlew :app:assembleDebug        # 构建 debug APK
./gradlew :app:testDebugUnitTest    # 运行单元测试
```

生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

`local.properties` 中的 `sdk.dir` 需指向本机 Android SDK 路径。该文件与 `.idea/`、`build/` 等本地配置已加入 `.gitignore`，Android Studio 首次打开时会自动生成。

## 免责声明

本项目为个人自用工具，内置分红数据仅作估算参考，不构成任何投资建议。

## License

[MIT](LICENSE)
