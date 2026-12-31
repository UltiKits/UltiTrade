# UltiTrade

[![UltiTools-API](https://img.shields.io/badge/UltiTools--API-7.15.0%2B-blue)](https://github.com/UltiKits/UltiTools-Reborn)

UltiTrade 是一个功能完整的 Minecraft 玩家间交易系统插件，基于 UltiTools-API 框架开发。支持物品、金币、经验交易，具有完善的安全机制和丰富的用户体验功能。

## ✨ 功能特性

### 核心交易功能
- 🔄 **安全物品交易** - 双方确认机制，防止欺诈
- 💰 **金币交易** - 集成 Vault 经济系统，支持税收
- ⭐ **经验交易** - 支持经验值交换，可配置税率
- ⏱️ **超时机制** - 可配置的交易请求超时时间

### 用户体验
- 🎯 **BossBar 倒计时** - 直观显示交易请求剩余时间
- 🖱️ **可点击按钮** - 聊天消息中的 [接受]/[拒绝] 按钮
- 👆 **Shift+右键交易** - 快捷发起交易请求
- 🔊 **音效反馈** - 交易成功/失败/物品放置等音效
- ✨ **粒子特效** - 交易完成时的视觉效果
- 📋 **物品详情预览** - 保留交易物品的原始提示

### 安全与管理

- 🚫 **玩家黑名单** - 屏蔽不想交易的玩家
- 🔐 **交易开关** - 玩家可自主开关交易功能
- ⚠️ **大额交易确认** - 达到或超过阈值自动弹出确认界面
- 📊 **交易日志** - 记录所有交易，支持自动清理
- 📈 **PlaceholderAPI** - 交易统计变量支持

## 📦 安装

1. 安装前置插件：
   - [UltiTools-API](https://github.com/UltiKits/UltiTools-Reborn) 7.15.0 或更高版本（必需）。本模块声明 `api-version: 71500`
   - [Vault](https://www.spigotmc.org/resources/vault.34315/) (金币交易)
   - [PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/) 2.12.3 或更高版本（可选）

2. 将 `UltiTrade.jar` 放入 `plugins/UltiTools/plugins/` 目录

3. 重启服务器（`/ul reload` 只重载配置，不会加载新的模块 JAR）

### Upgrading from 3.0.0 / 从 3.0.0 升级

1. Finish all trades and stop every server that shares the database.
   结束所有交易，停止共用数据库的全部服务器。
2. While they are stopped, make a [backup](#backing-up-and-restoring--备份与还原) of every server.
   趁停服，为每台服务器做好[备份](#backing-up-and-restoring--备份与还原)。
3. If you already use MySQL, run [docs/mysql-trade-log.sql](docs/mysql-trade-log.sql) once; running it again is
   harmless. Without it, a trade whose item summary for one player exceeds 65,535 bytes still completes but is missing
   from the trade log (up to 4.0.1, from the statistics too), or its summary is cut off if MySQL is not in strict mode.
   SQLite and JSON need nothing.
   已在使用 MySQL 的，执行一次 [docs/mysql-trade-log.sql](docs/mysql-trade-log.sql)，重复执行无害。不执行时，单个玩家的物品摘要
   超过 65,535 字节的交易仍会完成，但不会写入交易日志（4.0.1 及以前也不计入统计）；MySQL 未启用严格模式时，存下的是被截断的摘要。SQLite 和 JSON 无需处理。
4. Update UltiTools-API to 7.15.0 and UltiTrade on every server, then start them.
   在每台服务器上更新 UltiTools-API 到 7.15.0 和 UltiTrade，再启动。

To go back to 3.0.0, finish all trades and stop normally first. After a crash, start the newer version once more so it
can recover the items. 如需换回 3.0.0，请先结束所有交易并正常停服；发生过崩溃的，先再启动一次新版本，让它找回物品。

从 6.x 升级时，按[文案迁移对照表](docs/migration-6x-to-7x.md#moving-customized-messages)把自定义文案移到
`plugins/UltiTools/pluginConfig/UltiTrade/messages/<locale>.yml`。旧语言文件不会自动导入。

### Backing up and restoring / 备份与还原

Finish all trades and stop the server before you copy anything; if several servers share the database, stop all of them.
While a server runs, the newest data may not be in the files yet. Then copy all of this on each server:

- the UltiTools-API JAR in `plugins/`;
- the whole folder `plugins/UltiTools/`. It holds the module JARs, the settings, your custom messages and
  `UltiTrade/server-id`, the file by which a server recognises its own trades;
- the player and world data. Take them at the same time as the database: if one is older than the other, players can
  receive items twice or miss some.

Where the trade data is depends on the storage:

- **SQLite:** `plugins/UltiTools/sqliteDB/UltiTrade.db`. If `UltiTrade.db-wal` or `UltiTrade.db-shm` is still beside it
  after the stop, copy it together with the database.
- **JSON:** the folder `plugins/UltiTools/data/UltiTrade/`. Copy it whole.
- **MySQL:** the data is not in these folders. Also export the whole database, for example with `mysqldump`.

To restore, stop the server, or all servers that share the database, and use only files from the same backup:

1. **SQLite:** first move the current `UltiTrade.db`, `UltiTrade.db-wal` and `UltiTrade.db-shm` away. An old `-wal` file
   left there can bring newer changes back into the restored database.
   **MySQL:** work on the database that `mysql.database` in `plugins/UltiTools/config.yml` names.
   - Export its current data to another file. Go on only when the export has ended without an error and the file is
     complete; `mysqldump` normally ends it with a line that says `Dump completed`.
   - Then empty that database and import the backup into it. Tables that are not in the backup would otherwise stay.
     Data of other plugins in the same database goes back to the backup too.
   - If you import into a database with another name instead, set `mysql.database` to that name on every server after
     step 2. Otherwise the servers keep using the old one.
2. Replace these folders as a whole: `plugins/UltiTools/` and every world folder; the main world folder holds the player
   data. They must come from the same backup as the database. Do not copy the backup over an existing folder: newer files
   would stay in it.
3. Put the UltiTools-API JAR of the backup back into `plugins/` and move the newer one away.
4. With several servers, give each server its own copy back. Do not put the `server-id` of one server on another.
5. Start the servers only when all of this is done.

复制任何东西之前，先结束所有交易并停服；多台服务器共用数据库时，请全部停服。服务器运行时，最新的数据可能还没有写进文件。
然后在每台服务器上复制以下全部内容：

- `plugins/` 中的 UltiTools-API JAR；
- 整个 `plugins/UltiTools/` 文件夹，其中有各模块的 JAR、设置、自定义文案，以及服务器用来识别自己交易的 `UltiTrade/server-id`；
- 玩家和世界数据。必须与数据库同时备份：两者新旧不一时，玩家可能重复收到物品，也可能少了物品。

交易数据的位置取决于存储方式：

- **SQLite：** `plugins/UltiTools/sqliteDB/UltiTrade.db`。停服后旁边如果还有 `UltiTrade.db-wal` 或 `UltiTrade.db-shm`，要和数据库文件一起复制。
- **JSON：** `plugins/UltiTools/data/UltiTrade/` 文件夹，整个复制。
- **MySQL：** 数据不在这些文件夹里，请另外导出整个数据库，例如用 `mysqldump`。

还原时先停服（多台服务器共用数据库时，全部停服），并且只用同一份备份里的文件：

1. **SQLite：** 先移走现有的 `UltiTrade.db`、`UltiTrade.db-wal` 和 `UltiTrade.db-shm`。留下的旧 `-wal` 文件可能把较新的改动带回还原后的数据库。
   **MySQL：** 要还原的是 `plugins/UltiTools/config.yml` 中 `mysql.database` 写的那个数据库。
   - 先把其中的现有数据另外导出一份。确认导出没有报错、文件完整后再继续；`mysqldump` 导出的文件通常以写有 `Dump completed` 的一行结尾。
   - 然后清空这个数据库，再把备份导入进去，否则备份里没有的表会留下来。同一数据库中其他插件的数据也会一起回到备份时的状态。
   - 如果改为导入另一个名字的数据库，请在第 2 步之后把每台服务器的 `mysql.database` 都改成新名字，否则服务器仍会使用原来的数据库。
2. 整个替换这些文件夹：`plugins/UltiTools/`，以及所有世界文件夹，玩家数据在主世界文件夹里。它们必须与数据库来自同一份备份。
   不要把备份覆盖到现有文件夹上，否则较新的文件会留在里面。
3. 把备份里的 UltiTools-API JAR 放回 `plugins/`，并移走较新的 JAR。
4. 有多台服务器时，每台都放回自己的那一份，不要把一台服务器的 `server-id` 放到另一台上。
5. 全部完成后再启动服务器。

## 🎮 命令

| 命令 | 权限 | 描述 |
|------|------|------|
| `/trade <玩家>` | `ultitrade.use` | 向玩家发起交易请求 |
| `/trade accept` | `ultitrade.use` | 接受交易请求 |
| `/trade deny` | `ultitrade.use` | 拒绝交易请求 |
| `/trade cancel` | `ultitrade.use` | 取消当前交易 |
| `/trade toggle` | `ultitrade.use` | 开启/关闭交易功能 |
| `/trade block <玩家>` | `ultitrade.use` | 屏蔽指定玩家 |
| `/trade unblock <玩家>` | `ultitrade.use` | 取消屏蔽玩家 |
| `/trade pending list` | `ultitrade.use` 和 `ultitrade.admin` | 查看暂扣的交易物品 |
| `/trade pending redeliver <编号>` | `ultitrade.use` 和 `ultitrade.admin` | 把物品发给条目上的收件人 |
| `/trade pending return <编号>` | `ultitrade.use` 和 `ultitrade.admin` | 把结算中断留下的物品退给原主 |
| `/trade pending void <编号>` | `ultitrade.use` 和 `ultitrade.admin` | 作废条目，不发放物品 |

`/trade pending` 命令也可在控制台使用。The `/trade pending` commands also work in the console.

**命令别名:** `/t`

UltiTools-API leaves subcommands the player lacks permission to run out of tab completion. A player without `ultitrade.admin` who runs `/trade pending list` is told that the command requires `ultitrade.admin` and sees no held entries.
UltiTools-API 不会在命令补全中列出玩家无权执行的子命令。缺少 `ultitrade.admin` 的玩家执行 `/trade pending list` 时，会提示需要 `ultitrade.admin` 权限，不显示暂扣清单。

## ⚙️ 配置

配置文件位于 `plugins/UltiTools/pluginConfig/UltiTrade/config/trade.yml`：

`allow-cross-world: false` refuses trade requests between different worlds whatever `max-distance` is,
including `max-distance: 0`. Zero removes only the same-world distance limit; it does not enable
cross-world trading. With `allow-cross-world: true`, requests between worlds are allowed and no
cross-world distance comparison is made.

The same policy is checked again when a pending request is accepted, using both players' current
locations and the settings then in force. This includes `/trade accept`, its clickable chat button,
and reverse-request auto-accept. A refused acceptance tells the accepting player "Cross-world trading
is disabled!" or "Too far away to trade!", removes the pending request and its BossBar, and starts no
trade. Reload does not invalidate pending requests immediately: they are judged against the reloaded
policy when accepted, while their original request timeout remains unchanged. This is not continuous
world/distance enforcement after a trade has already started.

`allow-cross-world: false` 始终拒绝不同世界之间的交易请求，即使 `max-distance: 0` 也一样。
`0` 只取消同世界的距离限制，不会开启跨世界交易；只有 `allow-cross-world: true` 才允许跨世界请求，
此时不计算不同世界之间的距离。
接受待处理请求时，会按双方当时的位置和当前生效的配置再次检查同一策略，包括命令、聊天接受按钮和反向请求自动接受。
拒绝时会告知接受者原因，移除请求及其 BossBar，且不开始交易。重载不会立即清空待处理请求；接受时按重载后的策略判断，
原请求的超时时间不变。交易开始后不会持续检查世界或距离。

### Optional open-window time limit / 可选交易窗口时限

The large-trade review dialog has its own ten-minute deadline even when `window-timeout` is zero.
If neither button is pressed before it expires, the trade is cancelled and both players get their items back.
If the review dialog fails to open, you receive a message and return to the trade window without confirming.
For tipped arrows and lingering potions, the review dialog shows the base potion duration, which can exceed the actual effect duration.

Set `window-timeout: 120` to close an open trade after two minutes. The shipped value is `0`
(unlimited), and valid values are `0` through `600` seconds. This is separate from `request-timeout`:
the window clock starts when the trade opens, not when its request is sent. Changing an offer,
confirming, opening a large-trade confirmation page or answering a money/experience prompt does not
restart it. Both players receive the duration in chat when the windows open, then one warning in the
last ten seconds (with a limit of ten seconds or less, the opening notice and the warning arrive together). At expiry both see the configured cancellation message with the reason
"trade window time limit reached; nothing was transferred" under `language: en`.

Expiry uses the same return path as `/trade cancel`: each player gets their own items back, overflow
drops at the owner's feet, where nobody else can take it, and an unavailable player's items are
kept in the existing pending-return
system. Money and experience have not been taken, so neither changes. A confirmation after the
deadline cannot complete the trade while waiting for the next timer check. The check runs on the
server thread every 20 ticks; a lagging server acts on the next available check, not on an async
inventory thread. A trade whose settlement started before the deadline is allowed to finish.

After editing the setting, run `ul reload UltiTrade` from the console. Only newly opened trades use
the new duration; existing trades keep the duration announced at opening, including unlimited ones.
The legacy `trade-timeout` key is still ignored and warned about, never copied or automatically
removed: explicitly set `window-timeout` to opt in. `enable-bossbar` still controls request bars only.

设置 `window-timeout: 120` 可让已打开的交易在两分钟后取消，默认 `0` 不限时，有效范围为 0-600 秒。
它与请求超时分别计时；修改物品、金币、经验或确认都不会重置。双方开窗时获知总时长，最后十秒收到一次提醒（时限不超过十秒时，开窗通知与提醒同时到达），
到期经原取消流程各自退回物品、放不下则掉落在原主脚下（只有原主能拿走），离线物品沿用待返还机制，金币和经验不变。
重载只影响之后打开的新交易，旧交易保留原时限；旧键 `trade-timeout` 仍无效，必须明确设置新键来启用。

```yaml
# 基础设置
request-timeout: 30           # 交易请求超时时间（秒，5-600）
window-timeout: 0             # 交易窗口固定时限（秒，0-600；0为不限时；重载只影响新交易）
max-distance: 50              # 最大交易距离（格，0 无限制，最大 1000）
allow-cross-world: false      # 是否允许跨世界交易
server-name: ''               # /trade pending list 中显示的本服名称（留空用服务器文件夹名，最多 64 字符）

# 交易功能
enable-money-trade: true      # 启用金币交易
enable-exp-trade: true        # 启用经验交易
enable-shift-click: true      # 启用 Shift+右键发起交易

# 税收设置
trade-tax: 0.0                # 金币交易税率（0-1）
exp-tax-rate: 0.0             # 经验交易税率（0-1）

# 大额交易确认
confirm-threshold: 10000      # 确认阈值（金币或经验达到或超过此值需二次确认）

# 日志设置
enable-trade-log: true        # 启用交易日志（只影响交易记录；关闭后玩家统计照常累计）
log-retention-days: 30        # 日志保留天数（1-365）
cleanup-interval-hours: 24    # 清理间隔（小时，1-168）

# 效果设置
enable-sounds: true           # 启用音效
enable-particles: true        # 启用粒子效果
enable-bossbar: true          # 启用 BossBar 倒计时
enable-clickable-buttons: true # 启用聊天可点击按钮
```

## 📊 PlaceholderAPI 变量

| 变量 | 描述 |
|------|------|
| `%ultitrade_total_trades%` | 玩家总交易次数 |
| `%ultitrade_total_money%` | 玩家总交易金额 |
| `%ultitrade_total_exp%` | 玩家总交易经验 |
| `%ultitrade_trade_enabled%` | 交易是否开启 |
| `%ultitrade_is_trading%` | 是否正在交易中 |
| `%ultitrade_last_trade_time%` | 上次交易时间 |
| `%ultitrade_blocked_count%` | 黑名单玩家数量 |

次数、金额、经验和上次交易时间只计完成的交易，与 `enable-trade-log` 无关：关闭交易日志后照常累计。
The number of trades, the money, the experience and the last trade time count completed trades, whether or not
`enable-trade-log` is on.

## 🎨 GUI 界面

交易界面采用 54 格大箱子布局：

```
[你的物品区 4x4] | [分隔线] | [对方物品区 4x4]
[金币] [经验] [灰] [状态] | [状态] [灰] [经验] [金币]
[取消] [灰] [灰] [灰] [摘要] [灰] [灰] [灰] [确认]
```

时钟表示等待，签名书表示已确认。底栏的纸张只显示双方报价、税额和确认状态。右下角绿宝石用于确认，确认后变为撤回箭头。

### 物品详情预览

对方的报价区只读，保留物品原有的名称和提示，不附加耐久度或附魔说明。点击取回自己的物品时，物品先进光标；
右键可拆堆，Shift 取回只移动能放入背包的量。成交或取消仍先进背包，装不下的掉在收件人脚边，只有收件人能拿走；其他插件不允许掉落时，这部分会为收件人保留，下次进服领取。

金币和经验通过输入框提交，取消输入返回交易窗。报价实际变化后，双方的确认按钮置灰并倒数三秒。
大额交易会在同一页显示双方报价、税额和实收。物品按原格顺序排列，有材质包时显示图标，无材质包时显示可滚动的清单。悬停可查看物品类型、自定义名、附魔、耐久和容器内容。点击“返回交易”可回主窗查看原物品提示。报价变更后须重新核对；进行中的交易始终保留开单时的标题。
对话框打开后 10 分钟未作答会取消整笔交易并退还物品，即使 `window-timeout` 为 0 也一样。核对页打开失败时，系统会提示你并返回交易主窗，交易不会自动确认。
药箭和滞留药水在核对对话框中显示基础药水时长，可能长于实际效果，请返回交易窗查看原版提示。

## 📝 更新日志

### v5.1.0 (2027-01-01)

- 大额交易现在可在同一页核对双方报价和税额。核对页打开后 10 分钟未作答会取消交易并退还物品。详见 [CHANGELOG.md](CHANGELOG.md#510---2027-01-01)。
  Review both offers and taxes on one page for large trades. If you leave the review unanswered for 10 minutes,
  the trade is cancelled and the items are returned. See the [changelog](CHANGELOG.md#510---2027-01-01) for details.

### v5.0.0 (2026-12-31)

- 需要 UltiTools-API 7.15.0 或更高版本。金币和经验输入框新增可选面板。升级步骤见 [CHANGELOG.md](CHANGELOG.md#500---2026-12-31)。
  Requires UltiTools-API 7.15.0 or later. Money and XP forms now have optional panels.
  See the [changelog](CHANGELOG.md#500---2026-12-31) for upgrade steps.

### v4.1.1 (2026-12-26)

- 放不进背包、掉在收件人脚边的交易物品，现在只有收件人能拿走，漏斗、漏斗矿车和会捡东西的生物也拿不走。启动时数据库连续出错后，已取消交易的物品不会再发两份。
  从 4.1.0 升级时，停服后更换 JAR 即可；共用数据库的服务器要一起更新。Items of a trade that do not fit and lie at the
  recipient's feet can now be taken by the recipient only; hoppers, hopper minecarts and mobs leave them alone too. After
  repeated database failures at the start, the items of a cancelled trade are no longer given back twice. From 4.1.0, stop
  the server and replace the JAR; update servers that share a database together.

### v4.1.0 (2026-12-25)

- 退回或买到的物品放不进背包时，会掉在收件人脚边，其他玩家捡不走。新增 `/trade pending return <id>`，把结算中断留下的物品退给押入它们的玩家。从 4.0.x 升级时，
  停服后更换 JAR 即可；共用数据库的服务器要一起更新。Returned or bought items that do not fit in the inventory now
  lie at the recipient's feet, where no other player can pick them up. `/trade pending return <id>` gives the items of an interrupted
  settlement back to the player who offered them. From 4.0.x, stop the server and replace the JAR; update servers that
  share a database together.

### v4.0.3 (2026-12-25)

- 双方确认后有玩家死亡，且到结算时尚未重生的，交易会取消，金币、经验和物品都不会易手；过去交易照样完成，死亡玩家收到的经验在重生后就没了。
  从 4.0.0、4.0.1 或 4.0.2 升级时，停服后更换 JAR 即可；共用数据库的服务器要一起更新。A trade is now cancelled, and nothing
  changes hands, when a player dies after both confirmed and is still dead when it is settled. Before, it completed, and
  the experience the dead player received was gone after the respawn. From 4.0.0, 4.0.1 or 4.0.2, stop the server and
  replace the JAR; update servers that share a database together.

### v4.0.2 (2026-12-25)

- 交易结束时已死亡的玩家，重生后就会收到为其保存的物品，不必等到下次进服，背包放不下的部分继续保存；关闭 `enable-trade-log` 时，完成的交易照常计入统计。从 4.0.0 或 4.0.1 升级时，
  停服后更换 JAR 即可；共用数据库的服务器要一起更新。A player who is dead when a trade ends now receives the kept
  items after the respawn instead of at the next join; what does not fit in the inventory stays saved. Completed trades
  count in the statistics when `enable-trade-log` is off. From 4.0.0 or 4.0.1, stop the server and replace the JAR;
  update servers that share a database together.

### v4.0.1 (2026-12-25)

- 数据库无响应时，玩家进服时的读取、设置命令、交易请求和占位符不再卡住服务器；背包放不下又无法掉落的物品会为玩家保留。从 4.0.0 升级时，
  停服后更换 JAR 即可；共用数据库的服务器要一起更新。The reads at a join, settings commands, trade requests and
  placeholders no longer freeze the server while the database does not answer, and items that neither fit nor can be
  dropped are kept for the player. From 4.0.0, stop the server and replace the JAR; update servers that share a database
  together.

### v4.0.0 (2026-12-24)

- 框架版本要求和完整内容见 [CHANGELOG.md 的 4.0.0 一节](CHANGELOG.md#400---2026-12-24)。
  See the [4.0.0 changelog entry](CHANGELOG.md#400---2026-12-24) for the framework requirement and full release notes.

### v3.0.0 (2026-12-07)

- Added an opt-in fixed trade-window lifetime (`window-timeout`), with localized notices and safe stake return on expiry (#41).
- Added optional `server-name` for the claim label in `/trade pending list`; the resolved-meanwhile warning now asks for a duplicate check (#95). 新增可选 `server-name`，用于 `/trade pending list` 的服务器标签；“处理期间已被服主处理”的警告现在会提示检查重复物品（#95）。
- 适配 UltiTools-API 7.1.0（`api-version: 710`）

### v1.0.0 (2026-02-18)

- 初始版本
- 基础物品和金币交易功能
- 经验交易功能
- 玩家黑名单系统
- 交易开关功能
- BossBar 请求倒计时
- 可点击聊天按钮
- Shift+右键快捷交易
- 大额交易确认机制
- 交易日志系统
- PlaceholderAPI 集成
- 音效和粒子特效
- 物品详情悬浮预览
- 基于 UltiTools-API 框架

## 🔧 技术架构

- **框架**: UltiTools-API 7.15.0+
- **注解驱动**: `@Service`, `@Autowired`, `@CmdMapping`, `@Table`, `@Scheduled`
- **数据持久化**: Query DSL + DataOperator ORM
- **依赖注入**: UltiTools IoC 容器
- **配置验证**: `@Range`, `@NotEmpty` validation annotations

### UltiTools-API 6.2.0 起的新特性应用

本插件使用 UltiTools-API 6.2.0 起引入的模式（当前要求 7.15.0 或更高版本）：

#### 1. Query DSL (查询构建器)

```java
// 旧模式
List<PlayerTradeSettings> settings = settingsOperator.getAll(
    WhereCondition.builder().column("player_uuid").value(uuid).build()
);

// 新模式 - 流式 API
List<PlayerTradeSettings> settings = settingsOperator.query()
    .where("player_uuid").eq(uuid)
    .list();
```

#### 2. @Scheduled 任务系统

```java
// 自动注册的定时任务
@Scheduled(period = 200, async = false)
public void cleanupExpiredRequests() {
    // 每10秒执行一次，自动管理生命周期
}
```

#### 3. 配置验证

```java
@Range(min = 5, max = 600)
@ConfigEntry(path = "request-timeout")
private int requestTimeout = 30;

@NotEmpty
@ConfigEntry(path = "gui-title")
private String guiTitle = "&6与 {PLAYER} 交易";
```

#### 4. 基类迁移

- `AbstractCommendExecutor` → `BaseCommandExecutor`
- `AbstractDataEntity` → `BaseDataEntity<String>`

### 主要类说明

| 类 | 说明 |
|---|---|
| `TradeService` | 核心交易逻辑服务 |
| `TradeLogService` | 日志记录和玩家设置管理 |
| `TradeGUI` | 交易界面实现 |
| `TradeConfirmPage` | 大额交易确认页面 |
| `TradeListener` | 事件监听处理 |
| `TradeCommand` | 命令执行器 |
| `TradePlaceholderExpansion` | PlaceholderAPI 扩展 |

### 数据实体

| 实体 | 用途 |
|---|---|
| `TradeLogData` | 交易日志记录 |
| `PlayerTradeSettings` | 玩家交易设置和统计 |
| `SerializedItemStack` | 物品序列化 (JSON) |
| `TradeSession` | 活跃交易会话 |

## Trades cut short by a crash / 因崩溃中断的交易

Items offered in an open trade are saved as they change. After a crash, the next start turns them into pending returns:
players receive them when they join, and `/trade pending list` shows them. The server recognises its own trades by
`plugins/UltiTools/UltiTrade/server-id`, so keep that file and never copy it to another server. A crash at the very moment
items change hands can still duplicate them or bring back the previous offer. If the crash came while a trade was being
paid out, its items stay held in the list. The same happens when a trade is cancelled after both players confirmed and the
items cannot be saved before the stop. For such an entry the list names the player who offered the items and the player
who is to receive them, and the money and experience each side agreed to pay, before tax. Entries left by 4.0.0 do not
have the amounts.

First check the balances, the experience and the inventories of both players, on the server that the entry names. When
items were traded for items, a player who already has the other trader's items has been paid. Then decide for each entry:

- **Neither player has the items, and the payment went through:** `/trade pending redeliver <id>` gives the items to the
  recipient, who has paid for them.
- **Neither has them, and there was no payment or the trade was cancelled:** `/trade pending return <id>` gives the items
  back to the player who offered them.
- **The recipient already has them:** `/trade pending void <id>` removes the entry.
- **The player who offered them still has them and was not paid:** `/trade pending void <id>`.
- **The player who offered them still has them but was paid:** take the items from that player first, then use
  `/trade pending redeliver <id>`.

If both offered items, the trade left two entries. Decide the same way for both, unless one player already has theirs.
`return` refuses entries that no interrupted settlement left, and changes nothing then. One case it cannot recognise: an
entry that 4.0.3 or earlier released with `redeliver` and that was interrupted again on its way to the other trader looks
like one that 4.0.0 left. If you have used `redeliver` for an entry before, do not use `return` for it.

进行中的交易里放入的物品会随改动保存。崩溃后再次启动时，它们会变成待领取记录：玩家进服时收到，`/trade pending list` 也会列出。
服务器靠 `plugins/UltiTools/UltiTrade/server-id` 识别自己的交易，请保留该文件，不要复制到其他服务器。
恰好在物品转手时崩溃，仍可能多出一份物品，或退回的是上一次的报价。如果崩溃发生在付款结算过程中，物品会留在暂扣清单里；
双方确认后交易被取消、而物品在停服前没能保存的，也是如此。清单会为这类条目写明物品由谁押入、收件人是谁，以及双方约定支付的金币和经验（税前）。
4.0.0 留下的条目没有数额。

请先在条目所写的那台服务器上核对双方的余额、经验和背包。物品换物品时，一方已经收到对方的物品，就算对方已向其付款。然后逐条决定：

- **双方都没有这些物品，且已经付款：** `/trade pending redeliver <id>` 把物品发给已付款的收件人。
- **双方都没有这些物品，且没有付款或交易已取消：** `/trade pending return <id>` 把物品退给押入它们的玩家。
- **收件人已有这些物品：** `/trade pending void <id>` 删除该条目。
- **押入者还有这些物品，且没有收到付款：** `/trade pending void <id>`。
- **押入者还有这些物品，但已收到付款：** 先从押入者身上收走，再用 `/trade pending redeliver <id>`。

双方都押了物品时，这笔交易会留下两个条目。除非有一方已经拿到物品，否则两条要按同样的方式处理。
不是结算中断留下的条目，`return` 会拒绝执行，且不改动条目。有一种情况它认不出来：4.0.3 及更早版本用 `redeliver` 处理过、
但在发给对方的途中又中断的条目，看起来和 4.0.0 留下的一样。对某个条目用过 `redeliver` 的，不要再用 `return`。

## Cancelled-trade item returns / 取消交易后的物品返还

Cancelling returns each participant's own stake. An online owner receives items in inventory; overflow
drops at their actual feet, and only they can take it: other players, hoppers, hopper minecarts and mobs that pick up
items leave it alone, also after a restart. While the module is not loaded, hoppers and hopper minecarts can take these
items, and after a restart without it mobs can too. As usual, items on the ground disappear after five minutes. The items
of a player who dies during a trade without `keepInventory` are part of their death drops, which anybody can pick up. If another
plugin cancels an overflow drop, the items it refused are saved in
`trade_pending_returns` for that player; they receive them at a later join, once their inventory has room. The same
applies to the items a completed trade gives. Items for a player who is dead at that moment are saved too and arrive
after the respawn. After both players have confirmed, a death still ends the trade if the player has not respawned by
the time the money, experience and items change hands. If the server cannot resolve an owner, **first save the stake for that owner**
in `trade_pending_returns`, even when their offline location is unavailable. A successful save keeps
the items assigned to the original owner for their next join; a missing location alone never transfers ownership.

Only after that save fails does fallback apply: drop at the original owner's real last position if
available, where nobody else can take them; otherwise return the stake to the **original trade
initiator**. An online initiator receives
items through the same inventory/actual-feet overflow path and is told: "The other trader's staked items
could not be saved for them and their location is unavailable; the items have been returned to you."
An offline initiator has the items saved under their UUID for their next join. Every redirect writes an
operator WARNING naming the original owner, recipient and item types/counts. A redirected stake is no
longer claimable by the original owner; the initiator's own stake always remains theirs.

Saved items retain complete Bukkit item YAML and metadata. Initial storage uses an explicit ORM
transaction and readback of uncertain outcomes, and survives a normal stop/start before collection.
At the recipient's next join only what fits is delivered; the remainder stays saved for a later join,
**not** dropped. No world spawn is invented as fallback. If neither storage nor a valid fallback can
retain the items, an error names the owner, recipient and items for operator reconciliation. These
guarantees cover normal operation and normal restarts, not automatic exactly-once hard-crash recovery;
held CLAIMED entries still need operator review below.

取消交易后，各方取回自己的押物。在线物主先收进背包，余量掉在其真实脚下，只有物主能拿走：其他玩家、漏斗、漏斗矿车和会捡东西的生物都拿不走，
重启后也一样。模块未加载期间，漏斗和漏斗矿车可以拿走这些物品；不带本模块重启后，生物也可以。地上的物品照常在五分钟后消失。未开启 `keepInventory` 时，
交易中死亡的玩家押入的物品属于死亡掉落，谁都能捡。若其他插件取消了掉落，未能掉落的物品会存入 `trade_pending_returns`，
等背包有空位后，下次进服时领取；成交得到的物品同样如此。交付时玩家已死亡的，物品也会先保存，重生后发还。
双方确认后有玩家死亡，且到金币、经验和物品易手时尚未重生的，仍会取消交易。服务器无法解析物主时，
**先在 `trade_pending_returns` 中为原物主保存押物**，即使无法取得其离线位置也一样。保存成功后由原物主下次进服领取；
仅仅缺少位置绝不会改变物品归属。

只有保存失败后才降级：若原物主真实位置可用，沿用在该位置掉落的处理（只有原物主能拿走）；否则改交**最初发起交易的人**。
发起人在线时按背包优先、真实脚下掉落余量处理，并收到「无法为对方保存押物且无法取得其位置；其押入的物品已返还给你。」
发起人离线时按其 UUID 保存，供下次进服领取。每次重定向都记录 WARNING 日志，包含原物主、收件人、物品类型与数量。
已重定向的押物不会再由原物主领取；发起人自己的押物始终归本人。

待领取记录保留完整 Bukkit 物品 YAML 与元数据；初始保存使用显式 ORM 事务，不确定的结果先读回确认，正常停服再启动后仍可领取。
进服时只发背包装得下的部分，余量继续保存，腾出空间后重新进服领取，**不会掉在地上**。任何分支都不拿世界出生点冒充离线位置。
若保存及合法降级都无法保留物品，错误会写明原物主、收件人和物品，供服主核对。以上保证适用于正常操作与正常停启，
不承诺硬崩溃后自动恰好一次恢复；CLAIMED 暂扣条目仍按下文人工核对。

## ⚠️ Known limitations / 已知限制

See [the 6.x to 7.x upgrade guide](docs/migration-6x-to-7x.md) before upgrading.

- **Another plugin's Paper dialog can cover the amount form without closing it.** No close event is
  available to the module. The trade returns to its main window after 200 ticks if it is still active.
  **其他插件直接用 Paper 对话框盖住报价输入框时，没有关窗信号。** 若交易仍有效，200 tick 到期后回交易主窗。
- **Finish active trades before stopping the server or unloading the module.** If a return write
  did not commit and the database stays unreadable, the stake is lost even if its owner is back
  online. UltiTrade cannot distinguish this from a committed write and does not issue a second return.
  The same loss is possible when the database is down and the recipient is offline at shutdown.
  The ERROR log includes the source, original owner, recipient and all serialized items. Reconcile storage and actual deliveries before replacing
  items ([UltiTrade #104](https://github.com/UltiKits/UltiTrade/issues/104)).
  **请在停服或卸载前结束交易。** 若待退没写成且数据库始终不可读，即使原主已上线也不自动退还；停服时数据库不可用且收件人离线同样可能丢失。ERROR 包含来源、原主、收件人和完整物品，补发前需对账。
- **Failed pending-return rollback has an unverified slot risk.** The existing rollback removes
  matching items, not necessarily from the slots that received them. No fault-injection comparison
  has established whether it can undo the wrong slots. Normal collection is unchanged.
- **待退领取失败时，是否撤错背包格尚未证实。** 回撤按匹配物品移除，不保证移除刚放入的格位；未做故障对照，正常领取不变。
  升级前请阅读[迁移说明](docs/migration-6x-to-7x.md)。
- **数据库变慢时，设置命令的回复会晚到。** `/trade toggle`、`/trade block` 和 `/trade unblock` 在后台读写数据库，不再让服务器等待
  （UltiKits/UltiTrade#154）。数据库确认后才会回复玩家并生效，同一玩家的多次修改按下达顺序执行；一名玩家有 5 次修改未完成时，
  再次修改会提示稍后重试。停服时最多等待 5 秒，仍未得到确认的修改会在控制台写明玩家名，它可能没有保存。
  收到回复前不要切换到共用数据库的另一台服务器，那里可能仍使用修改前的设置。
- **交易设置尚未读取时，占位符为空。** 玩家进服后，设置在后台读取；读完之前，除 `%ultitrade_is_trading%` 外的占位符返回空文本，
  发起交易会提示稍后重试。读取失败后，占位符每 10 秒最多触发一次重试。对不在本服的玩家，首次查询同样返回空文本，之后显示的数值最多每 30 秒更新一次。
- **MySQL 无响应时，大量玩家同时进服可能用完数据库连接。** 每次进服都在后台读取，并占用一个连接，直到得到响应或超时。所有 UltiTools
  模块共用一个连接池，默认 8 个连接（`plugins/UltiTools/config.yml` 中的 `mysql.maximumPoolSize`）。连接用完后，其他读写会在约 3 秒后失败
  （`mysql.connectionTimeout`），直到有连接空出来。待退还列表读取失败后，UltiTrade 会自动重试。
- **The answer to a settings command is late while the database is slow.** `/trade toggle`, `/trade block` and
  `/trade unblock` read and write in the background and no longer make the server wait (UltiKits/UltiTrade#154). The
  player is answered, and the change takes effect, once the database has confirmed it. One player's changes run in the
  order they were given; with 5 of them unfinished, another one is answered with a request to try again. A stop waits
  up to 5 seconds. For a change not confirmed by then, the console names the player; it may not have been saved.
  Do not switch to another server that shares the database before the reply: it may still use the old settings.
- **Placeholders are empty until the trade settings have been read.** They are read in the background after a join. Until
  then every placeholder except `%ultitrade_is_trading%` returns empty text, and a trade request is answered with a
  request to try again. After a failed read, placeholders repeat it at most every 10 seconds. For a player who is not on
  this server, the first query also returns empty text, and the values shown are read again at most every 30 seconds.
- **Many joins while MySQL does not answer can use up its connections.** Each join reads in the background and holds a
  connection until the read is answered or times out. All UltiTools modules share one pool of 8 connections by default
  (`mysql.maximumPoolSize` in `plugins/UltiTools/config.yml`). Once they are all in use, other reads and writes fail
  after about 3 seconds (`mysql.connectionTimeout`) until a connection is free again. UltiTrade repeats a failed
  look-up of saved returns.
- **Completed-trade statistics can be skipped silently in a disabled-core fallback.** Normal completed-trade
  logging runs in the background and waits for the player's settings write. If the UltiTools core is no longer
  enabled, logging runs inline instead; if that is on the server thread while an earlier same-player write is
  still holding the lock beyond its allowance, that statistics increment is skipped without a warning.
  Do not initiate trades while disabling the core; finish active trades before stopping or unloading it.
- **Another plugin must not interrupt the server thread.** While its interrupt flag is set, a stop does not wait for
  unfinished settings changes, and the fallback above skips the statistics if the player's settings are being
  written. UltiTrade preserves that flag instead of clearing another plugin's signal. Remove or repair the plugin
  causing the interrupt and restart the server.
- **A complete storage outage with no real owner location and an offline initiator can interrupt cancellation.**
  Nothing is dropped at spawn; the error names the original owner, recipient and items. Cancellation
  is not a crash-recovery transaction: inspect that error and the actual inventories/pending rows
  before retrying or shutting down; do not assume the remaining stakes were already returned.
- **保存完全不可用、原物主位置未知且发起人也离线时，取消交易可能中断。** 不会改为在出生点掉落；
  错误会写明原物主、收件人和物品。取消过程不是崩溃恢复事务；重试或停服前请核对该错误、真实背包与待领取记录，
  不要假定其他押物都已返还。
- **A hard crash after the CLAIMED commit but before the player file is written leaves the return parked for review.**
  Saved returns in `trade_pending_returns` belong to the recipient described above (the original owner,
  or the initiator after redirection) and are delivered at that recipient's next join. The table records each hand-over's state:
  before handing over, a join marks the entry CLAIMED (only one server can), and once the player's data
  save returns the entry is removed (UltiKits/UltiTrade#55). An entry left CLAIMED by a crash (or a failed
  save) is never handed over again automatically, because whether its items reached the player cannot be
  known from the table. At start-up and on every reload the console warns with the number of such
  entries. Check the player's inventory and ender chest, then resolve each entry with
  `/trade pending list`, `/trade pending redeliver <id>` (handed over at the player's next join, or at once
  if they are online on that server) or `/trade pending void <id>` (removed, not handed over). For an entry that an
  interrupted settlement left, `/trade pending return <id>` gives the items back to the player who offered them. The
  commands require both `ultitrade.use` and `ultitrade.admin` for a player and work from the console.
  After a crash, inspect these parked entries before choosing redelivery or voiding; this is not
  automatic hard-crash exactly-once recovery. While an entry is held, the player is told
  at each join that a return of items is waiting for an administrator's check (with the count).
- **Held entries in an old item format are read on the server thread.** After a server version upgrade, the first
  startup, reload or `/trade pending` that reads such an entry can pause the server for several seconds. Returns
  handed over at a join are read in the background (UltiKits/UltiTrade#106).
- **Saved returns can arrive late after a database outage.** If the list of saved returns cannot be read at a join, the
  console names the player once and the module tries again after 5 seconds, then with a growing delay of up to
  80 seconds while the player is online. The player is not told, because it is not known whether anything is saved
  (UltiKits/UltiTrade#147).
- **All servers sharing one database must run the same UltiTrade version.** Stop them all, upgrade, then
  start them: a server still running a build from before UltiKits/UltiTrade#55 does not know the CLAIMED
  state. It clears the held entry's marker and saved hand-over items, leaving an empty row; an upgraded
  server deletes that row at the next join. This erases the recovery record rather than redelivering it.
- **Resolve only interrupted hand-overs, not ones still running.** Before using `/trade pending redeliver`,
  `/trade pending return` or `/trade pending void`, stop hand-overs for that player on every server sharing the database (for
  example, stop those servers, then start only the server used for recovery without letting the player
  join). Check the claiming server's saved player inventory and ender chest first. A redeliver during a
  live hand-over can leave the player with the items and queue them again; the warning that an operator
  resolved the entry meanwhile means you must re-check for a possible duplicate before another join.
  The resolved-meanwhile console warning itself says to check the player for a duplicate before their next
  join. New claims show `<server-name>@<bind IP>:<port>` when `server-name` is set in `config/trade.yml`
  (trimmed, at most 64 characters), otherwise `<server folder>@<bind IP>:<port>` (for example
  `survival@*:25565`); when no name is set and the folder cannot be resolved they show only the address.
  This is a diagnostic label, not a globally unique ID: when several servers share one database and run
  from folders with the same name (containers often all use `/data`), give each a distinct `server-name`.
  Existing claims keep the label recorded when they were created (UltiKits/UltiTrade#95).
- **JSON storage has a crash window.** Pending-return changes reach disk at the framework's next flush
  (`datasource.flushRate` seconds, and at shutdown). A crash before that flush can lose a saved return or
  hand the items over twice, even if the player data was saved. SQLite and MySQL write the row at once.
- **On SQLite, a power loss or operating-system crash can undo the last writes.** UltiTools-API 7.15.0 opens SQLite
  with `sqlite.synchronous: NORMAL` by default: a crash of the server process loses nothing, but if the whole machine
  goes down, the last few changes can be rolled back although the player data was already saved. A saved return can
  then be lost, or its items handed over twice. To sync every change to disk as before, set
  `sqlite.synchronous: FULL` in `plugins/UltiTools/config.yml` and restart the server.
- **On MySQL, a write that times out may still be stored.** UltiTools-API 7.15.0 stops waiting after 30 seconds without
  data (`mysql.socketTimeout` in `plugins/UltiTools/config.yml`), but MySQL can finish the write afterwards. If
  `/trade pending redeliver` or `/trade pending void` reports an unknown result, check `/trade pending list` before
  trying again or replacing items by hand.
- **The start, a reload and the `/trade pending` commands still wait while MySQL does not answer.** They read or change
  the held entries on the server thread, by default for up to 30 seconds for each query (`mysql.socketTimeout`).
- **Losing the database while the server stops can return a stake twice.** When a server stops with a trade open, the
  players get their items back and the saved copies are removed from the database. If the database cannot be reached,
  the module keeps trying for up to 30 seconds. If the database is still away then, the console prints
  `Stake cleanup incomplete at shutdown.` with the IDs of the `trade_pending_returns` rows that are left. Check that the players have the items; what did not
  fit in a full inventory lies on the ground where the player stood, and only that player can take
  it. Then delete those rows before you start the server
  again, or the players receive the items a second time (UltiKits/UltiTrade#140).
- **A crash while the database refuses changes can hand items over twice.** If the console reports
  `Clean-up of trade stakes failed` with the IDs of `trade_pending_returns` rows, the players already have those items, but
  the saved copies cannot be deleted, and this lasts as long as the database refuses it. If the server process dies
  before `Clean-up of trade stakes succeeded` appears, the players receive these items a second time. Repair the
  database first. If the process has died, check the named rows and delete those whose items the players have before you
  start the server again. Look on the ground where the players stood too: with a full inventory the items land there.
- **Another plugin's error can interrupt a hand-over.** If another plugin fails while items are put into an inventory or
  dropped, the console prints an ERROR, `Stake inventory movement not verified` or `Stake drop not verified`, with the
  recipient and the complete items. The module does not try these again: check what the player has, and give them what is
  missing. Look on the ground at the player's feet too: with a full inventory the items land there.
- **On MySQL, a return whose save has an unknown result has to be checked after a restart.** If the connection breaks while a return is
  saved and MySQL then does not show it, the console prints a WARN with `Pending return write failed`, and the items stay
  held until the server stops, which prints an ERROR with `return outcome unknown` and the items. Do not replace them
  before the restart. After it, let the player join once with free inventory space, and then look at
  `/trade pending list`. If it has a held entry for these items, follow the steps in
  [Trades cut short by a crash](#trades-cut-short-by-a-crash--因崩溃中断的交易). If it has no entry for them and the player
  did not receive them, for example because a part had already been handed over before the stop, give the player the
  items that the `return outcome unknown` line lists.
- **Do not kill a server that stops slowly because the database does not answer.** The module waits up to 30 seconds
  for the return of an offline player that is being saved, and then up to 30 seconds for the clean-up above; a database
  that only times out can add to that: a completed trade that is not yet in the trade log and the statistics waits for up
  to three failed tries. Set the stop timeout of your panel, container or service to at least two minutes.
  If the server is killed earlier, the saved copies are still in the database: an offline player receives the items
  once at the next join, but a player who already got them back can receive them a second time
  (UltiKits/UltiTrade#143).
- **A database lock can still pause the server for a moment when a saved return is handed over.** Before the hand-over
  the module checks in the background whether the database takes writes. A lock that starts between that check and the
  hand-over, at most about a second later, is not seen: SQLite then holds the server thread for up to 3 seconds. The
  module stops at that write, and the player gets the other items at the next join. If the lock starts between the
  claim and its confirmation, the return stays held for `/trade pending`. On MySQL the check notices a server that
  does not answer and a lock on the whole table, but not a lock on a single row. A MySQL server that stops answering
  between the check and the hand-over holds the server thread until the read or write times out, by default after up
  to 30 seconds (`mysql.socketTimeout`). While a check has no answer yet, the
  player is not told to wait. Do not let backup or database tools hold a write lock while players are online
  (UltiKits/UltiTrade#145).
- **An empty-row cleanup failure is not a held return.** Its warning says the row lists no items and
  removal will be retried at a later join; it does not appear in `/trade pending list`. A confirmation
  failure still leaves a held return for the administrator to check (UltiKits/UltiTrade#62).
- **A very long server folder name breaks pending-return claims on MySQL.** The claim marker stored in
  `trade_pending_returns.delivery_token` (`VARCHAR(255)`) includes the server folder name, so a folder name longer
  than about 140 characters makes every claim on that server fail on MySQL. Keep server folder names short
  (UltiKits/UltiTrade#95).
- **A trade payment that committed and then failed counts as not made.** If the economy plugin's
  withdrawal or deposit throws an error after its storage had already applied it (the connection was lost
  before the answer arrived), the trade treats it as not moved: money can then be created (a deposit:
  the payer is refunded and the payee keeps the payment) or destroyed (a withdrawal: never refunded).
  The console logs a SEVERE line beginning `Outcome unknown:` that names the player and the exact amount;
  check that player's balance for that amount and correct it by hand (UltiKits/UltiTrade#60). Reading the
  balance again cannot settle it, because other plugins or servers may change it too. This is an
  accepted limitation (maintainer 2026-10-08), unit-pinned by `TradeMoneySettlementTest`.
- **Edit `trade_player_settings` by hand only with all sharing servers stopped and with the values the module writes.** Every settings change is written
  only if the stored row still holds what was read (UltiKits/UltiTrade#54). On SQLite a hand-written value in another
  form — `trade_enabled = 'false'` instead of `0`, `total_money_traded = '1.50'` instead of `1.5` — never compares
  equal, so every later change for that player answers "Your trade settings are being saved right now; please try again in a moment." and their
  trade statistics are not counted, until the cell is rewritten as `0`/`1` or a plain number. MySQL compares numbers
  numerically and is not affected.
- **On Paper a failed player-data save is not reported to the module.** Paper's `Player#saveData()` logs
  its own `Failed to save player data for <name>` and returns normally, so the module cannot tell a stake
  hand-over's player save failed (UltiKits/UltiTrade#60). A normal return is not proof that the player
  file reached disk. Check disk health and the server log first, then reconcile the player's actual
  items and any held entries before redelivering; an unreported failure may leave no held entry.
- **Above about 411,616 experience points (about level 320), Paper's own experience arithmetic drifts.** After a
  trade the sender's remaining experience is rebuilt with `Player#giveExp`, which on Paper can store a few to about
  100 points more or less than given at those totals; the server's `/xp` command behaves the same way. The
  module reads a player's total exactly (UltiKits/UltiTrade#65).
- **若在 CLAIMED 提交后、玩家文件写入前硬崩溃，这次发还会暂扣，交由服主核对。** `trade_pending_returns` 中的记录归上文指定的收件人
  （原物主，或重定向后的发起人），在该收件人下次进服时发还。该表记录每次发还的状态：发还前进服会将条目标记为「已占用」（只有一台服务器能成功），
  玩家数据保存方法返回后再删除条目（返回并非落盘证明，见下文；UltiKits/UltiTrade#55）。因崩溃（或保存失败）而停留在「已占用」状态的条目不会再自动发还，因为仅凭该表无法判断物品是否已送达。
  服务器启动及每次重载时，控制台会提示此类条目的数量。请先检查玩家背包与末影箱，再用 `/trade pending list`、`/trade pending redeliver <id>`
  （在玩家下次进服时发还，若其正在该服在线则立即发还）或 `/trade pending void <id>`（删除，不发还）逐条处理；结算中断留下的条目，还可用 `/trade pending return <id>` 退给押入物品的玩家。玩家执行这些命令需要 `ultitrade.use` 和 `ultitrade.admin`，也可在控制台使用。
  硬崩溃后应先检查这些暂扣条目，再决定重发或作废；这不是硬崩溃后的自动恰好一次恢复。
  条目被暂扣期间，玩家每次进服都会收到一条提示：有待返还物品正在等待管理员核对（含笔数）。
- **MySQL 无响应时，启动、重载和 `/trade pending` 命令仍会让服务器等待。** 它们在主线程读取或修改暂扣清单，每次查询默认最多等
  30 秒（`mysql.socketTimeout`）。
- **旧格式的暂扣条目仍在服务器主线程读取。** 升级服务端版本后，首次启动、重载或执行 `/trade pending` 读到这类条目时，服务器可能停顿数秒。
  玩家进服时发还的物品在后台读取（UltiKits/UltiTrade#106）。
- **数据库故障后，待退还物品可能晚一些到。** 玩家进服时若读不到待退还列表，控制台会写明一次该玩家的名字；玩家在线期间，本模块在 5 秒后重试，
  之后间隔逐渐延长，最长 80 秒。此时无法确定是否有物品待退还，因此不会提示玩家（UltiKits/UltiTrade#147）。
- **共享同一数据库的所有服务器必须运行同一版本的 UltiTrade。** 请全部停服、升级后再启动：仍运行 UltiKits/UltiTrade#55 之前版本的服务器不认识「已占用」状态，
  会清除暂扣条目的标记与已交付物品记录，只留下空行；升级后的服务器会在玩家下次进服时删除该行。这会抹去恢复记录，而不是重新发还。
- **只处理已中断的发还，不要处理仍在进行的发还。** 使用 `/trade pending redeliver`、`/trade pending return` 或 `/trade pending void` 前，先在所有共享数据库的服务器上停止该玩家的发还
  （例如全部停服，再只启动恢复所用的服务器，期间不让玩家进服），核对占用服务器上保存的玩家背包与末影箱。在发还进行中重新发还，可能让玩家已收到物品又排队再领一次；
  日志提示服主在发还过程中处理了条目时，应在玩家再次进服前复核是否可能重复。`config/trade.yml` 设置了 `server-name` 时，新占用记录显示 `<server-name>@<绑定IP>:<端口>`，否则显示 `<服务器目录名>@<绑定IP>:<端口>`（如 `survival@*:25565`），
  无法解析目录时仅显示地址。这只是诊断标签，不保证全局唯一；请使用不同的服务器目录名，或维护同名后端的外部对照。已有记录保留创建时的标签。
- **JSON 存储存在崩溃窗口。** 待返还记录在框架下次写盘时才落盘（间隔 `datasource.flushRate` 秒，及正常关服时）。此前崩溃可能丢失待返还记录，
  或在玩家数据已保存后再次发还同样的物品；SQLite 与 MySQL 会立即写入行。
- **使用 SQLite 时，断电或操作系统崩溃可能撤销最后几次写入。** UltiTools-API 7.15.0 默认以 `sqlite.synchronous: NORMAL` 打开 SQLite：
  仅服务端进程崩溃不会丢数据；但若整台机器宕机，即使玩家数据已经保存，最后几次改动仍可能被回滚，待返还记录可能丢失，或同样的物品被再次发还。
  如需像以前一样每次改动都同步到磁盘，请在 `plugins/UltiTools/config.yml` 中设置 `sqlite.synchronous: FULL` 并重启服务器。
- **使用 MySQL 时，超时的写入仍可能已保存。** UltiTools-API 7.15.0 连续 30 秒未读到数据就停止等待（`plugins/UltiTools/config.yml` 中的 `mysql.socketTimeout`），
  但 MySQL 之后仍可能完成这次写入。若 `/trade pending redeliver` 或 `/trade pending void` 提示结果未知，请先用 `/trade pending list` 核对，再重试或手动补发物品。
- **停服时数据库断线可能使押入的物品退还两次。** 带着进行中的交易停服时，物品会退回玩家背包，数据库里保存的副本随后删除。
  若此时连不上数据库，本模块会在最多 30 秒内反复重试。若到时仍连不上，控制台会打印 `Stake cleanup incomplete at shutdown.` 和 `trade_pending_returns` 表中剩余行的 ID。请先确认玩家已持有这些物品
  （背包已满时，装不下的会掉在玩家脚下，只有该玩家能拿走），再删除这些行，然后启动服务器；不删除，玩家会再次收到同样的物品（UltiKits/UltiTrade#140）。
- **数据库拒绝改动期间崩溃，可能使物品多发一份。** 控制台出现 `Clean-up of trade stakes failed` 并列出 `trade_pending_returns` 的行 ID 时，玩家已经拿到这些物品，
  只是数据库里的副本删不掉；数据库故障持续多久，这种状态就持续多久。若服务器进程在出现 `Clean-up of trade stakes succeeded` 之前崩溃，玩家会再次收到这些物品。请先修好数据库；进程已经崩溃的，请先核对所列的行，删除玩家已拿到物品的那些，再启动服务器。
  核对时也看玩家所站位置的地上：背包满时物品会掉在那里。
- **其他插件出错可能打断物品交付。** 物品放进背包或掉落时若有其他插件抛出异常，控制台会打印 `Stake inventory movement not verified` 或 `Stake drop not verified` 的 ERROR，
  写明收件人和完整的物品。本模块不会再次发放，请核对玩家已有的物品，补发缺少的部分。
  也看玩家脚边的地上：背包满时物品会掉在那里。
- **使用 MySQL 时，保存结果不明的退还要在重启后核对。** 保存退还物品时连接中断，之后又在 MySQL 里查不到这条记录的，控制台会打印 `Pending return write failed` 的 WARN，
  物品由模块保留到停服，停服时再打印带有 `return outcome unknown` 和物品内容的 ERROR。重启前请不要补发。
  重启后，让玩家留出背包空位进服一次，再看 `/trade pending list`：其中有这些物品的暂扣条目时，按[因崩溃中断的交易](#trades-cut-short-by-a-crash--因崩溃中断的交易)一节的步骤处理；
  没有对应条目、玩家也没收到的（例如停服前已经发出过一部分），按 `return outcome unknown` 那行列出的物品补发。
- **数据库无响应时停服会变慢，请不要强制结束进程。** 本模块最多等待 30 秒，让正在保存的离线玩家退还物品写完，随后最多再用 30 秒完成上述清理；
  数据库若一直等到超时才报错，还会更久：每笔已完成但尚未写入交易日志和统计的交易，最多要等三次失败的写入尝试。请把面板、容器或系统服务的停止超时设为至少两分钟。若提前被强制结束，数据库里仍有保存的副本：
  离线玩家下次进服时会收到一次物品，但已经拿回物品的玩家可能再收到一次（UltiKits/UltiTrade#143）。
- **发还待退物品的瞬间若数据库被锁，服务器仍可能短暂卡顿。** 发还前，本模块会先在后台确认数据库能写入。若锁恰好出现在确认之后、发还之前
  （最多约 1 秒的间隙），就无法提前发现，SQLite 最多会让服务器主线程等待 3 秒；本模块随即停止发还，其余物品在玩家下次进服时发还。
  若锁出现在占用与确认之间，该条目会暂扣，需用 `/trade pending` 处理。在 MySQL 上，后台确认能发现服务器无响应和整表锁，但发现不了单行锁。
  若 MySQL 恰好在确认之后、发还之前停止响应，服务器主线程会一直等到读写超时，默认最长 30 秒（`mysql.socketTimeout`）。
  后台确认尚无结果时，玩家不会收到等待提示。有玩家在线时，请勿让备份或数据库工具长时间占用写锁（UltiKits/UltiTrade#145）。
- **空条目删除失败不代表暂扣。** 此时警告说明该行不含物品，将在玩家下次进服时重试删除；它不会出现在 `/trade pending list`。确认失败仍会保留暂扣条目，
  需要管理员核对（UltiKits/UltiTrade#62）。
- **服务器目录名过长会使 MySQL 上的待返还占用失败。** 写入 `trade_pending_returns.delivery_token`（`VARCHAR(255)`）的占用标记
  包含服务器目录名；目录名超过约 140 个字符时，该服务器在 MySQL 上的每次占用都会失败。请保持服务器目录名简短（UltiKits/UltiTrade#95）。
- **已在经济插件中生效、随后才报错的交易付款按未付款处理。** 若经济插件的扣款或付款在其存储已经生效后才抛出错误（应答返回前连接中断），
  交易会按未转移处理：此时可能凭空产生金币（付款：付款方被退款而收款方保留了这笔钱）或使金币消失（扣款：永远不会退还）。
  控制台会记录一条以 `结果未知：` 开头的 SEVERE 日志，写明玩家与精确金额；请检查该玩家的余额是否有这笔金额的变动并手动更正（UltiKits/UltiTrade#60）。
  重新读取余额无法判断，因为其他插件或服务器也可能修改余额。此为已接受的限制（维护者 2026-10-08），由 `TradeMoneySettlementTest` 单元测试固定。
- **手动编辑 `trade_player_settings` 时先停止所有共享数据库的服务器，且只写入本模块会写入的取值形式。** 每次设置修改仅在存储行仍为读取时的值时才写入（UltiKits/UltiTrade#54）。在 SQLite 上，
  以其他形式手写的值（如用 `trade_enabled = 'false'` 代替 `0`，用 `total_money_traded = '1.50'` 代替 `1.5`）永远不会比较相等，该玩家之后的每次修改都会提示
  「你的交易设置正在保存中，请稍后重试」，其交易统计也不会被计入，直到该单元格改写为 `0`/`1` 或普通数字为止。MySQL 按数值比较数字，不受影响。
- **在 Paper 上，玩家数据保存失败不会通知本模块。** Paper 的 `Player#saveData()` 只记录其自身的 `Failed to save player data for <name>` 并正常返回，
  因此本模块无法得知押入物品发还时的玩家数据保存失败（UltiKits/UltiTrade#60）。方法正常返回不等于玩家文件已落盘的证明。
  请先检查磁盘和服务端日志，再核对玩家现有物品与暂扣条目，确认后才重发；吞掉写入错误时也可能没有暂扣条目。
- **经验超过约 411,616 点（约 320 级）时，Paper 自身的经验计算存在偏差。** 交易后发送方剩余的经验通过 `Player#giveExp` 重建，
  在这一数量级上 Paper 实际保存的数值可能比给予的多或少数点至约 100 点；服务器自带的 `/xp` 命令也是如此。本模块读取玩家经验总量是精确的（UltiKits/UltiTrade#65）。

## 📜 许可证

本项目采用 MIT 许可证 - 详见 [LICENSE](LICENSE) 文件

## 🤝 贡献

欢迎提交 Pull Request 或创建 Issue！

## 🔗 相关链接

- [UltiTools-API 文档](https://doc.dev.ultikits.com/)
- [UltiKits 官网](https://www.ultikits.com/)
- [SpigotMC](https://www.spigotmc.org/)
