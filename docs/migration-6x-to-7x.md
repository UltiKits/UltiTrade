# Upgrading UltiTrade from 6.x to 7.x

## Before upgrading

- Finish active trades and stop the server, and every other server that shares the database. Only then back up the
  module's database or JSON files and the corresponding player data together: while a server runs, the newest data may
  not be in the files yet. SQLite data is in `plugins/UltiTools/sqliteDB/UltiTrade.db`, JSON data in
  `plugins/UltiTools/data/UltiTrade/`. If `UltiTrade.db-wal` is still beside the SQLite file after the stop, copy it too.
  With MySQL, export the database, for example with `mysqldump`. To roll back, restore the same set of pre-upgrade
  backups; do not mix snapshots or assume older servers can read items saved by newer ones.
  请先结束所有交易，停止服务器以及共用数据库的其他服务器，再一起备份本模块的数据库或 JSON 文件和玩家数据：服务器运行时，最新的数据
  可能还没有写进这些文件。SQLite 数据在 `plugins/UltiTools/sqliteDB/UltiTrade.db`，JSON 数据在 `plugins/UltiTools/data/UltiTrade/`。
  停服后 SQLite 文件旁边仍有 `UltiTrade.db-wal` 的，也一起复制。使用 MySQL 时，请导出数据库，例如用 `mysqldump`。
  如需回退，请恢复同一批升级前的备份，不要混用不同时间的备份；旧版服务器不一定能读取新版保存的物品。
- Where earlier versions left pending item returns whose delivery tokens were recorded in player
  data, have players claim those items on the original server before upgrading, or reconcile the
  pending rows and player data there first. On a different server, a missing player marker does not
  prove that the items were never delivered.

## Known limitations

- If another plugin directly replaces an amount form with a Paper dialog, no close signal is sent for
  the form. The trade returns to its main window at the 200-tick input deadline if it is still active.
