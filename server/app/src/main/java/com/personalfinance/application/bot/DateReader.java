package com.personalfinance.application.bot;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lee la fecha de una frase plegada.
 *
 * <p>Sin fecha, es hoy. Hoy, ayer y antier se leen. Todo lo demás que suena a
 * fecha («el lunes», «el 15», «anoche», «la semana pasada») se pregunta, y lo
 * mismo dos fechas distintas en la misma frase. El lector corre antes que el de
 * montos y marca como usado lo que encontró: el 15 de «el 15» no es un monto.
 *
 * <p>«Hoy» lo decide quien llama, en la zona del dueño: aquí no se lee ningún
 * reloj.
 */
public final class DateReader {

    /** El orden importa: «antes de ayer» se lee antes que «ayer». */
    private static final Map<Pattern, Integer> DAYS_AGO = new LinkedHashMap<>();

    static {
        DAYS_AGO.put(Pattern.compile("\\b(?:antier|anteayer|antes +de +ayer)\\b"), 2);
        DAYS_AGO.put(Pattern.compile("\\bayer\\b"), 1);
        DAYS_AGO.put(Pattern.compile("\\bhoy\\b"), 0);
    }

    private static final Pattern UNREADABLE = Pattern.compile(
            "\\b(?:el +)?(?:lunes|martes|miercoles|jueves|viernes|sabado|domingo)\\b"
                    + "|\\banoche\\b"
                    + "|\\b(?:la +)?semana +pasada\\b"
                    + "|\\bel +mes +pasado\\b"
                    + "|\\bel +\\d{1,2}(?: +de +[a-z]+)?\\b");

    public static DateReading read(String folded, LocalDate today) {
        StringBuilder text = new StringBuilder(folded);
        List<Span> used = new ArrayList<>();

        boolean unreadable = collect(UNREADABLE, text, used);

        Set<Integer> found = new LinkedHashSet<>();
        for (Map.Entry<Pattern, Integer> rule : DAYS_AGO.entrySet()) {
            if (collect(rule.getKey(), text, used)) {
                found.add(rule.getValue());
            }
        }

        if (unreadable || found.size() > 1) {
            return new DateReading(Optional.empty(), used);
        }
        int daysAgo = found.isEmpty() ? 0 : found.iterator().next();
        return new DateReading(Optional.of(today.minusDays(daysAgo)), used);
    }

    /** Marca y borra cada tramo que calza, para que el patrón siguiente no lo relea. */
    private static boolean collect(Pattern pattern, StringBuilder text, List<Span> used) {
        Matcher matcher = pattern.matcher(text);
        List<Span> spans = new ArrayList<>();
        while (matcher.find()) {
            spans.add(new Span(matcher.start(), matcher.end()));
        }
        for (Span span : spans) {
            for (int i = span.start(); i < span.end(); i++) {
                text.setCharAt(i, ' ');
            }
        }
        used.addAll(spans);
        return !spans.isEmpty();
    }

    private DateReader() {
    }
}
