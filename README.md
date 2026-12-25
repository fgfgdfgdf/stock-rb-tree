# 红黑树

> 股息是红色，背景是深色；二叉树有开花结果之意。积攒股票拿红利、股息复投，终成茂盛的财富之树。

自用型 Android 离线应用：记录个人股票持仓，基于历史分红数据估算每年现金分红与成本息率。原则是精简、高效、无臃肿设计。

## 功能

- **持仓管理**：添加、编辑（成本价 / 股数）、删除持仓；数据保存在本地 SQLite，重启后保留。
- **股票支持校验**：添加时从内置股票库按代码或名称模糊匹配，不在库内的股票无法添加。
- **分红估算**：默认估算口径支持近 1 / 3 / 5 年切换（默认近 1 年，在设置中修改并持久化），列表、总览与详情同步更新。
- **收益计算**：预计年分红 = 每股年分红 × 股数；成本息率 = 预计年分红 ÷ 总投入。
- **分红详情**：点击持仓卡片右下角“详情”进入，查看紧凑估值摘要与按除息年份汇总的历史股息（每手口径，1 手 = 100 股），点击年份展开当年的分红记录（报告期、每手派息、除息日、状态）。
- **即将分红**：持仓股票存在未实施（已公告未除息）的分红方案时，首页卡片名称旁显示金色“即将分红”小标识，点击进入详情页查看方案进度与分红时间（除息日/派息日待公告）。
- **持仓总览**：预计年分红合计、本年已到手分红（按除息日统计本年已除息）、总投入、综合成本息率。
- **备份与恢复**：设置页可导出全部持仓为 JSON 备份文件（系统文件选择器选位置并记住，下次直接覆盖写入），也可选择备份文件导入（校验并预览，跳过不支持的股票与无效数据，确认后覆盖当前持仓）；无需存储权限。
- **设置**：独立设置页，可切换默认估算口径；可配置数据来源仓库并在线更新股票库；「关于」展示版本、官方仓库与数据仓库链接。
- **股票库在线更新**：设置页填写 GitHub 仓库地址（默认官方仓库 `fgfgdfgdf/db-gen-stock`，`db/` 下放 `list.db` 与 `type_*.db`，可替换为自己的仓库），点「立即更新」拉取并校验后原子替换本地股票库，失败保留旧库；主源 `raw.githubusercontent.com` 不可用时自动切 jsDelivr 镜像。
- **离线可用**：内置 1120 只 A 股、9 个行业分红库，不联网也能使用。

## 界面

固定深色主题，不跟随系统切换、不使用动态取色；扁平化设计，无阴影与渐变，仅通过色块层次与留白区分层级；收益类数字（年分红、息率）按 A 股习惯用红色强调。

| 用途 | 色值 |
| --- | --- |
| 页面背景 | `#0E1116` |
| 卡片 / 色块 | `#161A21` |
| 输入框 / 弹窗 | `#1D232D` |
| 主色 | `#5B8DEF` |
| 收益强调 | `#FF5C5C` |

## 分红估算口径

- 取除息日（`ex_date`）落在最近 N × 365 天内的分红记录；
- 近 N 年平均每股年分红 = `sum(cash_per_10) / 10 ÷ 实际覆盖年数（1 ~ N）`；
- 预计年分红 = 每股年分红 × 持股数；
- 成本息率 = 预计年分红 ÷（成本价 × 持股数）。

均为税前口径，不考虑送股 / 转增导致的股数变化与红利税。一年一次分红与中报 + 年报两次分红的股票均适用同一口径。

## 技术栈

- Kotlin 2.2 + Jetpack Compose（Material 3），单 Activity，无第三方框架
- 存储与股票库读取直接使用平台 `SQLiteOpenHelper` / `SQLiteDatabase`，状态管理使用 Compose 原生状态
- Android Gradle Plugin 9.5、Gradle 9.6、`compileSdk` 37、`minSdk` 24

## 项目结构

```
.
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/databases/         # 内置股票库：list.db（股票列表）+ type_*.db（按行业拆分的分红明细）
│       ├── java/com/carry/stock/
│       │   ├── MainActivity.kt       # 入口，挂载主题与首页
│       │   ├── data/                 # 持仓库与股票库读取
│       │   └── ui/                   # 页面、组件与主题 token
│       └── res/                      # 图标、字符串、主题资源
├── docs/                             # 需求、开发流程、交付规范
├── gradle/                           # 版本目录与 Gradle Wrapper
├── build.gradle.kts
├── settings.gradle.kts
└── gradle.properties
```

## 数据说明

| | 个人数据 | 股票数据 |
| --- | --- | --- |
| 文件 | `holdings.db`（应用私有目录） | `assets/databases/list.db` + `type_*.db`（按行业拆分，共 9 个） |
| 读写 | 读写，由应用自管 | 只读（`OPEN_READONLY`） |
| 来源 | 用户输入 | 随安装包内置，启动时拷贝到私有目录 `filesDir/databases/` |
| 表 | `holdings(id, code, name, cost_price, shares)` | `stock_list(code, name, type, db_file, updated_at)`、`dividend(code, report_date, plan_no, ex_date, ..., cash_per_10, ...)` |

- 持仓只保存股票代码，估值时实时查询股票库；
- 内置股票库覆盖消费、能源、金融、医疗、制造、材料、地产、科技、运输 9 个行业共 1120 只 A 股，按 `list.db` 中 `stock_list.db_file` 路由到对应的 `type_*.db`；
- 股票库缺失或持仓对应股票不受支持时不会崩溃，估值按 0 处理；
- 个人数据与股票数据物理隔离，替换股票库文件不影响已有持仓。

## 构建与运行

环境要求：Android Studio（支持 AGP 9.5）、JDK 25、Android SDK 37。

```bash
git clone git@github.com:fgfgdfgdf/stock-rb-tree.git
cd stock-rb-tree
```

用 Android Studio 打开项目，等待 Gradle 同步完成后直接运行；或使用命令行构建：

```bash
./gradlew :app:assembleDebug
```

生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

`local.properties` 中的 `sdk.dir` 需指向本机 Android SDK 路径。该文件与 `.idea/`、`build/` 等本地配置已加入 `.gitignore`，Android Studio 首次打开时会自动生成。

## 文档

- [需求文档](docs/REQUIREMENTS.md)
- [开发流程规范](docs/DEV_PROCESS.md)
- [交付流程规范](docs/DELIVERY.md)

## 免责声明

本项目为个人自用工具，内置分红数据仅作估算参考，不构成任何投资建议。

## License

[MIT](LICENSE)
