package com.globalquran.app.car;

import java.net.HttpURLConnection;

/** The API address and the app's identification header, for the car and widget code. */
public final class CarApi {
    private CarApi() { }
    public static final String BASE = CarReciters.API;
    public static void sign(HttpURLConnection c) { c.setRequestProperty("X-API-Key", CarReciters.KEY); }
}
