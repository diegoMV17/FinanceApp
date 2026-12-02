package com.personalfinance.application;

import static com.personalfinance.domain.shared.Money.ofUnits;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.personalfinance.application.bot.BotBook;
import com.personalfinance.application.bot.Gap;
import com.personalfinance.application.bot.MovementKind;
import com.personalfinance.application.bot.PersonRef;
import com.personalfinance.application.bot.Proposal;
import com.personalfinance.application.bot.TaughtAlias;
import com.personalfinance.application.bot.TaughtWord;
import com.personalfinance.application.command.ConfirmProposalCommand;
import com.personalfinance.application.command.OpenAccountCommand;
import com.personalfinance.application.command.OpenPersonCommand;
import com.personalfinance.application.command.LinkAccountToPersonCommand;
import com.personalfinance.application.command.ArchiveAccountCommand;
import com.personalfinance.application.port.VocabularyStore;
import com.personalfinance.application.usecase.ArchiveAccount;
import com.personalfinance.application.usecase.ConfirmProposal;
import com.personalfinance.application.usecase.LinkAccountToPerson;
import com.personalfinance.application.usecase.OpenAccount;
import com.personalfinance.application.usecase.OpenPerson;
import com.personalfinance.application.usecase.ReadBotBook;
import com.personalfinance.application.usecase.TeachAlias;
import com.personalfinance.application.usecase.TeachWord;
import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.AccountType;
import com.personalfinance.domain.ledger.ArchivedAccountException;
import com.personalfinance.domain.ledger.DuplicateAccountNameException;
import com.personalfinance.domain.ledger.PersonId;
import com.personalfinance.domain.ledger.Transaction;
import com.personalfinance.domain.ledger.TransactionId;
import com.personalfinance.domain.ledger.UnexpectedAccountTypeException;
import com.personalfinance.infrastructure.PostgresIntegrationTest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * U36–U41 y C10. Lo que pasa cuando el dueño dice «Sí», y lo que el bot aprende.
 *
 * <p>Confirmar puede escribir hasta cuatro cosas —la persona nueva, su cuenta,
 * el vínculo y el movimiento— y lo hace en una sola transacción: o queda todo o
 * no queda nada. Los ids salen al proponer, así que tocar «Sí» dos veces es un
 * reintento y no un segundo movimiento.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("Los casos de uso del bot")
