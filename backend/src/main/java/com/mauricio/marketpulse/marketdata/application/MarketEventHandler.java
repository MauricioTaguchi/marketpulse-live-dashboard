package com.mauricio.marketpulse.marketdata.application;

import com.mauricio.marketpulse.marketdata.domain.MarketEvent;

@FunctionalInterface
public interface MarketEventHandler {

    void handle(MarketEvent event);
}
