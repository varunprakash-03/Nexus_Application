package com.chaosmind.continuity;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PolicyBenchmarkTests {
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private static final int FILES = 120;
    private static final int WARMUP = 7;
    private static final int DAYS = 35;
    private static final int REQUESTS = 500;
    private static final int MIB = 1 << 20;

    private static Source.Entry entry(int i, boolean critical, int updates, long reads, int size) {
        return new Source.Entry(new UUID(0,i), 1, "demo", "employee", "text/plain", START,
                "", size, "", reads, i%10 == 0 ? "PRIVATE" : "PUBLIC", critical, updates);
    }

    @Test
    void hardEligibilityThenCriticalityThenChurn() {
        var restricted = entry(0,true,0,10000,1);
        var critical = entry(1,true,20,0,3);
        var frequent = entry(2,false,15,200,2);
        var stable = entry(3,false,0,200,2);
        var pool = List.of(restricted,frequent,critical,stable);
        assertEquals(List.of(critical,stable),Selection.choose(pool,START,5));
        assertEquals(List.of(stable),Selection.choose(pool,START,2));
        assertEquals(List.of(),Selection.choose(pool,START,0));
    }

    private static class FileHistory {
        final int index;
        final int size;
        int revision = 1;
        long reads;
        long lastRead = -1;
        Instant modified = START;
        final Deque<Instant> changes = new ArrayDeque<>();

        FileHistory(int index, Random random) {
            this.index = index;
            size = (1 + random.nextInt(16)) * MIB / 8;
        }

        Source.Entry snapshot(Instant today, Random random) {
            if (random.nextDouble() < (index%4==0 ? 0.45 : 0.025)) {
                changes.addLast(today);
                modified = today;
                revision++;
            }
            while (!changes.isEmpty() && changes.getFirst().isBefore(today.minus(30, ChronoUnit.DAYS))) {
                changes.removeFirst();
            }
            return new Source.Entry(new UUID(0,index), revision, "fiction-"+index, "employee",
                    "text/plain", modified, "", size, "", reads, index%10==0 ? "PRIVATE" : "PUBLIC",
                    index%13==0, changes.size());
        }
    }

    enum Policy {
        ADAPTIVE, LRU, LFU, CRITICAL_LRU, CRITICAL_LFU, STATIC_CRITICAL, FULL;

        List<Source.Entry> pick(List<Source.Entry> catalog, Instant day, FileHistory[] files) {
            Comparator<Source.Entry> recent = Comparator.comparingLong(
                    e -> files[(int)e.id().getLeastSignificantBits()].lastRead);
            var critical = Comparator.comparing(Source.Entry::critical).reversed();
            var frequent = Comparator.comparingLong(Source.Entry::reads).reversed();
            return switch (this) {
                case ADAPTIVE -> Selection.choose(catalog,day,Selection.BUDGET);
                case LRU -> Selection.fit(catalog,recent.reversed(),Selection.BUDGET);
                case LFU -> Selection.fit(catalog,frequent,Selection.BUDGET);
                case CRITICAL_LRU -> Selection.fit(catalog,critical.thenComparing(recent.reversed()),Selection.BUDGET);
                case CRITICAL_LFU -> Selection.fit(catalog,critical.thenComparing(frequent),Selection.BUDGET);
                case STATIC_CRITICAL -> Selection.fit(catalog.stream().filter(Source.Entry::critical).toList(),
                        Comparator.comparing(Source.Entry::id),Selection.BUDGET);
                case FULL -> Selection.fit(catalog,Comparator.comparing(Source.Entry::id),Integer.MAX_VALUE);
            };
        }
    }

    static class Metrics {
        Map<UUID,Integer> previous = Map.of();
        long hits, used, critical, eligibleCritical, transferred;

        void observe(Policy policy, List<Source.Entry> selected, List<Source.Entry> catalog, int[] requests) {
            Map<UUID,Integer> snapshot = new HashMap<>();
            long bytes = 0;
            for (var file : selected) {
                assertEquals("PUBLIC",file.classification());
                assertNull(snapshot.put(file.id(),file.revision()));
                bytes += file.size();
                if (file.critical()) critical++;
                if (!Objects.equals(previous.get(file.id()),file.revision())) transferred += file.size();
            }
            assertTrue(policy == Policy.FULL || bytes <= Selection.BUDGET);
            used += bytes;
            eligibleCritical += catalog.stream().filter(e -> e.critical() && e.classification().equals("PUBLIC")).count();
            for (int index : requests) if (snapshot.containsKey(new UUID(0,index))) hits++;
            previous = snapshot;
        }

        String report(String scenario, Policy policy) {
            return String.format(Locale.ROOT, "RESULT %s %s %.2f %.2f %.2f %.2f",scenario,policy,
                    100.0*hits/(DAYS*REQUESTS), 100.0*critical/eligibleCritical,
                    (double)used/MIB/DAYS, (double)transferred/MIB);
        }
    }

    @Test
    void replayTwoDemandPatterns() {
        for (boolean shift : List.of(false,true)) {
            Random catalogRandom = new Random(318);
            Random traffic = new Random(417);
            var files = new FileHistory[FILES];
            for (int i=0; i<FILES; i++) files[i] = new FileHistory(i,catalogRandom);
            var scores = new EnumMap<Policy,Metrics>(Policy.class);
            for (Policy p : Policy.values()) scores.put(p,new Metrics());
            for (int day=0; day<WARMUP+DAYS; day++) {
                Instant today = START.plus(day,ChronoUnit.DAYS);
                var catalog = Arrays.stream(files).map(f -> f.snapshot(today,catalogRandom)).toList();
                int offset = shift ? (day/7)*20 : 0;
                int[] requests = new int[REQUESTS];
                for (int i=0; i<REQUESTS; i++) {
                    int index;
                    do {
                        index = (offset + traffic.nextInt(traffic.nextDouble()<0.8 ? 15 : FILES)) % FILES;
                    } while (index%10==0);
                    requests[i] = index;
                }
                if (day>=WARMUP) {
                    for (var p: Policy.values()) {
                        scores.get(p).observe(p,p.pick(catalog,today,files),catalog,requests);
                    }
                }
                // Reveal today's demand only after every policy has frozen its snapshot.
                for (int i=0; i<REQUESTS; i++) {
                    FileHistory file = files[requests[i]];
                    file.reads++;
                    file.lastRead = (long)day*REQUESTS+i;
                }
            }
            assertEquals(DAYS*REQUESTS,scores.get(Policy.FULL).hits);
            assertEquals(scores.get(Policy.FULL).critical,scores.get(Policy.FULL).eligibleCritical);
            scores.forEach((policy,metrics) -> System.out.println(metrics.report(shift?"rotating":"stable",policy)));
        }
    }
}
