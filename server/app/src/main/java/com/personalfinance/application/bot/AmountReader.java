package com.personalfinance.application.bot;

import com.personalfinance.domain.ledger.Entry;
import com.personalfinance.domain.shared.Money;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lee el monto de una frase plegada, en pesos.
 *
 * <p>Lo que sabe leer, todo medido en el spike contra frases reales:
 * <ul>
 *   <li>enteros: {@code 18000};
 *   <li>con separador de miles, punto o coma, siempre en grupos de tres:
 *       {@code 25.000}, {@code 1.250.000}, {@code 25,000};
 *   <li>con multiplicador, pegado o separado: {@code 25 mil}, {@code 25k},
 *       {@code 20 lucas}, {@code 2 millones}, {@code 2 palos};
 *   <li>decimales ({@code 1,5}), <strong>solo</strong> con multiplicador:
 *       {@code 1,5 millones}. Sin él, «25.00» podría ser veinticinco pesos o
 *       veinticinco mil escritos a medias, y no se adivina;
 *   <li>el signo {@code $} delante.
 * </ul>
 *
 * <p>Un número pegado a letras no es un candidato: «d1» es un comercio. Y si hay
 * más de un candidato, o uno que no se sabe leer, el monto queda vacío y el bot
 * lo pregunta. Los tramos de todos los candidatos se devuelven igual, para que
 * ningún número sobrante se lea después como otra cosa.
 */
public final class AmountReader {

    /**
     * Diez mil millones de pesos: los 10¹² centavos que el libro admite en un
     * apunte. Más que eso sería proponer algo que el libro va a rechazar.
     */
    public static final long MAX_PESOS = Entry.MAX_ABSOLUTE_CENTS / 100;

    /**
     * El número va en un grupo atómico: si lo que le sigue no sirve, no se
     * permite retroceder a un pedazo de él («25.000x» no se vuelve «25»). Un
     * punto o una coma al final es puntuación de la frase, no del número.
     */
    private static final Pattern CANDIDATE = Pattern.compile(
            "(?<![\\w.,$])(?:\\$ ?)?((?>\\d[\\d.,]*\\d|\\d))"
                    + "(?: ?(mil|k|lucas|luca|millones|millon|palos|palo)(?![a-z]))?"
                    + "(?!\\w)");

    private static final Map<String, BigDecimal> MULTIPLIERS = Map.of(
            "mil", BigDecimal.valueOf(1_000),
            "k", BigDecimal.valueOf(1_000),
            "lucas", BigDecimal.valueOf(1_000),
            "luca", BigDecimal.valueOf(1_000),
            "millones", BigDecimal.valueOf(1_000_000),
            "millon", BigDecimal.valueOf(1_000_000),
            "palos", BigDecimal.valueOf(1_000_000),
            "palo", BigDecimal.valueOf(1_000_000));

    private static final Pattern THOUSANDS = Pattern.compile("\\d{1,3}(?:[.,]\\d{3})+");
    private static final Pattern DECIMAL = Pattern.compile("\\d+[.,]\\d{1,2}");
    private static final Pattern INTEGER = Pattern.compile("\\d+");

    public static AmountReading read(String folded) {
        List<Span> used = new ArrayList<>();
        List<Optional<Money>> values = new ArrayList<>();

        Matcher candidate = CANDIDATE.matcher(folded);
        while (candidate.find()) {
            used.add(new Span(candidate.start(), candidate.end()));
            values.add(valueOf(candidate.group(1), candidate.group(2)));
        }

        Optional<Money> amount = values.size() == 1 ? values.get(0) : Optional.empty();
        return new AmountReading(amount, used);
    }

    private static Optional<Money> valueOf(String number, String multiplier) {
        BigDecimal value;
        if (THOUSANDS.matcher(number).matches()) {
            value = new BigDecimal(number.replaceAll("[.,]", ""));
        } else if (multiplier != null && DECIMAL.matcher(number).matches()) {
            value = new BigDecimal(number.replace(',', '.'));
        } else if (INTEGER.matcher(number).matches()) {
            value = new BigDecimal(number);
        } else {
            return Optional.empty();
        }

        if (multiplier != null) {
            value = value.multiply(MULTIPLIERS.get(multiplier));
        }

        if (value.signum() <= 0
                || value.compareTo(BigDecimal.valueOf(MAX_PESOS)) > 0
                || value.stripTrailingZeros().scale() > 0) {
            return Optional.empty();
        }
        return Optional.of(Money.ofUnits(value.longValueExact()));
    }

    private AmountReader() {
    }
}
