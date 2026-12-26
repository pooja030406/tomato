package com.tomato.live.service;

public final class Geo {
    private Geo() {
    }

    public static double distanceKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(dLng / 2), 2);
        return 6371.0 * 2 * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    public static int etaMinutes(double km, double speedKmh) {
        return (int) Math.max(1, Math.ceil(km / speedKmh * 60));
    }
}
