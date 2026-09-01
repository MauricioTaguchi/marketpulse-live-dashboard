package com.mauricio.marketpulse.marketdata.application;

public interface MarketDataSource {

    void start();

    void stop();

    String name();
}
