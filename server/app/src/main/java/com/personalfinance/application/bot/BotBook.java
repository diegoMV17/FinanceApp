package com.personalfinance.application.bot;

import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.PersonId;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Lo que el bot necesita del libro para una conversación: el vocabulario con el
 * que lee, lo que puede ofrecer en cada pregunta y cómo se llama cada cosa al
 * escribir la propuesta.
 *
 * <p>Solo lo abierto: lo archivado no se ofrece ni se lee. Las dos cuentas de
 * la configuración pueden venir vacías —si no existen o no son de plata— y
 * entonces el bot pregunta en vez de usarlas.
 */
public record BotBook(
        Vocabulary vocabulary,
        AccountId defaultAccount,
        AccountId cashAccount,
        List<AccountId> moneyAccounts,
        List<AccountId> cards,
        List<AccountId> expenseCategories,
        List<AccountId> incomeCategories,
        List<PersonId> people,
        Map<AccountId, String> accountNames,
        Map<PersonId, String> personNames) {

    public BotBook {
        Objects.requireNonNull(vocabulary, "vocabulary");
        moneyAccounts = List.copyOf(moneyAccounts);
        cards = List.copyOf(cards);
        expenseCategories = List.copyOf(expenseCategories);
        incomeCategories = List.copyOf(incomeCategories);
        people = List.copyOf(people);
        accountNames = Map.copyOf(accountNames);
        personNames = Map.copyOf(personNames);
    }

    /** Las categorías que se ofrecen para un gasto o un ingreso. */
    public List<AccountId> categoriesFor(MovementKind kind) {
        return kind == MovementKind.INCOME ? incomeCategories : expenseCategories;
    }

    public String nameOf(AccountId account) {
        return accountNames.get(account);
    }

    public String nameOf(PersonId person) {
        return personNames.get(person);
    }

    /** Sin nombres, a propósito: son del dueño. */
    @Override
    public String toString() {
        return "BotBook[accounts=" + accountNames.size() + ", people=" + personNames.size() + "]";
    }
}
