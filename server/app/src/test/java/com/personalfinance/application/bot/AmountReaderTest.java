package com.personalfinance.application.bot;

import static org.assertj.core.api.Assertions.assertThat;

import com.personalfinance.domain.shared.Money;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Q7. El monto de una frase plegada, en pesos.
 *
 * <p>Uno solo, o ninguno. Dos números que podrían ser montos, o uno que no se
 * sabe leer, dejan el monto vacío y el bot lo pregunta: «gaste 20 mil 500» no
 * es ni 20.000 ni 20.500 hasta que el dueño lo diga.
 */
@DisplayName("El lector de montos")
class AmountReaderTest {

    @ParameterizedTest(name = "Q7 · «{0}» son {1} pesos")
    @CsvSource(delimiter = '|', value = {
        "gaste 18000 en el almuerzo        | 18000",
        "gaste en el d1 12000              | 12000",
        "gaste 25 mil en almuerzo          | 25000",
        "gaste 25mil en almuerzo           | 25000",
        "gaste 25k en almuerzo             | 25000",
        "gaste $25.000 en almuerzo         | 25000",
        "gaste $ 25.000 en almuerzo        | 25000",
        "gaste 25,000 en almuerzo          | 25000",
        "gaste 1.250.000 en el arriendo    | 1250000",
        "me pagaron 20 lucas               | 20000",
        "me pagaron 1 luca                 | 1000",
        "me pagaron 1,5 millones           | 1500000",
        "me pagaron 2 millones             | 2000000",
        "me pagaron 1 millon               | 1000000",
        "me pagaron 2 palos                | 2000000",
        "me pagaron 2.5 palos              | 2500000",
        "gaste 5000 en pan                 | 5000",
    })
    void readsTheAmount(String folded, long pesos) {
        AmountReading reading = AmountReader.read(folded.strip());

        assertThat(reading.amount()).contains(Money.ofUnits(pesos));
        assertThat(reading.used()).hasSize(1);
    }

    @Nested
    @DisplayName("lo que pregunta")
    class WhatItAsks {

        @ParameterizedTest(name = "Q7 · «{0}» no tiene un monto que se pueda leer")
        @CsvSource(delimiter = '|', value = {
            "gaste 20 mil 500 en almuerzo",
            "gaste 15000 en taxi y 20000 en almuerzo",
            "gaste veinte mil en almuerzo",
            "pague spotify con la lulo",
            "gaste 1,5 en almuerzo",
            "gaste 0 en almuerzo",
            "gaste 25.00 en almuerzo",
            "gaste 25.0000 en almuerzo",
            "gaste 1.2.3 en almuerzo",
        })
        void asks(String folded) {
            assertThat(AmountReader.read(folded).amount()).isEmpty();
        }

        @Test
        @DisplayName("Q7 · nada por encima del tope del libro: 10¹⁰ pesos")
        void nothingAboveTheCap() {
            // 10¹² centavos por apunte es el tope del dominio; leer más sería
            // proponer un movimiento que el libro va a rechazar.
            assertThat(AmountReader.read("gaste 10000000000 en algo").amount())
                    .contains(Money.ofUnits(AmountReader.MAX_PESOS));
            assertThat(AmountReader.read("gaste 10000000001 en algo").amount()).isEmpty();
            assertThat(AmountReader.read("gaste 99999999999999999999999 en algo").amount())
                    .isEmpty();
            assertThat(AmountReader.read("gaste 20000 millones en algo").amount()).isEmpty();
        }

        @Test
        @DisplayName("Q7 · dos montos dejan los dos marcados como usados")
        void twoAmountsAreBothUsed() {
            // Así ningún número sobrante se lee después como otra cosa.
            assertThat(AmountReader.read("le preste 20000 a pedro y 10000 a tono").used())
                    .hasSize(2);
        }
    }

    @Nested
    @DisplayName("lo que no es un monto")
    class NotAnAmount {

        @Test
        @DisplayName("Q7 · un número pegado a letras no cuenta: d1 es un comercio")
        void aNumberGluedToLettersIsNotAnAmount() {
            AmountReading reading = AmountReader.read("gaste 85000 en el d1");

            assertThat(reading.amount()).contains(Money.ofUnits(85_000));
            assertThat(reading.used()).hasSize(1);
        }

        @Test
        @DisplayName("Q7 · «mil» pegado a otra palabra no es un multiplicador")
        void milInsideAWordIsNotAMultiplier() {
            assertThat(AmountReader.read("gaste 20 milanesas").amount())
                    .contains(Money.ofUnits(20));
        }

        @Test
        @DisplayName("Q7 · las posiciones usadas cubren el número y su multiplicador")
        void theSpanCoversTheMultiplier() {
            String folded = "gaste 25 mil en almuerzo";
            Span used = AmountReader.read(folded).used().get(0);

            assertThat(folded.substring(used.start(), used.end())).isEqualTo("25 mil");
        }
    }
}
