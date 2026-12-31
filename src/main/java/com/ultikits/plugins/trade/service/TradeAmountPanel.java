package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.text.TradeText;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.Form;
import com.ultikits.ultitools.ui.FormResponse;
import com.ultikits.ultitools.ui.Layout;
import com.ultikits.ultitools.ui.TextInput;
import com.ultikits.ultitools.ui.UiIcon;
import com.ultikits.ultitools.ui.layout.*;
import net.kyori.adventure.audience.Audience;
import org.bukkit.Material;

import static com.ultikits.ultitools.ui.layout.FontSize.*;

/** A snapshot for the trader. Only the native field is read on submission. */
record TradeAmountPanel(TradeText messages, Audience viewer) {
    private static final int INK = 0x151929, CARD = 0x252c41, WHITE = 0xfff9ee, MUTED = 0xc0c9df;
    private static final int GOLD = 0xffdb87, MINT = 0x8ce6c1;
    private static final Node<FormResponse> MARKET = market();

    Layout<FormResponse> page(Form plain, TextInput input, boolean money,
                              String partner, String offered, Text available) {
        int accent = money ? GOLD : MINT;
        Text title = messages.text(money ? "input_money_title" : "input_exp_title");
        Text label = messages.text(money ? "input_money_label" : "input_exp_label");
        var header = Canvas.<FormResponse>builder(288, 76);
        header.at(0, 0, Shape.rectangle().width(288).height(26).radius(1).fill(0x283454).build());
        header.at(6, 5, Node.icon(UiIcon.item(money ? Material.EMERALD : Material.EXPERIENCE_BOTTLE), 16));
        header.at(27, 9, caption(title, 76, TITLE, WHITE));
        header.at(106, 0, MARKET);
        header.at(225, 9, caption(messages.text("input_limit"), 58, BODY, accent));
        bar(header, 1, 25, 286, 1, accent);
        bar(header, 1, 24, 38, 1, accent);
        header.at(47, 32, caption(messages.text("input_partner"), 54, BODY, MUTED));
        header.at(105, 31, Node.<FormResponse>text(Text.plain(partner)).size(MEDIUM).color(WHITE));
        header.at(47, 46, caption(messages.text("input_offered"), 54, BODY, MUTED));
        header.at(105, 46, Node.<FormResponse>text(Text.plain(offered)).size(BODY).color(accent));
        header.at(47, 59, caption(messages.text("input_available"), 54, BODY, MUTED));
        header.at(105, 59, caption(available, 178, BODY, WHITE));

        var panel = Form.builder(title).input(input).build();
        return FormPage.of(panel, response -> response).theme(Theme.DARK).noTitle()
                .header(header.build(), 76).fallback(plain)
                .style(LayoutPart.PLATE, (s, state) -> s.fill(INK).border(0x57647d))
                .style(LayoutPart.LEAVE, (s, state) -> s.fill(CARD).textColor(MUTED)
                        .radius(0).bold(false).border(0x0d1120).borderWidth(1))
                .render(input, FormPart.LABEL, c -> caption(label, 194, BODY, WHITE))
                .style(FormPart.INPUT, (s, state) -> s.width(194).radius(1).fill(0x0d1120)
                        .border(0x8393b3).textColor(WHITE))
                .style(FormPart.SUBMIT, (s, state) -> s.fill(accent).textColor(INK).radius(1).bold(true))
                .build();
    }

    private Node<FormResponse> caption(Text text, int width, FontSize size, int color) {
        // Only the panel copy is single-line and styled by the theme.
        String line = messages.plain(viewer, text).replaceAll("\\R", " ");
        return Node.box(Style.builder().width(width).build(),
                Node.<FormResponse>text(Text.plain(line)).size(size).bold(size == TITLE).color(color)
                        .overflow(Node.Overflow.ELLIPSIS));
    }

    // Two striped market stalls under a square moon, shared by both forms.
    private static Node<FormResponse> market() {
        var sky = Canvas.<FormResponse>builder(76, 25);
        bar(sky, 35, 3, 6, 6, 0xffedbd);
        bar(sky, 3, 5, 1, 1, WHITE);
        bar(sky, 69, 2, 1, 1, WHITE);
        bar(sky, 0, 23, 76, 2, INK);
        for (int x : new int[]{7, 45}) {
            bar(sky, x + 2, 11, 20, 12, INK);
            bar(sky, x + 4, 14, 16, 5, 0xb46550);
            bar(sky, x + 6, 15, 4, 4, GOLD);
            bar(sky, x + 14, 15, 4, 4, GOLD);
            bar(sky, x + 2, 8, 20, 2, WHITE);
            for (int i = 0; i < 6; i++) {
                bar(sky, x + i * 4, 10, 4, 3, i % 2 == 0 ? WHITE : x == 7 ? 0xe08479 : MINT);
            }
            bar(sky, x, 19, 24, 2, 0x825348);
        }
        return sky.build();
    }

    private static void bar(Canvas.Builder<FormResponse> canvas, int x, int y, int w, int h, int color) {
        canvas.at(x, y, Shape.rectangle().width(w).height(h).fill(color).build());
    }
}
