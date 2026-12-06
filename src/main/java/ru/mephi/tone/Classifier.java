package ru.mephi.tone;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class Classifier {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");
    private final Set<String> vocabulary = new HashSet<>();
    private final Map<String, Map<String, Integer>> counts = new TreeMap<>();
    private final Map<String, Integer> totals = new HashMap<>();

    public Classifier() throws IOException {
        try (var input = Classifier.class.getResourceAsStream("/train.tsv");
             var reader = new BufferedReader(new InputStreamReader(
                     Objects.requireNonNull(input), StandardCharsets.UTF_8))) {
            for (String row; (row = reader.readLine()) != null;) {
                String[] fields = row.split("\t", 2);
                var words = counts.computeIfAbsent(fields[0], key -> new HashMap<>());
                for (String token : tokens(fields[1])) {
                    vocabulary.add(token);
                    words.merge(token, 1, Integer::sum);
                    totals.merge(fields[0], 1, Integer::sum);
                }
            }
        }
    }

    private List<String> tokens(String text) {
        return WORD.matcher(text.toLowerCase(Locale.ROOT)).results()
                .map(match -> match.group()).toList();
    }

    public String predict(String text) {
        var known = tokens(text).stream().filter(vocabulary::contains).toList();
        if (known.isEmpty()) return "neutral";
        double best = Double.NEGATIVE_INFINITY;
        String winner = "neutral";
        for (var entry : counts.entrySet()) {
            double score = 0;
            double denominator = totals.get(entry.getKey()) + vocabulary.size();
            for (String token : known) {
                score += Math.log((1.0 + entry.getValue().getOrDefault(token, 0)) / denominator);
            }
            if (score > best) {
                best = score;
                winner = entry.getKey();
            } else if (score == best) {
                winner = "neutral";
            }
        }
        return winner;
    }
}
