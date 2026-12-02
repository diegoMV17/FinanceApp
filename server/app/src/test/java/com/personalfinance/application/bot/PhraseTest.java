package com.personalfinance.application.bot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.personalfinance.domain.ledger.Transaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Q6. Lo que se le hace a la frase antes de leerla.
 *
 * <p>Dos versiones de la misma frase: la limpia, que conserva tildes y
 * mayúsculas porque es la descripción del movimiento y de donde sale el nombre
 * de una persona nueva, y la plegada, sin tildes ni mayúsculas, que es la que
 * se lee. Las dos miden lo mismo, posición por posición, para que lo que el
 * lector encuentra en la plegada se pueda copiar de la limpia.
 */
@DisplayName("La frase")
class PhraseTest {

    @Nested
    @DisplayName("limpia")
    class Cleaned {

        @Test
        @DisplayName("Q6 · conserva tildes y mayúsculas")
        void keepsAccentsAndCase() {
            assertThat(Phrase.of("Le presté 70000 a Lucía").cleaned())
                    .isEqualTo("Le presté 70000 a Lucía");
        }

        @Test
        @DisplayName("Q6 · cambia los invisibles por espacios: U+202E, U+2028, U+2029, controles")
        void replacesInvisibles() {
            // U+202E invierte lo que se ve: «gaste 81 en almuerzo» podría
            // mostrarse con el monto al revés en la confirmación. U+2028 y
            // U+2029 son saltos de línea que Java no cuenta como control.
            String sneaky = "gaste‮ 18000 en el\talmuerzo\u0000​";

            assertThat(Phrase.of(sneaky).cleaned()).isEqualTo("gaste 18000 en el almuerzo");
        }

        @Test
        @DisplayName("Q6 · junta los espacios repetidos y recorta las puntas")
        void collapsesSpaces() {
            assertThat(Phrase.of("  pague   el internet de 110000  ").cleaned())
                    .isEqualTo("pague el internet de 110000");
        }

        @Test
        @DisplayName("Q6 · una frase en blanco o solo de invisibles es vacía")
        void blankIsEmpty() {
            assertThat(Phrase.of("   ").isEmpty()).isTrue();
            assertThat(Phrase.of("‮ ").isEmpty()).isTrue();
            assertThat(Phrase.of("gaste").isEmpty()).isFalse();
        }

        @Test
        @DisplayName("Q6 · mide lo mismo que una descripción del libro, en code points")
        void measuresLikeADescription() {
            assertThat(Phrase.MAX_LENGTH).isEqualTo(Transaction.MAX_DESCRIPTION_LENGTH);

            String longest = "a".repeat(Phrase.MAX_LENGTH);
            assertThat(Phrase.of(longest).isTooLong()).isFalse();
            assertThat(Phrase.of(longest + "a").isTooLong()).isTrue();
            // Un emoji son dos char y un code point.
            assertThat(Phrase.of("😀".repeat(Phrase.MAX_LENGTH)).isTooLong()).isFalse();
        }
    }

    @Nested
    @DisplayName("plegada")
    class Folded {

        @Test
        @DisplayName("Q6 · sin tildes ni mayúsculas")
        void withoutAccentsNorCase() {
            assertThat(Phrase.of("Le PRESTÉ 70000 a Lucía, Toño").folded())
                    .isEqualTo("le preste 70000 a lucia, tono");
        }

        @Test
        @DisplayName("Q6 · mide lo mismo que la limpia, code point por code point")
        void alignsWithTheCleanedOne() {
            Phrase phrase = Phrase.of("le presté 70000 a Lucía 😀 İstanbul");

            assertThat(phrase.folded().length())
                    .isEqualTo(phrase.cleaned().codePointCount(0, phrase.cleaned().length()));

            int start = phrase.folded().indexOf("lucia");
            assertThat(phrase.original(start, start + "lucia".length())).isEqualTo("Lucía");
            int city = phrase.folded().indexOf("istanbul");
            assertThat(phrase.original(city, city + "istanbul".length())).isEqualTo("İstanbul");
        }

        @Test
        @DisplayName("Q6 · una tilde escrita aparte (NFD) se pliega igual que la compuesta")
        void decomposedAccentsFoldTheSame() {
            // Un teclado puede mandar «í» como «i» más la tilde combinante. Sin
            // componerla primero, la tilde quedaría como un espacio en medio de
            // la palabra y «Lucía» no sería nadie.
            Phrase phrase = Phrase.of("le presto a Lucía");

            assertThat(phrase.folded()).isEqualTo("le presto a lucia");
            assertThat(phrase.cleaned()).isEqualTo("le presto a Lucía");
        }

        @Test
        @DisplayName("Q6 · lo que no es una letra simple queda como espacio")
        void whatIsNotASimpleLetterBecomesASpace() {
            assertThat(Phrase.of("gaste 😀 18000").folded()).isEqualTo("gaste   18000");
        }
    }

    @Test
    @DisplayName("Q6 · no se construye con null, ni imprime la frase")
    void refusesNullAndHidesItself() {
        assertThatExceptionOfType(NullPointerException.class).isThrownBy(() -> Phrase.of(null));
        assertThat(Phrase.of("gaste 18000 en el almuerzo").toString())
                .doesNotContain("almuerzo");
    }
}
