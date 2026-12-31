package com.ultikits.plugins.trade.gui;

import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.service.TradeService;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.Choice;
import com.ultikits.ultitools.ui.Layout;
import com.ultikits.ultitools.ui.layout.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.PotionMeta;

import java.util.*;

import static com.ultikits.plugins.trade.gui.TradeGUI.formatMoney;
import static com.ultikits.plugins.trade.text.TradeText.arg;

/** No container contents or player-supplied formatting enter either dialog. */
public record TradeConfirmPage(TradeService trades, TradeSession trade, Player viewer) {
    public enum Action { BACK, PREVIOUS, NEXT, CONFIRM }
    private static final int WHITE = 0xfff9ee, GOLD = 0xffdb87, MINT = 0x8ce6c1, INK = 0x151929;
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private String text(String key, Arg... args) {
        var messages = trades.getText();
        return messages.plain(viewer, messages.text(key, args)).strip();
    }

    private static Text white(String line) {
        return Text.literal(Component.text(line, NamedTextColor.WHITE));
    }

    public List<String> details(UUID owner) {
        List<String> lines = new ArrayList<>();
        new TreeMap<>(trade.getPlayerItems(owner)).forEach((slot, stack) -> {
            String prefix = "#" + (slot + 1) + " ";
            for (String description : describe(stack)) {
                String clean = description.replaceAll("\\R", " ");
                for (int i = 0; i < clean.length();) {
                    int end = i, width = 0;
                    while (end < clean.length()) {
                        int cp = clean.codePointAt(end);
                        width += cp < 128 ? 6 : 10;
                        if (width > 240) break;
                        end += Character.charCount(cp);
                    }
                    lines.add(prefix + clean.substring(i, end));
                    i = end;
                }
            }
        });
        return lines;
    }

    private List<String> describe(ItemStack item) {
        List<String> lines = new ArrayList<>();
        lines.add(item.getAmount() + " × " + item.getType().getKey().getKey().replace('_', ' '));
        var meta = item.getItemMeta();
        if (meta == null) return lines;
        if (meta.hasDisplayName()) lines.add(PLAIN.serialize(meta.displayName()));
        if (meta.hasItemName()) lines.add(PLAIN.serialize(meta.itemName()));
        if (meta instanceof Damageable damage) {
            int max = damage.hasMaxDamage() ? damage.getMaxDamage() : item.getType().getMaxDurability();
            if (max > 0) lines.add(text("item_durability", arg("current", max - damage.getDamage()), arg("max", max)));
        }
        if (meta.isUnbreakable()) lines.add(text("item_unbreakable"));
        meta.getEnchants().forEach((e, level) -> lines.add(e.getKey() + " " + level));
        if (meta instanceof EnchantmentStorageMeta book) {
            book.getStoredEnchants().forEach((e, level) -> lines.add(e.getKey() + " " + level));
        }
        if (meta instanceof PotionMeta potion) {
            if (potion.getBasePotionType() != null) lines.add(potion.getBasePotionType().getKey().toString());
            potion.getCustomEffects().forEach(effect -> lines.add(effect.getType().getKey() + " "
                    + (effect.getAmplifier() + 1) + " · " + effect.getDuration() + "t"));
        }
        if (meta.hasLore()) meta.lore().forEach(line -> lines.add(PLAIN.serialize(line)));
        return lines;
    }

    public List<String> totals(UUID owner) {
        double money = trade.getPlayerMoney(owner);
        int xp = trade.getPlayerExp(owner);
        double rate = trades.getConfig().getTradeTax();
        int tax = TradeService.experienceTax(xp, trades.getConfig().getExpTaxRate());
        return List.of(text("review_money", arg("amount", formatMoney(money)), arg("rate", formatMoney(money * rate)),
                        arg("current", formatMoney(TradeService.netMoney(money, rate)))),
                text("review_exp", arg("amount", xp), arg("rate", tax), arg("current", xp - tax)));
    }