- A stake may be lost if the server stops with storage unavailable and the recipient offline. If a
  pending return did not commit and storage remains unreadable through shutdown or unload, the stake
  is also lost when its owner has rejoined: the module cannot safely rule out a committed return
  and does not give a second one. The ERROR log records the source, original owner, recipient and all
  serialized items. Reconcile the storage
  and actual deliveries before replacing items; the log is not a backup or an automatic recovery
  queue ([UltiTrade #104](https://github.com/UltiKits/UltiTrade/issues/104)).
- Overflow from a full inventory still drops at the player's feet. If another plugin cancels the `ItemSpawnEvent`,
  the items are saved for that player and handed over at a later join; up to 4.0.0, and in 6.x, they disappeared.
- Normal pending item collection is unchanged. On a failed claim the existing rollback removes
  the same kind and quantity of items, not the specific slots that received them. Whether a failed
  claim can undo the wrong slot or affect the total has not been verified with a fault-injection
  comparison; do not assume the slots return to their original layout.

## Moving customized messages

Copy only the entries you changed from your old `lang/` file into
`plugins/UltiTools/pluginConfig/UltiTrade/messages/<locale>.yml`. Use the new keys below,
convert `&` formatting to MiniMessage tags and replace `{NAME}` with `<name>` as listed.
Old language overrides are not imported automatically. Reload the module with `/ul reload UltiTrade`.
To change the framework language settings, use a full `/ul reload` instead.

The title and seven message values in `config/trade.yml` are no longer rewritten on start or reload.
If a value is missing or matches a shipped default, the module shows it in the recipient's language
(with `language: auto`); customized values still support `&` colors and `{PLAYER}` where applicable.

The table keeps the old text for reference. Do not copy these retired keys:

- `trade.input.cancel`, `trade.trade.ended`: the form replaces the chat prompt and ignores stale replies.
- `trade.cancel.reason_reload_window_failed`: a refused replacement main window uses `trade.cancel.reason_window_refused`.
- `trade.item.details`, `trade.item.enchantments`, `trade.item.durability`, `trade.item.unbreakable`,
  `trade.item.custom_model`, `trade.item.flags`: offers retain the item's original tooltip.
- `trade.log.config_default_save_failed`: startup and reload no longer save localized defaults.
- `trade.log.success_particle_missing`, `trade.log.fail_particle_missing`: effects use the target
  platform's native particles rather than compatibility aliases.
- `trade.log.cleanup_not_scheduled`: the framework owns the cleanup task and cancels it on unload.
- `trade.startup.framework_too_old`, `trade.startup.version_unknown`: removed in 4.0.0 with the module's own
  version check. The framework refuses a module whose `api-version` it does not meet.

| New key | Placeholders | Old Chinese | Old English |
| --- | --- | --- | --- |
| `trade.trade.enabled` | — | `UltiTrade 已启用！` | `UltiTrade enabled!` |
| `trade.trade.disabled` | — | `UltiTrade 已禁用！` | `UltiTrade disabled!` |
| `trade.request.timeout` | — | `&c交易请求已超时！` | `&cTrading request has timed out!` |
| `trade.message.request_sent` | `<player>` | `&a已向 &f{PLAYER} &a发送交易请求！` | `&aTrade request sent to &f{PLAYER}&a!` |
| `trade.message.request_received` | `<player>` | `&e{PLAYER} &f请求与你交易！输入 /trade accept 接受` | `&e{PLAYER} &fwants to trade with you! Type /trade accept to accept` |
| `trade.message.trade_disabled` | — | `&c对方已关闭交易功能！` | `&cThat player has trading disabled!` |
| `trade.message.player_blocked` | — | `&c对方已将你加入黑名单！` | `&cThat player has blocked you!` |
| `trade.request.denied` | `<player>` | `&c{PLAYER} 拒绝了你的交易请求！` | `&c{PLAYER} denied your trading request!` |
| `trade.window.timeout_started` | `<seconds>` | `&e本次交易将在 {SECONDS} 秒后关闭，修改出价不会重置计时。` | `&eThis trade will close after {SECONDS} seconds. Changing offers does not restart the timer.` |
| `trade.window.timeout_warning` | `<seconds>` | `&e本次交易将在 {SECONDS} 秒后关闭，请在到期前确认或取消。` | `&eThis trade closes in {SECONDS} seconds. Confirm or cancel before time runs out.` |
| `trade.cancel.reason_window_timeout` | — | `交易窗口已达到时限；未转移任何东西` | `trade window time limit reached; nothing was transferred` |
| `trade.log.window_timeout_failed` | — | `检查或取消超时交易失败；继续处理其余交易。` | `Could not check or cancel a timed-out trade; continuing with the remaining trades.` |
| `trade.trade.complete` | — | `&a交易完成！` | `&aTrade completed!` |
| `trade.trade.cancelled` | — | `&c交易已取消！` | `&cTrade cancelled!` |
| `trade.already.trading` | — | `&c你已经在交易中！` | `&cYou are already trading!` |
| `trade.target.trading` | `<player>` | `&c{PLAYER} 正在交易中！` | `&c{PLAYER} is currently trading!` |
| `trade.no.pending_request` | — | `&c没有待处理的交易请求！` | `&cNo pending trade request!` |
| `trade.player.offline` | — | `&c对方已离线！` | `&cThe other player is offline!` |
| `trade.trade.toggle_on` | — | `&a已开启交易功能！` | `&aTrade enabled!` |
| `trade.trade.toggle_off` | — | `&e已关闭交易功能！` | `&eTrade disabled!` |
| `trade.block.success` | `<player>` | `&a已将 {PLAYER} 添加到交易黑名单！` | `&aAdded {PLAYER} to your trade blacklist!` |
| `trade.unblock.success` | `<player>` | `&a已将 {PLAYER} 从交易黑名单移除！` | `&aRemoved {PLAYER} from your trade blacklist!` |
| `trade.already.blocked` | `<player>` | `&c{PLAYER} 已在黑名单中！` | `&c{PLAYER} is already in your blacklist!` |
| `trade.not.blocked` | `<player>` | `&c{PLAYER} 不在黑名单中！` | `&c{PLAYER} is not in your blacklist!` |
| `trade.settings.busy` | — | `&c你的交易设置正在保存中，请稍后重试。` | `&cYour trade settings are being saved right now; please try again in a moment.` |
| `trade.settings.not_saved` | — | `&c无法保存你的交易设置，未做任何修改。请稍后重试。` | `&cYour trade settings could not be saved; nothing was changed. Please try again later.` |
| `trade.other.confirmed` | `<player>` | `&a{PLAYER} 已确认交易！` | `&a{PLAYER} has confirmed the trade!` |
| `trade.money.set` | `<amount>` | `&a已设置交易金币: &e{AMOUNT}` | `&aMoney set to: &e{AMOUNT}` |
| `trade.exp.set` | `<amount>` | `&a已设置交易经验: &e{AMOUNT}` | `&aExperience set to: &e{AMOUNT}` |
| `trade.insufficient.money` | — | `&c余额不足！` | `&cInsufficient balance!` |
| `trade.insufficient.exp` | — | `&c经验不足！` | `&cInsufficient experience!` |
| `trade.invalid.amount` | — | `&c无效的数额！` | `&cInvalid amount!` |
| `trade.amount.negative` | — | `&c数额不能为负数！` | `&cAmount cannot be negative!` |
| `trade.gui.your_items` | — | `&a你的物品` | `&aYour Items` |
| `trade.gui.their_items` | — | `&b对方物品` | `&bTheir Items` |
| `trade.gui.confirm` | — | `&a确认交易` | `&aConfirm Trade` |
| `trade.gui.cancel` | — | `&c取消交易` | `&cCancel Trade` |
| `trade.gui.your_money` | — | `&6你的金币` | `&6Your Money` |
| `trade.gui.their_money` | — | `&6对方金币` | `&6Their Money` |
| `trade.gui.your_exp` | — | `&a你的经验` | `&aYour Experience` |
| `trade.gui.their_exp` | — | `&a对方经验` | `&aTheir Experience` |
| `trade.item.enchantments` | — | `&d附魔:` | `&dEnchantments:` |
| `trade.item.durability` | `<current>`, `<max>` | `&7耐久度: {CURRENT}/{MAX}` | `&7Durability: {CURRENT}/{MAX}` |
| `trade.item.unbreakable` | — | `&9无法破坏` | `&9Unbreakable` |
| `trade.item.custom_model` | `<id>` | `&7自定义模型: {ID}` | `&7Custom Model: {ID}` |
| `trade.input.money_prompt` | — | `&6请在聊天框中输入要交易的金币数量：` | `&6Enter the amount of money to trade:` |
| `trade.input.exp_prompt` | — | `&a请在聊天框中输入要交易的经验值：` | `&aEnter the amount of experience to trade:` |
| `trade.input.cancel` | — | `&7(输入 'cancel' 取消)` | `&7(Type 'cancel' to cancel)` |
| `trade.input.cancelled` | — | `&e已取消输入` | `&eInput cancelled` |
| `trade.command.help.header` | — | `&6=== UltiTrade 帮助 ===` | `&6=== UltiTrade Help ===` |
| `trade.command.help.request` | — | `&e/trade <玩家>&f - 发起交易请求` | `&e/trade <player>&f - Send a trade request` |
| `trade.command.help.accept` | — | `&e/trade accept&f - 接受交易请求` | `&e/trade accept&f - Accept a trade request` |
| `trade.command.help.deny` | — | `&e/trade deny&f - 拒绝交易请求` | `&e/trade deny&f - Deny a trade request` |
| `trade.command.help.cancel` | — | `&e/trade cancel&f - 取消当前交易` | `&e/trade cancel&f - Cancel current trade` |
| `trade.command.help.toggle` | — | `&e/trade toggle&f - 开启/关闭交易功能` | `&e/trade toggle&f - Toggle trading on/off` |
| `trade.command.help.block` | — | `&e/trade block <玩家>&f - 屏蔽指定玩家` | `&e/trade block <player>&f - Block a player` |
| `trade.command.help.unblock` | — | `&e/trade unblock <玩家>&f - 取消屏蔽玩家` | `&e/trade unblock <player>&f - Unblock a player` |
| `trade.player.not_found` | `<player>` | `&c玩家 {PLAYER} 不在线！` | `&cPlayer {PLAYER} is not online!` |
| `trade.cannot.trade_self` | — | `&c不能和自己交易！` | `&cYou cannot trade with yourself!` |
| `trade.too.far_away` | — | `&c距离太远，无法交易！` | `&cToo far away to trade!` |
| `trade.cross.world_disabled` | — | `&c不能跨世界交易！` | `&cCross-world trading is disabled!` |
| `trade.command.description` | — | `玩家交易系统` | `Player trading system` |
| `trade.not.trading` | — | `&c你当前没有在交易！` | `&cYou are not trading right now!` |
| `trade.block.player_offline` | `<player>` | `&c玩家 {PLAYER} 不在线！无法添加到黑名单。` | `&cPlayer {PLAYER} is not online! Cannot add them to the blacklist.` |
| `trade.cannot.block_self` | — | `&c不能将自己添加到黑名单！` | `&cYou cannot add yourself to the blacklist!` |
| `trade.block.success_hint` | — | `&7该玩家将无法向你发送交易请求。` | `&7That player can no longer send you trade requests.` |
| `trade.unblock.player_offline` | `<player>` | `&c玩家 {PLAYER} 不在线！无法从黑名单移除。` | `&cPlayer {PLAYER} is not online! Cannot remove them from the blacklist.` |
| `trade.command.help.status` | `<status>` | `&7交易状态: {STATUS}` | `&7Trade status: {STATUS}` |
| `trade.command.help.status_on` | — | `&a已开启` | `&aenabled` |
| `trade.command.help.status_off` | — | `&c已关闭` | `&cdisabled` |
| `trade.sender.trade_disabled` | — | `&c你已关闭交易功能！使用 /trade toggle 开启` | `&cYou have trading turned off! Use /trade toggle to turn it on` |
| `trade.you.blocked_target` | `<player>` | `&c你已将 {PLAYER} 加入黑名单！` | `&cYou have blocked {PLAYER}!` |
| `trade.request.already_sent` | — | `&c你已经向该玩家发送过交易请求了！` | `&cYou have already sent this player a trade request!` |
| `trade.request.received_clickable` | `<player>` | `&e{PLAYER} &f请求与你交易！ ` | `&e{PLAYER} &fwants to trade with you! ` |
| `trade.request.accept_button` | — | `&a[接受]` | `&a[Accept]` |
| `trade.request.accept_hover` | — | `&a点击接受交易请求` | `&aClick to accept the trade request` |
| `trade.request.deny_button` | — | `&c [拒绝]` | `&c [Deny]` |
| `trade.request.deny_hover` | — | `&c点击拒绝交易请求` | `&cClick to deny the trade request` |
| `trade.bossbar.request` | `<player>`, `<seconds>` | `&e{PLAYER} 请求与你交易 (剩余 {SECONDS}秒)` | `&e{PLAYER} wants to trade with you ({SECONDS}s left)` |
| `trade.request.denied_self` | — | `&e已拒绝交易请求！` | `&eTrade request denied!` |
| `trade.reconfirm.after_reload` | — | `&e交易配置已重载，请重新确认交易。` | `&eThe trade configuration was reloaded; please confirm the trade again.` |
| `trade.cancel.reason_shutdown` | — | `插件关闭` | `plugin shutting down` |
| `trade.cancel.reason_player_offline` | — | `玩家离线` | `player offline` |
| `trade.cancel.reason_money_unavailable` | — | `金币交易当前不可用` | `money trading is currently unavailable` |
| `trade.cancel.reason_exp_unavailable` | — | `经验交易当前不可用` | `experience trading is currently unavailable` |
| `trade.cancel.reason_insufficient_money` | `<player>` | `{PLAYER} 余额不足` | `{PLAYER} has insufficient balance` |
| `trade.cancel.reason_money_withdraw_refused` | `<player>` | `{PLAYER} 的余额在交易完成前发生了变化；未转移任何东西` | `{PLAYER}'s balance changed before the trade completed; nothing was transferred` |
| `trade.cancel.reason_money_deposit_refused` | `<player>` | `无法向 {PLAYER} 付款；未转移任何东西` | `the money could not be paid to {PLAYER}; nothing was transferred` |
| `trade.cancel.reason_money_not_restored` | — | `金币无法结算，且之后有余额未能恢复；物品已退回原主，已通知管理员修正余额` | `the money could not be settled, and a balance could not be restored afterwards; the items went back to their owners, and an operator has been notified to correct the balance` |
| `trade.log.trade_money_refund_failed` | `<player>`, `<uuid>`, `<other>`, `<other_uuid>`, `<amount>`, `<currency>` | `{PLAYER}（{UUID}）与 {OTHER}（{OTHER_UUID}）之间的交易已取消，但扣除的 {AMOUNT} {CURRENCY} 未能退还给 {PLAYER}：请手动将这笔钱还给 {PLAYER}` | `A trade between {PLAYER} ({UUID}) and {OTHER} ({OTHER_UUID}) was cancelled, but {AMOUNT} {CURRENCY} taken could not be given back to {PLAYER}: give {PLAYER} that amount back by hand` |
| `trade.log.trade_money_takeback_failed` | `<player>`, `<uuid>`, `<other>`, `<other_uuid>`, `<amount>`, `<currency>` | `{PLAYER}（{UUID}）与 {OTHER}（{OTHER_UUID}）之间的交易已取消，但已支付的 {AMOUNT} {CURRENCY} 未能从 {PLAYER} 收回：{PLAYER} 仍持有这笔钱，请手动收回` | `A trade between {PLAYER} ({UUID}) and {OTHER} ({OTHER_UUID}) was cancelled, but {AMOUNT} {CURRENCY} already paid could not be taken back from {PLAYER}: {PLAYER} keeps that amount; take it back by hand` |
| `trade.log.trade_money_withdraw_threw` | `<amount>`, `<player>` | `结果未知：交易扣除 {AMOUNT}（来自 {PLAYER}）时出错，交易按未扣除处理，但经济插件可能已经扣除。请检查 {PLAYER} 的余额是否有 {AMOUNT} 的变动` | `Outcome unknown: taking {AMOUNT} from {PLAYER} for a trade failed with an error, so the trade treats it as not taken, but the economy may have taken it. Check {PLAYER}'s balance for {AMOUNT}` |
| `trade.log.trade_money_deposit_threw` | `<amount>`, `<player>` | `结果未知：交易支付 {AMOUNT} 给 {PLAYER} 时出错，交易按未支付处理，但经济插件可能已经支付。请检查 {PLAYER} 的余额是否有 {AMOUNT} 的变动` | `Outcome unknown: paying {AMOUNT} to {PLAYER} for a trade failed with an error, so the trade treats it as not paid, but the economy may have paid it. Check {PLAYER}'s balance for {AMOUNT}` |
| `trade.cancel.reason_insufficient_exp` | `<player>` | `{PLAYER} 经验不足` | `{PLAYER} has insufficient experience` |
| `trade.cancel.reason_exp_unreadable` | `<player>` | `{PLAYER} 的经验过高，无法精确计算` | `{PLAYER}'s experience is too high to be counted exactly` |
| `trade.cancel.reason_player_cancelled` | `<player>` | `{PLAYER} 取消了交易` | `{PLAYER} cancelled the trade` |
| `trade.cancel.reason_reload_window_failed` | — | `重载未能重绘确认页面` | `the reload could not redraw a confirmation page` |
| `trade.cancel.reason_window_refused` | — | `无法显示交易窗口` | `a trade window could not be shown` |
| `trade.gui.title` | `<player>` | `&6与 {PLAYER} 交易` | `&6Trade with {PLAYER}` |
| `trade.gui.money_click` | — | `&7点击修改金额` | `&7Click to change the amount` |
| `trade.gui.tax_rate` | `<rate>` | `&e税率: {RATE}` | `&eTax rate: {RATE}` |
| `trade.gui.tax` | `<amount>` | `&c税金: {AMOUNT}` | `&cTax: {AMOUNT}` |
| `trade.gui.other_receives` | `<amount>` | `&a对方实收: {AMOUNT}` | `&aThey receive: {AMOUNT}` |
| `trade.gui.money_disabled` | — | `&c金币交易未启用` | `&cMoney trading is not enabled` |
| `trade.gui.exp_click` | — | `&7点击修改经验值` | `&7Click to change the experience` |
| `trade.gui.your_total_exp` | `<amount>` | `&b你的总经验: {AMOUNT}` | `&bYour total experience: {AMOUNT}` |
| `trade.gui.exp_disabled` | — | `&c经验交易未启用` | `&cExperience trading is not enabled` |
| `trade.gui.status_self_confirmed` | — | `&a你已确认` | `&aYou confirmed` |
| `trade.gui.status_self_pending` | — | `&c你未确认` | `&cYou have not confirmed` |
| `trade.gui.status_other_confirmed` | — | `&a对方已确认` | `&aThey confirmed` |
| `trade.gui.status_other_pending` | — | `&c对方未确认` | `&cThey have not confirmed` |
| `trade.gui.unconfirm` | — | `&e点击取消确认` | `&eClick to withdraw your confirmation` |
| `trade.gui.confirm_locked` | — | `&7已锁定，等待对方确认` | `&7Locked, waiting for the other player to confirm` |
| `trade.confirm.locked` | `<seconds>` | `&e交易内容刚刚发生变化，请等待 {SECONDS} 秒后再确认。` | `&eThe offer just changed. Wait {SECONDS} more second(s) before confirming.` |
| `trade.gui.confirm_hint` | — | `&7确认后交易将进行` | `&7The trade goes ahead once both confirm` |
| `trade.item.details` | — | `&7物品详情:` | `&7Item details:` |
| `trade.item.flags` | `<count>` | `&7物品标志: &f{COUNT} 个` | `&7Item flags: &f{COUNT}` |
| `trade.confirm.title` | `<player>` | `&6确认与 {PLAYER} 的交易` | `&6Confirm the trade with {PLAYER}` |
| `trade.confirm.info_title` | — | `&6⚠ 交易确认` | `&6⚠ Trade confirmation` |
| `trade.confirm.needed` | — | `&e此交易需要二次确认！` | `&eThis trade needs a second confirmation!` |
| `trade.confirm.threshold` | `<amount>` | `&7(金币或经验超过 {AMOUNT})` | `&7(money or experience above {AMOUNT})` |
| `trade.confirm.you_give` | — | `&a你将给出:` | `&aYou give:` |
| `trade.confirm.you_receive` | — | `&b你将收到:` | `&bYou receive:` |
| `trade.confirm.money_line` | `<amount>` | `&f  金币: &6{AMOUNT}` | `&f  Money: &6{AMOUNT}` |
| `trade.confirm.tax_line` | `<amount>` | `&c    税: -{AMOUNT}` | `&c    Tax: -{AMOUNT}` |
| `trade.confirm.exp_line` | `<amount>` | `&f  经验: &a{AMOUNT}` | `&f  Experience: &a{AMOUNT}` |
| `trade.confirm.items_line` | `<count>` | `&f  物品: {COUNT} 个` | `&f  Items: {COUNT}` |
| `trade.confirm.check_carefully` | — | `&e请仔细确认交易内容！` | `&ePlease check the trade carefully!` |
| `trade.confirm.your_money` | — | `&6你给出的金币` | `&6Money you give` |
| `trade.confirm.their_money` | — | `&6对方给出的金币` | `&6Money they give` |
| `trade.confirm.amount` | `<amount>` | `&f金额: &e{AMOUNT}` | `&fAmount: &e{AMOUNT}` |
| `trade.confirm.other_receives_after_tax` | `<amount>` | `&c税后对方收到: {AMOUNT}` | `&cThey receive after tax: {AMOUNT}` |
| `trade.confirm.you_receive_amount` | `<amount>` | `&a你将收到: {AMOUNT}` | `&aYou receive: {AMOUNT}` |
| `trade.confirm.your_exp` | — | `&a你给出的经验` | `&aExperience you give` |
| `trade.confirm.their_exp` | — | `&a对方给出的经验` | `&aExperience they give` |
| `trade.confirm.exp_amount` | `<amount>` | `&f经验: &a{AMOUNT}` | `&fExperience: &a{AMOUNT}` |
| `trade.confirm.button` | — | `&a✔ 确认交易` | `&a✔ Confirm trade` |
| `trade.confirm.button_lore` | — | `&7点击确认此交易` | `&7Click to confirm this trade` |
| `trade.confirm.button_warning` | — | `&e确认后交易将立即完成！` | `&eThe trade completes as soon as you confirm!` |
| `trade.confirm.back_button` | — | `&c✖ 取消` | `&c✖ Cancel` |
| `trade.confirm.back_lore` | — | `&7点击返回交易界面` | `&7Click to return to the trade window` |
| `trade.confirm.back_note` | — | `&e不会取消交易` | `&eThis does not cancel the trade` |
| `trade.confirm.item_marker` | — | `&8---交易物品---` | `&8---Trade item---` |
| `trade.confirm.page_offer_changed` | — | `&e你查看期间交易内容发生了变化，请重新检查交易后再确认。` | `&eThe offer changed while you were reviewing it. Check the trade again before confirming.` |
| `trade.confirm.more_items` | `<count>` | `&e还有 {COUNT} 个物品...` | `&e{COUNT} more item(s)...` |
| `trade.confirm.more_items_lore` | — | `&7打开交易窗口查看所有物品` | `&7Open the trade window to see every item` |
| `trade.input.exp_current` | `<amount>` | `&b你当前有 {AMOUNT} 经验` | `&bYou currently have {AMOUNT} experience` |
| `trade.trade.ended` | — | `&c交易已结束！` | `&cThe trade has ended!` |
| `trade.offer.withdrawn_money_unavailable` | — | `&e金币交易已不可用，本次交易中出价的金币已撤回。如需交易其余内容，请重新确认。` | `&eMoney trading is no longer available, so the money offered in this trade was withdrawn. Confirm again to trade the rest.` |
| `trade.offer.withdrawn_exp_unavailable` | — | `&e经验交易已不可用，本次交易中出价的经验已撤回。如需交易其余内容，请重新确认。` | `&eExperience trading is no longer available, so the experience offered in this trade was withdrawn. Confirm again to trade the rest.` |
| `trade.money.unavailable` | — | `&c金币交易当前不可用！` | `&cMoney trading is currently unavailable!` |
| `trade.exp.unavailable` | — | `&c经验交易当前不可用！` | `&cExperience trading is currently unavailable!` |
| `trade.exp.total_unreadable` | — | `&c你的经验过高（超过 2147483647 点），无法精确计算，因此不能在交易中出价。` | `&cYour experience is too high to be counted exactly (over 2147483647 points), so it cannot be offered in a trade.` |
| `trade.placeholder.enabled` | — | `开启` | `Enabled` |
| `trade.placeholder.disabled` | — | `关闭` | `Disabled` |
| `trade.placeholder.never_traded` | — | `从未交易` | `Never traded` |
| `trade.placeholder.never` | — | `从未` | `Never` |
| `trade.placeholder.days_ago` | `<count>` | `{COUNT}天前` | `{COUNT} days ago` |
| `trade.placeholder.hours_ago` | `<count>` | `{COUNT}小时前` | `{COUNT} hours ago` |
| `trade.placeholder.minutes_ago` | `<count>` | `{COUNT}分钟前` | `{COUNT} minutes ago` |
| `trade.placeholder.just_now` | — | `刚刚` | `just now` |
| `trade.log.placeholderapi_missing` | — | `PlaceholderAPI 未找到，跳过 Placeholder 注册。` | `PlaceholderAPI not found; skipping placeholder registration.` |
| `trade.log.placeholderapi_registered` | — | `PlaceholderAPI 扩展已注册！` | `PlaceholderAPI expansion registered!` |
| `trade.log.cleanup_reconcile_failed` | — | `无法应用重载后配置中的 enable-trade-log 或 cleanup-interval-hours；旧日志清理任务保持原有计划，直到下一次成功执行 /ul reload UltiTrade` | `Could not apply enable-trade-log or cleanup-interval-hours from the reloaded configuration; the old-log cleanup task keeps its previous schedule until the next successful /ul reload UltiTrade` |
| `trade.log.economy_reconcile_failed` | — | `无法应用重载后配置中的 enable-money-trade；金币交易保持原有的经济服务，直到下一次成功执行 /ul reload UltiTrade` | `Could not apply enable-money-trade from the reloaded configuration; money trading keeps its previous provider until the next successful /ul reload UltiTrade` |
| `trade.log.confirmation_reset_failed` | — | `重载后无法撤销进行中交易的确认或重绘其窗口；重载前已确认或已显示的交易可能按重载后的条款完成` | `Could not void the confirmations of open trades or redraw their windows after the reload; a trade confirmed or displayed before the reload may complete on the reloaded terms` |
| `trade.reload.partial_cleanup_task` | `<error>` | `交易日志清理计划（enable-trade-log、cleanup-interval-hours）未应用，仍按原计划运行：{ERROR}` | `the trade-log cleanup schedule (enable-trade-log, cleanup-interval-hours) was not applied and keeps its previous schedule: {ERROR}` |
| `trade.reload.partial_economy` | `<error>` | `金币交易（enable-money-trade）未应用，仍使用原经济提供者：{ERROR}` | `money trading (enable-money-trade) was not applied and keeps its previous provider: {ERROR}` |
| `trade.reload.partial_confirmation_reset` | `<error>` | `未能作废进行中交易的确认或重绘其窗口：{ERROR}` | `the confirmations of open trades were not voided or their windows not redrawn: {ERROR}` |
| `trade.reload.partial_window_redraw` | `<players>` | `{PLAYERS} 的交易窗口未能重绘，重新打开前仍显示重载前的条款` | `the open trade windows of {PLAYERS} were not redrawn and show the previous terms until reopened` |
| `trade.log.removed_key_check_failed` | `<file>` | `无法检查 {FILE} 中已移除的配置项；模块在不做此检查的情况下继续运行。` | `Could not check {FILE} for removed configuration keys; the module continues without that check.` |
| `trade.log.shutdown_cancel_failed` | — | `关闭时取消一笔交易失败；继续处理其余交易。` | `Failed to cancel a trade during shutdown; continuing with the remaining trades.` |
| `trade.log.pending_return_saved` | `<player>`, `<count>`, `<items>` | `已取消交易中为 {PLAYER} 保留的 {COUNT} 组物品已保存，将在该玩家下次进服时发还：{ITEMS}` | `A cancelled trade kept items for {PLAYER}; {COUNT} stack(s) were saved and will be returned when that player next joins: {ITEMS}` |
| `trade.log.pending_return_save_failed` | `<player>`, `<count>`, `<location>`, `<items>` | `无法保存 {PLAYER} 在已取消交易中押入的 {COUNT} 组物品，已改为掉落在 {LOCATION}：{ITEMS}` | `Could not save the staked items of {PLAYER} from a cancelled trade ({COUNT} stack(s)); they were dropped at {LOCATION} instead: {ITEMS}` |
| `trade.log.pending_return_lookup_failed` | `<player>` | `无法读取 {PLAYER} 已保存的交易押金；未发还任何物品，将在其下次进服时重新查找` | `Could not read the saved trade stakes of {PLAYER}; nothing was handed over, and they will be looked up again at their next join` |
| `trade.log.pending_return_unreadable` | `<player>`, `<id>` | `{PLAYER} 已保存的一笔交易押金（条目 {ID}）无法读取；已保留在列表中，未发还其中任何物品` | `A saved trade stake of {PLAYER} (entry {ID}) cannot be read; it was left in the list and nothing from it was handed over` |
| `trade.log.pending_return_remove_failed` | `<player>`, `<id>` | `{PLAYER} 已收到保存的交易物品 {ID}，其数据已保存，但条目未能确认；该条目保持暂扣，可用 /trade pending list 查看` | `{PLAYER} received saved trade stake {ID} and their data was saved, but the entry could not be confirmed; it stays held and is listed by /trade pending list` |
| `trade.log.pending_return_empty_remove_failed` | `<player>`, `<id>` | `{PLAYER} 保存的交易物品条目 {ID} 已不含物品，但空条目未能删除；将在其下次进服时重试删除` | `{PLAYER}'s saved trade stake {ID} lists no items, but its empty entry could not be removed; removal will be retried at a later join` |
| `trade.log.pending_return_delivered` | `<count>`, `<player>` | `已将已取消交易中押入的 {COUNT} 个物品归还给 {PLAYER}` | `Returned {COUNT} staked item(s) from cancelled trades to {PLAYER}` |
| `trade.log.pending_return_player_save_failed` | `<count>`, `<player>` | `已将 {COUNT} 个物品交给 {PLAYER}，但保存其玩家数据失败；该条目保持暂扣，可用 /trade pending list 查看` | `Handed {COUNT} item(s) to {PLAYER} but saving their player data failed; the entry stays held and is listed by /trade pending list` |
| `trade.log.pending_return_mark_failed` | `<player>`, `<id>` | `无法占用 {PLAYER} 保存的交易物品 {ID}，本次未发还其中任何物品；若占用实际已写入数据库，该条目会保持暂扣并由 /trade pending list 列出，否则将在其下次进服时重试` | `Could not claim {PLAYER}'s saved trade stake {ID}, so nothing from it was handed over this time; if the claim reached the database anyway, the entry is held and listed by /trade pending list, otherwise it is tried again at their next join` |
| `trade.log.pending_return_handing_over` | `<id>`, `<player>`, `<uuid>`, `<items>` | `正在将保存的交易物品 {ID} 发还给 {PLAYER}（{UUID}）：{ITEMS}` | `Handing saved trade stake {ID} over to {PLAYER} ({UUID}): {ITEMS}` |
| `trade.pending.resolve_failed` | `<id>` | `&c条目 {ID} 无法处理：存储错误（见控制台）。` | `&cEntry {ID} could not be resolved: storage error (see the console).` |
| `trade.pending.not_held` | `<id>` | `&c条目 {ID} 未被暂扣（编号不存在，或已处理）。` | `&cEntry {ID} is not held (unknown id, or already resolved).` |
| `trade.pending.voided` | `<id>` | `&a条目 {ID} 已作废并删除。` | `&aEntry {ID} was voided and removed.` |
| `trade.pending.redelivered` | `<id>` | `&a条目 {ID} 已解除暂扣：将在玩家下次进服时发还（若其正在本服在线则立即发还）。` | `&aEntry {ID} was released: it is handed over at the player's next join (now, if they are online here).` |
| `trade.pending.list_empty` | — | `&a没有暂扣的交易物品发还。` | `&aNo held trade-stake hand-overs.` |
| `trade.pending.list_entry` | `<id>`, `<player>`, `<uuid>`, `<time>`, `<server>`, `<items>` | `&7{ID} &f{PLAYER} &7（{UUID}）于 {TIME} 在 {SERVER} 占用：&f{ITEMS}` | `&7{ID} &f{PLAYER} &7({UUID}) claimed {TIME} on {SERVER}: &f{ITEMS}` |
| `trade.pending.list_header` | `<count>` | `&e暂扣的交易物品发还（{COUNT}）：` | `&eHeld trade-stake hand-overs ({COUNT}):` |
| `trade.log.pending_return_resolve_failed` | `<id>` | `无法处理暂扣的保存交易物品 {ID}；未做任何更改` | `Could not resolve held saved trade stake {ID}; nothing was changed` |
| `trade.log.pending_return_void_remove_failed` | `<id>` | `已作废的保存交易物品 {ID} 未能删除；该条目已不含物品，会在之后进服时删除` | `Voided saved trade stake {ID} could not be removed; it lists nothing and is removed at a later join` |
| `trade.log.pending_return_voided` | `<id>`, `<player>`, `<uuid>`, `<items>` | `暂扣的保存交易物品 {ID}（{PLAYER}，{UUID}）已作废，不会发还：{ITEMS}` | `Held saved trade stake {ID} of {PLAYER} ({UUID}) was voided and is not handed over: {ITEMS}` |
| `trade.log.pending_return_released` | `<id>`, `<player>`, `<uuid>`, `<items>` | `暂扣的保存交易物品 {ID}（{PLAYER}，{UUID}）已解除暂扣，等待重新发还：{ITEMS}` | `Held saved trade stake {ID} of {PLAYER} ({UUID}) was released for redelivery: {ITEMS}` |
| `trade.log.pending_return_held_lookup_failed` | — | `无法读取保存的交易物品以统计暂扣的发还` | `Could not read the saved trade stakes to count held hand-overs` |
| `trade.log.pending_return_held_count` | `<count>` | `有 {COUNT} 笔保存的交易物品已被占用发还但从未确认（崩溃或保存失败）。它们不会自动发还：请先检查各玩家，再用 /trade pending list、/trade pending redeliver <id> 或 /trade pending void <id> 处理` | `{COUNT} saved trade stake(s) were claimed for hand-over but never confirmed (a crash or a failed save). They are not handed over automatically: check each player, then resolve them with /trade pending list, /trade pending redeliver <id> or /trade pending void <id>` |
| `trade.log.pending_return_held_skipped` | `<player>`, `<id>` | `{PLAYER} 保存的交易物品 {ID} 被一次未确认的发还暂扣；进服时不会发还（见 /trade pending list）` | `{PLAYER}'s saved trade stake {ID} is held by a hand-over that was never confirmed; a join does not hand it over (see /trade pending list)` |
| `trade.log.pending_return_handed_over` | `<id>`, `<player>`, `<uuid>`, `<items>` | `保存的交易物品 {ID} 已发还给 {PLAYER}（{UUID}），玩家数据已保存，条目已确认：{ITEMS}` | `Saved trade stake {ID} handed over to {PLAYER} ({UUID}), their data saved and the entry confirmed: {ITEMS}` |
| `trade.log.pending_return_resolved_meanwhile` | `<player>`, `<id>` | `{PLAYER} 已收到保存的交易物品 {ID}，但服主在发还过程中已处理该条目；以服主的处理为准，该条目保持其设定的状态。请在 {PLAYER} 下次进服前检查其是否持有这些物品的重复副本` | `{PLAYER} received saved trade stake {ID}, but an operator resolved that entry while it was being handed over; the operator's decision stands and the entry was left as they set it. Check {PLAYER} for a duplicate of these items before their next join` |
| `trade.log.pending_return_claim_lost` | `<player>`, `<id>` | `{PLAYER} 保存的交易物品 {ID} 在本次进服读取后已被另一台服务器占用或被删除；本服务器未发还其中任何物品` | `{PLAYER}'s saved trade stake {ID} was claimed by another server or removed after this join read it; nothing from it was handed over here` |
| `trade.log.pending_return_kept` | `<player>`, `<count>` | `{PLAYER} 有 {COUNT} 个已保存的交易物品因背包已满未能发还；继续保留在列表中，待其之后进服发还` | `{PLAYER} has {COUNT} saved trade item(s) that did not fit in their inventory; they stay in the list for a later join` |
| `trade.message.pending_return_partial` | `<count>` | `&e已取消交易中还有 {COUNT} 个物品因背包已满未能发还，仍为你保留。请腾出背包空间后重新进服领取。` | `&e{COUNT} item(s) from a cancelled trade did not fit in your inventory and are still kept for you. Free some space and rejoin to receive them.` |
| `trade.message.pending_return_retry` | — | `&e已取消交易中的物品仍为你保留，但暂时无法发还。请重新进服领取。` | `&eItems from a cancelled trade are kept for you but could not be handed over right now. Rejoin to receive them.` |
| `trade.message.pending_return_held` | `<count>` | `&e已取消交易中有 {COUNT} 笔待返还物品正在等待管理员核对；核对完成后会发放给你。` | `&e{COUNT} return(s) of items from a cancelled trade are waiting for an administrator to check them; you will receive them once that check is done.` |
| `trade.message.pending_return_delivered` | — | `&a已取消交易中为你保留的物品已发还给你。` | `&aItems kept for you from a cancelled trade have been returned to you.` |
| `trade.message.pending_return_redirected` | — | `&e无法为对方保存押物且无法取得其位置；其押入的物品已返还给你。` | `&eThe other trader's staked items could not be saved for them and their location is unavailable; the items have been returned to you.` |
| `trade.log.pending_return_redirected` | `<owner>`, `<recipient>`, `<items>` | `为原物主 {OWNER} 保存失败且无法取得其真实位置，正在将已取消交易的押物改交收件人 {RECIPIENT}：{ITEMS}` | `Redirecting cancelled-trade stake from original owner {OWNER} to recipient {RECIPIENT} after the owner's save failed and no real owner location was available: {ITEMS}` |
| `trade.log.pending_return_storage_failed` | `<id>`, `<owner>`, `<recipient>`, `<items>` | `无法安全完成待返还记录 {ID}（原物主 {OWNER}、收件人 {RECIPIENT}）；请检查存储错误并核对这些物品：{ITEMS}` | `Could not safely finish pending return {ID} for original owner {OWNER}, recipient {RECIPIENT}; check the storage error and reconcile these items: {ITEMS}` |
| `trade.log.vault_missing` | — | `未找到 Vault！金币交易已禁用。` | `Vault not found! Money trading disabled.` |
| `trade.log.no_economy_provider` | — | `没有注册任何 Vault 经济服务！金币交易已禁用。` | `No Vault economy provider is registered! Money trading disabled.` |
| `trade.log.window_redraw_failed` | `<player>` | `重载后无法重绘 {PLAYER} 已打开的交易窗口；该窗口在重新打开前仍显示旧的条款` | `Could not redraw the open trade window of {PLAYER} after the reload; that window shows the previous terms until it is reopened` |
| `trade.log.success_particle_missing` | — | `此服务器版本上 XParticle.HAPPY_VILLAGER 解析为 null；跳过成功粒子效果。` | `XParticle.HAPPY_VILLAGER resolved to null on this server version; skipping success particle effect.` |
| `trade.log.fail_particle_missing` | — | `此服务器版本上 XParticle.SMOKE 解析为 null；跳过失败粒子效果。` | `XParticle.SMOKE resolved to null on this server version; skipping fail particle effect.` |
| `trade.log.cleanup_not_scheduled` | — | `未安排交易日志清理任务：UltiTools 插件未启用。` | `Not scheduling the trade-log cleanup task: the UltiTools plugin is not enabled.` |
| `trade.log.settings_save_failed` | `<player>` | `保存玩家设置失败：{PLAYER}` | `Failed to save player settings: {PLAYER}` |
| `trade.log.trade_write_failed` | — | `记录交易失败` | `Failed to log trade` |
| `trade.log.cancelled_trade_write_failed` | — | `记录已取消的交易失败` | `Failed to log cancelled trade` |
| `trade.log.settings_row_recreated` | `<player>` | `{PLAYER} 的交易设置存储行已不存在（在服务器运行期间被删除）；已用当前设置重建该行` | `The stored trade settings of {PLAYER} were missing (deleted while the server ran); the row was re-created with the current settings` |
| `trade.log.settings_write_contended` | — | `重试写入期间存储行一直在变化（共享数据库的另一台服务器正在写入）；未写入任何内容` | `the stored row kept changing while the write was retried (another server sharing the database is writing it); nothing was written` |
| `trade.log.logs_cleaned` | `<count>`, `<days>` | `已清理 {COUNT} 条过期交易日志（早于 {DAYS} 天）` | `Cleaned up {COUNT} expired trade logs (older than {DAYS} days)` |
| `trade.log.logs_cleanup_failed` | — | `清理旧日志失败` | `Failed to cleanup old logs` |
| `trade.log.player_logs_failed` | — | `获取玩家日志失败` | `Failed to get player logs` |
| `trade.removed.key_warning` | `<file>`, `<key>`, `<reason>` | `{FILE} 仍包含 '{KEY}'，此版本的 UltiTrade 已不再读取它。{REASON} 从文件中删除该键即可消除此警告。` | `{FILE} still contains '{KEY}', which this version of UltiTrade no longer reads. {REASON} Delete the key from the file to silence this warning.` |
| `trade.removed.key_reason_trade_timeout` | — | `它从未生效，现在仍被忽略。如需为已打开的窗口启用固定时限，请设置 'window-timeout'（秒，0-600；默认0为不限时）；不会复制 'trade-timeout' 的旧值。待处理的交易请求仍会在 'request-timeout' 之后过期，该设置未变（UltiKits/UltiTrade#41、#18）。` | `It never took effect and is still ignored. To opt into a fixed open-window time limit, set 'window-timeout' (seconds, 0-600; default 0 means unlimited); existing values of 'trade-timeout' are not copied. A pending trade request still expires after 'request-timeout', which is unchanged (UltiKits/UltiTrade#41, #18).` |
| `trade.removed.key_reason_moved` | `<entry>` | `它的值从未显示给玩家。它描述的回复现在来自本模块语言文件（lang/<语言>.yml，与 config/trade.yml 位于同一模块文件夹）中的 '{ENTRY}' 条目，因此会跟随服务器的语言设置；要自定义它，请把该文件复制为以其语言代码加连字符开头的文件（例如 lang/zh-myserver.yml），在副本中修改 '{ENTRY}'，并在 plugins/UltiTools/config.yml 中设置 language: zh-myserver；直接修改官方文件的改动会在下次启动或模块重载时被恢复（UltiKits/UltiTrade#17）。` | `Its value was never shown to players. The reply it described now comes from the '{ENTRY}' entry of this module's language file (lang/<language>.yml, in the same module folder as config/trade.yml), so it follows the server's language setting; to customise it, copy that file to one whose name starts with its language code and a hyphen (for example lang/en-myserver.yml), edit '{ENTRY}' there and set language: en-myserver in plugins/UltiTools/config.yml; an edit made in the official file itself is restored at the next start or module reload (UltiKits/UltiTrade#17).` |
| `trade.log.config_default_save_failed` | `<file>` | `按服务器语言写入 {FILE} 中的标题与消息后保存失败；本次运行已使用新的文本，下次启动时会再次写入该文件。` | `Could not save {FILE} after writing its title and messages in the server's language; the new text is used this session, and the file is written again at the next start.` |
| `trade.config.comment.request_timeout` | — | `交易请求超时时间（秒）` | `Trade request timeout (seconds)` |
| `trade.config.comment.window_timeout` | — | `交易窗口固定时限（秒，0-600；0为不限时）；重载只影响新交易` | `Fixed trade window lifetime (seconds, 0-600; 0 means unlimited); reload affects only new trades` |
| `trade.config.comment.max_distance` | — | `交易最大距离（格），0为无限制` | `Maximum trade distance (blocks); 0 means no limit` |
| `trade.config.comment.allow_cross_world` | — | `允许跨世界交易` | `Allow trading across worlds` |
| `trade.config.comment.server_name` | — | `在 /trade pending list 中显示的本服名称（留空则使用服务器文件夹名；最多取 64 个字符）。多台服务器共用一个数据库且文件夹名相同时，请为每台设置不同的名称` | `Name shown for this server in /trade pending list (empty: the server folder name; at most 64 characters used). Set a distinct name when several servers share one database and run from the same folder name` |
| `trade.config.comment.enable_money_trade` | — | `启用金币交易（需要Vault）` | `Enable money trading (requires Vault)` |
| `trade.config.comment.enable_exp_trade` | — | `启用经验交易` | `Enable experience trading` |
| `trade.config.comment.enable_shift_click` | — | `启用Shift+右键玩家发起交易` | `Enable starting a trade by Shift + right-clicking a player` |
| `trade.config.comment.trade_tax` | — | `金币交易税率（0-1之间，0为不收税）` | `Money trade tax rate (between 0 and 1; 0 means no tax)` |
| `trade.config.comment.exp_tax_rate` | — | `经验交易税率（0-1之间，0为不收税）` | `Experience trade tax rate (between 0 and 1; 0 means no tax)` |
| `trade.config.comment.confirm_threshold` | — | `大额交易确认阈值（金币或经验超过此值需二次确认）` | `Large trade confirmation threshold (money or experience above this value needs a second confirmation)` |
| `trade.config.comment.enable_trade_log` | — | `启用交易日志记录` | `Enable trade logging` |
| `trade.config.comment.log_retention_days` | — | `日志保留天数` | `Days to keep trade logs` |
| `trade.config.comment.cleanup_interval_hours` | — | `日志清理间隔（小时）` | `Trade log cleanup interval (hours)` |
| `trade.config.comment.enable_sounds` | — | `启用交易音效` | `Enable trade sounds` |
| `trade.config.comment.enable_particles` | — | `启用交易粒子效果` | `Enable trade particle effects` |
| `trade.config.comment.enable_bossbar` | — | `启用BossBar请求倒计时` | `Enable the BossBar countdown for trade requests` |
| `trade.config.comment.enable_clickable_buttons` | — | `启用可点击的聊天按钮` | `Enable clickable chat buttons` |
| `trade.config.comment.gui_title` | — | `交易界面标题` | `Trade window title` |
| `trade.config.comment.messages_request_sent` | — | `发送交易请求` | `Trade request sent` |
| `trade.config.comment.messages_request_received` | — | `收到交易请求` | `Trade request received` |
| `trade.config.comment.messages_request_timeout` | — | `请求超时` | `Request timed out` |
| `trade.config.comment.messages_trade_complete` | — | `交易完成` | `Trade completed` |
| `trade.config.comment.messages_trade_cancelled` | — | `交易取消` | `Trade cancelled` |
| `trade.config.comment.messages_trade_disabled` | — | `交易已关闭` | `Trading turned off` |
| `trade.config.comment.messages_player_blocked` | — | `被拉黑` | `Blocked` |
