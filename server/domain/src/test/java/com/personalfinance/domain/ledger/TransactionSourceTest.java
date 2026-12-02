package com.personalfinance.domain.ledger;

import static com.personalfinance.domain.shared.Money.ofUnits;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Block G, the source: who wrote a movement down.
 *
 * <p>{@link Operations} builds every movement as written from the app. The bot
 * writes the same movements, and the book should say so: the column has had
 * {@code BOT} since V1.
 */
@DisplayName("The source of a movement")
class TransactionSourceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

    private final Account cash = TestAccounts.cash();
    private final Account food = TestAccounts.food();

    private Transaction lunch() {
        return Operations.expense(
                TransactionId.generate(), TODAY, "Almuerzo", cash, food, ofUnits(18_000));
    }

    @Test
    @DisplayName("G35 · an operation is written from the app unless told otherwise")
    void theAppByDefault() {
        assertThat(lunch().source()).isEqualTo(TransactionSource.APP);
    }

    @Test
    @DisplayName("G35 · the same movement, written by the bot")
    void theSameMovementByTheBot() {
        Transaction fromTheApp = lunch();

        Transaction fromTheBot = fromTheApp.recordedBy(TransactionSource.BOT);

        assertThat(fromTheBot.source()).isEqualTo(TransactionSource.BOT);
        assertThat(fromTheBot.id()).isEqualTo(fromTheApp.id());
        assertThat(fromTheBot.date()).isEqualTo(fromTheApp.date());
        assertThat(fromTheBot.description()).isEqualTo(fromTheApp.description());
        assertThat(fromTheBot.entries()).isEqualTo(fromTheApp.entries());
    }

    @Test
    @DisplayName("G36 · and the source is content: the bot retrying is not the app")
    void theSourceIsContent() {
        Transaction fromTheApp = lunch();
        Transaction fromTheBot = fromTheApp.recordedBy(TransactionSource.BOT);

        assertThat(fromTheBot.sameContentAs(fromTheBot.recordedBy(TransactionSource.BOT))).isTrue();
        assertThat(fromTheBot.sameContentAs(fromTheApp)).isFalse();
    }
}
