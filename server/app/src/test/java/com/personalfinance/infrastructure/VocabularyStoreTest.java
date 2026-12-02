package com.personalfinance.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.personalfinance.application.bot.MovementKind;
import com.personalfinance.application.bot.TaughtAlias;
import com.personalfinance.application.bot.TaughtWord;
import com.personalfinance.application.port.VocabularyStore;
import com.personalfinance.domain.ledger.AccountId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * R31–R34 y P68–P72. Las palabras que el bot aprende, guardadas en Postgres.
 *
 * <p>Son datos del dueño (comercios, alias de sus cuentas), así que viven en la
 * base y nunca en el repositorio. Enseñar otra vez la misma palabra la mueve:
 * es el dueño cambiando de idea sobre su propio diccionario, no un hecho del
 * libro que haya que conservar.
 */
@DisplayName("El vocabulario del bot en la base")
class VocabularyStoreTest extends PostgresIntegrationTest {

    private static final AccountId FOOD = AccountId.generate();
    private static final AccountId TRANSPORT = AccountId.generate();
    private static final AccountId NEQUI = AccountId.generate();
    private static final AccountId CARD = AccountId.generate();

    @Autowired
    private VocabularyStore vocabulary;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void startFromAnEmptyBook() {
        jdbc.execute("TRUNCATE entries, transactions, audit_log, budgets, accounts, people CASCADE");
        open(FOOD, "EXPENSE", "Alimentación");
        open(TRANSPORT, "EXPENSE", "Transporte");
        open(NEQUI, "ASSET", "Nequi");
        open(CARD, "CREDIT_CARD", "Tarjeta NU");
    }

    private void open(AccountId id, String type, String name) {
        jdbc.update("INSERT INTO accounts (id, type, name) VALUES (?, ?::account_type, ?)",
                id.value(), type, name);
    }

    @Nested
    @DisplayName("el almacén")
    class TheStore {

        @Test
        @DisplayName("R31 · lo que se enseña se lee de vuelta")
        void whatIsTaughtIsReadBack() {
            vocabulary.teach(new TaughtWord("frisby", MovementKind.EXPENSE, FOOD));
            vocabulary.teach(new TaughtWord("uber", MovementKind.EXPENSE, TRANSPORT));
            vocabulary.teach(new TaughtAlias("nu", CARD));

            assertThat(vocabulary.words()).containsExactlyInAnyOrder(
                    new TaughtWord("frisby", MovementKind.EXPENSE, FOOD),
                    new TaughtWord("uber", MovementKind.EXPENSE, TRANSPORT));
            assertThat(vocabulary.aliases()).containsExactly(new TaughtAlias("nu", CARD));
        }

        @Test
        @DisplayName("R32 · la misma palabra es una cosa en un gasto y otra en un ingreso")
        void theSameWordByKind() {
            vocabulary.teach(new TaughtWord("uber", MovementKind.EXPENSE, TRANSPORT));
            vocabulary.teach(new TaughtWord("uber", MovementKind.INCOME, FOOD));

            assertThat(vocabulary.words()).hasSize(2);
        }

        @Test
        @DisplayName("R33 · enseñarla otra vez la mueve, sin duplicarla")
        void teachingAgainMovesIt() {
            vocabulary.teach(new TaughtWord("frisby", MovementKind.EXPENSE, FOOD));
            vocabulary.teach(new TaughtWord("frisby", MovementKind.EXPENSE, TRANSPORT));
            vocabulary.teach(new TaughtAlias("nu", NEQUI));
            vocabulary.teach(new TaughtAlias("nu", CARD));

            assertThat(vocabulary.words())
                    .containsExactly(new TaughtWord("frisby", MovementKind.EXPENSE, TRANSPORT));
            assertThat(vocabulary.aliases()).containsExactly(new TaughtAlias("nu", CARD));
        }

