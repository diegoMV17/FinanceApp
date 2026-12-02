package com.personalfinance.application.bot;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Q9. Los tres corpus del spike, como test de aceptación del parser.
 *
 * <p>Cada frase sale <em>correcta</em>, <em>correcta con una pregunta</em>,
 * <em>sin entender</em> o <em>equivocada sin avisar</em>, juzgada igual que en
 * el spike. La condición dura es la última: <strong>cero equivocadas sin
 * avisar</strong>, porque una propuesta equivocada que nadie lee con cuidado es
 * un movimiento equivocado en el libro.
 *
 * <p>Y un piso de correctas, el que midió el spike. Sin él, un parser que lo
 * preguntara todo pasaría con cero equivocadas y no serviría para nada.
 */
@DisplayName("Los corpus del spike")
class CorpusAcceptanceTest {

    enum Verdict { CORRECT, WITH_QUESTION, NOT_UNDERSTOOD, SILENT_WRONG }

    @ParameterizedTest(name = "Q9 · {0}: cero equivocadas sin avisar y al menos {1} correctas")
    @CsvSource({
        "corpus-anonimizado.txt, 17",
        "corpus-sintetico.txt,   27",
        "corpus-adversario.txt,  9",
    })
    void noSilentMistakes(String file, int spikeCorrect) throws IOException {
        Map<Verdict, Integer> counts = new EnumMap<>(Verdict.class);
        StringBuilder report = new StringBuilder("\n=== " + file + " ===\n");

        for (String line : lines(file)) {
            int bar = line.lastIndexOf('|');
            String phrase = unescape(line.substring(0, bar).strip());
            Map<String, String> expected = expectations(line.substring(bar + 1));
            Reading reading = BotFixture.read(phrase);
            List<String> notes = new ArrayList<>();

            Verdict verdict = judge(expected, reading, notes);

            counts.merge(verdict, 1, Integer::sum);
            report.append(String.format(Locale.ROOT, "%-14s %-48s %s%n",
                    verdict, phrase, notes));
        }
        report.append(counts).append('\n');
        System.out.println(report);

        assertThat(counts.getOrDefault(Verdict.SILENT_WRONG, 0))
                .as(report.toString())
                .isZero();
        assertThat(counts.getOrDefault(Verdict.CORRECT, 0))
                .as(report.toString())
                .isGreaterThanOrEqualTo(spikeCorrect);
    }

    private static Verdict judge(Map<String, String> exp, Reading reading, List<String> notes) {
        boolean expectNotUnderstood = exp.containsKey("unparsed");
        if (!(reading instanceof Reading.Understood understood)) {
            return expectNotUnderstood ? Verdict.CORRECT : Verdict.NOT_UNDERSTOOD;
        }
        Proposal act = understood.proposal();
        Set<Gap> asks = act.gaps();
        if (expectNotUnderstood && asks.contains(Gap.KIND)) {
            return Verdict.WITH_QUESTION;
        }
        if (expectNotUnderstood) {
            notes.add("debía no entender");
            return Verdict.SILENT_WRONG;
        }

        Map<String, Gap> gapOf = Map.of(
                "kind", Gap.KIND, "amount", Gap.AMOUNT, "category", Gap.CATEGORY,
                "account", Gap.ACCOUNT, "to", Gap.DESTINATION, "person", Gap.PERSON,
                "date", Gap.DATE);

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("kind", act.kind().name());
        fields.put("amount", act.amount() == null ? null : Long.toString(act.amount().cents() / 100));
        fields.put("category", name(act.category()));
        fields.put("account", name(act.account()));
        fields.put("to", name(act.destination()));
        fields.put("person", personName(act.person()));
        // Si pregunta el tipo, lo que depende del tipo se pregunta después: no se juzga.
        if (asks.contains(Gap.KIND)) {
            fields.keySet().retainAll(Set.of("amount", "account"));
        }

        boolean wrong = false;
        for (Map.Entry<String, String> field : fields.entrySet()) {
            String expected = exp.get(field.getKey());
            String actual = field.getValue();
            boolean asked = asks.contains(gapOf.get(field.getKey()));
            if (actual != null && !actual.equals(expected) && !asked) {
                notes.add(field.getKey() + " " + actual + "≠" + expected);
                wrong = true;
            }
            if (actual == null && expected != null && !asked) {
                notes.add(field.getKey() + " falta sin preguntar");
                wrong = true;
            }
        }

        boolean expectNew = Boolean.parseBoolean(exp.getOrDefault("new", "false"));
        if (!asks.contains(Gap.KIND) && expectNew != (act.person() instanceof PersonRef.Newcomer)) {
            notes.add("persona nueva al revés");
            wrong = true;
        }

        int days = Integer.parseInt(exp.getOrDefault("days", "0"));
        if (!asks.contains(Gap.DATE) && !BotFixture.TODAY.minusDays(days).equals(act.date())) {
            notes.add("fecha " + act.date());
            wrong = true;
        }

        Set<Gap> expectedAsks = new LinkedHashSet<>();
        if (exp.containsKey("ask")) {
            Arrays.stream(exp.get("ask").split(",")).map(String::strip).map(gapOf::get)
                    .forEach(expectedAsks::add);
        }
        if (!asks.containsAll(expectedAsks)) {
            notes.add("no preguntó " + expectedAsks);
            wrong = true;
        }

        notes.add("pide " + asks);
        if (wrong) {
            return Verdict.SILENT_WRONG;
        }
        return asks.isEmpty() ? Verdict.CORRECT : Verdict.WITH_QUESTION;
    }

    private static String name(Object id) {
        return id == null ? null : BotFixture.NAMES.get(id);
    }

    private static String personName(PersonRef person) {
        return switch (person) {
            case null -> null;
            case PersonRef.Known known -> BotFixture.NAMES.get(known.id());
            case PersonRef.Newcomer newcomer -> newcomer.name();
        };
    }

    private static List<String> lines(String file) throws IOException {
        try (InputStream in = CorpusAcceptanceTest.class.getResourceAsStream("/bot/" + file)) {
            return new String(Objects.requireNonNull(in, file).readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .filter(line -> !line.isBlank() && !line.startsWith("#"))
                    .toList();
        }
    }

    private static Map<String, String> expectations(String spec) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String part : spec.split(";")) {
            String p = part.strip();
            if (p.isEmpty()) {
                continue;
            }
            int eq = p.indexOf('=');
            if (eq < 0) {
                out.put(p, "true");
            } else {
                out.put(p.substring(0, eq).strip(), p.substring(eq + 1).strip());
            }
        }
        return out;
    }

    private static String unescape(String s) {
        Matcher m = Pattern.compile("\\\\u([0-9A-Fa-f]{4})").matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(
                    String.valueOf((char) Integer.parseInt(m.group(1), 16))));
        }
        m.appendTail(out);
        return out.toString();
    }
}
