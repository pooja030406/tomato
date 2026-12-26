package com.tomato.live.service;

import com.tomato.live.entity.OrderStatus;
import java.util.Locale;
import java.util.regex.Pattern;

/** Deterministic wording and a conservative check on model output. */
public final class Grounding {
    private static final Pattern NUMBER = Pattern.compile("(\\d+)\\s*(?:minutes?|mins?)\\b");

    private Grounding() {
    }

    /** False when the text may contradict the data; a false negative only costs the fallback answer. */
    public static boolean consistent(String answer, OrderStatus status, Integer eta) {
        String a = answer.toLowerCase(Locale.ROOT);
        if (status != OrderStatus.DELIVERED && a.contains("delivered")) return false;
        if (status != OrderStatus.PICKED_UP && status != OrderStatus.DELIVERED
                && (a.contains("picked up") || a.contains("picked-up") || a.contains("on the way")
                || a.contains("on its way") || a.contains("out for delivery"))) return false;
        if (status != OrderStatus.CANCELLED && a.contains("cancel")) return false;
        var m = NUMBER.matcher(a);
        while (m.find()) {
            if (eta == null || !m.group(1).equals(eta.toString())) return false;
        }
        return true;
    }

    public static String fallback(OrderStatus status, boolean paid, boolean riderAssigned, Integer eta) {
        String base = switch (status) {
            case PLACED -> paid ? "Your order is paid and waiting for the restaurant to accept it."
                    : "Your order is placed and payment has not been confirmed yet.";
            case ACCEPTED -> "The restaurant has accepted your order and is preparing it.";
            case READY -> riderAssigned ? "Your order is ready and a rider is assigned to collect it."
                    : "Your order is ready and we are looking for a rider.";
            case PICKED_UP -> "Your order is picked up.";
            case DELIVERED -> "Your order has been delivered.";
            case CANCELLED -> "Your order was cancelled.";
        };
        return eta == null ? base : base + " Estimated arrival is in about " + eta + " minutes.";
    }
}