        @Test
        @DisplayName("R34 · enseñar lo mismo dos veces no cambia nada")
        void teachingTheSameTwiceIsANoOp() {
            vocabulary.teach(new TaughtAlias("nu", CARD));
            vocabulary.teach(new TaughtAlias("nu", CARD));

            assertThat(vocabulary.aliases()).containsExactly(new TaughtAlias("nu", CARD));
        }
    }

    @Nested
    @DisplayName("la red del esquema")
    class TheSchema {

        @Test
        @DisplayName("P68 · una palabra apunta a una cuenta que existe")
        void aWordPointsToAnAccount() {
            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO bot_words (id, word, kind, category_id) VALUES (?, 'x', 'EXPENSE', ?)",
                    UUID.randomUUID(), UUID.randomUUID()))
                    .hasStackTraceContaining("bot_words_category_exists");
            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO bot_aliases (id, alias, account_id) VALUES (?, 'x', ?)",
                    UUID.randomUUID(), UUID.randomUUID()))
                    .hasStackTraceContaining("bot_aliases_account_exists");
        }

        @Test
        @DisplayName("P69 · una sola fila por palabra y tipo, y por alias")
        void oneRowPerWord() {
            insertWord("frisby", "EXPENSE", FOOD);

            assertThatThrownBy(() -> insertWord("frisby", "EXPENSE", TRANSPORT))
                    .hasStackTraceContaining("bot_words_one_per_word_and_kind");

            insertAlias("nu", CARD);
            assertThatThrownBy(() -> insertAlias("nu", NEQUI))
                    .hasStackTraceContaining("bot_aliases_one_per_alias");
        }

        @Test
        @DisplayName("P70 · solo palabras plegadas: sin mayúsculas, tildes ni espacios de más")
        void onlyFoldedWords() {
            assertThatThrownBy(() -> insertWord("Frisby", "EXPENSE", FOOD))
                    .hasStackTraceContaining("bot_words_word_is_folded");
            assertThatThrownBy(() -> insertWord("almuérzo", "EXPENSE", FOOD))
                    .hasStackTraceContaining("bot_words_word_is_folded");
            assertThatThrownBy(() -> insertWord("dos palabras", "EXPENSE", FOOD))
                    .hasStackTraceContaining("bot_words_word_is_folded");
            assertThatThrownBy(() -> insertAlias("Nu", CARD))
                    .hasStackTraceContaining("bot_aliases_alias_is_folded");
            assertThatThrownBy(() -> insertAlias("tarjeta  nu", CARD))
                    .hasStackTraceContaining("bot_aliases_alias_is_folded");
        }

        @Test
        @DisplayName("P71 · ni más largas que un nombre de cuenta")
        void noLongerThanAnAccountName() {
            insertWord("a".repeat(60), "EXPENSE", FOOD);

            assertThatThrownBy(() -> insertWord("b".repeat(61), "EXPENSE", FOOD))
                    .hasStackTraceContaining("bot_words_word_is_folded");
            assertThatThrownBy(() -> insertAlias("b".repeat(61), CARD))
                    .hasStackTraceContaining("bot_aliases_alias_is_folded");
        }

        @Test
        @DisplayName("P72 · solo palabras de gasto o de ingreso")
        void onlyExpenseOrIncome() {
            assertThatThrownBy(() -> insertWord("pedro", "LEND", FOOD))
                    .hasStackTraceContaining("bot_words_kind_has_categories");
        }

        private void insertWord(String word, String kind, AccountId category) {
            jdbc.update("INSERT INTO bot_words (id, word, kind, category_id) VALUES (?, ?, ?, ?)",
                    UUID.randomUUID(), word, kind, category.value());
        }

        private void insertAlias(String alias, AccountId account) {
            jdbc.update("INSERT INTO bot_aliases (id, alias, account_id) VALUES (?, ?, ?)",
                    UUID.randomUUID(), alias, account.value());
        }
    }
}