    public Layout<Action> page(int requested) {
        UUID me = viewer.getUniqueId(), other = trade.getOtherPlayer(me);
        var give = details(me);
        var receive = details(other);
        int count = Math.max(1, (Math.max(give.size(), receive.size()) + 1) / 2);
        int page = Math.clamp(requested, 0, count - 1);
        String title = text("confirm_title", arg("player", trade.getPlayerName(other)));
        var plain = Choice.<Action>builder(trades.getText().text("confirm_title", arg("player", trade.getPlayerName(other)))).columns(2);
        var panel = Canvas.<Action>builder(288, 158);
        panel.at(0, 0, Shape.rectangle().width(288).height(25).fill(0x283454).build());
        label(panel, 4, title + "   " + (page + 1) + "/" + count, WHITE);
        plain.addBody(white((page + 1) + "/" + count));
        String threshold = text("confirm_threshold", arg("amount",
                java.math.BigDecimal.valueOf(trades.getConfig().getConfirmThreshold()).stripTrailingZeros().toPlainString()));
        line(panel, plain, 15, threshold, GOLD);
        side(panel, plain, 27, me, give, page, GOLD, "confirm_you_give");
        side(panel, plain, 81, other, receive, page, MINT, "confirm_you_receive");
        line(panel, plain, 135, text("confirm_check_carefully"), WHITE);
        button(panel, plain, 0, 85, Action.BACK, text("confirm_back_button"));
        button(panel, plain, 199, 89, Action.CONFIRM, text("confirm_button"));
        if (page > 0) button(panel, plain, 88, 52, Action.PREVIOUS, text("review_previous"));
        if (page + 1 < count) button(panel, plain, 144, 52, Action.NEXT, text("review_next"));
        return Layout.<Action>builder(white(title)).theme(Theme.DARK).noTitle().root(panel.build())
                .style(LayoutPart.PLATE, (s, state) -> s.fill(INK).border(0x57647d))
                .style(LayoutPart.LEAVE, (s, state) -> s.fill(0x252c41).textColor(0xc0c9df).radius(0).bold(false))
                .fallback(plain.build()).build();
    }

    private void side(Canvas.Builder<Action> panel, Choice.Builder<Action> plain, int y, UUID owner,
                      List<String> lines, int page, int color, String heading) {
        panel.at(0, y, Shape.rectangle().width(288).height(52).fill(0x252c41).build());
        line(panel, plain, y + 2, text(heading) + " " + trade.getPlayerName(owner) + " · "
                + text("confirm_items_line", arg("count", trade.getPlayerItems(owner).size())), color);
        if (lines.isEmpty()) line(panel, plain, y + 12, text("review_empty"), WHITE);
        for (int i = 0; i < 2 && page * 2 + i < lines.size(); i++) {
            line(panel, plain, y + 12 + i * 10, lines.get(page * 2 + i), WHITE);
        }
        var totals = totals(owner);
        line(panel, plain, y + 32, totals.getFirst(), color);
        line(panel, plain, y + 42, totals.getLast(), color);
    }

    private static void line(Canvas.Builder<Action> panel, Choice.Builder<Action> plain, int y, String line, int color) {
        plain.addBody(white(line));
        label(panel, y, line, color);
    }

    private static void label(Canvas.Builder<Action> panel, int y, String line, int color) {
        var label = Node.<Action>text(Text.plain(line)).size(FontSize.BODY).color(color);
        if (line.codePoints().map(cp -> cp < 128 ? 6 : 10).sum() <= 278) {
            panel.at(5, y, label);
        } else {
            var clipped = Node.box(Style.builder().width(278).height(10).build(), label.overflow(Node.Overflow.ELLIPSIS));
            panel.at(5, y, Node.hover(white(line), white(line), clipped));
        }
    }

    private static void button(Canvas.Builder<Action> panel, Choice.Builder<Action> plain, int x,
                               int width, Action action, String name) {
        boolean confirm = action == Action.CONFIRM;
        plain.option(action, white(name));
        var box = Style.builder().width(width).height(14).padding(3).fill(confirm ? GOLD : 0x38435c).build();
        panel.at(x, 144, Node.target(white(name), action, Node.box(box,
                Node.<Action>text(Text.plain(name)).size(FontSize.BODY).color(confirm ? INK : WHITE))).key(action.name()));
    }
}
