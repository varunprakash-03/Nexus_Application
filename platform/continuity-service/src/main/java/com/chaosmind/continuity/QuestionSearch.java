package com.chaosmind.continuity;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import static com.chaosmind.continuity.BackupController.Passage;

final class QuestionSearch {
    private static final int LIMIT = 48;
    private static final Semaphore CPU = new Semaphore(1);
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final Set<String> STOP = Set.of("a","an","and","are","can","do","does","for",
            "how","i","in","is","it","my","of","on","the","to","what","when","where","with");
    private record Candidate(Passage passage, double score, int order) {}
    record Results(String mode, boolean limited, List<Passage> documents) {}
    private static final Comparator<Candidate> BEST = Comparator.comparingDouble(Candidate::score)
            .reversed().thenComparingInt(Candidate::order);
    private final PriorityQueue<Candidate> pool = new PriorityQueue<>(BEST.reversed());
    private final String question;
    private final Set<String> terms;
    private int count;

    QuestionSearch(String question) {
        this.question = question.strip().toLowerCase(Locale.ROOT);
        terms = words(this.question);
    }

    private static Set<String> words(String text) {
        Set<String> result = new HashSet<>();
        var matcher = WORD.matcher(text);
        while (matcher.find()) {
            String word = matcher.group();
            if (!STOP.contains(word)) result.add(word);
        }
        return result;
    }

    void add(Passage passage) {
        String text = passage.quote().toLowerCase(Locale.ROOT);
        var common = words(text);
        common.retainAll(terms);
        double score = (double) common.size() / Math.max(1, terms.size());
        if (!terms.isEmpty() && text.contains(question)) score = 1;
        pool.add(new Candidate(passage, score, count++));
        if (pool.size() > LIMIT) pool.remove();
    }

    Results rank(String home) {
        var candidates = pool.stream().sorted(BEST).toList();
        double[] similarity = similarities(home, candidates);
        List<Candidate> ranked = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            var c = candidates.get(i);
            if (c.score() == 0 && (similarity == null || similarity[i] < 0.35)) continue;
            double score = similarity == null ? c.score() : 0.7 * similarity[i] + 0.3 * c.score();
            ranked.add(new Candidate(c.passage(), score, c.order()));
        }
        ranked.sort(BEST);
        Set<UUID> seen = new HashSet<>();
        return new Results(similarity == null ? "keywords" : "hybrid", count > LIMIT,
                ranked.stream().map(Candidate::passage).filter(p -> seen.add(p.id())).limit(10).toList());
    }

    private double[] similarities(String home, List<Candidate> candidates) {
        if (home == null || candidates.isEmpty() || !CPU.tryAcquire()) return null;
        Process worker = null;
        try {
            Path root = Path.of(home).toAbsolutePath();
            Path python = root.resolve(".venv/Scripts/python.exe");
            if (!Files.isRegularFile(python) || !Files.isRegularFile(root.resolve("model/model.onnx"))) return null;
            var builder = new ProcessBuilder(python.toString(), "-I", root.resolve("rank.py").toString())
                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            builder.environment().keySet().removeIf(k -> !Set.of("SYSTEMROOT","WINDIR","TEMP","TMP","PATH")
                    .contains(k.toUpperCase(Locale.ROOT)));
            builder.environment().put("HF_HUB_OFFLINE", "1");
            builder.environment().put("RAYON_NUM_THREADS", "2");
            worker = builder.start();
            Process process = worker;
            // Include blocked pipe writes and model startup in the timeout.
            var task = new FutureTask<double[]>(() -> {
                try (var out = process.outputWriter(StandardCharsets.US_ASCII)) {
                    send(out, question);
                    for (var c : candidates) send(out, c.passage().quote());
                }
                double[] values;
                try (var input = process.inputReader(StandardCharsets.US_ASCII)) {
                    values = input.lines().limit(LIMIT + 1).mapToDouble(Double::parseDouble).toArray();
                }
                if (process.waitFor() != 0 || values.length != candidates.size()
                        || Arrays.stream(values).anyMatch(v -> !Double.isFinite(v) || Math.abs(v) > 1.00001)) return null;
                return values;
            });
            Thread.startVirtualThread(task);
            return task.get(6, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (IOException | ExecutionException | TimeoutException | InvalidPathException unavailable) {
            return null;
        } finally {
            if (worker != null && worker.isAlive()) worker.destroyForcibly();
            CPU.release();
        }
    }

    private static void send(BufferedWriter out, String text) throws IOException {
        out.write(Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)));
        out.newLine();
    }
}
