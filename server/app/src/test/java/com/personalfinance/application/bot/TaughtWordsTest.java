package com.personalfinance.application.bot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;

import com.personalfinance.domain.ledger.AccountId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Q16. Lo que el bot aprende del dueño: una palabra que es una categoría, o un
 * alias que es una cuenta.
 *
 * <p>Se guarda plegado, que es como se lee: una palabra con mayúsculas o tildes
 * guardada así no calzaría nunca con nada, y el dueño creería que el bot la
 * aprendió.
 */
@DisplayName("Lo que el bot aprende")
class TaughtWordsTest {

    private static final AccountId FOOD = AccountId.generate();
    private static final AccountId NEQUI = AccountId.generate();

    @Test
    @DisplayName("Q16 · una palabra de gasto o de ingreso, plegada")
    void aFoldedWord() {
        TaughtWord frisby = new TaughtWord("frisby", MovementKind.EXPENSE, FOOD);

        assertThat(frisby.word()).isEqualTo("frisby");
        assertThatNoException().isThrownBy(
                () -> new TaughtWord("d1", MovementKind.INCOME, FOOD));
    }

    @ParameterizedTest(name = "Q16 · «{0}» no es una palabra plegada")
    @ValueSource(strings = {"", "Frisby", "almuérzo", "dos palabras", " frisby", "d-1", "a\nb"})
    void notAFoldedWord(String word) {
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> new TaughtWord(word, MovementKind.EXPENSE, FOOD));
    }

    @Test
    @DisplayName("Q16 · solo de gasto o de ingreso: las demás no tienen categoría")
    void onlyExpenseOrIncome() {
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> new TaughtWord("pedro", MovementKind.LEND, FOOD));
    }

    @Test
    @DisplayName("Q16 · un alias puede tener varias palabras")
    void anAliasCanHaveSeveralWords() {
        assertThat(new TaughtAlias("tarjeta de nu", NEQUI).alias()).isEqualTo("tarjeta de nu");
    }

    @ParameterizedTest(name = "Q16 · «{0}» no es un alias plegado")
    @ValueSource(strings = {"", "Nequi", "tarjeta  de nu", " nu", "nu ", "ñu"})
    void notAFoldedAlias(String alias) {
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> new TaughtAlias(alias, NEQUI));
    }

    @Test
    @DisplayName("Q16 · ni la palabra ni el alias pasan del largo de un nombre de cuenta")
    void noLongerThanAnAccountName() {
        String sixty = "a".repeat(TaughtWord.MAX_LENGTH);

        assertThatNoException().isThrownBy(
                () -> new TaughtWord(sixty, MovementKind.EXPENSE, FOOD));
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> new TaughtWord(sixty + "a", MovementKind.EXPENSE, FOOD));
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> new TaughtAlias(sixty + "a", NEQUI));
    }

    @Test
    @DisplayName("Q16 · no se imprimen: son del dueño")
    void notPrinted() {
        assertThat(new TaughtWord("frisby", MovementKind.EXPENSE, FOOD).toString())
                .doesNotContain("frisby");
        assertThat(new TaughtAlias("nequi", NEQUI).toString()).doesNotContain("nequi");
    }
}
