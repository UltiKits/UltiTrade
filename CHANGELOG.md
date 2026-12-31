# Changelog

All notable changes to this project are documented in this file.
Format based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

本文件记录本项目的所有重要更改，格式基于 [Keep a Changelog](https://keepachangelog.com/en/1.1.0/)。

## [5.1.0] - 2027-01-01

Requires UltiTools-API 7.15.0 or later. To upgrade from 5.0.0, finish all trades, stop the server, back up your settings and data, replace the UltiTrade JAR and restart. No settings or saved data need manual changes. For earlier versions, read the 5.0.0 notes first.

- Review both sides of a large trade on one page, including tax deductions and net amounts. Hover over item icons (with the resource pack) or item names in the scrollable list (without it) for details. **Back to trade** keeps the trade open. If either offer changes, review it again before confirming.
- Leaving the review unanswered for 10 minutes cancels the trade and returns the items, even with `window-timeout: 0`. If the page cannot open, you return to the trade window without confirming. For tipped arrows and lingering potions, check the original tooltip there. The review shows the base potion duration, which can exceed the actual effect.
- A clock means waiting and a signed book means confirmed. The bottom row has a read-only summary in the center and a confirmation emerald on the right. The default trade title is dark blue and native money and XP prompts use white text. Custom translations and non-default `gui-title` values are preserved.

### Translation keys

- Added `trade.review.empty`, `trade.review.exp`, `trade.review.money`, `trade.review.open_failed`.
- No longer used `trade.confirm.amount`, `trade.confirm.back_lore`, `trade.confirm.back_note`, `trade.confirm.button_lore`, `trade.confirm.button_warning`, `trade.confirm.exp_amount`, `trade.confirm.item_marker`, `trade.confirm.more_items`, `trade.confirm.more_items_lore`, `trade.confirm.needed`, `trade.confirm.other_receives_after_tax`, `trade.confirm.their_exp`, `trade.confirm.their_money`, `trade.confirm.your_exp`, `trade.confirm.your_money`, `trade.gui.their_items`, `trade.gui.your_items`.

### 中文

需要 UltiTools-API 7.15.0 或更高版本。从 5.0.0 升级时，先结束所有交易，停服并备份设置和数据，替换 UltiTrade JAR 后启动，无需手动修改设置或已保存的数据。从更早版本升级请先读 5.0.0 一节。

- 大额交易在同一页列出双方报价、税额和实收。有材质包时悬停物品图标，无材质包时悬停滚动清单中的物品名，即可查看详情。点击「返回交易」会保留交易。任一方更改报价后，须重新核对才能确认。
- 核对页打开后 10 分钟未作答会取消交易并退还物品，即使设置了 `window-timeout: 0` 也一样。页面打不开时会回到交易窗，交易不会自动确认。药箭和滞留药水显示的是基础药水时长，可能长于实际效果，请返回交易窗查看原版提示。
- 时钟表示等待，签名书表示已确认。底栏中央显示只读摘要，右下角的绿宝石用于确认。交易窗默认标题改为深蓝色，原版金币和经验输入提示改为白字。自定义翻译和非默认的 `gui-title` 不会被覆盖。

### 翻译键

- 新增 `trade.review.empty`, `trade.review.exp`, `trade.review.money`, `trade.review.open_failed`。
- 不再使用 `trade.confirm.amount`, `trade.confirm.back_lore`, `trade.confirm.back_note`, `trade.confirm.button_lore`, `trade.confirm.button_warning`, `trade.confirm.exp_amount`, `trade.confirm.item_marker`, `trade.confirm.more_items`, `trade.confirm.more_items_lore`, `trade.confirm.needed`, `trade.confirm.other_receives_after_tax`, `trade.confirm.their_exp`, `trade.confirm.their_money`, `trade.confirm.your_exp`, `trade.confirm.your_money`, `trade.gui.their_items`, `trade.gui.your_items`。

## [5.0.0] - 2026-12-31

Requires UltiTools-API 7.15.0 or later. Finish all trades before stopping the server.
[Back up](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/README.md#backing-up-and-restoring--备份与还原) your configuration and data,
replace both the UltiTools and UltiTrade JARs, then restart. Stop all servers sharing a database
together and update them all before restarting any of them. UltiTrade 4.x settings and saved data
need no manual changes.

If you are upgrading from before 4.0.0, first read the sections newer than your version in this order:
[2.0.0](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#200---2026-10-21),
[2.1.0](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#210---2026-11-09),
[3.0.0](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#300---2026-12-07),
[4.0.0](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#400---2026-12-24),
[4.0.1](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#401---2026-12-25),
[4.0.2](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#402---2026-12-25),
[4.0.3](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#403---2026-12-25),
[4.1.0](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#410---2026-12-25),
[4.1.1](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#411---2026-12-26).
If you are on 4.x, also check the sections after your version through 4.1.1.

With the optional resource pack, the money and XP forms show your trading partner, your current offer
and your available balance or XP. The server checks the amount again when you submit it.
With or without the pack, Esc cancels entry and returns you to the trade without changing your offer.
Both inventory windows work as before.

Entering money or XP requires a client that supports dialogs. Once someone opens a panel
(such as either amount form) or a non-form dialog on the server, players may be offered the
optional resource pack on subsequent joins. A standalone form does not trigger the offer.
Players who decline can still use the standard dialogs.

To disable panels, set `mode` under `dialog-panel` to `"off"` in `plugins/UltiTools/config.yml`.
Upgrading does not add this section to existing files. Add it if missing, then run `/ul reload`.

### Custom translations

Standard dialogs keep `trade.input.money_prompt`, `trade.input.exp_prompt` and `trade.input.exp_current`.
The panel adds these keys under `trade.input`:
`money_title`, `exp_title`, `money_label`, `exp_label`, `partner`, `limit`, `offered`, `available` and `unknown`.

### 中文

需要 UltiTools-API 7.15.0 或更高版本。先结束所有交易再停服，[备份](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/README.md#backing-up-and-restoring--备份与还原)配置和数据，
更换 UltiTools 和 UltiTrade 两个 JAR 后再启动。共用数据库的服务器一起停、一起更新，全部更新完再启动。
UltiTrade 4.x 的设置和已保存的数据无需手动修改。

从 4.0.0 以前的版本升级时，请先按顺序阅读以下更新日志中比当前版本新的各节：
[2.0.0](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#200---2026-10-21)、
[2.1.0](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#210---2026-11-09)、
[3.0.0](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#300---2026-12-07)、
[4.0.0](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#400---2026-12-24)、
[4.0.1](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#401---2026-12-25)、
[4.0.2](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#402---2026-12-25)、
[4.0.3](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#403---2026-12-25)、
[4.1.0](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#410---2026-12-25)、
[4.1.1](https://github.com/UltiKits/UltiTrade/blob/v5.0.0/CHANGELOG.md#411---2026-12-26)。
从 4.x 升级时，也请查阅当前版本之后到 4.1.1 的各节。

加载可选材质包后，金币和经验输入框上方会显示交易对象、当前报价和可用余额或经验。提交时服务器会重新校验数额。
无论是否加载材质包，按 Esc 都会取消本次输入并返回交易窗口，报价不变。两个物品窗口的操作保持不变。

输入金币或经验数额需要客户端支持对话框。服务器上第一次有人打开面板（如金币或经验输入框）或非表单对话框后，
玩家再次进服时才可能看到下载可选材质包的询问。单独的普通表单不会触发询问。拒绝下载仍可使用普通对话框。

如需关闭面板，请在 `plugins/UltiTools/config.yml` 里把 `dialog-panel` 下的 `mode` 设为 `"off"`。
升级不会自动把这一节加到旧配置中。缺少时请自行添加，改完执行 `/ul reload`。

### 自定义翻译

普通对话框沿用 `trade.input.money_prompt`、`trade.input.exp_prompt` 和 `trade.input.exp_current`。
面板在 `trade.input` 下新增 `money_title`、`exp_title`、`money_label`、`exp_label`、
`partner`、`limit`、`offered`、`available` 和 `unknown`。

## [4.1.1] - 2026-12-26

Requires UltiTools-API 7.8.0 or later. When updating from 4.0.0, 4.0.1, 4.0.2, 4.0.3 or 4.1.0, finish all trades, stop the
server, make a [backup](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/README.md#backing-up-and-restoring--备份与还原), replace the
JAR and start it again. Servers that share a database must all be stopped first and updated together. Settings and stored
data do not change. When updating from a version from 4.0.0 to 4.0.3, also read those of these sections that are newer
than your version: [4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#401---2026-12-25),
[4.0.2](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#402---2026-12-25),
[4.0.3](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#403---2026-12-25) and
[4.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#410---2026-12-25). When updating from a version before
4.0.0, first read each of these changelog sections that is newer than your version, in this order:

1. [2.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#401---2026-12-25)
6. [4.0.2](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#402---2026-12-25)
7. [4.0.3](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#403---2026-12-25)
8. [4.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#410---2026-12-25)

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.0、4.0.1、4.0.2、4.0.3 或 4.1.0 升级时，请先结束所有交易并停服，做好[备份](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/README.md#backing-up-and-restoring--备份与还原)，
更换 JAR 后再启动；共用数据库的服务器要全部停下、一起更新。设置和已保存的数据不变。从 4.0.0 到 4.0.3 升级的，请同时阅读
[4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#401---2026-12-25)、
[4.0.2](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#402---2026-12-25)、
[4.0.3](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#403---2026-12-25) 和
[4.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#410---2026-12-25) 中比你当前版本新的各节。
从 4.0.0 以前的版本升级时，请先按顺序阅读下列更新日志中比你当前版本新的各节：

1. [2.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#401---2026-12-25)
6. [4.0.2](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#402---2026-12-25)
7. [4.0.3](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#403---2026-12-25)
8. [4.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.1/CHANGELOG.md#410---2026-12-25)

### Changed

- Items of a trade that do not fit in the recipient's inventory and lie on the ground can now be taken by the recipient
  only. Until now hoppers, hopper minecarts and mobs that pick up items could take them; other players could not. This
  also holds after a restart. Items that 4.1.0 dropped before the update stay as they were, and so do all other items on
  the ground, including the death drops of a player who dies during a trade without `keepInventory`. While the module is
  not loaded, hoppers and hopper minecarts can take the items, and after a restart without it mobs can too.
  放不进收件人背包、掉在地上的交易物品，现在只有收件人能拿走。此前其他玩家拿不走，但漏斗、漏斗矿车和会捡东西的生物可以。重启后仍然有效。
  更新前由 4.1.0 掉落的物品不变，地上的其他物品也不变，包括未开启 `keepInventory` 时玩家在交易中死亡的掉落。模块未加载期间，漏斗和漏斗矿车可以拿走这些物品；不带本模块重启后，生物也可以。

### Fixed

- When the database fails at the start and again shortly afterwards, a player no longer receives the items of a cancelled
  trade twice. The module repeats its search for the offers that the previous run left, and it now leaves alone those that
  were saved since this start (UltiKits/UltiTrade#177).
  启动时数据库出错、不久后又再次出错时，玩家不会再收到两份已取消交易的物品。模块会重新查找上次运行留下的报价，现在不会再动本次启动之后保存的报价。

## [4.1.0] - 2026-12-25

Requires UltiTools-API 7.8.0 or later. When updating from 4.0.0, 4.0.1, 4.0.2 or 4.0.3, finish all trades, stop the
server, make a [backup](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/README.md#backing-up-and-restoring--备份与还原), replace the
JAR and start it again. Servers that share a database must all be stopped first and updated together. Settings and stored
data do not change. When updating from 4.0.0, 4.0.1 or 4.0.2, also read those of these sections that are newer than your
version: [4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#401---2026-12-25),
[4.0.2](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#402---2026-12-25) and
[4.0.3](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#403---2026-12-25). When updating from a version before
4.0.0, first read each of these changelog sections that is newer than your version, in this order:

1. [2.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#401---2026-12-25)
6. [4.0.2](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#402---2026-12-25)
7. [4.0.3](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#403---2026-12-25)

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.0、4.0.1、4.0.2 或 4.0.3 升级时，请先结束所有交易并停服，做好[备份](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/README.md#backing-up-and-restoring--备份与还原)，
更换 JAR 后再启动；共用数据库的服务器要全部停下、一起更新。设置和已保存的数据不变。从 4.0.0、4.0.1 或 4.0.2 升级的，请同时阅读
[4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#401---2026-12-25)、
[4.0.2](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#402---2026-12-25) 和
[4.0.3](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#403---2026-12-25) 中比你当前版本新的各节。
从 4.0.0 以前的版本升级时，请先按顺序阅读下列更新日志中比你当前版本新的各节：

1. [2.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#401---2026-12-25)
6. [4.0.2](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#402---2026-12-25)
7. [4.0.3](https://github.com/UltiKits/UltiTrade/blob/v4.1.0/CHANGELOG.md#403---2026-12-25)

### Added

- `/trade pending return <id>` gives the items of an interrupted settlement back to the player who offered them. When the
  server ends before the payment, or a cancelled trade's items cannot be saved before the stop, the offers stay held for
  the other trader. Until now an administrator could only hand them to that player or remove them. The owner receives the
  items at once if they are online on that server, after the respawn if they are dead, and otherwise at their next join.
  Entries from another source are refused with the reason and stay as they are. The permission is the one of the other
  `/trade pending` commands, and `/trade` lists these commands for administrators. Entries that 4.0.0 to 4.0.3 left can be
  returned too (UltiKits/UltiTrade#173).
  新增 `/trade pending return <id>`，把结算中断留下的物品退给押入它们的玩家。服务器在付款前中断，或已取消交易的物品在停服前没能保存时，
  物品会一直为交易对方暂扣。过去管理员只能把它们发给对方或作废。原主在该服在线则立即收到，已死亡的重生后收到，不在线的下次进服收到。
  其他来源的条目会被拒绝并说明原因，条目保持不变。所需权限与其他 `/trade pending` 命令相同，管理员执行 `/trade` 时会看到这些命令。
  4.0.0 到 4.0.3 留下的条目也可以退还。

### Changed

- Items of a cancelled or completed trade that do not fit in the inventory still drop at the recipient's feet, but now no
  other player can pick them up. The same applies when the module or the server stops during a trade, and to items that are
  dropped where an offline owner was last seen. The items of a player who dies during a trade without `keepInventory`
  remain ordinary death drops, which anybody can pick up.
  取消或完成交易时，背包放不下的物品仍掉在收件人脚边，但现在其他玩家捡不走。交易进行中模块停用或停服，以及物品掉落在离线原主最后所在位置时，
  同样如此。未开启 `keepInventory` 时，交易中死亡的玩家押入的物品仍是普通的死亡掉落，谁都能捡。
- For an entry that an interrupted settlement left, `/trade pending list` and the warning at the start now say who offered
  the items, who is to receive them, and which command to use after checking the payment. This includes entries of 4.0.0,
  which do not hold what was agreed (UltiKits/UltiTrade#173).
  对结算中断留下的条目，`/trade pending list` 和启动时的警告现在会写明物品由谁押入、条目上的收件人是谁，以及核对付款后该用哪条命令。
  4.0.0 留下的条目没有约定的数额，但同样会写明。

### Fixed

- `/trade pending list` no longer shows an entry whose items this server has already handed over while the database still
  refuses to remove the entry, and `return`, `redeliver` and `void` leave it alone. Handing it out in those seconds gave
  the items twice. An entry that somebody else has changed no longer delays the removal of the others
  (UltiKits/UltiTrade#173).
  物品已由本服发出、只是数据库暂时删不掉的条目，`/trade pending list` 不再列出，`return`、`redeliver` 和 `void` 也不会处理它；
  过去在这几秒内发放会多出一份物品。被别人改动过的条目也不再拖住其他条目的清理。

## [4.0.3] - 2026-12-25

Requires UltiTools-API 7.8.0 or later. When updating from 4.0.0, 4.0.1 or 4.0.2, finish all trades, stop the server, make
a [backup](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/README.md#backing-up-and-restoring--备份与还原), replace the
JAR and start it again. Servers that share a database must all be stopped first and updated together. Settings and stored
data do not change. When updating from 4.0.0 or 4.0.1, also read the newer sections of
[4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#401---2026-12-25) and
[4.0.2](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#402---2026-12-25). When updating from a version before
4.0.0, first read each of these changelog sections that is newer than your version, in this order:

1. [2.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#401---2026-12-25)
6. [4.0.2](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#402---2026-12-25)

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.0、4.0.1 或 4.0.2 升级时，请先结束所有交易并停服，做好[备份](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/README.md#backing-up-and-restoring--备份与还原)，
更换 JAR 后再启动；共用数据库的服务器要全部停下、一起更新。设置和已保存的数据不变。从 4.0.0 或 4.0.1 升级的，请同时阅读
[4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#401---2026-12-25) 和
[4.0.2](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#402---2026-12-25) 中比你当前版本新的各节。
从 4.0.0 以前的版本升级时，请先按顺序阅读下列更新日志中比你当前版本新的各节：

1. [2.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#401---2026-12-25)
6. [4.0.2](https://github.com/UltiKits/UltiTrade/blob/v4.0.3/CHANGELOG.md#402---2026-12-25)

### Fixed

- A player who dies after both players confirmed, and is still dead when the trade is settled, no longer trades. The
  trade is cancelled, both players read who died, and no money, experience or item changes hands. Before, the trade
  completed, and the experience the dead player received was gone after the respawn. This applies with `keepInventory` on
  or off. The other player gets their items back at once, the dead player after the respawn. The time between the
  confirmation and the settlement is usually very short, and longer while the database is slow. A player who has already
  respawned by then trades as usual, and a trade that has been settled stays as it is (UltiKits/UltiTrade#170).
  双方确认后有玩家死亡，且到结算时尚未重生的，交易现在会取消，并告知双方是谁死亡，金币、经验和物品都不会易手。过去交易照样完成，
  死亡玩家收到的经验在重生后就没了。无论 `keepInventory` 是否开启都是如此。另一方立即取回自己的物品，死亡的玩家重生后取回。
  从确认到结算通常很短，数据库较慢时会变长。结算时已经重生的，交易照常完成；已经结算的交易不受影响。

## [4.0.2] - 2026-12-25

Requires UltiTools-API 7.8.0 or later. When updating from 4.0.0 or 4.0.1, finish all trades, stop the server, make a
[backup](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/README.md#backing-up-and-restoring--备份与还原), replace the JAR
and start it again. Servers that share a database must all be stopped first and updated together. Settings and stored
data do not change. When updating from 4.0.0, also read the section of
[4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/CHANGELOG.md#401---2026-12-25). When updating from a version before
4.0.0, first read each of these changelog sections that is newer than your version, in this order:

1. [2.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/CHANGELOG.md#401---2026-12-25)

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.0 或 4.0.1 升级时，请先结束所有交易并停服，做好[备份](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/README.md#backing-up-and-restoring--备份与还原)，
更换 JAR 后再启动；共用数据库的服务器要全部停下、一起更新。设置和已保存的数据不变。从 4.0.0 升级的，请同时阅读
[4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/CHANGELOG.md#401---2026-12-25) 一节。
从 4.0.0 以前的版本升级时，请先按顺序阅读下列更新日志中比你当前版本新的各节：

1. [2.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiTrade/blob/v4.0.2/CHANGELOG.md#401---2026-12-25)

### Fixed

- Items kept for a player who was dead when a trade ended now arrive after the respawn, however quickly the database
  saved them. Before, a very quick save could delay them until the player's next join. They were saved all the time;
  none were missing. The same applies to an offer that goes back to a player who is dead when the payment is refused.
  What does not fit in the inventory, for example because `keepInventory` left it full, stays saved and is handed over
  at a later join, once there is room (UltiKits/UltiTrade#166).
  交易结束时玩家已死亡的，为其保存的物品现在会在重生后发还，与数据库保存的快慢无关。过去数据库保存得很快时，物品可能要等玩家下次进服才到；
  物品一直保存着，没有丢。付款被拒时原主已死亡的，退回的物品同样如此。背包放不下的部分（例如开启 `keepInventory` 且背包已满）会继续保存，
  等有空位后，在以后进服时发还。
- With `enable-trade-log: false`, completed trades now count in the players' statistics: the number of trades, the money,
  the experience and the last trade time. The setting only decides whether trades are recorded in the trade log. A record
  that cannot be written no longer keeps a trade out of the statistics either. Statistics missed up to 4.0.1 are not
  added later, and turning the log on again does not add records of earlier trades (UltiKits/UltiTrade#158).
  `enable-trade-log: false` 时，完成的交易现在照常计入玩家统计：交易次数、金额、经验和上次交易时间。这个开关只决定交易是否写入交易日志。
  交易日志写入失败时，该笔交易也不再漏计。4.0.1 及以前漏掉的统计不会补算，重新打开日志后也不会补写以前的交易记录。
- In an existing `config/trade.yml`, two comments are updated at the first start: the one of `enable-trade-log` now says
  that statistics are counted even when the log is off (UltiKits/UltiTrade#158), and the one of `confirm-threshold` says
  "at or above", which 4.0.1 only wrote into new files (UltiKits/UltiTrade#159). Your values and the comments you changed
  yourself are kept.
  已有的 `config/trade.yml` 会在首次启动时更新两处注释：`enable-trade-log` 的注释写明关闭日志时仍计入统计；
  `confirm-threshold` 的注释改为“达到或超过”的说法，4.0.1 只在新文件中这样写。你设置的值和自己改过的注释保持不变。

## [4.0.1] - 2026-12-25

Requires UltiTools-API 7.8.0 or later. When updating from 4.0.0, finish all trades, stop the server, replace the JAR and
start it again. Servers that share a database must all be stopped first and updated together. Settings and stored data
do not change. When updating from a version before 4.0.0, first read each of these changelog sections that is newer
than your version, in this order:

1. [2.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.1/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.1/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.1/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.1/CHANGELOG.md#400---2026-12-24)

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.0 升级时，请先结束所有交易并停服，更换 JAR 后再启动；共用数据库的服务器要全部停下、一起更新。
设置和已保存的数据不变。从 4.0.0 以前的版本升级时，请先按顺序阅读下列更新日志中比你当前版本新的各节：

1. [2.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.1/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.1/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.1/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiTrade/blob/v4.0.1/CHANGELOG.md#400---2026-12-24)

What server owners will notice after updating:

- Trade settings are now read in the background. Right after a player joins, until their settings have been read, a trade
  request to or from them is answered with a request to try again in a moment, and their placeholders are empty, except
  `%ultitrade_is_trading%`. With a database that answers normally this is over almost at once.
- For a player who is not on this server, the first query of a placeholder returns empty text. Later queries return the
  values, which are read again at most every 30 seconds.
- Items from a trade that neither fit in the inventory nor can be dropped, because another plugin cancels the drop, are
  now kept for the player and handed over at a later join, once there is room.
- To back up the module, stop the server first, then copy the files. With SQLite the data is in
  `plugins/UltiTools/sqliteDB/UltiTrade.db`; while the server runs, the newest data may not be in that file yet. If
  `UltiTrade.db-wal` is still beside it after the stop, copy it too. With JSON the data is in
  `plugins/UltiTools/data/UltiTrade/`. With MySQL, export the database, for example with `mysqldump`. Copy the player
  data at the same time, and `plugins/UltiTools/UltiTrade/server-id` if it exists.

升级后服主会看到的变化：

- 交易设置改为在后台读取。玩家刚进服、设置还没读到时，向该玩家或由该玩家发起交易会提示稍后重试，该玩家的占位符为空
  （`%ultitrade_is_trading%` 除外）。数据库响应正常时，这段时间很短。
- 查询不在本服的玩家时，占位符第一次返回空文本，之后返回实际数值，最多每 30 秒重新读取一次。
- 交易物品背包放不下、又因其他插件取消掉落而掉不出去时，现在会为玩家保留，等背包有空位后，在之后进服时发还。
- 备份本模块时，请先停服再复制文件。使用 SQLite 时，数据在 `plugins/UltiTools/sqliteDB/UltiTrade.db`，服务器运行时最新的数据
  可能还没有写进这个文件；停服后旁边仍有 `UltiTrade.db-wal` 的，也一起复制。使用 JSON 时，数据在
  `plugins/UltiTools/data/UltiTrade/`。使用 MySQL 时，请另外导出数据库，例如用 `mysqldump`。请同时复制玩家数据，以及已有的
  `plugins/UltiTools/UltiTrade/server-id`。

### Fixed

- When a player joins while MySQL does not answer, reading their trade settings and the list of their saved returns no
  longer freezes the server; both are now read in the background. If the list cannot be read, the module tries again
  while the player is online and hands the items over once the database answers, without another join. The server can
  still wait if MySQL stops answering just as saved items are being handed over (UltiKits/UltiTrade#147).
  MySQL 无响应时玩家进服，读取交易设置和待退还物品列表不再卡住服务器，两者都改为在后台读取。列表读取失败时，本模块会在玩家在线期间重试，
  数据库恢复后自动发还物品，无需重新进服。若 MySQL 恰好在发还物品时停止响应，服务器仍可能等待。
- `/trade toggle`, `/trade block`, `/trade unblock`, trade requests, `/trade help` and the placeholders no longer freeze
  the server while the database does not answer. Settings are read and saved in the background, and a command is answered
  once the database has confirmed the change. Until a player's settings have been read, a trade request is answered with
  `Trade settings are still being loaded. Please try again in a moment.`, and the placeholders return empty text, except
  `%ultitrade_is_trading%`. If a save fails, the player is told and the settings are read again
  (UltiKits/UltiTrade#154).
  数据库无响应时，`/trade toggle`、`/trade block`、`/trade unblock`、交易请求、`/trade help` 和占位符不再卡住服务器。设置改为在后台读取和保存，
  数据库确认修改后才回复命令。玩家的设置读取完成前，发起交易会提示“交易设置还在读取中，请稍后重试。”，除 `%ultitrade_is_trading%` 外的占位符返回空文本。
  保存失败时会告知玩家，并重新读取设置。
- Placeholders no longer read the database at every refresh for players who have no saved trade settings
  (UltiKits/UltiTrade#155).
  玩家没有已保存的交易设置时，占位符不再每次刷新都读取数据库。
- Items are no longer lost when a trade ends, the player's inventory is full and another plugin cancels the drop. They
  are saved for the player, who receives them at a later join once there is room
  (UltiKits/UltiTrade#156).
  交易结束时背包已满、且其他插件取消了掉落的，物品不再丢失：会为玩家保留，等背包有空位后，下次进服时发还。
- A player who dies while a confirmed trade is being paid out no longer loses the items they bought. The items went into
  the dead player's inventory, which respawning discards; now they are saved and handed over after the respawn.
  交易确认后、结算完成前死亡的玩家，不再丢失换得的物品：过去物品会放进死亡玩家的背包，重生时被清空；现在会先保存，重生后发还。
- For an entry left by a crash during the payout, `/trade pending list` now also shows the other trader and the money and
  experience both sides agreed to pay, before tax. Entries left by 4.0.0 do not have these details
  (UltiKits/UltiTrade#157).
  结算过程中崩溃留下的条目，`/trade pending list` 现在还会显示对方玩家，以及双方约定支付的金币和经验（税前）。4.0.0 留下的条目没有这些信息。
- The large-trade texts now say that the second confirmation opens at or above the threshold, not only above it
  (UltiKits/UltiTrade#159).
  大额交易的文字现在写明：金币或经验达到或超过阈值时需二次确认，而不只是超过时。
- The Chinese amount form no longer tells players to type the amount in chat
  (UltiKits/UltiTrade#160).
  中文的数额输入框不再提示玩家在聊天框中输入。

## [4.0.0] - 2026-12-24

### Upgrade notes

- Finish all trades, stop every server that shares the database, and back up the database together with the player data.
  Then update UltiTools-API to 7.8.0 and UltiTrade on all of them before starting any. A server still on 3.0.0 can hand
  out items that are part of an open trade on a newer server.
  请先结束所有交易，停止共用数据库的全部服务器，并同时备份数据库和玩家数据；然后在每台服务器上更新 UltiTools-API 到 7.8.0
  和 UltiTrade，再启动。仍在使用 3.0.0 的服务器可能把新版服务器上进行中交易的物品发出去。
- If you already use MySQL, also back up `trade_logs` and run
  [docs/mysql-trade-log.sql](docs/mysql-trade-log.sql) once while the servers are stopped; running it again is harmless.
  Without it, a trade whose item summary for one player exceeds 65,535 bytes still completes but is missing from the
  trade log and the statistics, or its summary is cut off if MySQL is not in strict mode. New installations, SQLite and
  JSON need nothing ([#116](https://github.com/UltiKits/UltiTrade/issues/116)).
  已在使用 MySQL 的，请在停服期间另外备份 `trade_logs`，并执行一次 [docs/mysql-trade-log.sql](docs/mysql-trade-log.sql)，
  重复执行无害。不执行时，单个玩家的物品摘要超过 65,535 字节的交易仍会完成，但不会写入交易日志和统计；MySQL 未启用严格模式时，
  存下的是被截断的摘要。新安装以及 SQLite、JSON 存储无需处理。
- Each server now has an ID in `plugins/UltiTools/UltiTrade/server-id`. Back it up with the server and never copy it to
  another one: without it, items from a trade cut short by a crash are not returned automatically.
  每台服务器现在有自己的标识文件 `plugins/UltiTools/UltiTrade/server-id`。请随服务器一起备份，不要复制到其他服务器；
  缺少该文件时，因崩溃中断的交易物品不会自动退还。
- To go back to 3.0.0, finish all trades and stop the servers normally first. After a crash, start 4.0.0 once more and
  let it recover the items before you change the JAR.
  如需换回 3.0.0，请先结束所有交易并正常停服。如果发生过崩溃，请先再启动一次 4.0.0，等它找回物品后再更换 JAR。

### Changed

- Items offered in a trade are now saved while the trade is open. After a server crash, players get them back when they
  next join, and `/trade pending list` shows them. Confirming waits for the save, and a trade whose items cannot be
  saved is cancelled and the items are returned. A crash at the very moment items change hands can still duplicate them
  or bring back the previous offer; after a crash during
  payment, check the held items by hand. If the database is unavailable when the server stops, the module keeps trying for up
  to 30 seconds to remove the saved copies of returned items, then names the rows to delete before the next start.
  ([#104](https://github.com/UltiKits/UltiTrade/issues/104),
  [#140](https://github.com/UltiKits/UltiTrade/issues/140))
  交易进行中放入的物品现在会随时保存。服务器崩溃后，玩家下次进服时可以取回，`/trade pending list` 也会列出。
  保存完成前不能确认；物品无法保存时，交易会取消并退回物品。恰好在物品转手时崩溃，仍可能多出一份物品，或退回的是上一次的报价；
  付款过程中崩溃的，请人工核对暂扣物品。停服时若数据库不可用，模块会在最多 30 秒内反复尝试删除已退还物品的副本，仍失败则列出下次启动前要删除的行。
- A player who dies during a trade now drops the items they offered when `keepInventory` is off; before, the items were
  returned to them. The other player gets their own items back
  ([#114](https://github.com/UltiKits/UltiTrade/issues/114)).
  交易中死亡且 `keepInventory` 关闭时，死者放入的物品现在会随死亡掉落，此前会退还给死者；对方取回自己的物品。
- The trade window now shows the tax and what you will receive, and the review shows the same amount as the settlement
  ([#124](https://github.com/UltiKits/UltiTrade/issues/124), [#133](https://github.com/UltiKits/UltiTrade/issues/133)).
  交易窗口现在显示税额和实际到手的数额，复核窗显示的数额与结算一致。
- When a death ends a trade, both players and the trade log are told who died
  ([#125](https://github.com/UltiKits/UltiTrade/issues/125)).
  因死亡结束交易时，双方和交易日志都会写明是谁死亡。
- UltiTrade now requires UltiTools-API 7.8.0 or later (`api-version: 780`). Update UltiTools before installing this
  version. On an older framework the module does not start.
  UltiTrade 现在需要 UltiTools-API 7.8.0 或更高版本（`api-version: 780`）。安装此版本前请先更新 UltiTools；在更旧的框架上本模块不会启动。
- UltiTools-API 7.8.0 opens SQLite with `sqlite.synchronous: NORMAL` by default. A crash of the server process loses
  nothing, but a power loss or operating-system crash can roll back the last few changes, so a saved stake return can
  be lost or handed over twice. Set `sqlite.synchronous: FULL` in `plugins/UltiTools/config.yml` and restart to sync
  every change to disk as before.
  UltiTools-API 7.8.0 默认以 `sqlite.synchronous: NORMAL` 打开 SQLite。仅服务端进程崩溃不会丢数据，但断电或操作系统崩溃可能回滚最后几次改动，
  使待返还的物品丢失或重复发还。如需像以前一样每次改动都同步到磁盘，请在 `plugins/UltiTools/config.yml` 中设置
  `sqlite.synchronous: FULL` 并重启服务器。
- A player without `ultitrade.admin` who runs `/trade pending list` is now told which permission is missing instead of
  getting the unknown-command reply. No held entries are shown.
  缺少 `ultitrade.admin` 的玩家执行 `/trade pending list` 时，现在会提示缺少的权限，不再提示未知命令；仍不显示暂扣清单。

### Fixed

- A player with a saved trade return no longer freezes the server when they join. Items saved in an old format are now
  read in the background, and the player receives them as soon as they are ready. If the player is in a trade or dead at
  that moment, the items follow when the trade ends or the player respawns. If the player leaves or the server stops
  first, the items stay saved for the next join. ([#106](https://github.com/UltiKits/UltiTrade/issues/106))
  有待退物品的玩家进服时不再卡住服务器。旧格式的物品改在后台读取，读完立即发给玩家；届时玩家正在交易或已死亡的，
  等交易结束或重生后再发。读完之前玩家离开或服务器停止，物品仍保留到下次进服。
- Cancelling a trade while a player who staked items is offline no longer freezes the server when the database is locked
  or slow. The items are saved in the background and stay with the module until the result is known. A stop waits up to
  30 seconds for a save that is still running. ([#143](https://github.com/UltiKits/UltiTrade/issues/143))
  取消交易时若放入物品的玩家已离线，数据库被锁或响应慢不再卡住服务器。物品改在后台保存，结果明确之前一直由模块保管；停服时最多等待 30 秒，让正在进行的保存完成。
- A player with a saved trade return who joins while the database is locked no longer freezes the server. The module
  checks in the background whether the database takes writes and hands the items over once it does. The player is told
  to wait and does not have to rejoin. ([#145](https://github.com/UltiKits/UltiTrade/issues/145))
  有待退物品的玩家在数据库被锁时进服，不再卡住服务器。本模块先在后台确认数据库能写入，之后再发还物品；玩家会收到等待提示，无需重新进服。
- When storage fails during `/trade pending redeliver`, `/trade pending void` or a trade-settings change, the messages no
  longer say that nothing was changed. On UltiTools-API 7.8.0, MySQL reads time out after 30 seconds by default, and MySQL
  may still store the change afterwards. Check `/trade pending list` before trying again or replacing items.
  `/trade pending redeliver`、`/trade pending void` 或交易设置修改遇到存储错误时，提示不再声称未做任何更改。UltiTools-API 7.8.0 默认在 MySQL
  连续 30 秒未返回数据时超时，而 MySQL 之后仍可能保存这次改动。重试或补发物品前，请先用 `/trade pending list` 核对。
- On UltiTools-API 7.8.0's SQLite storage, saving or removing a staked-item return is retried when another write
  commits first. Without the retry, the module could treat such a return as not saved.
  在 UltiTools-API 7.8.0 的 SQLite 存储上，保存或移除待返还物品时若有其他写入抢先提交，现在会重试；否则模块可能把该条返还当作未保存。
- With a trade tax of 100%, trades no longer fail when the economy plugin refuses a deposit of zero
  ([#112](https://github.com/UltiKits/UltiTrade/issues/112)).
  交易税为 100% 时，经济插件拒绝存入 0 元不再导致交易失败。
- The Confirm button no longer turns green before it can be used, and players are told when the amount form cannot be
  shown or times out ([#129](https://github.com/UltiKits/UltiTrade/issues/129)).
  确认按钮不再在可用之前变绿；数额输入框无法显示或超时时会提示玩家。
- On MySQL in strict mode, trades with emoji in item names, lore or the cancellation reason are now logged and counted.
  A reason with emoji is stored encoded and starts with `ultitrade:b64:`, which matters only if you read `trade_logs`
  with other tools ([#118](https://github.com/UltiKits/UltiTrade/issues/118),
  [#120](https://github.com/UltiKits/UltiTrade/issues/120)).
  MySQL 严格模式下，物品名、描述或取消原因含表情符号的交易现在会写入日志并计入统计。含表情符号的取消原因以编码形式保存，
  以 `ultitrade:b64:` 开头，只有用其他工具读取 `trade_logs` 时才需要留意。
- Expired trade logs are now removed shortly after start-up as well, so servers that restart often no longer keep them
  forever ([#113](https://github.com/UltiKits/UltiTrade/issues/113)).
  过期的交易日志现在启动后不久也会清理，经常重启的服务器不再一直保留它们。
- Warnings about old message settings now name the right file and key
  ([#115](https://github.com/UltiKits/UltiTrade/issues/115)).
  旧文案设置的警告现在会给出正确的文件和键名。
- UltiTrade no longer triggers the framework's start-up warning about `@Autowired` on a constructor.
  启动时不再触发框架关于构造方法上 `@Autowired` 的警告。
- Starting on Paper 26.x no longer logs `UltiTrade could not parse the running versions` (UltiKits/UltiTrade#138).
  在 Paper 26.x 上启动时，不再记录「UltiTrade 无法解析当前版本」警告（UltiKits/UltiTrade#138）。

### Removed

- The module's own version check at start-up, with its messages `trade.startup.framework_too_old` and
  `trade.startup.version_unknown`. UltiTools-API already refuses to load the module on a version older than
  `api-version` requires. Translations of these two keys have no effect and can be deleted (UltiKits/UltiTrade#138).
  移除模块自己的启动版本检查及其文案 `trade.startup.framework_too_old`、`trade.startup.version_unknown`。UltiTools-API 低于
  `api-version` 要求的版本时，框架本来就会拒绝加载本模块。这两条文案的自定义翻译不再生效，可以删除（UltiKits/UltiTrade#138）。

## [3.0.0] - 2026-12-07

### Changed

- UltiTrade now uses the UltiTools-API 7.1.0 message catalogue. Move custom translations to
  `plugins/UltiTools/pluginConfig/UltiTrade/messages/<locale>.yml` using the
  [migration table](docs/migration-6x-to-7x.md#moving-customized-messages); old `lang/` files are not imported.
  Startup and reload no longer rewrite the trade title or the seven configured replies. Shipped defaults
  follow the recipient's language; custom values still honor `&` colors and `{PLAYER}` where applicable.
  文案迁移至 UltiTools-API 7.1.0 消息目录。自定义文案须按对照表迁移，旧 `lang/` 文件不会自动导入。
  启动和重载不再改写交易标题及七条配置消息；出厂文案按收件人语言显示，自定义值保留旧颜色码和占位符写法。
- UltiTools-API 7.1.0 hides subcommands the player lacks permission to run. `/trade pending list` now returns the framework's unknown-command reply instead of naming the missing `ultitrade.admin` permission; no held entries are shown.
  UltiTools-API 7.1.0 会隐藏玩家无权执行的子命令。缺少 `ultitrade.admin` 时，`/trade pending list` 现在会提示未知命令，不再报出权限节点，也不显示暂扣清单。
- Console replies to `trade pending list`, `redeliver` and `void` use the message catalogue and
  the server's fallback language in auto mode. The console reports a queued removal for
  `upm uninstall UltiTrade`. The module stays active until restart.
- The optional PlaceholderAPI integration requires 2.12.3 or later. 可选的 PlaceholderAPI 集成需要 2.12.3 或更高版本。
- Trade windows show each side's original items, with 16 editable slots for your own offer and 16
  read-only slots for your partner. Click to take an offered item back onto your cursor; right-click
  can split a stack. Shift-taking moves only what fits; any remainder stays in the offer. Framework
  gestures allow shift-moving into your offer, number-key swaps and drags within your editable slots;
  the drop key on an offered item, creative middle-click copying, double-click collection,
  off-hand swaps into the offer and drags across both inventories are refused.
  Outside-window clicks still cannot drop the cursor stack in either trade view.
  Cancellation and settlement still give items to the recipient's inventory or drop overflow at their feet.
  交易窗原样显示两侧物品：自己的 16 格可编辑，对方的 16 格只读。点取先到光标，右键可拆堆；Shift 取出只移动背包装得下的量。
  框架支持 Shift 放入、数字键交换及仅经过可编辑格的拖拽；拒绝双击收集、报价区副手交换及跨区拖拽。
  两种交易窗仍禁止点击窗外丢弃光标物品；取消和成交仍先入包、满包掉脚下。
- Money and experience amounts are entered in a form with Submit and Cancel instead of chat. Active
  trades keep the title they started with, including when returning from an amount form or the large-trade review.
  金币和经验改用带提交和取消的输入框，不再读取聊天。进行中的交易保留开单标题，从输入框或大额复核页返回也不变。

- Confirming a trade now waits for a three-second lock that starts whenever either player really
  changes the offer (an item, an amount of money, or experience). The Confirm button turns gray and
  shows the remaining time; clicks during the lock do not count. The trade stays open and editable.
  Re-entering the same amount, clicking an empty slot with an empty hand, and opening or cancelling
  the amount prompt do not start the lock. A configuration reload still voids confirmations already
  given (they may have covered the old terms) but does not start the lock.
  确认交易现在要等一段三秒锁：只要任一方真正改动报价（物品、金币或经验）就重新开始计时。锁内按钮置灰并显示剩余秒数，
  点击不产生确认；锁内交易照常可编辑、可取消。重复输入相同数额、空手点空格、
  打开或取消数额输入都不会重启锁。配置重载仍会作废已给出的确认，但不启动这段锁。

### Fixed

- Fixed three 6.x escrow defects: repeated cancellation or timeout no longer returns a stake twice;
  an uncertain pending-return write does not discard the only physical copy; and a failure after
  successful payment no longer sends the purchased items back to the seller.
- 修复三个 6.x 押注缺陷：反复取消或超时扫描不再重复返还；写入结果不明时不丢弃唯一的实物副本；付款成功后出错不再把货退给卖方。
- As in 6.x, shutdown and unload notify online participants of cancellation and record both players'
  offered items when trade logging is enabled. Return diagnostics distinguish confirmed missing writes
  from uncertain outcomes.
  与 6.x 一样，停服或卸载时会通知在线参与者交易已取消，并在开启审计日志时记录双方押物。待退日志区分确定未写与结果不明。

### Known limitations

- If a return write did not commit and the database is unreadable through shutdown or unload, the
  stake is lost even if the original owner is online. The module logs the source, owner, recipient
  and full item data at ERROR instead of risking a duplicate return. Verify storage and delivery
  before replacing any items ([UltiTrade #104](https://github.com/UltiKits/UltiTrade/issues/104)).
  若待退实际未提交、数据库直到停服或卸载仍不可读，即使原主在线也不会自动到账；ERROR 留下来源、原主、收件人和完整物品，补发前需对账。

## [2.1.0] - 2026-11-09

### Added

- Optional fixed lifetime for an open trade window: `window-timeout` in `config/trade.yml` (seconds,
  0–600, shipped `0` = unlimited). Both players are told the duration when the windows open and warned
  once in the last ten seconds; at expiry the trade is cancelled through the normal cancel path, so each
  player's items come back (an unavailable player's are kept as a pending return) and no money or
  experience moves. A reload applies the new value to newly opened trades only. The legacy
  `trade-timeout` key stays ignored (UltiKits/UltiTrade#41).
- 新增可选的交易窗口固定时限：`config/trade.yml` 中的 `window-timeout`（秒，0–600，默认 `0` 不限时）。开窗时双方获知时长，
  最后十秒提醒一次；到期按正常取消流程取消，各自物品退回（无法找到的玩家沿用待返还机制），金币与经验不变。
  重载只影响之后新开的交易；旧键 `trade-timeout` 仍被忽略（UltiKits/UltiTrade#41）。
- Optional `server-name` in `config/trade.yml` (shipped empty): the name this server writes into new
  pending-return claims, shown in `/trade pending list` as `<server-name>@<bind IP>:<port>`. Empty keeps the
  server folder's name as before; the value is trimmed and at most 64 characters are used. Useful when several
  servers share one database and run from folders with the same name (UltiKits/UltiTrade#95).
- `config/trade.yml` 新增可选的 `server-name`（默认留空）：本服写入新待返还占用记录的名称，在 `/trade pending list` 中显示为
  `<server-name>@<绑定 IP>:<端口>`。留空则与以前一样使用服务器文件夹名；取值会去掉首尾空格，最多使用 64 个字符。适用于多台服务器共用一个
  数据库且文件夹名相同的情况（UltiKits/UltiTrade#95）。

- On Minecraft versions below 1.21, the module now refuses to enable on UltiTools older than 6.4.0 and
  logs one error naming the server and UltiTools versions ("UltiTrade needs UltiTools 6.4.0 or later on
  Minecraft versions below 1.21 …"); the UltiTools core plugin keeps running. On 1.21 and later nothing
  changes, and UltiTools 6.3.0 or later is still enough. If either version cannot be read, the module logs
  a warning and starts without the check (UltiKits/UltiTrade#93, UltiKits/UltiTools-Reborn#655).
- 在 Minecraft 1.21 以下版本上，若 UltiTools 低于 6.4.0，本模块会拒绝启用，并记录一条写明服务器与 UltiTools 版本的错误
  （「UltiTrade needs UltiTools 6.4.0 or later on Minecraft versions below 1.21 …」）；UltiTools 核心插件照常运行。
  1.21 及以上版本不受影响，仍只需 UltiTools 6.3.0 或更高版本。无法解析任一版本时记录一条警告，不做该检查直接启动
  （UltiKits/UltiTrade#93、UltiKits/UltiTools-Reborn#655）。
- The module JAR now carries MIT licence metadata and a `LICENSE` file (UltiKits/UltiTrade#91).
- 模块新增 MIT 许可证元数据与 `LICENSE` 文件（UltiKits/UltiTrade#91）。

### Changed

- When a trade is cancelled while the partner is offline and their real last location cannot be read
  (including servers without an offline-location API), the partner's stake now goes to the player who
  started the trade. Before, it was always saved for the offline partner, and if that save failed it was
  dropped at the first world's spawn. An online initiator receives it in the inventory (overflow drops at
  their feet) and is told so; an offline initiator gets it saved as a pending return under their UUID,
  delivered at their next join and kept across a normal restart. Items that do not fit at a join now stay
  saved for a later join instead of dropping. If the offline owner's real location is known, their stake is
  still saved for them, and a failed save drops it at that real location; the world spawn is no longer used
  as a stand-in (UltiKits/UltiTrade#92, UltiKits/UltiTools-Reborn#655).
- 交易取消时若对方离线且无法读取其真实离线位置（包括没有离线位置 API 的服务器），对方的押物改为返还给发起交易的玩家。
  以前一律为离线方保存，保存失败时掉落在第一个世界的出生点。发起人在线时放入背包（放不下的掉在其脚下）并收到提示；
  发起人离线时按其 UUID 存为待返还记录，下次进服时发还，正常停服重启不会丢失。进服时装不下的部分现在继续保存，等下次进服再领，
  不再掉在地上。若能取得离线物主的真实位置，仍为其保存，保存失败时掉落在该真实位置；不再以世界出生点代替
  （UltiKits/UltiTrade#92、UltiKits/UltiTools-Reborn#655）。
- `/trade block`, `/trade unblock` and trade requests (including shift+right-click) now share one wait
  allowance of about 50 ms across all their settings-lock attempts, instead of waiting up to 50 ms again at
  each check (UltiKits/UltiTrade#68).
- `/trade block`、`/trade unblock` 与交易请求（包括 Shift+右键）现在在全部设置锁尝试中共用约 50 毫秒的等待额度，
  不再在每次检查时各等最多 50 毫秒（UltiKits/UltiTrade#68）。

### Fixed

- Typing a fractional experience amount (such as `1.5`) or one above 2,147,483,647 in the trade window's
  chat prompt is now refused with "Invalid amount!" and leaves both offers and both confirmations unchanged,
  also after experience trading has been disabled by a reload. A whole-number decimal such as `1.0` is
  accepted (UltiKits/UltiTrade#67).
- 在交易窗口的聊天输入中填写带小数的经验数量（如 `1.5`）或超过 2,147,483,647 的数量，现在会以「Invalid amount!」拒绝，
  双方报价与确认状态均不改变，经验交易被重载关闭后同样如此。`1.0` 这类整数值的小数写法仍可接受（UltiKits/UltiTrade#67）。
- The console warning for a saved trade stake that an operator resolved while it was being handed over now
  ends by telling the operator to check the player for a duplicate of those items before their next join, as
  the README already advised (UltiKits/UltiTrade#95).
- 交易物品在发还过程中被服主处理时的控制台警告，现在会在结尾提示服主在玩家下次进服前检查其是否持有这些物品的重复副本，
  与 README 的建议一致（UltiKits/UltiTrade#95）。
- Failed cleanup of an empty pending-return row now says it lists no items and removal will be retried
  at a later join, rather than incorrectly sending operators to the held-return list. Confirmation
  failures still report a held row. New claim labels include the server folder name before the bind
  address and port, helping distinguish backends that use the same socket; the label is not a unique
  server ID and falls back to the address alone if the folder cannot be resolved (UltiKits/UltiTrade#62).
- 空的待返还条目删除失败时，现在会提示其不含物品、将在玩家下次进服时重试删除，不再误报暂扣。确认失败仍会提示暂扣。
  新占用标签会在绑定地址与端口前附上服务器目录名，以帮助区分使用相同地址的后端；此标签不保证唯一，无法解析目录时仅保留地址（UltiKits/UltiTrade#62）。

### Documentation

- Clarified the coordinated-upgrade requirement: a pre-#55 server beside an upgraded one erases a held
  return's recovery record, not redelivers it. Documented why operators must interrupt hand-overs and
  check the claiming server's saved player data before resolving held rows, and kept the accepted JSON
  flush crash window explicit in the README (UltiKits/UltiTrade#62).
- 明确混用旧版与升级版会抹去暂扣恢复记录，而非重复发还；说明处理暂扣前应停止发还并核对占用服务器上保存的玩家数据，
  同时在 README 中明确已有的 JSON 写盘崩溃窗口限制（UltiKits/UltiTrade#62）。
- Documented the settings-lock allowance limits (not a database timeout; statistics skipped in a
  disabled-core fallback; another plugin interrupting the server thread), that an already-open window's title
  does not refresh on Minecraft 1.19.2–1.19.3, and aligned partial-reload reporting with UltiTools 6.3.2
  (UltiKits/UltiTrade#68, UltiKits/UltiTrade#92, UltiKits/UltiTrade#94).
- 补充说明设置锁等待额度的限制（不是数据库超时；核心停用回退时统计可能被跳过；其他插件中断服务器线程）、
  Minecraft 1.19.2–1.19.3 上已打开窗口标题不会即时刷新，并使部分重载的说明与 UltiTools 6.3.2 一致
  （UltiKits/UltiTrade#68、UltiKits/UltiTrade#92、UltiKits/UltiTrade#94）。

## [2.0.0] - 2026-10-21

### Added

- A console warning for each removed setting still in `config/trade.yml`. The seven settings this
  version removes (`trade-timeout`, and `messages.toggle-on`, `messages.toggle-off`,
  `messages.block-success`, `messages.unblock-success`, `messages.already-blocked`,
  `messages.not-blocked`; see `### Removed`) stay in the file of a server upgraded from an earlier
  version, because the framework never deletes a key from an operator's file. While any of them is
  there with a value, the module logs one warning per key when it is enabled and on every reload of it
  (`/ul reload` or `/ul reload UltiTrade`), naming the file and the key and saying where the setting
  went; the key can simply be deleted. A key left with no value (`trade-timeout:` or `~`) is not
  reported: Bukkit drops it when reading the file, so it reads back as absent
  (UltiKits/UltiTrade#17, UltiKits/UltiTrade#18).
- 为 `config/trade.yml` 中仍保留的每个已移除设置项输出一条控制台警告。本版本移除的七个设置项（`trade-timeout`，
  以及 `messages.toggle-on`、`messages.toggle-off`、`messages.block-success`、`messages.unblock-success`、
  `messages.already-blocked`、`messages.not-blocked`，见 `### Removed`）会保留在从旧版本升级的服务器的文件中，
  因为框架从不删除运维文件中的键。只要其中任何一个还在且带有值，本模块会在启用时以及每次重载本模块时
  （`/ul reload` 或 `/ul reload UltiTrade`）为每个键记录一条警告，指出文件、键名以及该设置的去向；直接删除该键即可。
  没有值的键（`trade-timeout:` 或 `~`）不会被报告：Bukkit 读取文件时会丢弃它，读回时与不存在相同
  （UltiKits/UltiTrade#17、UltiKits/UltiTrade#18）。

### Changed

- This version requires UltiTools 6.3.0 or later and declares `api-version: 630` in `plugin.yml`,
  up from `620` in the last released version, 1.0.0. Earlier frameworks cannot load this version;
  update the framework before installing it. Restart the server to load the module
  (`/ul reload` does not load a new module JAR) (UltiKits/UltiTools-Reborn#544).
- 本版本需要 UltiTools 6.3.0 或更高版本，并在 `plugin.yml` 中声明 `api-version: 630`，上一个发布版本 1.0.0
  声明的是 `620`。更早的框架无法加载本版本；请先升级框架再安装。加载本模块需要重启服务器
  （`/ul reload` 不会加载新的模块 JAR）（UltiKits/UltiTools-Reborn#544）。

- `plugin.yml` now declares `identify-string: ultitrade`, the key of this module's entry in the
  UltiCloud catalogue. The framework's update check and `/upm update` skip a module that does not
  declare it, so this module now takes part in both: a later published version carrying the same key
  is reported at startup and can be installed with `/upm update` (UltiKits/UltiTools-Reborn#474).
- `plugin.yml` 现在声明 `identify-string: ultitrade`，即本模块在 UltiCloud 模块目录中的条目键。框架的更新检查和
  `/upm update` 会跳过未声明该键的模块，因此本模块现在会参与两者：带有同一键的更高发布版本会在启动时提示，
  并可用 `/upm update` 安装（UltiKits/UltiTools-Reborn#474）。

- Message and title settings in `config/trade.yml` — the trade-window title (`gui-title`) and the seven
  messages (`messages.request-sent`, `request-received`, `request-timeout`, `trade-complete`,
  `trade-cancelled`, `trade-disabled`, `player-blocked`) — are written in the server's language when the
  module starts, and the file is what the module shows (for example `messages.trade-complete: '&aTrade
  completed!'` under `language: en`); previously they were fixed Chinese text, so `language: en` had no
  effect on them. A setting that is still built-in text — in any language, or a default an earlier
  version shipped — follows `language`: it is rewritten when the module starts or after `/ul reload`. A
  setting you edited is kept. To keep a built-in text but stop it following `language`, change at least
  one character. Under `language: zh` every one of them keeps exactly the Chinese text earlier versions
  shipped. The language entries `request_sent`, `request_received`, `trade_disabled_target` and
  `player_blocked`, which no code reads any more, are removed; the texts written into `trade.yml` come
  from `message_request_sent`, `message_request_received`, `message_trade_disabled` and
  `message_player_blocked` (UltiKits/UltiTrade#16). The text written is this module's built-in text: edit these settings in `config/trade.yml`; an edit of the extracted
  language file does not change them (earlier versions never read them from the language file either).
- `config/trade.yml` 中的消息与标题设置——交易界面标题（`gui-title`）与七条消息（`messages.request-sent`、
  `request-received`、`request-timeout`、`trade-complete`、`trade-cancelled`、`trade-disabled`、`player-blocked`）——
  在模块启动时按服务器语言写入，文件内容即模块显示的内容；此前它们是写死的中文，`language: en` 对它们不起作用。
  仍为内置文本（任一语言的内置文本，或旧版本的出厂默认值）的设置会跟随 `language`：模块启动或执行 `/ul reload`
  后改写为当前语言的文本。你改过的设置保持不变。若想保留内置文本又不让它跟随语言，请至少改动一个字符。在
  `language: zh` 下它们都与旧版本出厂的中文文本完全相同。不再有代码读取的语言条目 `request_sent`、`request_received`、
  `trade_disabled_target`、`player_blocked` 已删除；写入 `trade.yml` 的文本来自 `message_request_sent`、
  `message_request_received`、`message_trade_disabled`、`message_player_blocked`（UltiKits/UltiTrade#16）。写入的是本模块的内置文本：请在 `config/trade.yml` 中修改这些设置；修改已解压的语言文件不会改变它们（旧版本同样从不从语言文件读取它们）。

- The replies to `/trade toggle`, `/trade block` and `/trade unblock` — trading turned on or off, a
  player added to or removed from your trade blacklist, and the refusals for a player who already is
  or is not on it — now come from this module's language file, `lang/<language>.yml` beside the
  `config` folder (entries `trade_toggle_on`, `trade_toggle_off`, `block_success`, `unblock_success`,
  `already_blocked`, `not_blocked`), so they follow the server's `language` setting: English under
  `language: en`, Chinese under `language: zh`. Previously each was a fixed Chinese sentence under
  either setting. The wording is now the language file's, which changes five of the six Chinese
  replies as well: the two toggle replies no longer add a second sentence about whether other players
  can send you trade requests; the already-blocked and not-blocked refusals now say "already in the
  blacklist" and "not in the blacklist" instead of "in your trade blacklist"; and the unblock reply is
  reworded slightly ("removed from the trade blacklist"). Only the block-success reply reads exactly as
  before. In English the already-blocked and not-blocked refusals say "your blacklist". The rest of the
  command's text follows `language` as well; see `### Fixed` (UltiKits/UltiTrade#17).
- `/trade toggle`、`/trade block` 和 `/trade unblock` 的回复——开启或关闭交易、把玩家加入或移出交易黑名单，
  以及对方已在或不在黑名单时的拒绝提示——现在来自本模块的语言文件，即 `config` 文件夹旁的
  `lang/<语言>.yml`（条目 `trade_toggle_on`、`trade_toggle_off`、`block_success`、`unblock_success`、
  `already_blocked`、`not_blocked`），因此会跟随服务器的 `language` 设置：`language: en` 下为英文，
  `language: zh` 下为中文。此前无论哪种设置，这些回复都是固定的中文句子。措辞现以语言文件为准，六条中文回复中有五条
  的措辞也随之改变：开关交易的两条回复不再附带第二句关于其他玩家能否向你发送交易请求的说明；"已经在你的交易黑名单中"
  改为"已在黑名单中"，"不在你的交易黑名单中"改为"不在黑名单中"；"从交易黑名单中移除"改为"从交易黑名单移除"。
  只有拉黑成功的回复与之前完全相同。该命令的其余文本同样跟随 `language`，见 `### Fixed`（UltiKits/UltiTrade#17）。

### Fixed

- Re-check the shared cross-world and distance policy at acceptance using current player locations
  and configuration, including clickable acceptance and reverse-request auto-accept. Refusal consumes
  the request and its BossBar and starts no trade; a policy reload applies at acceptance without
  invalidating requests during reload (maintainer-approved extension of UltiKits/UltiTrade#79).
- 接受请求时按双方当前位置和当前配置复查跨世界及距离策略，包括聊天按钮和反向请求自动接受；拒绝时清除请求及
  BossBar，不开始交易。重载后的策略在接受时生效，无须在重载时清空请求（维护者决定在 UltiKits/UltiTrade#79 内修复）。

- `allow-cross-world: false` now refuses trade requests between worlds even with `max-distance: 0`.
  The world policy is checked independently of the distance limit; zero removes only the same-world
  distance limit. Explicitly allowed cross-world requests remain allowed at both zero and positive
  limits (UltiKits/UltiTrade#78).
- 即使 `max-distance: 0`，`allow-cross-world: false` 现在也会拒绝不同世界之间的交易请求。
  世界限制与距离限制独立检查；`0` 只取消同世界的距离限制。显式允许的跨世界请求在距离限制为零或正数时
  仍然允许（UltiKits/UltiTrade#78）。

- A trade's money now moves only when the economy confirms it. The trade checked each payer's balance, then withdrew and
  paid without reading whether the withdrawal succeeded, so a withdrawal refused after the check (the balance changed,
  for example on another server sharing the economy's database) still paid the other player, and the items still moved.
  Now both payers are withdrawn first; if either withdrawal is refused or fails, whatever was withdrawn is refunded and
  the whole trade is cancelled: no money, experience or item moves, no tax is taken, and both players are told the
  balance changed and nothing was transferred. A payment that is refused or fails cancels the trade the same way, and a
  refund that fails is logged at SEVERE naming both players, their UUIDs, the amount and the currency, and the players are
  then told a balance could not be restored and an operator was notified. Every balance and
  experience check now also runs before anything moves: too little experience used to cancel the trade after the money
  had already moved (UltiKits/UltiTrade#58).
- 交易中的金币现在只在经济插件确认后才转移。此前交易先检查余额，再扣款和付款，却不读取扣款是否成功，因此检查之后余额发生变化（例如共享经济数据库的另一台服务器上的操作）
  导致扣款被拒绝时，对方仍会收到金币，物品也照常转移。现在先从双方扣款；任一方扣款被拒绝或出错时，已扣除的金额会退还，整笔交易取消：金币、经验与物品都不转移，
  不收税，并告知双方余额已变化、未转移任何东西。付款被拒绝或出错时同样取消交易；退款失败时记录一条 SEVERE，写明双方玩家、其 UUID、金额与货币，并告知玩家有余额未能恢复、已通知管理员。
  所有余额与经验检查现在也都在任何转移之前进行：此前经验不足会在金币已经转移之后才取消交易（UltiKits/UltiTrade#58）。

- On servers sharing one database, a stake waiting to be returned to a player is handed over once, not again at every
  server hop. A join used to decide whether an earlier hand-over had reached the player by looking in the player's
  data on its own server, which another server cannot see, so a player who moved between servers was given the same
  items on each. The table now records each hand-over's state: a join first marks the entry CLAIMED with one
  conditional write (only one server can), and the entry is removed once the player's data save returns; the part
  that did not fit becomes a new, unclaimed entry in the same transaction. An entry left CLAIMED by a crash or a failed
  save is never handed over again automatically: the console warns at start-up and on every reload with the number of
  such entries, and the new `/trade pending list`, `/trade pending redeliver <id>` and `/trade pending void <id>`
  commands (permission `ultitrade.admin`, console-usable) list each one (player name and UUID, items, claim time,
  server) and let the operator, after checking the player, hand it over again or discard it; meanwhile the player is
  told at each join that a return is waiting for an administrator's check. All servers sharing the
  database must be upgraded together (see the README's known limitations). An entry that an earlier build had marked
  for hand-over when the server was upgraded is settled from the player's data first, so a single server neither hands
  it over again nor loses it (UltiKits/UltiTrade#55).
- 多台服务器共享数据库时，待返还给玩家的物品只会发还一次，不再在每次换服时重复发还。此前进服时通过本服务器上的玩家数据判断之前的发还是否已送达，
  而另一台服务器看不到这份数据，因此在服务器之间移动的玩家会在每台服务器上再次收到同样的物品。现在进服会先用一次条件写入在 `trade_pending_returns`
  中记录每次发还的状态：进服先以一次条件写入将条目标记为「已占用」（只有一台服务器能成功），玩家数据保存完成后再删除条目；装不下的部分在同一事务中成为新的未占用条目。
  因崩溃或保存失败而停留在「已占用」状态的条目不会再自动发还：服务器启动及每次重载时控制台会提示此类条目的数量，新增的 `/trade pending list`、
  `/trade pending redeliver <id>` 与 `/trade pending void <id>` 命令（权限 `ultitrade.admin`，可在控制台使用）会列出每个条目（玩家名与 UUID、物品、占用时间、服务器），
  供服主检查玩家后选择重新发还或作废；在此期间玩家每次进服都会收到正在等待管理员核对的提示。共享数据库的所有服务器必须一起升级（见 README 的已知限制）。升级时，旧版本已标记为发还中的条目会先依据玩家数据结算，单台服务器上既不会重复发还也不会丢失（UltiKits/UltiTrade#55）。

- A stake waiting to be returned to a player is no longer handed over when its stored entry was deleted after the
  player's join read it (by an administrator, or by another server sharing the database). The write for the entry
  matched no row and wrote nothing, but the items were given anyway and the entry was treated as updated. The join's
  claim of the entry now does not apply to a deleted row: the hand-over is undone and a line names the player and the
  entry (UltiKits/UltiTrade#53).
- 待返还给玩家的物品条目若在玩家加入时被读取后、写入前被删除（管理员删除，或共享数据库的另一台服务器删除），不再照常交付。此前对该条目的写入没有命中任何行、
  什么也没写，物品却仍交给玩家，条目也被当作已更新。现在进服对条目的占用不会作用于已删除的行：撤销本次交付，并记录一条写明玩家与条目的日志（UltiKits/UltiTrade#53）。

- A save of a player's trade settings whose stored row no longer exists is now reported as failed on every storage
  type. The module keeps each player's settings in memory for the server's lifetime, so if their
  `trade_player_settings` row was deleted while the server ran, the next toggle, block, unblock, post-trade
  statistics update or the save at shutdown wrote nothing and passed as saved on SQLite and MySQL (only the JSON
  backend reported it). A change that reaches no row is now logged as `Failed to save player settings: <player>`,
  the same line a failed write logs; there is no save at shutdown any more
  (UltiKits/UltiTrade#52, UltiKits/UltiTrade#54).
- 玩家交易设置的存储行已不存在时，保存现在在所有存储类型上都报告为失败。模块在服务器运行期间一直缓存每位玩家的设置，因此若其 `trade_player_settings`
  行在运行中被删除，之后的开关交易、拉黑、取消拉黑、交易后统计更新或关服时的保存在 SQLite 与 MySQL 上什么也没写却当作已保存（只有 JSON 后端会报告）。
  现在未命中任何行的修改会记录 `保存玩家设置失败：<玩家>`，与写入出错时的日志行相同；关服时已不再保存（UltiKits/UltiTrade#52、UltiKits/UltiTrade#54）。

- A change to a player's trade settings is no longer lost at the next restart when their stored row was deleted
  while the server ran. Such a save matched no row and wrote nothing (since UltiKits/UltiTrade#52 it was at least
  logged as failed), while the player's chat confirmed the change. The next change now re-creates the row with the
  current settings (those this server last held for the player while they are online here) and logs a WARNING naming
  the player. If another server sharing the database has already created a row
  for that player, the settings are written onto it instead; a player's settings row now takes the player's UUID as
  its id, so two servers creating or re-creating it at once leave one row, not two (UltiKits/UltiTrade#57).
- 玩家的交易设置存储行在服务器运行期间被删除后，其设置修改不再在下次重启时丢失。此前这种保存匹配不到任何行、什么也没写（自 UltiKits/UltiTrade#52
  起至少会记录为失败），玩家聊天栏却显示修改成功。现在下一次修改会用当前设置（该玩家在线于本服期间本服最后持有的设置）重建该行，并记录一条指名该玩家的 WARNING。若共享数据库的另一台服务器已为该玩家创建了行，
  则写入那一行；玩家设置行现在以玩家 UUID 作为 id，因此两台服务器同时创建或重建时只会留下一行（UltiKits/UltiTrade#57）。

- On servers sharing one database, a player's trade settings and trade statistics changed on another server are no
  longer reverted or lost. The module kept each player's settings in memory for the server's lifetime and wrote that
  whole copy back on every change and again at shutdown, so a setting another server had changed in between went back
  to the old value, and a trade completed on another server was lost from `total_trades` and the money and experience
  totals. Now a player's settings are cached only while the player is online on this server (loaded on join, dropped on
  quit) and never written back: nothing is written at quit or at shutdown. Every change — `/trade toggle`,
  `/trade block`, `/trade unblock`, a new player name at join, and the statistics of a completed trade — reads the
  stored settings again, applies only that change and writes it only if the stored settings still hold what was read;
  otherwise it reads them again and re-applies the change, up to three times. A toggle flips the stored state, so two
  toggles on two servers both count. If another server keeps changing the settings, the module logs
  `Failed to save player settings: <player>: the stored row kept changing …` and tells the player to try again
  (`settings_busy`: "Your trade settings are being saved right now; please try again in a moment."); a change the storage refused is no longer confirmed — the player gets `settings_not_saved` and the
  console line names the player and the error. Three costs come with this: `/trade toggle`, `/trade block` and
  `/trade unblock` now write on the main thread before replying (they wrote in the background), so with MySQL each
  waits for two to eight database round trips; each join does one database read on the main thread; and a placeholder
  for an offline player queries the database on every evaluation (an offline player used to be cached for the
  server's lifetime). A server makes one player's settings writes one at a time; no player waits for another player's
  write. On the main thread a command, a join or a settings read waits at most about 50 ms (one tick) for that player's
  write in progress (the post-trade statistics): a command that would wait longer answers `settings_busy` and changes
  nothing; a join then reads nothing and caches nothing — a new player name is then written by the player's next
  settings write, which always carries the live name — and an uncached read reads the stored settings without caching
  them (UltiKits/UltiTrade#54).
- 多台服务器共享同一数据库时，另一台服务器上修改的交易设置与交易统计不再被还原或丢失。此前模块在服务器运行期间一直在内存中保留每位玩家的设置，并在每次修改和关服时整份写回，
  因此另一台服务器期间所做的设置修改会被改回旧值，另一台服务器上完成的交易也会从 `total_trades` 及金币、经验累计中丢失。现在玩家设置只在该玩家在线于本服期间缓存
  （进服时加载、退出时丢弃），且从不写回：退出与关服时都不写入。每次修改——`/trade toggle`、`/trade block`、`/trade unblock`、进服时的新玩家名，以及交易完成后的统计——
  都会重新读取存储的设置、只应用这一项修改，并且仅当存储的设置仍是读取时的值时才写入；否则重新读取并再次应用，最多三次。开关交易翻转的是存储中的状态，
  因此两台服务器上的两次开关都会生效。若另一台服务器持续修改，模块会记录 `保存玩家设置失败：<玩家>：重试写入期间存储行一直在变化……` 并提示玩家重试（`settings_busy`）；
  存储拒绝的修改不再提示成功——玩家会收到 `settings_not_saved`，控制台日志写明玩家与错误。随之而来的三项开销：`/trade toggle`、`/trade block`、`/trade unblock`
  现在在回复前于主线程写入（此前在后台写入），使用 MySQL 时每条命令需等待两到八次数据库往返；每次进服在主线程进行一次数据库读取；离线玩家的占位符每次求值都会查询数据库
  （此前离线玩家会在服务器运行期间一直被缓存）。同一服务器对同一玩家的设置写入逐个进行；玩家不会等待其他玩家的写入。主线程上的命令、进服或设置读取最多等待约 50 毫秒（一个 tick）该玩家正在进行的写入
  （交易统计）：需要更久的命令回复 `settings_busy` 且不做任何修改；进服则既不读取也不缓存——新的玩家名会在该玩家下一次设置写入时写入（每次写入都带有当前玩家名）——未缓存的读取则直接读取存储的设置而不缓存（UltiKits/UltiTrade#54）。

- A trade withdrawal or deposit whose economy call threw now logs a SEVERE line an operator can act on:
  `Outcome unknown: taking <amount> from <player> for a trade failed with an error, so the trade treats it as not
  taken, but the economy may have taken it. Check <player>'s balance for <amount>` (and the same for paying), with
  the amount in full (`12345678.9`, not `1.23456789E7`). It was a WARNING that said only "it counts as refused". The
  trade still counts such a call as refused; a call that committed and then threw is documented as a known
  limitation. A refund or take-back that throws now logs only this line, not also the certain "give it back by hand" /
  "take it back by hand" line, which would have had an operator correct a call that went through a second time; a
  refused refund or take-back keeps that line (UltiKits/UltiTrade#60).
- 交易的扣款或付款在经济插件中抛出异常时，现在记录一条服主可据以处理的 SEVERE 日志：`结果未知：交易扣除 <金额>（来自 <玩家>）时出错，交易按未扣除处理，
  但经济插件可能已经扣除。请检查 <玩家> 的余额是否有 <金额> 的变动`（付款同理），金额完整显示（`12345678.9`，而非 `1.23456789E7`）。此前是一条只说明
  「按拒绝处理」的 WARNING。交易仍将此类调用视为被拒绝；已生效后才抛出异常的调用作为已知限制记录在文档中。退款或收回付款抛出异常时，现在只记录这一条，
  不再同时记录确定性的「请手动退还 / 手动收回」日志，以免服主对实际已生效的调用再更正一次；被拒绝的退款或收回仍保留那条日志（UltiKits/UltiTrade#60）。

- A player at a very high level no longer reads a negative experience total. From 15,466 levels (for example after
  `/xp set <player> 16000 levels`) the total overflowed, so the experience prompt and the trade window showed a negative
  number and every experience offer was refused as insufficient. The total is now exact up to 21,863 levels. Above
  that it exceeds 2,147,483,647 points and cannot be counted exactly, so such a player cannot offer experience: the
  experience slot and the amount prompt answer `exp_total_unreadable` ("Your experience is too high to be counted
  exactly …"), the trade window shows that line instead of a total, and a trade whose offer was set before the player
  reached such a level is cancelled before anything moves (`cancel_reason_exp_unreadable`). Taking an offer off the
  capped total would have rebuilt the player hundreds of millions of points below their real total. Sums of
  experience past the int range are counted in full: two large offers still require the large-trade confirmation,
  and the logged experience tax and `total_exp_traded` no longer wrap to negative numbers. Paper's own
  experience arithmetic drifting above about 411,616 points is documented as a known limitation (UltiKits/UltiTrade#65).
- 等级极高的玩家不再读到负数的经验总量。此前从 15,466 级起（例如执行 `/xp set <玩家> 16000 levels` 后）经验总量会溢出，经验输入提示和交易界面显示负数，
  所有经验报价都被判为经验不足而拒绝。现在经验总量在 21,863 级以内精确计算；更高等级的总量超过 2,147,483,647 点，无法精确计算，因此这类玩家不能出价经验：
  点击经验栏位与经验数量输入都会提示 `exp_total_unreadable`，交易界面显示该提示而非总量；若出价在玩家达到此等级之前已设置，交易会在任何东西转移之前取消
  （`cancel_reason_exp_unreadable`）。若从封顶后的数值中扣除报价，会使玩家的经验比实际少数亿点。超出 int 范围的经验合计现在完整计算：两笔大额报价仍需大额交易确认，
  记录的经验税与 `total_exp_traded` 不再变为负数。Paper 自身经验计算在约 411,616 点以上的偏差
  作为已知限制记录在文档中（UltiKits/UltiTrade#65）。

- `exp-tax-rate: .nan` no longer breaks experience trades: a rate that is not greater than zero, NaN included, takes no
  experience tax. NaN used to throw while the tax was computed — in a completing trade after the money had already
  moved, and in both trade windows (UltiKits/UltiTrade#65).
- `exp-tax-rate: .nan` 不再导致经验交易出错：任何不大于零的税率（包括 NaN）都不收取经验税。此前 NaN 会在计算税额时抛出异常——在完成交易时发生于金币已转移之后，
  两个交易界面也会出错（UltiKits/UltiTrade#65）。

- `/ul reload UltiTrade` (and a bare `/ul reload`) no longer reports a plain success when part of this module's
  reload failed. If rescheduling the trade-log cleanup task, applying `enable-money-trade`, or voiding open trades'
  confirmations and redrawing their windows fails, or one player's open trade window cannot be redrawn, the module
  still logs that error and runs the rest, and the reply and the framework's reload log line now say the reload was
  partial and name each step that did not reload, with its cause, or the players whose window still shows the
  previous terms (UltiKits/UltiTrade#50).
- 本模块的重载有部分失败时，`/ul reload UltiTrade`（以及不带参数的 `/ul reload`）不再回复单纯的成功。若重新安排交易日志清理任务、应用 `enable-money-trade`、
  或作废进行中交易的确认并重绘其窗口失败，或某位玩家打开的交易窗口未能重绘，模块仍记录该错误并继续执行其余部分，同时回复与框架的重载日志行会说明重载不完整，并列出未完成的每个步骤及其原因，或窗口仍显示旧条款的玩家（UltiKits/UltiTrade#50）。

- `config/trade.yml` now writes its comments in the server's language. All twenty-four comments (every setting
  in the file) used to be Chinese-only, so a fresh install under `language: en` got a file with Chinese comments.
  Each is now a language-file key that the framework resolves in the server's `language` every time it writes
  the file, with an English and a Chinese entry in `lang/en.yml` and `lang/zh.yml`. On an existing server the
  comments the framework wrote on these settings, the Chinese ones earlier versions wrote included, switch to
  the server's language at the next start, and after you change `language` and run a bare `/ul reload`; values are
  untouched, and a comment you wrote yourself is kept as you wrote it (UltiKits/UltiTools-Reborn#611)
  (UltiKits/UltiTrade#51).
- `config/trade.yml` 的注释现在跟随服务器语言。此前文件中全部二十四条注释（每个设置一条）只有中文，`language: en` 的全新安装得到的文件注释是中文。
  现在每条注释都是一个语言文件键，框架每次写入文件时按服务器的 `language` 解析，`lang/en.yml` 与 `lang/zh.yml` 各有英文和中文条目。
  已有服务器上框架在这些设置上写下的注释（包括旧版本写下的中文注释）会在下次启动时、以及你修改 `language` 并执行不带参数的 `/ul reload` 后
  切换为服务器语言；设置值不受影响，你自己写的注释保持原样（UltiKits/UltiTools-Reborn#611）（UltiKits/UltiTrade#51）。

- An unrelated plugin refusing the large-trade confirmation page's own `InventoryOpenEvent` no longer
  leaves the player with no trade UI at all while the trade keeps running with both stakes locked. The
  trade window this page was meant to replace is already closed by the time it tries to open, and
  `HumanEntity#openInventory` returns `null` for a refused open rather than throwing, so the failure
  went unnoticed before. The player is now sent back to the trade window instead, exactly as clicking
  the page's own Cancel would -- the trade is not cancelled outright, since nothing about the player's
  offer changed (UltiKits/UltiTrade#47 review).
- 现在有其他插件拒绝大额交易确认页面自身的 `InventoryOpenEvent` 时，不会再让玩家完全没有交易界面，同时交易仍在进行、
  双方出价被一直占用。该页面原本要替换的交易窗口此时已经关闭，而 `HumanEntity#openInventory` 在打开被拒绝时会返回
  `null` 而不是抛出异常，因此此前这一失败不会被察觉。现在会像点击该页面自身的取消按钮一样把玩家送回交易窗口——不会
  直接取消交易，因为玩家的出价并未发生任何变化（UltiKits/UltiTrade#47 复查）。

- A reload that fails to build or open the replacement trade window for an open large-trade
  confirmation page now cancels that trade and returns both stakes, instead of leaving the page
  dismissed and inert (its buttons and Esc now do nothing) while the trade keeps running with both
  stakes locked, recoverable only by someone noticing and cancelling it by hand. The reload's own
  per-player error log for the failed redraw is unchanged (UltiKits/UltiTrade#47 review).
- 现在重载时若未能为已打开的大额交易确认页面构建或打开替换窗口，会取消该笔交易并返还双方出价，而不是让该页面
  保持已失效状态（其按钮和 Esc 此时均不再产生任何效果），同时交易仍在进行、双方出价被一直占用，只能靠有人发现
  后手动取消。重载原有的、按玩家记录的重绘失败错误日志保持不变（UltiKits/UltiTrade#47 复查）。

- An unrelated plugin closing a player's large-trade confirmation page, or opening its own window over
  it, no longer leaves the trade running with both stakes locked and no window until someone cancels
  it by hand. Paper reports the identical `PLUGIN`/`OPEN_NEW` reason whether this module's own close
  (a button click, completing or cancelling the trade, a reload redraw) caused it or an unrelated
  plugin did, so those two could not be told apart by the reason alone; every one of this module's own
  closes now marks the page first, and a `PLUGIN`/`OPEN_NEW` close that arrives unmarked is treated as
  terminal, the same as death or disconnect already were (UltiKits/UltiTrade#47 review).
- 现在其他插件关闭玩家的大额交易确认页面，或在其上打开自己的窗口时，不会再让交易悄悄保持进行、双方都没有窗口，
  直到有人手动取消。此前无论是本模块自身的关闭（点击按钮、完成或取消交易、重载重绘）还是其他插件造成的关闭，
  Paper 报告的都是同一个 `PLUGIN`/`OPEN_NEW` 原因，仅凭原因无法区分两者；现在本模块自身的每一次关闭都会先标记
  该页面，一个未被标记就到达的 `PLUGIN`/`OPEN_NEW` 关闭会被当作终止性原因处理，与死亡、断线的处理方式一致
  （UltiKits/UltiTrade#47 复查）。

- A money or experience amount a player just typed can no longer be discarded by cancelling their
  trade a tick later. Typing an answer claims it instantly (removed from the pending-prompt map) but
  applies it only afterward, on the server thread; the close-guard's own deferred check -- scheduled
  the instant the prompt itself closed the trade window, before the prompt was even registered -- could
  run in that gap and, seeing no pending prompt, cancel the trade as though the player had never
  answered. The claimed-but-not-yet-applied answer is now tracked separately so the close guard still
  recognises it (UltiKits/UltiTrade#47 review).
- 玩家刚输入的金额或经验数量，现在不会再因一个 tick 后交易被取消而丢失。输入答案会立即被认领（从待处理提示映射中移除），
  但只会稍后在服务器线程上应用；而关闭守卫自身的延迟检查——在提示本身关闭交易窗口的那一刻就已排定，早于提示被登记之前——
  可能恰好在这段间隙运行，看到没有待处理的提示，就会像玩家从未回答一样取消交易。现在会单独跟踪这个「已认领但尚未应用」
  的答案，使关闭守卫仍能识别它（UltiKits/UltiTrade#47 复查）。

- Two console lines name a file path or a world exactly as they are: the warning about a setting this
  version no longer reads, and the error for staked items that could not be saved and were dropped. A path
  or world name containing `{KEY}`, `{REASON}` or `{ITEMS}` used to be rewritten, because it was inserted
  before those placeholders were filled. Every placeholder of the line is now filled in one pass (the same
  fix as UltiKits/UltiMail#37).
- 两条控制台日志现在按原样给出文件路径或世界名：已不再读取的配置项警告，以及无法保存而掉落的交易物品的错误。此前路径或世界名先于
  `{KEY}`、`{REASON}`、`{ITEMS}` 占位符插入，含这些占位符时会被改写。现在同一行的所有占位符一次性替换（与 UltiKits/UltiMail#37 相同的修复）。

- When `/ul reload UltiTrade` makes money trading unavailable (money trading turned off, or no economy
  provider found), the money offered in every open trade is withdrawn and both players are told, so the
  rest of the trade can still complete; experience offers are withdrawn the same way when experience trading
  is turned off. While either is unavailable, its chat prompt accepts `0` to withdraw an offer. Before, such
  an offer could not be withdrawn and the trade could only be cancelled (UltiKits/UltiTrade#28).
- 当 `/ul reload UltiTrade` 使金币交易不可用（关闭金币交易或找不到经济提供者）时，所有进行中交易里出价的金币会被撤回并通知双方，交易的其余内容仍可完成；
  关闭经验交易时，经验出价也同样撤回。不可用期间，对应的聊天提示接受 `0` 以撤回出价。此前这样的出价无法撤回，只能取消交易（UltiKits/UltiTrade#28）。

- A money or experience prompt left over from a cancelled trade no longer affects a trade the player opens
  afterwards: its 10-second timeout no longer reopens the old trade's window (which cancelled the new trade
  and told both players so), no longer closes a prompt opened in the new trade, no longer stops closing the
  new trade's window from cancelling it, and an amount typed for it is answered with `The trade has ended!`
  instead of being applied to the new trade (UltiKits/UltiTrade#40).
- 已取消交易遗留的金币或经验输入提示不再影响玩家之后开启的交易：其 10 秒超时不再重新打开旧交易的窗口（此前会导致新交易被取消并通知双方），
  也不再关闭在新交易中打开的提示，也不再阻止关闭新交易窗口时取消新交易；为它输入的数额会提示「交易已结束」，不会被应用到新交易（UltiKits/UltiTrade#40）。

- A trade whose money or experience meets `confirm-threshold` completes once both players have confirmed
  through the confirmation page, exactly as a smaller trade does. Before, the page only recorded the
  confirmation, so such a trade could never complete (UltiKits/UltiTrade#21).
- 金币或经验达到 `confirm-threshold` 的交易，在双方都通过确认页面确认后即完成，与较小的交易一致。此前确认页面只记录确认，这样的交易永远无法完成（UltiKits/UltiTrade#21）。

- Clicking Confirm on a trade whose money or experience meets `confirm-threshold` now opens the
  confirmation page and leaves the trade running. Before, closing the trade window to open the page
  cancelled the trade first, returning every item, and the page then opened on a trade that no longer
  existed (UltiKits/UltiTrade#23). The page's Cancel button, or closing the page with Esc, returns to the
  trade window; a page closed for the player (the trade cancelled or completed, a reload, another window
  opened over it) is not treated as Cancel, and only the player the page was shown to can answer it. Its
  Confirm button confirms only the offer the page showed — if either player changed an
  offer while it was open, nothing is confirmed and the player is told to check the trade again. An amount
  typed at the money or experience prompt is applied on the server thread, so it cannot land between
  that check and the confirmation.
- 当交易的金币或经验达到 `confirm-threshold` 时，点击确认现在会打开确认页面，交易继续进行。此前为打开该页面而关闭交易窗口时会先取消交易并退回全部物品，
  页面随后打开的是已不存在的交易（UltiKits/UltiTrade#23）。确认页面的取消按钮或按 Esc 关闭页面会回到交易窗口；
  因交易取消或完成、重载或其他窗口覆盖而被关闭的确认页不算作取消；只有该页面所属的玩家能作答。确认按钮只确认页面所显示的出价——
  页面打开期间任一方改动了出价，则不会确认，并提示玩家重新检查交易。金币、经验输入提示中输入的数额在服务器主线程上生效，
  不会插进这一检查与确认之间。

- In the trade window, clicking one of your own empty slots with nothing in hand, or opening the money or
  experience prompt, no longer clears both players' confirmations. Confirmations are cleared only when an
  offer actually changes, and both windows are then redrawn; re-entering the amount already offered at
  a prompt is not a change. Before, such a click cleared them without redrawing, so a player still looked
  confirmed while the trade could not complete (UltiKits/UltiTrade#36).
- 在交易窗口中，空手点击自己的空格子，或打开金币、经验输入提示，不再清除双方的确认。只有出价真正变化时才清除确认，并同时刷新双方窗口；
  在输入提示中再次输入已出价的数额不算变化。此前这样的点击会清除确认却不刷新，玩家看起来仍已确认，交易却无法完成（UltiKits/UltiTrade#36）。

- The money and experience chat prompts refuse `NaN` and `Infinity` with `Invalid amount!`. Before,
  `NaN` was accepted as the money offer; the money transfer was then skipped while the items still moved,
  and the other player saw `NaN` (UltiKits/UltiTrade#29).
- 金币和经验的聊天输入提示会以「无效的数额」拒绝 `NaN` 和 `Infinity`。此前 `NaN` 会被接受为金币出价，完成交易时金币转账被跳过而物品照常交换，
  对方看到的是 `NaN`（UltiKits/UltiTrade#29）。

- On the large-trade confirmation page, a side offering four or more items shows three item previews
  and the "N more items" count in a slot of its own; the count used to cover the third preview, so only
  two items were visible (UltiKits/UltiTrade#22).
- 大额交易确认页面上，一方放入四个及以上物品时，会显示三个物品预览，并在单独的格子中显示「还有 N 个物品」；
  此前该提示覆盖了第三个预览，只能看到两个物品（UltiKits/UltiTrade#22）。

- The large-trade confirmation page's item previews now carry the `---Trade item---` marker line in
  their lore; it was built and then discarded (UltiKits/UltiTrade#43).
- 大额交易确认页面中预览的物品现在在描述中带有「交易物品」标记行；此前该行被生成后又被丢弃（UltiKits/UltiTrade#43）。

- A trade window always shows what both players have staked. Five of the seven ways a trade window
  opens — after the money or experience prompt times out, after a `cancel` reply to the prompt, and on
  the two large-trade confirmation paths — showed an empty trade while both stakes were still in it,
  so a player could confirm a trade whose contents they could not see (UltiKits/UltiTrade#35).
- 交易窗口始终显示双方已放入的内容。此前七种打开交易窗口的方式中有五种——金币或经验输入提示超时后、对提示回复 `cancel`
  后，以及大额交易确认的两条路径——会显示空的交易，而双方的物品实际仍在交易中，玩家可能在看不到内容的情况下确认交易（UltiKits/UltiTrade#35）。

- If a trade is cancelled while one participant cannot be found on the server, that participant's
  staked items are kept and handed back when they next join, instead of being destroyed. They are
  saved in a new table, `trade_pending_returns`; if they cannot be saved they are dropped at the
  player's last known location, and the console names the player and the items in both cases.
  At the join only what fits in the inventory is handed over; the rest stays saved, the player is
  told how many items are still kept and to free some space and rejoin, and nothing is dropped. With
  SQLite or MySQL storage a server crash during the hand-over never duplicates an item; the hand-over is
  held for the operator (see the UltiKits/UltiTrade#55 entry above); with JSON storage the list
  reaches the disk only at the next flush (`datasource.flushRate`), so a crash within that window can
  hand a stake over a second time (UltiKits/UltiTrade#32).
- 修复：交易取消时若服务器找不到一方，其押入的物品会被保存，并在其下次进服时发还，不再被销毁。物品保存在新表
  `trade_pending_returns` 中；无法保存时掉落在该玩家最后所在的位置，两种情况下控制台都会写明玩家与物品。
  进服发还时只发背包装得下的部分，其余继续保存，并告知玩家还有多少物品保留、腾出空间后重新进服领取，不会掉落在地。
  使用 SQLite 或 MySQL 存储时，发还过程中服务器崩溃不会重复物品，该次发还会被暂扣交由服主处理（见上文 UltiKits/UltiTrade#55 条目）；使用 JSON 存储时列表要到下次写盘
  （`datasource.flushRate`）才落盘，在此窗口内崩溃可能导致重复发还（UltiKits/UltiTrade#32）。
- `language: en` now applies to everything this module shows or logs: every `/trade` reply and its
  help, the trade request (clickable buttons, their hover text and the countdown BossBar), the
  request, accept, deny and cancel replies and every cancellation reason, the trade window and the
  large-trade confirmation page (titles, item names, lore, buttons, tax lines), the money and
  experience input prompts and replies, the PlaceholderAPI display values (`enabled_display`,
  `last_trade_time`, `last_trade_ago`), the command description, and the console lines. Most of this
  was fixed Chinese text in every language, although the language files already held English text for
  much of it that no code read; the console lines were fixed English text and now follow
  `language: zh` too (UltiKits/UltiTrade#16). Language keys were renamed: the few lines that used a
  Chinese sentence as their language key now use ASCII keys. If you customised this module's messages in your own language file -- a copy of an official file
  whose name starts with that file's language code and a hyphen (for example `lang/zh-myserver.yml`),
  selected with `language: zh-myserver` in `plugins/UltiTools/config.yml` -- re-apply those edits to the new
  keys; until then each renamed line shows the text of the official language the name starts with. A copy
  whose name does not start with an official language code and a hyphen is still read, but every message
  it lacks then shows in English, with one warning. An edit made directly in an official language file (`lang/en.yml`, `lang/zh.yml`) is not
  kept: the framework restores the official files at every start and on every module reload and keeps the edited file as `.bak`
  (UltiKits/UltiTools-Reborn#616).
- `language: en` 现在对本模块显示或记录的全部内容生效：`/trade` 的所有回复与帮助，交易请求（可点击按钮、按钮的悬停
  提示与倒计时 BossBar），请求、接受、拒绝与取消的回复及每一种取消原因，交易界面与大额交易确认页（标题、物品名称、
  说明、按钮、税费行），金币与经验的输入提示及回复，PlaceholderAPI 的显示值（`enabled_display`、`last_trade_time`、
  `last_trade_ago`），命令描述以及控制台日志。其中大部分原先在任何语言下都是写死的中文，而语言文件中其实已有其中许多
  内容的无人读取的英文文本；控制台日志原先写死为英文，现在也跟随 `language: zh`（UltiKits/UltiTrade#16）。语言键已改名：
  少数以中文句子作为语言键的行现在改用 ASCII 键。如果你在自己的语言文件中自定义过本模块的消息——即把官方文件复制一份，文件名以该文件的语言代码加连字符开头
  （例如 `lang/zh-myserver.yml`），并在 `plugins/UltiTools/config.yml` 中设置 `language: zh-myserver` 选择它——请把这些修改重新应用到新键上；
  在此之前，改名的行显示文件名开头那种官方语言的文本。文件名不以官方语言代码加连字符开头的副本仍会被读取，但其中缺少的消息
  都显示英文，并记录一条警告。
  直接在官方语言文件（`lang/en.yml`、`lang/zh.yml`）中做的修改不会保留：框架会在每次启动以及每次模块重载时恢复官方文件，并把修改过的文件保留为
  `.bak`（UltiKits/UltiTools-Reborn#616）。

- Reloading this module (`/ul reload UltiTrade`) now re-reads `config/trade.yml` and refreshes the
  language files, so an edited value such as `max-distance` applies without a restart. Previously
  this module's reload method replaced the framework's and only logged a line, so neither step ran.
  UltiTools 6.3.0 also reports `@ConditionalOnConfig` drift and logs its own per-module reload line
  at this point (UltiKits/UltiTrade#15).
- `/ul reload UltiTrade` now also applies `enable-money-trade`, `enable-trade-log` and
  `cleanup-interval-hours`. The module's new reload hook re-runs the Vault economy lookup, so turning
  money trading on or off takes effect without a restart, and reschedules the old-log cleanup task, so
  turning `enable-trade-log` off stops that task, turning it on starts one, and a changed interval
  replaces it. Previously the economy lookup and the cleanup task were set up only when the module
  started, so turning money trading on, and any change to the cleanup task, took effect only after a
  restart. A trade request that is already pending keeps the timeout it was sent with; a changed
  `request-timeout` applies to requests sent after the reload (UltiKits/UltiTrade#26).
- A trade in which either player still has money offered is now cancelled if money trading is not
  available at the moment the trade completes. This completion guard applies only if an unavailable
  money offer is still present; a reload withdraws such offers instead (see below). No money moves, each
  player gets back the items they offered, and both players are told that money trading is currently
  unavailable, instead of the items and experience being exchanged without the offered money. While
  money trading is unavailable, the chat amount prompt also refuses a money amount instead of accepting
  it (UltiKits/UltiTrade#26).
- `/ul reload UltiTrade` now voids the confirmations of every open trade that had one and tells both
  players to confirm again, so a trade no longer completes on terms such as `trade-tax`, `exp-tax-rate`
  or `confirm-threshold` that the reload changed after a player confirmed. A trade in which either
  player still has experience offered is likewise cancelled if `enable-exp-trade` is off when it completes,
  instead of the items being exchanged without the experience, and the chat amount prompt refuses an
  experience amount while `enable-exp-trade` is off (UltiKits/UltiTrade#26).
- `/ul reload UltiTrade` now redraws every open trade window from the reloaded configuration, so its
  title, money and experience availability and taxes match what the trade will charge. Money and
  experience offers made unavailable by the reload are withdrawn and both confirmations are cleared;
  all other offers are kept, and the trade continues for both players to confirm again. An open
  large-trade confirmation page is replaced with a trade window and the trade
  keeps running; the player confirms again from that window (UltiKits/UltiTrade#27).
- Players can no longer take the display item out of the money slot of the trade window while money
  trading is off, out of the experience slot while experience trading is off, or the glass pane out of
  an empty item slot, by clicking it. Every click in the trade window is now cancelled before its action
  runs (UltiKits/UltiTrade#25).
- `/upm uninstall UltiTrade` now runs this module's own cleanup (trade service shutdown,
  PlaceholderAPI expansion unregistration) first, then the framework's command unregistration, then
  its listener unregistration, so after the uninstall the module's commands are really removed and
  its listeners stop firing. Previously this module's unload method replaced the framework's, so both
  its commands and its listeners stayed active until the server restarted (UltiKits/UltiTrade#15).
- Taking a placed item back out of the trade window no longer destroys it when the acting player's
  inventory is completely full: whatever does not fit is now dropped at that player's feet, the same
  overflow handling a cancelled or completed trade already uses when it returns items. Previously the
  item was silently destroyed while the slot reverted to its glass-pane placeholder in both trade
  windows as if the removal had succeeded (UltiKits/UltiTrade#20).
- A stained glass pane that a player placed into one of their own trade slots is no longer destroyed
  when another item is placed over it, and can now be taken back out at all. Which action a click on
  an own item slot performs is now read from the offer the trade session holds, not from the material
  of the item drawn in that slot, so a pane the player offered is no longer mistaken for the
  empty-slot placeholder. Clicking an own slot that already holds an offer while holding an item now
  swaps them: the held item takes the slot and the stored offer returns to the player, dropping at
  their feet if it does not fit. Previously that click destroyed a stored pane outright, and for any
  other stored item it took the item back while leaving the held item on the cursor
  (UltiKits/UltiTrade#31).
- Stopping the server, or uninstalling this module, no longer destroys the items staked in trades that
  are still open. Every stake is now returned — to the player's inventory, or at their feet if it does
  not fit — before anything else happens, and each open trade is closed independently of the others.
  Previously the first thing a cancellation did was schedule the trade-log write, which a stopping
  server refuses; that refusal ended the cancellation before a single item had been returned and
  skipped every remaining trade, and it was reported on the console as this module failing to
  unregister rather than as items being lost. The cancellation is still recorded: when no background
  task can be scheduled, the log entry is written directly instead of being dropped
  (UltiKits/UltiTrade#34).
- The trade log now records the amounts that were actually staked. A stack delivered into an inventory
  that already held a partial stack of the same material was rewritten by that merge, so a trade of 64
  diamonds into an inventory holding 60 was logged as 60 (UltiKits/UltiTrade#37).
- A click in a trade window from anyone other than the two traders is refused. It was handled as though
  it came from the second trader, so a third player who had been shown the window by another plugin
  received that trader's staked item (UltiKits/UltiTrade#38).
- An item can be staked in a trade at all. Every click whose slot belonged to the acting player's own
  inventory was refused, and a click there is the only way a player can lift an item onto the cursor
  while the trade window is open — which is what the slot the item goes into reads. No item could ever
  be offered, by any player, since this module's first release. A drag confined to the player's own
  inventory was refused for the same reason one layer over, taking their own inventory away from them
  while a trade was open. The trade window and the confirmation preview now govern their own slots only.
  Three actions stay refused from an own inventory slot, because they are not confined to the slot
  clicked and would reach into the window: a shift-click, a double-click collect, and an action the
  server reports as unknown (UltiKits/UltiTrade#39).
- 重载本模块（`/ul reload UltiTrade`）现在会重新读取 `config/trade.yml` 并刷新语言文件，修改后的
  `max-distance` 等配置无需重启即可生效。此前本模块的重载方法替换了框架的重载方法且只输出一行日志，
  这两步都不会执行。UltiTools 6.3.0 还会在此时报告 `@ConditionalOnConfig` 漂移并输出框架自身的
  模块重载日志（UltiKits/UltiTrade#15）。
- `/ul reload UltiTrade` 现在还会应用 `enable-money-trade`、`enable-trade-log` 和 `cleanup-interval-hours`。
  本模块新增的重载钩子会重新查找 Vault 经济提供者，使开启或关闭金币交易无需重启即可生效；并重新调度旧日志
  清理任务，使关闭 `enable-trade-log` 后该任务停止、开启后启动一个任务、修改间隔后以新间隔替换。此前经济
  提供者查找与清理任务只在模块启动时设置，因此开启金币交易以及对清理任务的任何修改都要重启后才生效。已发出的
  待处理交易请求保持其发出时的超时时间；修改后的 `request-timeout` 只对重载之后发出的请求生效（UltiKits/UltiTrade#26）。
- 若交易中任一方仍有金币出价，而在交易完成的那一刻金币交易不可用，该交易现在会被取消。这一完成阶段的保护
  只适用于届时仍有不可用金币出价的情况；重载会改为撤回此类出价（见下文）。不转移任何金币，双方各自
  取回自己放入的物品，并被告知金币交易当前不可用，而不是在不支付所出金币的情况下交换物品与经验。金币交易
  不可用时，聊天输入金额提示也会拒绝金币数额，而不是接受它（UltiKits/UltiTrade#26）。
- `/ul reload UltiTrade` 现在会清除所有已有确认的进行中交易的确认状态，并提示双方重新确认，因此交易不会再按
  玩家确认后被重载修改的条款（如 `trade-tax`、`exp-tax-rate`、`confirm-threshold`）完成。同样，若任一方仍有
  经验出价，而交易完成时 `enable-exp-trade` 已关闭，该交易会被取消，而不是在不转移经验的情况下交换物品；
  `enable-exp-trade` 关闭时，聊天输入提示也会拒绝经验数额（UltiKits/UltiTrade#26）。
- `/ul reload UltiTrade` 现在会按重载后的配置重绘所有已打开的交易界面，使其标题、金币与经验交易的可用状态和税率
  与交易实际收取的一致。重载使之不可用的金币与经验出价会被撤回，双方的确认被清除；其余出价保留，交易继续，
  双方需重新确认。已打开的大额交易确认页会被替换为交易界面，交易继续进行，
  玩家需在该界面重新确认（UltiKits/UltiTrade#27）。
- 玩家不再能通过点击，在金币交易关闭时从交易界面的金币栏、在经验交易关闭时从经验栏取走展示物品，或从空物品栏
  取走玻璃板。交易界面中的每次点击现在都会先被取消，再执行对应操作（UltiKits/UltiTrade#25）。
- `/upm uninstall UltiTrade` 现在会先执行本模块自身的清理（关闭交易服务、注销 PlaceholderAPI 扩展），
  再由框架注销命令，最后注销监听器，因此卸载后本模块的命令会被真正移除，其监听器也不再触发。此前本模块
  的卸载方法替换了框架的卸载方法，因此其命令和监听器都会一直保持生效，直到服务器重启
  （UltiKits/UltiTrade#15）。
- 从交易界面取回已放入的物品时，若操作玩家的背包已完全装满，该物品不再被销毁：装不下的部分现在会掉落在该玩家
  脚下，与取消或完成交易时返还物品所用的溢出处理一致。此前该物品会被静默销毁，而双方交易界面中的该格子仍会恢复
  为玻璃板占位符，仿佛取回成功（UltiKits/UltiTrade#20）。
- 玩家放入自己交易格的染色玻璃板，在其上放置其他物品时不再被销毁，并且现在可以被取回。点击自己的物品格时执行
  哪种操作，现在依据交易会话中记录的出价判断，而不再依据该格所绘制物品的材质，因此玩家出价的玻璃板不会再被误认
  为空格占位符。手持物品点击自己已有出价的格子现在会交换：手持物品放入该格，原有出价返还给玩家，装不下则掉落在
  其脚下。此前这一点击会直接销毁存放的玻璃板；对其他物品则是取回该物品、而手持物品仍留在光标上
  （UltiKits/UltiTrade#31）。
- 关闭服务器或卸载本模块，不再销毁仍在进行中的交易里已放入的物品。现在每份出价都会先返还给玩家（放不下则掉落
  在其脚下），之后才执行其他步骤，并且每笔进行中的交易互相独立地关闭。此前取消交易的第一步是调度交易日志写入，
  而正在关闭的服务器会拒绝该调度：这一异常使取消在任何物品返还之前就结束，并跳过其余所有交易，而控制台只报告
  本模块注销失败，而非物品丢失。取消记录仍会保留：在无法调度后台任务时，日志条目会直接写入而不是被丢弃
  （UltiKits/UltiTrade#34）。
- 交易日志现在记录实际放入的数量。此前将一组物品交付到已有同材质零散堆叠的背包时，该合并会改写这组物品本身，
  因此向已有 60 个钻石的背包交易 64 个钻石会被记录为 60（UltiKits/UltiTrade#37）。
- 交易界面中来自两名交易者以外任何人的点击都会被拒绝。此前这类点击会被当作第二名交易者的点击处理，因此被其他
  插件展示了该界面的第三名玩家会拿到该交易者已放入的物品（UltiKits/UltiTrade#38）。
- 现在终于可以把物品放入交易。此前所有落在操作玩家自身背包内的点击都会被拒绝，而在交易界面打开时，点击自身背包是
  玩家把物品提到光标上的唯一途径，物品格恰恰只读取光标。因此自本模块首个版本起，任何玩家都无法放入任何物品。仅在
  玩家自身背包内进行的拖拽也因同样的原因（只是层级不同）被拒绝，使玩家在交易期间无法整理自己的背包。交易界面与确认
  预览界面现在只管辖各自窗口内的格位。以下三种操作从自身背包格发起时仍会被拒绝，因为它们并不局限于所点击的那一格，
  会伸进窗口内：Shift 点击、双击收集，以及服务器报告为未知的操作（UltiKits/UltiTrade#39）。
- This module now loads on a server without PlaceholderAPI installed. The module main class carried
  a field typed directly as `TradePlaceholderExpansion` (a PlaceholderAPI type), so the framework's
  container threw `NoClassDefFoundError` while autowiring the module and the whole module failed to
  load — trading, not just placeholders, was unavailable, present since the module's initial commit
  (UltiKits/UltiTrade#48).
- 本模块现在可以在没有安装 PlaceholderAPI 的服务器上加载。此前模块主类的一个字段直接以 `TradePlaceholderExpansion`
  （一个 PlaceholderAPI 类型）声明，框架容器在自动装配本模块时会抛出 `NoClassDefFoundError`，导致整个模块加载失败——
  不仅是变量功能，交易功能本身也一并不可用；此缺陷自本模块首个提交起就存在（UltiKits/UltiTrade#48）。
- This module now loads on a server without Vault installed. `TradeService`'s economy field and
  `getEconomy()`'s return type were typed directly as `net.milkbowl.vault.economy.Economy`, and this
  module never declared Vault as a dependency (not even a soft one) in `plugin.yml`, so nothing
  guaranteed Vault's absence was handled — the same crash shape as #48, for a different soft
  dependency, found by a sweep for the same defect class (UltiKits/UltiTrade#49).
- 本模块现在可以在没有安装 Vault 的服务器上加载。此前 `TradeService` 的经济字段与 `getEconomy()` 的返回值类型都直接
  声明为 `net.milkbowl.vault.economy.Economy`，而本模块的 `plugin.yml` 从未把 Vault 声明为依赖（甚至连软依赖都没有），
  因此没有任何机制保证缺少 Vault 时的行为——与 #48 崩溃形状相同，只是软依赖不同，由针对同一缺陷类的普查发现
  （UltiKits/UltiTrade#49）。
- Dying while viewing the large-trade confirmation page now cancels the trade, as do other terminal
  closes described below. Pressing Esc or clicking the page's Cancel (back) button only returns to the
  trade window, keeping the trade and staked items. Paper closes the page on death with
  `InventoryCloseEvent.Reason.DEATH`, which used to be
  treated the same as the module's own close (reload, completion, cancellation) and silently left
  the trade running with no window for either player, holding both stakes until someone ran the
  cancel command by hand.
- 现在在查看大额交易确认页面时死亡会取消交易，下文所述的其他终止性关闭也一样。按 Esc 或点击页面的取消（返回）按钮
  只会回到交易窗口，交易和押入物品均保留。此前 Paper 以 `InventoryCloseEvent.Reason.DEATH`
  关闭该页面时，会被当作模块自身的关闭（重载、完成、取消）处理，交易会悄悄保持进行、双方都没有窗口，两方的出价也一直
  被占用，直到有人手动运行取消命令。
- Every other reason the server, not this module, can close the large-trade confirmation page for now
  cancels the trade the same way `DEATH` already did: disconnecting, a teleport (on a server old enough
  to still send it — deprecated since Paper 1.21.10, which no longer fires it for a normal teleport),
  the chunk unloading, the server
  otherwise revoking access, or an unrecognised reason. Before this, only `DEATH` cancelled the trade;
  every one of these left it running with both stakes locked and no window for either participant, until
  someone ran the cancel command by hand. A close this module or a reload causes itself (`PLUGIN`,
  `OPEN_NEW`) is unchanged — it never cancels the trade, since the code that caused it already owns the
  session's next state (an unmarked close from another plugin cancels the trade, as described above).
- 现在服务器（而非本模块）出于其他任何原因关闭大额交易确认页面时，都会像 `DEATH` 一样取消交易：断线、传送（仅限仍会
  发送该原因的旧版本服务端——Paper 自 1.21.10 起已弃用该原因，普通传送不再触发关闭）、所在区块被卸载、
  服务器出于其他原因收回了访问权限，或是一个未识别的原因。此前只有
  `DEATH` 会取消交易；以上任何一种都会让交易悄悄保持进行、双方都没有窗口、两方出价被一直占用，直到有人手动运行
  取消命令。本模块自身或重载引发的关闭（`PLUGIN`、`OPEN_NEW`）行为不变——它们从不取消交易，因为引发关闭的代码
  本身已经掌管了会话的下一个状态（其他插件引发的未标记关闭则会取消交易，见上文）。
- Every other place this module opens a trade window now recovers the same way the large-trade
  confirmation page already did: a refused `InventoryOpenEvent` returns `null` from
  `HumanEntity#openInventory` rather than throwing, and none of the six other call sites checked for
  it, so an unrelated plugin could leave a player with no window at all while their session kept
  running and, in three of the six, before either side had staked anything, with no way back short
  of a manual cancel. Starting a trade whose first player's own window is refused now cancels that
  still-empty session immediately, without ever showing the second player a window for a trade the
  first never really joined; a refused reopen after a timeout, after answering an amount prompt, or
  after a session-move both-windows redraw all now fall back to cancelling that trade the same way
  (UltiKits/UltiTrade#47 review).
- 本模块中打开交易窗口的其余每一处，现在都采用大额交易确认页面已经使用的同一种恢复方式：`InventoryOpenEvent`
  被拒绝时，`HumanEntity#openInventory` 返回的是 `null` 而不是抛出异常，此前其余六处调用均未检查这一点，导致其他
  插件可能让玩家完全没有窗口，而其会话仍在继续运行——六处中有三处发生在双方都尚未压上任何出价时，且都只能靠手动
  取消才能恢复。现在，若开始一笔交易时第一位玩家自己的窗口被拒绝，会立即取消这个仍为空的会话，不会再让第二位
  玩家看到一个对方从未真正加入的交易窗口；超时后的重新打开、回答金额提示后的重新打开，以及会话转移后双方窗口的
  重绘，若被拒绝也都会同样地取消该笔交易（UltiKits/UltiTrade#47 复查）。

- `plugin.yml` now declares `softdepend: [ PlaceholderAPI, Vault ]`. Both integrations remain optional;
  the module loads without either installed (`UltiKits/UltiTrade#48`, `#49`).
- `plugin.yml` 现在声明 `softdepend: [ PlaceholderAPI, Vault ]`。两项集成仍为可选；未安装其中任一插件时，
  本模块仍可加载（`UltiKits/UltiTrade#48`、`#49`）。

### Removed

- Seven language entries no code ever read: `confirm_required`, `confirmed`, `confirmation_cancelled`,
  `request_expired`, `trade_started`, `gui_status_confirmed`, `gui_status_pending`. Removing them changes
  nothing players see.
- 移除七个从未有代码读取的语言条目：`confirm_required`、`confirmed`、`confirmation_cancelled`、`request_expired`、
  `trade_started`、`gui_status_confirmed`、`gui_status_pending`。移除它们不会改变玩家看到的任何内容。

- The module's own reload console line on `/ul reload UltiTrade` (a Chinese sentence meaning
  "UltiTrade config reloaded!", printed in Chinese under either `language` setting), and the
  never-consulted `trade_reloaded` language key that described it. UltiTools 6.3.0 logs one reload line per module
  (`Module 'UltiTrade' reloaded.`) (UltiKits/UltiTrade#15).
- The `trade-timeout` setting in `config/trade.yml`. It never took effect in any version: nothing
  read it, and an open trade window has no time limit at all — it ends only when a player cancels,
  both players confirm, a player quits or a player closes the window. A pending trade *request*
  still expires after `request-timeout` seconds; that setting is unchanged. Removing the setting
  does not reject the feature it described: a time limit for an open trade window is kept on
  record as a feature request, UltiKits/UltiTrade#41 (UltiKits/UltiTrade#18).
- The six settings `messages.toggle-on`, `messages.toggle-off`, `messages.block-success`,
  `messages.unblock-success`, `messages.already-blocked` and `messages.not-blocked` in
  `config/trade.yml`. None of them ever took effect in any version: the commands they describe sent
  fixed text of their own, so editing them never changed what a player saw. Those replies now come
  from the language file (see `### Changed`). To customise them, copy the official language file to one
  whose name starts with its language code and a hyphen (for example `lang/en-myserver.yml`), edit the
  replies there and set `language: en-myserver` in `plugins/UltiTools/config.yml`; an edit made in the
  official file itself is restored at the next start or module reload (UltiKits/UltiTools-Reborn#616). The seven other `messages.*` settings are read and are unchanged
  (UltiKits/UltiTrade#17).
- 移除本模块在 `/ul reload UltiTrade` 时输出的"UltiTrade 配置已重载！"控制台行，以及未被使用的
  `trade_reloaded` 语言键。UltiTools 6.3.0 会为每个模块输出一行重载日志（UltiKits/UltiTrade#15）。
- 移除 `config/trade.yml` 中的 `trade-timeout` 设置项。它在任何版本中都从未生效：没有任何代码读取它，而已打开的
  交易窗口根本没有时间限制——只有玩家取消、双方确认、一方退出或关闭窗口时才会结束。待处理的交易*请求*仍会在
  `request-timeout` 秒后过期，该设置项不变。移除该设置项并不代表否决它所描述的功能：为已打开的交易窗口设置时间
  限制已作为功能请求 UltiKits/UltiTrade#41 留档（UltiKits/UltiTrade#18）。
- 移除 `config/trade.yml` 中的六个设置项 `messages.toggle-on`、`messages.toggle-off`、`messages.block-success`、
  `messages.unblock-success`、`messages.already-blocked` 和 `messages.not-blocked`。它们在任何版本中都从未生效：
  它们所描述的命令一直发送自己固定的文本，修改这些设置项从未改变玩家看到的内容。这些回复现在来自语言文件
  （见 `### Changed`）。要自定义这些回复，请把官方语言文件复制为以其语言代码加连字符开头的文件（例如 `lang/zh-myserver.yml`），
  在副本中修改，并在 `plugins/UltiTools/config.yml` 中设置 `language: zh-myserver`；直接修改官方文件的改动会在下次启动或模块重载时被恢复
  （UltiKits/UltiTools-Reborn#616）。其余七个 `messages.*` 设置项会被读取，保持不变（UltiKits/UltiTrade#17）。
