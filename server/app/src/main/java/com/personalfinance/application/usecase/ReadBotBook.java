package com.personalfinance.application.usecase;

import com.personalfinance.application.BookLoader;
import com.personalfinance.application.bot.BotBook;
import com.personalfinance.application.bot.MovementKind;
import com.personalfinance.application.bot.TaughtAlias;
import com.personalfinance.application.bot.TaughtWord;
import com.personalfinance.application.bot.Vocabulary;
import com.personalfinance.application.port.VocabularyStore;
import com.personalfinance.domain.ledger.Account;
import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.AccountType;
import com.personalfinance.domain.ledger.Book;
import com.personalfinance.domain.ledger.Chart;
import com.personalfinance.domain.ledger.Person;
import com.personalfinance.domain.ledger.PersonId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lo que el bot necesita saber del libro para leer una frase y preguntar.
 *
 * <p>Una lectura: {@code REPEATABLE READ}, sin candado, como las de
 * {@code ReadBook}, porque el libro se carga en cuatro consultas y el
 * vocabulario en dos más, y la foto tiene que ser la misma para todas.
 *
 * <p>Lo enseñado solo cuenta si su cuenta sigue abierta y es del tipo que toca:
 * una palabra que apunta a una categoría archivada no puede proponer un gasto
 * que el libro va a rechazar.
 */
@Service
public class ReadBotBook {

    private final BookLoader loader;
    private final VocabularyStore vocabulary;

    ReadBotBook(BookLoader loader, VocabularyStore vocabulary) {
        this.loader = loader;
        this.vocabulary = vocabulary;
    }

    /**
     * @param defaultAccount el nombre de la cuenta que se usa cuando la frase no
     *                       nombra ninguna
     * @param cashAccount    el nombre de la cuenta del botón «Efectivo» y del
     *                       cajero
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public BotBook read(String defaultAccount, String cashAccount) {
        Book book = loader.load();
        Chart chart = book.chart();

        List<Account> money = chart.selectableOf(AccountType.ASSET);
        List<Account> cards = chart.selectableOf(AccountType.CREDIT_CARD);
        List<Account> expenses = chart.selectableOf(AccountType.EXPENSE);
        List<Account> incomes = chart.selectableOf(AccountType.INCOME);
        List<Person> people = book.directory().selectable();

        AccountId fallback = named(money, defaultAccount);
        AccountId cash = named(money, cashAccount);

        Vocabulary.Builder words = Vocabulary.builder()
                .defaultAccount(fallback)
                .cashAccount(cash);
        money.forEach(account -> words.account(account.id(), account.name(), false));
        cards.forEach(account -> words.account(account.id(), account.name(), true));
        expenses.forEach(account ->
                words.category(MovementKind.EXPENSE, account.id(), account.name()));
        incomes.forEach(account ->
                words.category(MovementKind.INCOME, account.id(), account.name()));
        people.forEach(person -> words.person(person.id(), person.name()));

        for (TaughtAlias alias : vocabulary.aliases()) {
            openOf(chart, alias.account(), AccountType.ASSET, AccountType.CREDIT_CARD)
                    .ifPresent(account -> words.alias(
                            alias.alias(), account.id(), account.type() == AccountType.CREDIT_CARD));
        }
        for (TaughtWord word : vocabulary.words()) {
            AccountType type = word.kind() == MovementKind.INCOME
                    ? AccountType.INCOME
                    : AccountType.EXPENSE;
            openOf(chart, word.category(), type)
                    .ifPresent(account -> words.word(word.kind(), word.word(), account.id()));
        }

        Map<AccountId, String> accountNames = new HashMap<>();
        chart.selectable().forEach(account -> accountNames.put(account.id(), account.name()));
        Map<PersonId, String> personNames = new HashMap<>();
        people.forEach(person -> personNames.put(person.id(), person.name()));

        return new BotBook(
                words.build(), fallback, cash,
                ids(money), ids(cards), ids(expenses), ids(incomes),
                people.stream().map(Person::id).toList(),
                accountNames, personNames);
    }

    /** La cuenta de plata abierta con ese nombre, sin mirar mayúsculas, o ninguna. */
    private static AccountId named(List<Account> money, String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        return money.stream()
                .filter(account -> account.answersTo(name))
                .map(Account::id)
                .findFirst()
                .orElse(null);
    }

    private static Optional<Account> openOf(Chart chart, AccountId id, AccountType... types) {
        return chart.find(id)
                .filter(account -> !account.isArchived())
                .filter(account -> List.of(types).contains(account.type()));
    }

    private static List<AccountId> ids(List<Account> accounts) {
        return accounts.stream().map(Account::id).toList();
    }
}