class BotUseCasesTest extends PostgresIntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

    @Autowired
    private ConfirmProposal confirmProposal;

    @Autowired
    private TeachWord teachWord;

    @Autowired
    private TeachAlias teachAlias;

    @Autowired
    private ReadBotBook readBotBook;

    @Autowired
    private OpenAccount openAccount;

    @Autowired
    private OpenPerson openPerson;

    @Autowired
    private LinkAccountToPerson linkAccountToPerson;

    @Autowired
    private ArchiveAccount archiveAccount;

    @Autowired
    private VocabularyStore vocabulary;

    @Autowired
    private JdbcTemplate jdbc;

    private AccountId bank;
    private AccountId cash;
    private AccountId card;
    private AccountId food;
    private AccountId salary;

    @BeforeEach
    void startFromAnEmptyBook() {
        jdbc.execute("TRUNCATE entries, transactions, audit_log, budgets, accounts, people CASCADE");
        bank = open(AccountType.ASSET, "Bancolombia");
        cash = open(AccountType.ASSET, "Efectivo");
        card = open(AccountType.CREDIT_CARD, "Tarjeta NU");
        food = open(AccountType.EXPENSE, "Alimentación");
        salary = open(AccountType.INCOME, "Salario");
    }

    private AccountId open(AccountType type, String name) {
        AccountId id = AccountId.generate();
        openAccount.execute(new OpenAccountCommand(id, type, name));
        return id;
    }

    private PersonId person(String name) {
        PersonId id = PersonId.generate();
        openPerson.execute(new OpenPersonCommand(id, name));
        return id;
    }

    private static Proposal lunch() {
        return new Proposal(MovementKind.EXPENSE, ofUnits(18_000), TODAY, null, null, null, null,
                "gasté 18000 en el almuerzo", Set.of(Gap.ACCOUNT, Gap.CATEGORY));
    }

    private Proposal lunchFromTheBank() {
        return new Proposal(MovementKind.EXPENSE, ofUnits(18_000), TODAY, bank, food, null, null,
                "gasté 18000 en el almuerzo", Set.of());
    }

    private Proposal loanTo(PersonRef person) {
        return new Proposal(MovementKind.LEND, ofUnits(70_000), TODAY, bank, null, person, null,
                "le presté 70000 a Lucía", Set.of());
    }

    private static ConfirmProposalCommand confirming(Proposal proposal) {
        return new ConfirmProposalCommand(
                proposal, TransactionId.generate(), PersonId.generate(), AccountId.generate());
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    @Nested
    @DisplayName("confirmar")
    class Confirming {

        @Test
        @DisplayName("U36 · un gasto queda en el libro, escrito por el bot y con la frase")
        void anExpenseIsRecordedByTheBot() {
            Outcome<Transaction> outcome = confirmProposal.execute(confirming(lunchFromTheBank()));

            assertThat(outcome.wasApplied()).isTrue();
            assertThat(jdbc.queryForObject(
                    "SELECT source::text FROM transactions WHERE id = ?",
                    String.class, outcome.value().id().value())).isEqualTo("BOT");
            assertThat(outcome.value().description()).isEqualTo("gasté 18000 en el almuerzo");
            assertThat(count("transactions")).isEqualTo(1);
        }

        @Test
        @DisplayName("U36 · «Sí» dos veces es un reintento, no un segundo gasto")
        void yesTwiceIsARetry() {
            ConfirmProposalCommand yes = confirming(lunchFromTheBank());
            long auditBefore = count("audit_log");

            confirmProposal.execute(yes);
            Outcome<Transaction> again = confirmProposal.execute(yes);

            assertThat(again.wasApplied()).isFalse();
            assertThat(count("transactions")).isEqualTo(1);
            assertThat(count("audit_log")).isEqualTo(auditBefore + 1);
        }

        @Test
        @DisplayName("U36 · una propuesta con preguntas pendientes no se confirma")
        void anIncompleteProposalIsRefused() {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> confirmProposal.execute(confirming(lunch())));
            assertThat(count("transactions")).isZero();
        }

        @Test
        @DisplayName("U37 · prestarle a alguien nuevo lo escribe, con su cuenta, en el mismo «Sí»")
        void lendingToANewcomer() {
            ConfirmProposalCommand yes = confirming(loanTo(new PersonRef.Newcomer("Lucía")));

            confirmProposal.execute(yes);

            assertThat(jdbc.queryForObject("SELECT name FROM people WHERE id = ?",
                    String.class, yes.newPerson().value())).isEqualTo("Lucía");
            assertThat(jdbc.queryForMap(
                    "SELECT name, type::text AS type, person_id FROM accounts WHERE id = ?",
                    yes.newAccount().value()))
                    .containsEntry("name", "Lucía")
                    .containsEntry("type", "RECEIVABLE")
                    .containsEntry("person_id", yes.newPerson().value());
            assertThat(count("transactions")).isEqualTo(1);
        }

        @Test
        @DisplayName("U37 · y el reintento no la escribe dos veces")
        void andTheRetryDoesNotWriteHerTwice() {
            ConfirmProposalCommand yes = confirming(loanTo(new PersonRef.Newcomer("Lucía")));

            confirmProposal.execute(yes);
            Outcome<Transaction> again = confirmProposal.execute(yes);

            assertThat(again.wasApplied()).isFalse();
            assertThat(count("people")).isEqualTo(1);
            assertThat(count("transactions")).isEqualTo(1);
        }

        @Test
        @DisplayName("U38 · a alguien conocido sin cuenta de ese lado, se la abre")
        void aKnownPersonWithoutThatAccountGetsOne() {
            PersonId pedro = person("Pedro");
            Proposal borrowed = new Proposal(MovementKind.BORROW, ofUnits(30_000), TODAY, bank,
                    null, new PersonRef.Known(pedro), null, "pedro me prestó 30000", Set.of());
            ConfirmProposalCommand yes = confirming(borrowed);

            confirmProposal.execute(yes);

            assertThat(jdbc.queryForMap(
                    "SELECT type::text AS type, person_id FROM accounts WHERE id = ?",
                    yes.newAccount().value()))
                    .containsEntry("type", "PAYABLE")
                    .containsEntry("person_id", pedro.value());
        }

        @Test
        @DisplayName("U38 · y si ya la tiene, usa esa")
        void aKnownPersonWithThatAccountUsesIt() {
            PersonId pedro = person("Pedro");
            AccountId owedByPedro = open(AccountType.RECEIVABLE, "Pedro");
            linkAccountToPerson.execute(new LinkAccountToPersonCommand(owedByPedro, pedro));
            ConfirmProposalCommand yes = confirming(loanTo(new PersonRef.Known(pedro)));

            confirmProposal.execute(yes);

            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM accounts WHERE id = ?", Long.class, yes.newAccount().value()))
                    .isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM entries WHERE account_id = ?", Long.class, owedByPedro.value()))
                    .isEqualTo(1);
        }

        @Test
        @DisplayName("U39 · o queda todo o no queda nada")
        void allOrNothing() {
            // Ya hay una cuenta por cobrar «Lucía» sin persona: abrir la de la
            // persona nueva choca con el nombre después de haberla escrito a
            // ella. Sin una sola transacción, quedaría una Lucía sin cuenta.
            open(AccountType.RECEIVABLE, "Lucía");
            ConfirmProposalCommand yes = confirming(loanTo(new PersonRef.Newcomer("Lucía")));

            assertThatExceptionOfType(DuplicateAccountNameException.class)
                    .isThrownBy(() -> confirmProposal.execute(yes));

            assertThat(count("people")).isZero();
            assertThat(count("transactions")).isZero();
        }
    }

    @Nested
    @DisplayName("enseñar")
    class Teaching {

        @Test
        @DisplayName("U40 · una palabra de gasto va a una categoría de gasto")
        void anExpenseWordGoesToAnExpenseCategory() {
            teachWord.execute(new TaughtWord("frisby", MovementKind.EXPENSE, food));

            assertThat(vocabulary.words())
                    .containsExactly(new TaughtWord("frisby", MovementKind.EXPENSE, food));
            assertThatExceptionOfType(UnexpectedAccountTypeException.class)
                    .isThrownBy(() -> teachWord.execute(
                            new TaughtWord("frisby", MovementKind.INCOME, food)));
            assertThatExceptionOfType(UnexpectedAccountTypeException.class)
                    .isThrownBy(() -> teachWord.execute(
                            new TaughtWord("nequi", MovementKind.EXPENSE, bank)));
        }

        @Test
        @DisplayName("U40 · ni a una categoría archivada")
        void notToAnArchivedCategory() {
            archiveAccount.execute(new ArchiveAccountCommand(food));

            assertThatExceptionOfType(ArchivedAccountException.class)
                    .isThrownBy(() -> teachWord.execute(
                            new TaughtWord("frisby", MovementKind.EXPENSE, food)));
        }

        @Test
        @DisplayName("U40 · un alias va a una cuenta de plata o a una tarjeta")
        void anAliasGoesToMoneyOrACard() {
            teachAlias.execute(new TaughtAlias("nu", card));
            teachAlias.execute(new TaughtAlias("banco", bank));

            assertThat(vocabulary.aliases()).hasSize(2);
            assertThatExceptionOfType(UnexpectedAccountTypeException.class)
                    .isThrownBy(() -> teachAlias.execute(new TaughtAlias("comida", food)));
        }
    }

    @Nested
    @DisplayName("leer el libro del bot")
    class Reading {

        @Test
        @DisplayName("U41 · resuelve las dos cuentas por nombre y carga lo enseñado")
        void resolvesTheAccountsAndLoadsWhatWasTaught() {
            teachAlias.execute(new TaughtAlias("nu", card));
            teachWord.execute(new TaughtWord("frisby", MovementKind.EXPENSE, food));
            PersonId pedro = person("Pedro");

            BotBook book = readBotBook.read("bancolombia", "EFECTIVO");

            assertThat(book.defaultAccount()).isEqualTo(bank);
            assertThat(book.cashAccount()).isEqualTo(cash);
            assertThat(book.moneyAccounts()).containsExactly(bank, cash);
            assertThat(book.cards()).containsExactly(card);
            assertThat(book.categoriesFor(MovementKind.EXPENSE)).containsExactly(food);
            assertThat(book.categoriesFor(MovementKind.INCOME)).containsExactly(salary);
            assertThat(book.people()).containsExactly(pedro);
            assertThat(book.nameOf(card)).isEqualTo("Tarjeta NU");
            assertThat(book.nameOf(pedro)).isEqualTo("Pedro");
        }

        @Test
        @DisplayName("U41 · una cuenta que no existe, o que no es de plata, queda vacía")
        void aMissingDefaultIsEmpty() {
            BotBook book = readBotBook.read("Davivienda", "Alimentación");

            assertThat(book.defaultAccount()).isNull();
            assertThat(book.cashAccount()).isNull();
        }

        @Test
        @DisplayName("U41 · lo archivado no se ofrece")
        void archivedIsNotOffered() {
            AccountId old = open(AccountType.EXPENSE, "Viejo");
            archiveAccount.execute(new ArchiveAccountCommand(old));

            assertThat(readBotBook.read("Bancolombia", "Efectivo")
                    .categoriesFor(MovementKind.EXPENSE)).containsExactly(food);
        }
    }

    @Nested
    @DisplayName("a la vez")
    class AtTheSameTime {

        @Test
        @DisplayName("C10 · dos «Sí» al mismo tiempo dejan un solo movimiento y una sola persona")
        void twoYesesAtOnce() throws Exception {
            for (int round = 0; round < 10; round++) {
                ConfirmProposalCommand yes = confirming(
                        loanTo(new PersonRef.Newcomer("Lucía " + round)));

                List<Boolean> applied = runTogether(List.of(
                        () -> confirmProposal.execute(yes).wasApplied(),
                        () -> confirmProposal.execute(yes).wasApplied()));

                assertThat(applied).as("ronda %d: uno escribe, el otro reintenta", round)
                        .containsExactlyInAnyOrder(true, false);
            }
            assertThat(count("people")).isEqualTo(10);
            assertThat(count("transactions")).isEqualTo(10);
        }

        @Test
        @DisplayName("C11 · dos «Sí» distintos a la vez a alguien sin cuenta de ese lado abren una sola")
        void twoDifferentYesesForTheSamePerson() throws Exception {
            // Sin el candado al principio, los dos leen «Pedro no tiene cuenta
            // por pagar», los dos intentan abrir una llamada «Pedro», y el
            // segundo choca con el nombre. Con el candado, el segundo espera,
            // ve la cuenta que abrió el primero y la usa.
            for (int round = 0; round < 10; round++) {
                PersonId pedro = person("Pedro " + round);
                Proposal borrowed = new Proposal(MovementKind.BORROW, ofUnits(30_000), TODAY, bank,
                        null, new PersonRef.Known(pedro), null, "me prestó", Set.of());

                List<Boolean> applied = runTogether(List.of(
                        () -> confirmProposal.execute(confirming(borrowed)).wasApplied(),
                        () -> confirmProposal.execute(confirming(borrowed)).wasApplied()));

                assertThat(applied).as("ronda %d: son dos movimientos, los dos entran", round)
                        .containsExactly(true, true);
                assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM accounts WHERE person_id = ? AND type = 'PAYABLE'",
                        Long.class, pedro.value()))
                        .as("ronda %d: una sola cuenta por pagar", round)
                        .isEqualTo(1);
            }
        }

        private <T> List<T> runTogether(List<Callable<T>> tasks) throws Exception {
            ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
            CountDownLatch gun = new CountDownLatch(1);
            try {
                List<Future<T>> running = tasks.stream()
                        .map(task -> pool.submit(() -> {
                            gun.await();
                            return task.call();
                        }))
                        .toList();
                gun.countDown();
                List<T> results = new ArrayList<>();
                for (Future<T> future : running) {
                    results.add(future.get(60, TimeUnit.SECONDS));
                }
                return results;
            } finally {
                pool.shutdownNow();
            }
        }
    }

}
