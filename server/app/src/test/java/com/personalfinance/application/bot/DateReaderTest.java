package com.personalfinance.application.bot;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Q8. La fecha de una frase plegada.
 *
 * <p>Hoy, ayer y antier se leen. Lo demás que suena a fecha («el lunes», «el
 * 15», «la semana pasada») se pregunta, y queda marcado como usado: el 15 de
 * «el 15» no es un monto.
 */
@DisplayName("El lector de fechas")
class DateReaderTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

    @ParameterizedTest(name = "Q8 · «{0}» fue hace {1} días")
    @CsvSource(delimiter = '|', value = {
        "gaste 18000 en el almuerzo         | 0",
        "hoy gaste 18000 en el almuerzo     | 0",
        "ayer gaste 18000 en el almuerzo    | 1",
        "gaste 18000 ayer                   | 1",
        "antier gaste 18000                 | 2",
        "anteayer gaste 18000               | 2",
        "antes de ayer gaste 18000          | 2",
        "ayer ayer gaste 18000              | 1",
    })
    void readsTheDate(String folded, int daysAgo) {
        DateReading reading = DateReader.read(folded.strip(), TODAY);

        assertThat(reading.date()).contains(TODAY.minusDays(daysAgo));
    }

    @ParameterizedTest(name = "Q8 · «{0}» se pregunta")
    @ValueSource(strings = {
        "gaste 20000 en almuerzo el lunes",
        "el martes gaste 20000",
        "gaste 20000 el miercoles",
        "gaste 20000 el sabado",
        "gaste 20000 en almuerzo el 15",
        "gaste 20000 el 15 de marzo",
        "gaste 20000 la semana pasada",
        "gaste 20000 el mes pasado",
        "anoche gaste 20000",
        "ayer o antier gaste 20000",
        "hoy y ayer gaste 20000",
    })
    void asks(String folded) {
        assertThat(DateReader.read(folded, TODAY).date()).isEmpty();
    }

    @Test
    @DisplayName("Q8 · «el 15» queda marcado como usado, con su número")
    void theFifteenthIsUsed() {
        String folded = "gaste 20000 en almuerzo el 15";
        DateReading reading = DateReader.read(folded, TODAY);

        assertThat(reading.used())
                .anySatisfy(span ->
                        assertThat(folded.substring(span.start(), span.end())).isEqualTo("el 15"));
    }

    @Test
    @DisplayName("Q8 · «ayer» queda marcado como usado")
    void yesterdayIsUsed() {
        String folded = "gaste 20000 ayer";

        assertThat(DateReader.read(folded, TODAY).used())
                .singleElement()
                .satisfies(span ->
                        assertThat(folded.substring(span.start(), span.end())).isEqualTo("ayer"));
    }

    @Test
    @DisplayName("Q8 · «ayer» dentro de otra palabra no es una fecha")
    void yesterdayInsideAWordIsNotADate() {
        assertThat(DateReader.read("gaste 20000 en playeras", TODAY).date()).contains(TODAY);
        assertThat(DateReader.read("gaste 20000 en playeras", TODAY).used()).isEmpty();
    }
}
