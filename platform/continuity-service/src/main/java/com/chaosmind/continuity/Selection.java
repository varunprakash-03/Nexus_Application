package com.chaosmind.continuity;

import java.time.*;
import java.util.*;

final class Selection {
    static final int BUDGET = 20 * 1024 * 1024;

    static List<Source.Entry> choose(List<Source.Entry> candidates, Instant now, int budget) {
        return fit(candidates, Comparator.<Source.Entry,Boolean>comparing(Source.Entry::critical).reversed()
                .thenComparing(Comparator.<Source.Entry>comparingDouble(e -> score(e, now)).reversed()), budget);
    }

    static List<Source.Entry> fit(List<Source.Entry> candidates, Comparator<Source.Entry> order, int budget) {
        var ranked = candidates.stream()
                .filter(e -> "PUBLIC".equals(e.classification()) && e.size() > 0 && e.size() <= 5242880)
                .sorted(order.thenComparing(Source.Entry::id)).toList();
        var result = new ArrayList<Source.Entry>();
        for (var entry : ranked) {
            if (entry.size() <= budget) {
                result.add(entry);
                budget -= entry.size();
            }
        }
        return result;
    }

    private static double score(Source.Entry e, Instant now) {
        double days = Math.max(0, Duration.between(e.modified(), now).toDays());
        return (1 + Math.log1p(e.reads()) + 2 / (1 + days / 7))
                / ((1 + e.size() / 1048576.0) * (1 + 0.25 * Math.log1p(e.updates30d())));
    }

    static boolean matches(byte[] bytes, String checksum) {
        try {
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(bytes)).equals(checksum);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
