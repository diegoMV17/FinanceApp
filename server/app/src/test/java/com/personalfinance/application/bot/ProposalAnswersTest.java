package com.personalfinance.application.bot;

import static org.assertj.core.api.Assertions.assertThat;

import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.PersonId;
import com.personalfinance.domain.shared.Money;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Q17. Responder una pregunta llena su campo y la quita, y nada más.
 */
@DisplayName("Una propuesta que recibe respuestas")
class ProposalAnswersTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final AccountId BANK = AccountId.generate();
    private static final AccountId CASH = AccountId.generate();
    private static final AccountId FOOD = AccountId.generate();
    private static final AccountId CARD = AccountId.generate();
    private static final PersonId PEDRO = PersonId.generate();

    private static Proposal spotify() {
        return new Proposal(MovementKind.EXPENSE, null, null, null, null, null, null,
                "pague spotify", Set.of(Gap.AMOUNT, Gap.DATE, Gap.ACCOUNT, Gap.CATEGORY));
    }

    @Test
    @DisplayName("Q17 · cada respuesta llena su campo y quita su pregunta")
    void eachAnswerFillsItsField() {
        Proposal answered = spotify()
                .withAmount(Money.ofUnits(25_000))
                .withDate(TODAY)
                .withAccount(CARD)
                .withCategory(FOOD);

        assertThat(answered.isComplete()).isTrue();
        assertThat(answered.amount()).isEqualTo(Money.ofUnits(25_000));
        assertThat(answered.account()).isEqualTo(CARD);
        assertThat(answered.description()).isEqualTo("pague spotify");
    }

    @Test
    @DisplayName("Q17 · cambiar la cuenta de una propuesta completa la deja completa")
    void changingTheAccountKeepsItComplete() {
        Proposal lunch = new Proposal(MovementKind.EXPENSE, Money.ofUnits(18_000), TODAY, BANK,
                FOOD, null, null, "almuerzo", Set.of());

        assertThat(lunch.withAccount(CASH).account()).isEqualTo(CASH);
        assertThat(lunch.withAccount(CASH).isComplete()).isTrue();
    }

    @Test
    @DisplayName("Q17 · la cuenta se puede volver a poner en duda")
    void theAccountCanBeDoubtedAgain() {
        Proposal lunch = new Proposal(MovementKind.EXPENSE, Money.ofUnits(18_000), TODAY, CARD,
                FOOD, null, null, "almuerzo", Set.of());

        Proposal doubted = lunch.withoutAccount();

        assertThat(doubted.account()).isNull();
        assertThat(doubted.gaps()).containsExactly(Gap.ACCOUNT);
    }

    @Test
    @DisplayName("Q17 · confirmar el tipo que ya tenía solo quita la duda")
    void confirmingTheSameKindOnlyClearsTheDoubt() {
        Proposal doubted = new Proposal(MovementKind.LEND, Money.ofUnits(20_000), TODAY, BANK,
                null, new PersonRef.Known(PEDRO), null, "x", Set.of(Gap.KIND));

        Proposal sure = doubted.withKind(MovementKind.LEND);

        assertThat(sure.isComplete()).isTrue();
        assertThat(sure.person()).isEqualTo(new PersonRef.Known(PEDRO));
    }

    @Test
    @DisplayName("Q17 · otro tipo con persona la conserva; con otra contraparte, la pregunta")
    void anotherKindKeepsOrAsksTheCounterpart() {
        Proposal doubted = new Proposal(MovementKind.REPAY_DEBT, Money.ofUnits(20_000), TODAY,
                BANK, null, new PersonRef.Known(PEDRO), null, "x", Set.of(Gap.KIND));

        Proposal lent = doubted.withKind(MovementKind.LEND);
        assertThat(lent.person()).isEqualTo(new PersonRef.Known(PEDRO));
        assertThat(lent.isComplete()).isTrue();

        Proposal spent = doubted.withKind(MovementKind.EXPENSE);
        assertThat(spent.person()).isNull();
        assertThat(spent.gaps()).containsExactly(Gap.CATEGORY);
    }

    @Test
    @DisplayName("Q17 · de gasto a ingreso la categoría se vuelve a preguntar")
    void fromExpenseToIncomeTheCategoryIsAskedAgain() {
        Proposal expense = new Proposal(MovementKind.EXPENSE, Money.ofUnits(20_000), TODAY,
                BANK, FOOD, null, null, "x", Set.of(Gap.KIND));

        Proposal income = expense.withKind(MovementKind.INCOME);

        assertThat(income.category()).isNull();
        assertThat(income.gaps()).containsExactly(Gap.CATEGORY);
    }

    @Test
    @DisplayName("Q17 · el destino tampoco pasa de una transferencia a un pago de tarjeta")
    void theDestinationDoesNotCarryOver() {
        Proposal transfer = new Proposal(MovementKind.TRANSFER, Money.ofUnits(20_000), TODAY,
                BANK, null, null, CASH, "x", Set.of(Gap.KIND));

        assertThat(transfer.withKind(MovementKind.PAY_CARD).gaps())
                .containsExactly(Gap.DESTINATION);
    }
}
