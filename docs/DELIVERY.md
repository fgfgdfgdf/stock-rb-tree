# 交付流程规范

## 1. 交付物
每次交付包含：
1. **APK** — `app/build/outputs/apk/debug/app-debug.apk`(自用阶段用 debug 包；对外前改 release 签名)。
2. **变更说明** — 本次改动点、影响范围、已知限制(一两行即可)。
3. **验证记录** — 下方检查清单的逐项结果。

## 2. 交付前检查清单

### 2.1 构建与数据
- [ ] `:app:assembleDebug` 通过，无新增错误。
- [ ] release 构建：`:app:assembleRelease` 通过并安装启动验证；`optimization { enable = true }` 不要加 `packageScope` 限定（R8 会收窄 kotlin stdlib 可见性，启动即 `IllegalAccessError` 闪退）。
- [ ] 联网功能：`AndroidManifest.xml` 含 `INTERNET` 权限（缺失时在线更新报 “Permission denied (missing INTERNET permission?)”）。
- [ ] `assets/databases/` 内 `list.db` 每个 `db_file` 对应的文件都存在。
- [ ] 股票库未被代码写入(只读打开)。
- [ ] 个人库 schema 若变更，`onUpgrade` 提供迁移，不丢持仓。

### 2.2 功能走查(安装到设备后)
- [ ] 首次启动：列表为空，显示引导文案。
- [ ] 添加：搜索"海油/600938"可选，保存后总览与卡片数值正确(手算核对一次)。
- [ ] 添加不支持的股票：列表为空，无法保存。
- [ ] 编辑成本价/股数：息率与总览即时刷新。
- [ ] 删除：列表与总览即时刷新。
- [ ] 杀进程重启：持仓仍在。
- [ ] 非法输入(0、负数、非数字)：保存按钮禁用或不可保存。

### 2.3 界面
- [ ] 深色扁平：无阴影/渐变，层级靠色块区分，收益数字红色。
- [ ] 启动无白色闪烁(系统栏与窗口背景为深色)。
- [ ] 小屏/长列表：滚动正常，底部内容不被 FAB 遮挡。

## 3. 股票库更新流程
1. 替换 `app/src/main/assets/databases/` 下的 `list.db` 或 `<db_file>`。
2. 核对：`list.db` 中 `stock_list.db_file` 引用的文件都存在。
3. `:app:assembleDebug` 并安装覆盖，**不要卸载**(卸载会清空持仓)。
4. 启动后 App 自动用 assets 覆盖私有目录旧库；抽查一只股票的分红数据是否更新。
5. 仅更新股票数据时不改代码、不改 `versionName`。

## 4. 后续网络加载的接入约定
- 下载文件写入 `filesDir/databases/` 与本地库同名路径。
- 优先级：本地存在 → 用本地；本地缺失 → 尝试网络；网络也失败 → 提示不支持。
- 接入时同步更新 `docs/REQUIREMENTS.md` 与本节。

## 5. 回滚
- 保留上一版 APK；新版本异常时直接安装上一版覆盖(同签名可覆盖，持仓保留)。
- 涉及 `holdings.db` 升级的版本，回滚前先确认旧版本能打开新 schema，否则导出数据后再回滚。
