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
    private record Candidate(Passage passage, double score, int order, boolean firstChunk) {}
    record Results(String mode, boolean limited, List<Passage> documents, GroundedAnswer answer) {}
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
        add(passage, true);
    }

    void add(Passage passage, boolean firstChunk) {
        String text = passage.quote().toLowerCase(Locale.ROOT);
        var common = words(text);
        common.retainAll(terms);
        double score = (double) common.size() / Math.max(1, terms.size());
        if (!terms.isEmpty() && text.contains(question)) score = 1;
        pool.add(new Candidate(passage, score, count++, firstChunk));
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
            ranked.add(new Candidate(c.passage(), score, c.order(), c.firstChunk()));
        }
        ranked.sort(BEST);
        Set<UUID> seen = new HashSet<>();
        var matches = ranked.stream().filter(c -> seen.add(c.passage().id())).limit(10).toList();
        var answer = similarity == null && !matches.isEmpty() ? GroundedAnswer.abstain("unavailable")
                : answer(home, matches);
        return new Results(similarity == null ? "keywords" : "hybrid", count > LIMIT,
                matches.stream().map(Candidate::passage).toList(), answer);
    }

    private GroundedAnswer answer(String home, List<Candidate> matches) {
        if (matches.isEmpty() || terms.isEmpty() || matches.getFirst().score() < 0.40)
            return GroundedAnswer.abstain("insufficient");
        var best = matches.getFirst();
        if (matches.size() > 1 && best.score() - matches.get(1).score() < 0.08)
            return GroundedAnswer.abstain("ambiguous");
        var lines = run(home, List.of(best), true);
        if (lines == null || lines.size() != 1) return GroundedAnswer.abstain("unavailable");
        try {
            String proposal = new String(Base64.getDecoder().decode(lines.getFirst()), StandardCharsets.UTF_8);
            return GroundedAnswer.verify(best.passage(), best.firstChunk(), proposal).forQuestion(question);
        } catch (IllegalArgumentException invalid) {
            return GroundedAnswer.abstain("unavailable");
        }
    }

    private double[] similarities(String home, List<Candidate> candidates) {
        var lines = run(home, candidates, false);
        if (lines == null || lines.size() != candidates.size()) return null;
        try {
            var values = lines.stream().mapToDouble(Double::parseDouble).toArray();
            return Arrays.stream(values).anyMatch(v -> !Double.isFinite(v) || Math.abs(v) > 1.00001)
                    ? null : values;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private List<String> run(String home, List<Candidate> candidates, boolean generate) {
        if (home == null || candidates.isEmpty() || !CPU.tryAcquire()) return null;
        Process worker = null;
        try {
            Path root = Path.of(home).toAbsolutePath();
            Path python = root.resolve(".venv/Scripts/python.exe");
            if (!Files.isRegularFile(python) || !Files.isRegularFile(root.resolve("model/model.onnx"))) return null;
            var builder = new ProcessBuilder(python.toString(), "-I", root.resolve("rank.py").toString())
                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            if (generate) {
                if (!Files.isRegularFile(root.resolve("model/decoder.onnx"))) return null;
                builder.command().add("--answer");
            }
            builder.environment().keySet().removeIf(k -> !Set.of("SYSTEMROOT","WINDIR","TEMP","TMP","PATH")
                    .contains(k.toUpperCase(Locale.ROOT)));
            builder.environment().put("HF_HUB_OFFLINE", "1");
            builder.environment().put("RAYON_NUM_THREADS", "2");
            worker = builder.start();
            Process process = worker;
            // Include blocked pipe writes and model startup in the timeout.
            var task = new FutureTask<List<String>>(() -> {
                try (var out = process.outputWriter(StandardCharsets.US_ASCII)) {
                    send(out, question);
                    for (var c : candidates) send(out, c.passage().quote());
                }
                List<String> values;
                try (var input = process.inputReader(StandardCharsets.US_ASCII)) {
                    values = input.lines().limit(LIMIT + 1).toList();
                }
                return process.waitFor() == 0 ? values : null;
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
