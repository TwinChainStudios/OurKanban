package com.twinchainstudios.ourkanban.api.core;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Puts things in an order chosen by a person who may be looking at a slightly old list. */
public final class Order {

    private Order() {}

    /**
     * The items in the order of {@code ids}. Items it does not name (someone may have just added
     * one) keep their order after the rest, and unknown ids are ignored.
     */
    public static <T> List<T> by(List<T> items, Function<T, Long> id, List<Long> ids) {
        Map<Long, Integer> place = new HashMap<>();
        for (Long i : ids) place.putIfAbsent(i, place.size());
        // The sort is stable, so items that are not named stay in their current order.
        return items.stream().sorted(Comparator.comparing(t -> place.getOrDefault(id.apply(t), Integer.MAX_VALUE))).toList();
    }
}
