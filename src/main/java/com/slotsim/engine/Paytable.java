package com.slotsim.engine;

import java.util.List;
import java.util.Map;

/** Immutable game definition: reel strips, paylines and pays (multipliers of the line bet for 3, 4, 5 of a kind). */
public record Paytable(
        String version,
        int rows,
        List<List<String>> reels,
        List<List<Integer>> paylines,
        Map<String, List<Integer>> pays) {

    public Paytable {
        reels = List.copyOf(reels.stream().map(List::copyOf).toList());
        paylines = List.copyOf(paylines.stream().map(List::copyOf).toList());
        pays = Map.copyOf(pays);
        if (reels.size() != 5) {
            throw new IllegalArgumentException("Expected 5 reels, got " + reels.size());
        }
        if (rows != 3) {
            throw new IllegalArgumentException("Expected 3 rows, got " + rows);
        }
        if (paylines.size() != 10) {
            throw new IllegalArgumentException("Expected 10 paylines, got " + paylines.size());
        }
        for (List<Integer> line : paylines) {
            if (line.size() != 5 || line.stream().anyMatch(r -> r < 0 || r >= rows)) {
                throw new IllegalArgumentException("Invalid payline " + line);
            }
        }
        for (List<Integer> p : pays.values()) {
            if (p.size() != 3) {
                throw new IllegalArgumentException("Each symbol needs pays for 3, 4 and 5 of a kind");
            }
        }
    }
}
