package com.ultikits.plugins.trade.i18n;

import com.ultikits.plugins.trade.service.TradeService;

import static org.mockito.Mockito.lenient;

public final class TradeSeams {
    private TradeSeams() {
    }

    public static void speak(TradeService service, String locale) {
        lenient().when(service.getText()).thenReturn(CatalogueText.renderer(locale));
    }
}
