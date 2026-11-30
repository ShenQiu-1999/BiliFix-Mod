# 相对上游的改动

- 上游仓库：[xiaojiuwo233/BiliFix](https://github.com/xiaojiuwo233/BiliFix)
- 基线版本：`0.13.0`（commit `ae057ed`）
- 本版版本号：`0.13.1`（versionCode `40`）
- 许可证：AGPL-3.0（与原项目一致）

---

## 1. 修复电竞赛事入口 404

**问题**：国际版分区接口（`mobi_app=android_i`）下发的「電競賽事」卡片地址是
`https://www.bilibili.com/h5/game/home?navhide=1`，该路由已被下线，打开是小电视 404 页。
国内版同位置（tid 65550）下发的是 `/h5/match/data/home`，仍正常。

上游的分区修复只重写了列表接口（`/x/v2/channel/region/list` → `/x/v2/region/index`），
不涉及卡片内的跳转地址，因此修不到这一处。

**做法**：新增 `feature/esports/EsportsHooks.java`，把 host 属于 `bilibili.com`、
path 恰为 `/h5/game/home`（或其后接 `/`）的地址改写为 `/h5/match/data/home`，query 原样保留。

| 层 | Hook 点 |
|---|---|
| Aghanim 容器 | `WebRequestKt#h`、`WebRequestKt#i` |
| WebView 直载 | `BiliWebView#loadUrl`（所有首参 String 的重载） |
| MWeb 页面 | `MWebActivity#H9(Uri)` |

三层同时命中不会重复改写（改后即不再匹配旧路径，幂等）。
开关复用已有的「修复分区页加载失败」——分区页打不开就点不到这张卡片，语义一致。

> 只改入口地址，不伪造数据。B 站若下线 `/h5/match/data/home`，此项随之失效。

---

## 2. 新增直播默认最高画质

**做法**：新增 `feature/live/LiveQualityHooks.java`，在直播取流入口 `r30.a` 上把 `qn` 抬到
`10000`（原画）。三个重载均已覆盖：

| 方法 | 签名 | qn 所在参数 |
|---|---|---|
| `w` | `(J I I I I I String…) -> Flow` | 第 3 个 |
| `y` | `(J Z I …) -> rx1.a` | 第 4 个 |
| `x` | `(J Z I …) -> void` | 第 4 个 |

边界条件：

- 每个房间只抬**首次**取流请求；进房后手动切换清晰度不会被改回
- 元数据请求（`no_play_url != 0`）不改，只改真正要流地址的那次
- 离开超过 30 分钟再进同一房间，按新会话重新抬

`10000` 为原画。4K（`20000`）、杜比（`30000`）需大会员与设备支持，不在范围内。

设置项「直播默认最高画质」位于 B 站「我的 → 设置 → BiliFix → 修复」，默认开启。

---

## 3. 直播弹幕兜底改写

**背景**：曾出现进入直播间只收到进场消息（`INTERACT_WORD`）、不再收到 `DANMU_MSG` 的情况，
聊天区与画面弹幕同时停止。socket 未断，断点在服务端或鉴权层。

**做法**：新增 `feature/live/LiveDanmakuHooks.java`，若 socket 认证包 JSON 中
`"mobi_app":"android_i"` 且同时含 `roomid` / `protover`，改写为 `"android"` 后重发。

> 这是兜底，不是已证实的根因。dex 中不存在 `android_i` 明文字面量，该值可能由运行时拼接，
> 因此改写可能命中，也可能完全不触发；不触发时不做任何事，不影响正常流程。

---

## 构建

```bash
# local.properties 需自行指定 SDK 路径
echo "sdk.dir=/path/to/android-sdk" > local.properties

# 签名配置（keystore.properties 与 *.jks 均已被 .gitignore 排除）
cat > keystore.properties <<EOF
storeFile=your.jks
storePassword=******
keyAlias=your_alias
keyPassword=******
EOF

./gradlew :app:assembleRelease
```

产物：`app/build/outputs/apk/release/BiliFix-White-release.apk`

> 本仓库发布的 APK 使用自签名证书，与原作者的签名不同，**安装前需卸载官方版 BiliFix**。

## 与上游同步

```bash
git remote add upstream https://github.com/xiaojiuwo233/BiliFix.git
git fetch upstream
git merge upstream/main
```

冲突高发处：`BiliFixModule.java`（Feature 注册）、`SettingsManager.java`（快照字段）、
`SettingsUiHooks.java`（设置项序号）。
