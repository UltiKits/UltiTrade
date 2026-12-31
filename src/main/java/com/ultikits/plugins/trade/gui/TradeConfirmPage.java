package com.ultikits.plugins.trade.gui;

import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.service.TradeService;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.ui.*;
import com.ultikits.ultitools.ui.layout.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.PotionMeta;

import java.util.*;

import static com.ultikits.plugins.trade.gui.TradeGUI.formatMoney;
import static com.ultikits.plugins.trade.text.TradeText.arg;

/** Render the same read-only offer in both dialogs without embedding item NBT. */
public record TradeConfirmPage(TradeService trades, TradeSession trade, Player viewer) {
    public enum Action { BACK, CONFIRM }
    private static final int WHITE = 0xfff9ee, GOLD = 0xffdb87, MINT = 0x8ce6c1, INK = 0x151929;
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private String text(String key, Arg... args) {
        var messages = trades.getText();
        return messages.plain(viewer, messages.text(key, args)).replaceAll("\\R", " ").strip();
    }

    private static Text white(String line) {
        return Text.literal(Component.text(line, NamedTextColor.WHITE));
    }

    private static final Set<String> SPRITES = sprites();

    private static Set<String> sprites() {
        try (var stream = TradeConfirmPage.class.getResourceAsStream("/trade-icons.txt")) {
            String names = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            return Set.copyOf(Arrays.asList(names.substring(names.indexOf('\n') + 1).strip().split("\\s+")));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static Component safe(Component value) {
        return Component.text(PLAIN.serialize(value).replaceAll("\\R", " "));
    }

    private static Component name(ItemStack item) {
        var meta = item.getItemMeta();
        var line = Component.text("×" + item.getAmount() + " ").append(Component.translatable(item.getType().translationKey()));
        if (meta.hasItemName()) line = line.appendSpace().append(safe(meta.itemName()));
        if (meta.hasDisplayName()) line = line.appendSpace().append(safe(meta.displayName()));
        return line;
    }

    public Component hint(ItemStack item) {
        var meta = item.getItemMeta();
        var hint = Component.text().append(name(item));
        if (meta instanceof Damageable damage) {
            int max = damage.hasMaxDamage() ? damage.getMaxDamage() : item.getType().getMaxDurability();
            if (max > 0) hint.appendNewline().append(Component.text(text("item_durability",
                    arg("current", max - damage.getDamage()), arg("max", max))));
        }
        if (meta.isUnbreakable()) hint.appendNewline().append(Component.text(text("item_unbreakable")));
        var enchants = new LinkedHashSet<Component>();
        meta.getEnchants().forEach((e, level) -> enchants.add(e.displayName(level)));
        if (meta instanceof EnchantmentStorageMeta book) {
            book.getStoredEnchants().forEach((e, level) -> enchants.add(e.displayName(level)));
        }
        enchants.forEach(line -> hint.appendNewline().append(line));
        if (meta instanceof PotionMeta potion) {
            var effects = new ArrayList<>(potion.getCustomEffects());
            if (potion.getBasePotionType() != null) effects.addAll(potion.getBasePotionType().getPotionEffects());
            for (var effect : effects) {
                int seconds = effect.getDuration() / 20;
                String duration = effect.isInfinite() ? "∞" : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
                hint.appendNewline().append(Component.translatable(effect.getType().translationKey()))
                        .append(Component.text(" " + (effect.getAmplifier() + 1) + " · " + duration));
            }
        }
        if (meta.hasLore()) meta.lore().forEach(line -> hint.appendNewline().append(safe(line)));
        // Group matching type, count and name within a container only. Never merge the offered stacks themselves.
        var contents = new LinkedHashMap<Component, Integer>();
        if (meta instanceof BundleMeta bundle) {
            for (var inner : bundle.getItems()) contents.merge(name(inner), 1, Integer::sum);
        } else if (meta instanceof BlockStateMeta block && block.hasBlockState()
                && block.getBlockState() instanceof org.bukkit.block.ShulkerBox box) {
            for (var inner : box.getSnapshotInventory().getContents()) {
                if (inner != null && !inner.getType().isAir()) contents.merge(name(inner), 1, Integer::sum);
            }
        }
        contents.forEach((line, stacks) -> hint.appendNewline().append(Component.text(stacks > 1 ? stacks + " × " : "  ")).append(line));
        return hint.build();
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

    /** Clients without dialogs get copies only. Neither side is bound to the live escrow. */
    public GridSession showGrid(UiService ui, GridAction back, GridAction confirm) {
        UUID me = viewer.getUniqueId(), other = trade.getOtherPlayer(me);
        var title = text("confirm_title", arg("player", trade.getPlayerName(other)));
        var grid = Grid.builder(Text.literal(Component.text(title,
                net.kyori.adventure.text.format.TextColor.color(0x243651))), 6);
        var snapshot = new ItemStack[TradeGUI.SIZE];
        Arrays.setAll(snapshot, i -> new ItemStack(Material.GRAY_STAINED_GLASS_PANE));
        var lore = new ArrayList<Text>();
        for (var owner : List.of(me, other)) {
            var slots = owner.equals(me) ? TradeGUI.YOUR_SLOTS : TradeGUI.THEIR_SLOTS;
            var items = trade.getPlayerItems(owner);
            for (int i = 0; i < slots.length; i++) {
                var item = items.get(i);
                snapshot[slots[i]] = item == null ? ItemStack.empty() : item.clone();
            }
            lore.add(white(text(owner.equals(me) ? "confirm_you_give" : "confirm_you_receive")
                    + " " + trade.getPlayerName(owner)));
            totals(owner).forEach(line -> lore.add(white(line)));
        }
        var display = ui.container(ContainerSpec.template(snapshot.length)
                .baseline(Arrays.asList(snapshot)).endWhenUnviewed(true).build());
        try {
            for (int slot = 0; slot < snapshot.length; slot++) {
                var pos = GridSlot.ofIndex(slot);
                switch (slot) {
                    case 45 -> grid.set(pos, GridItem.of(ItemSpec.builder(Material.ARROW)
                            .name(white(text("confirm_back_button"))).build(), back));
                    case 49 -> grid.set(pos, GridItem.of(ItemSpec.builder(Material.PAPER)
                            .name(white(text("confirm_check_carefully"))).lore(lore).build()));
                    case 53 -> grid.set(pos, GridItem.of(ItemSpec.builder(Material.LIME_CONCRETE)
                            .name(white(text("confirm_button"))).build(), confirm));
                    default -> grid.bind(pos, display, slot, BindingMode.VIEW);
                }
            }
            return ui.show(viewer, grid.build());
        } catch (RuntimeException failure) {
            display.end();
            throw failure;
        }
    }

    public Layout<Action> page() {
        UUID me = viewer.getUniqueId(), other = trade.getOtherPlayer(me);
        String title = text("confirm_title", arg("player", trade.getPlayerName(other)));
        var plain = Choice.<Action>builder(white(title)).columns(2);
        var panel = Canvas.<Action>builder(288, 158);
        panel.at(0, 0, Shape.rectangle().width(288).height(25).fill(0x283454).build());
        label(panel, 4, title, WHITE);
        String threshold = text("confirm_threshold", arg("amount",
                java.math.BigDecimal.valueOf(trades.getConfig().getConfirmThreshold()).stripTrailingZeros().toPlainString()));
        line(panel, plain, 15, threshold, GOLD);
        side(panel, plain, 27, me, GOLD, "confirm_you_give");
        side(panel, plain, 81, other, MINT, "confirm_you_receive");
        line(panel, plain, 134, text("confirm_check_carefully"), WHITE);
        button(panel, plain, 0, 138, Action.BACK, text("confirm_back_button"));
        button(panel, plain, 150, 138, Action.CONFIRM, text("confirm_button"));
        return Layout.<Action>builder(white(title)).theme(Theme.DARK).noTitle().root(panel.build())
                .style(LayoutPart.PLATE, (s, state) -> s.fill(INK).border(0x57647d))
                .style(LayoutPart.LEAVE, (s, state) -> s.fill(0x252c41).textColor(0xc0c9df).radius(0).bold(false))
                .fallback(plain.build()).build();
    }

    private void side(Canvas.Builder<Action> panel, Choice.Builder<Action> plain, int y, UUID owner,
                      int color, String heading) {
        var items = new TreeMap<>(trade.getPlayerItems(owner)).values();
        panel.at(0, y, Shape.rectangle().width(288).height(52).fill(0x252c41).build());
        line(panel, plain, y + 2, text(heading) + " " + trade.getPlayerName(owner) + " · "
                + text("confirm_items_line", arg("count", items.size())), color);
        if (items.isEmpty()) line(panel, plain, y + 14, text("review_empty"), WHITE);
        int width = 17;
        int x = 8;
        for (var item : items) {
            var hint = hint(item);
            var name = name(item).color(NamedTextColor.WHITE);
            plain.addBody(Text.literal(name.hoverEvent(hint)));
            var cell = Canvas.<Action>builder(width, 16);
            var material = item.getType();
            if (!SPRITES.contains(material.name().toLowerCase(Locale.ROOT))) material = Material.PAPER;
            cell.at(0, 0, Node.icon(UiIcon.item(material), 16));
            if (item.getAmount() > 1) {
                String count = String.valueOf(item.getAmount());
                int left = Math.max(0, 16 - count.length() * 5);
                cell.at(left, 8, Shape.rectangle().width(16 - left).height(8).fill(INK).build());
                cell.at(left, 8, Node.<Action>text(Text.plain(count)).size(FontSize.SMALL).color(WHITE));
            }
            panel.at(x, y + 13, Node.hover(Text.literal(name), Text.literal(hint), cell.build()));
            x += width;
        }
        var totals = totals(owner);
        line(panel, plain, y + 31, totals.getFirst(), color);
        line(panel, plain, y + 41, totals.getLast(), color);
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
                Node.<Action>text(Text.plain(name)).size(FontSize.BODY).color(confirm ? INK : WHITE).overflow(Node.Overflow.ELLIPSIS))).key(action.name()));
    }
}
