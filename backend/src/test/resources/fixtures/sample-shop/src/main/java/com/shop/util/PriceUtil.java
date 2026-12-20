package com.shop.util;

public class PriceUtil {
    public static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
