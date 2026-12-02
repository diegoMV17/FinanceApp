package com.personalfinance.application.bot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;

import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.PersonId;
import com.personalfinance.domain.shared.Money;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Q1–Q5. Lo que el bot le propone al dueño, antes de que nadie lo confirme.
 *
 * <p>La regla del spike es «lo que sobra se pregunta, nunca se adivina», y aquí
 * vive su otra mitad: una propuesta no puede tener un hueco sin decir que lo
 * tiene. Un campo vacío sin su pregunta sería un movimiento que el bot ofrece
 * confirmar sin saber, por ejemplo, de dónde salió la plata.
 */
@DisplayName("Una propuesta del bot")
class ProposalTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final AccountId BANK = AccountId.generate();
    private static final AccountId FOOD = AccountId.generate();
    private static final AccountId CARD = AccountId.generate();
    private static final PersonId PEDRO = PersonId.generate();
    private static final Money LUNCH = Money.ofUnits(18_000);

    @Nested
    @DisplayName("completa")
    class Complete {

        @Test
        @DisplayName("Q1 · un gasto con todo no pregunta nada")
        void anExpenseWithEverything() {
            Proposal expense = new Proposal(
                    MovementKind.EXPENSE, LUNCH, TODAY, BANK, FOOD, null, null,
                    "gaste 18000 en el almuerzo", Set.of());

            assertThat(expense.isComplete()).isTrue();
            assertThat(expense.gaps()).isEmpty();
        }

        @Test
        @DisplayName("Q1 · cada tipo lleva su contraparte: categoría, persona o destino")
        void eachKindHasItsCounterpart() {
            assertThat(MovementKind.EXPENSE.counterpart()).isEqualTo(Gap.CATEGORY);
            assertThat(MovementKind.INCOME.counterpart()).isEqualTo(Gap.CATEGORY);
            assertThat(MovementKind.LEND.counterpart()).isEqualTo(Gap.PERSON);
            assertThat(MovementKind.BORROW.counterpart()).isEqualTo(Gap.PERSON);
            assertThat(MovementKind.REPAY_DEBT.counterpart()).isEqualTo(Gap.PERSON);
            assertThat(MovementKind.COLLECT_LOAN.counterpart()).isEqualTo(Gap.PERSON);
            assertThat(MovementKind.PAY_CARD.counterpart()).isEqualTo(Gap.DESTINATION);
            assertThat(MovementKind.TRANSFER.counterpart()).isEqualTo(Gap.DESTINATION);
        }

        @Test
        @DisplayName("Q1 · un préstamo a alguien conocido o a alguien nuevo")
        void aLoanToSomeoneKnownOrNew() {
            assertThatNoException().isThrownBy(() -> new Proposal(
                    MovementKind.LEND, LUNCH, TODAY, BANK, null, new PersonRef.Known(PEDRO), null,
                    "le preste 18000 a pedro", Set.of()));
            assertThatNoException().isThrownBy(() -> new Proposal(
                    MovementKind.LEND, LUNCH, TODAY, BANK, null, new PersonRef.Newcomer("Lucía"),
                    null, "le preste 18000 a lucía", Set.of()));
        }

        @Test
        @DisplayName("Q1 · pagar la tarjeta lleva destino")
        void payingTheCardHasADestination() {
            assertThatNoException().isThrownBy(() -> new Proposal(
                    MovementKind.PAY_CARD, LUNCH, TODAY, BANK, null, null, CARD,
                    "pague la tarjeta", Set.of()));
        }
    }

    @Nested
    @DisplayName("con huecos")
    class WithGaps {

        @Test
        @DisplayName("Q2 · un hueco se declara: sin monto, pregunta el monto")
        void aGapIsDeclared() {
            Proposal noAmount = new Proposal(
                    MovementKind.EXPENSE, null, TODAY, CARD, FOOD, null, null,
                    "pague spotify con la tarjeta", Set.of(Gap.AMOUNT));

            assertThat(noAmount.isComplete()).isFalse();
            assertThat(noAmount.gaps()).containsExactly(Gap.AMOUNT);
        }

        @Test
        @DisplayName("Q2 · un campo vacío sin su pregunta no se puede construir")
        void anUndeclaredGapIsRefused() {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.EXPENSE, null, TODAY, BANK, FOOD, null, null,
                            "x", Set.of()));
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.EXPENSE, LUNCH, null, BANK, FOOD, null, null,
                            "x", Set.of()));
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.EXPENSE, LUNCH, TODAY, null, FOOD, null, null,
                            "x", Set.of()));
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.EXPENSE, LUNCH, TODAY, BANK, null, null, null,
                            "x", Set.of()));
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.LEND, LUNCH, TODAY, BANK, null, null, null,
                            "x", Set.of()));
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.TRANSFER, LUNCH, TODAY, BANK, null, null, null,
                            "x", Set.of()));
        }

        @Test
        @DisplayName("Q2 · y una pregunta sobre un campo lleno tampoco")
        void aQuestionAboutAFilledFieldIsRefused() {
            // Las dos cosas a la vez dirían que el bot sabe y no sabe el monto:
            // la pantalla mostraría una cifra y preguntaría por ella.
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.EXPENSE, LUNCH, TODAY, BANK, FOOD, null, null,
                            "x", Set.of(Gap.AMOUNT)));
        }

        @Test
        @DisplayName("Q3 · el tipo se puede poner en duda sin dejarlo vacío")
        void theKindCanBeDoubted() {
            // «pagué 20000 a pedro por el almuerzo»: el bot lo lee como gasto,
            // pero «a pedro» deja abierta otra lectura, y entonces pregunta.
            Proposal doubted = new Proposal(
                    MovementKind.EXPENSE, LUNCH, TODAY, BANK, FOOD, null, null,
                    "pague 20000 a pedro por el almuerzo", Set.of(Gap.KIND));

            assertThat(doubted.isComplete()).isFalse();
            assertThat(doubted.kind()).isEqualTo(MovementKind.EXPENSE);
        }
    }

    @Nested
    @DisplayName("lo que no le toca")
    class WhatDoesNotBelong {

        @Test
        @DisplayName("Q4 · un gasto no lleva persona ni destino")
        void anExpenseHasNoPersonNorDestination() {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.EXPENSE, LUNCH, TODAY, BANK, FOOD,
                            new PersonRef.Known(PEDRO), null, "x", Set.of()));
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.EXPENSE, LUNCH, TODAY, BANK, FOOD, null, CARD,
                            "x", Set.of()));
        }

        @Test
        @DisplayName("Q4 · un préstamo no lleva categoría, ni pregunta por ella")
        void aLoanHasNoCategory() {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.LEND, LUNCH, TODAY, BANK, FOOD,
                            new PersonRef.Known(PEDRO), null, "x", Set.of()));
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.LEND, LUNCH, TODAY, BANK, null,
                            new PersonRef.Known(PEDRO), null, "x", Set.of(Gap.CATEGORY)));
        }

        @Test
        @DisplayName("Q4 · una transferencia no va a la misma cuenta de la que sale")
        void aTransferDoesNotGoToItsOwnSource() {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.TRANSFER, LUNCH, TODAY, BANK, null, null, BANK,
                            "x", Set.of()));
        }

        @Test
        @DisplayName("Q4 · el monto es positivo")
        void theAmountIsPositive() {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.EXPENSE, Money.ZERO, TODAY, BANK, FOOD, null, null,
                            "x", Set.of()));
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new Proposal(
                            MovementKind.EXPENSE, Money.ofUnits(-5), TODAY, BANK, FOOD, null,
                            null, "x", Set.of()));
        }

        @Test
        @DisplayName("Q4 · una persona nueva tiene nombre")
        void aNewcomerHasAName() {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new PersonRef.Newcomer(" "));
        }
    }

    @Nested
    @DisplayName("una vez construida")
    class OnceBuilt {

        @Test
        @DisplayName("Q5 · sus preguntas no se pueden cambiar desde afuera")
        void itsGapsAreACopy() {
            EnumSet<Gap> gaps = EnumSet.of(Gap.AMOUNT);
            Proposal proposal = new Proposal(
                    MovementKind.EXPENSE, null, TODAY, BANK, FOOD, null, null, "x", gaps);

            gaps.clear();

            assertThat(proposal.gaps()).containsExactly(Gap.AMOUNT);
            assertThatExceptionOfType(UnsupportedOperationException.class)
                    .isThrownBy(() -> proposal.gaps().add(Gap.DATE));
        }

        @Test
        @DisplayName("Q5 · no imprime la frase, el monto ni las cuentas")
        void doesNotPrintWhatItCarries() {
            // Una propuesta lleva la frase del dueño y su plata. Su toString
            // acaba en cualquier log que la concatene sin pensarlo.
            Proposal proposal = new Proposal(
                    MovementKind.EXPENSE, LUNCH, TODAY, BANK, FOOD, null, null,
                    "gaste 18000 en el almuerzo", Set.of());

            String printed = proposal.toString();

            assertThat(printed).doesNotContain("almuerzo");
            assertThat(printed).doesNotContain("18000");
            assertThat(printed).doesNotContain(BANK.toString());
        }
    }
}
