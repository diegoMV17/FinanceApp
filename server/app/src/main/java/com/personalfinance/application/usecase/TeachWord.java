package com.personalfinance.application.usecase;

import com.personalfinance.application.BookLoader;
import com.personalfinance.application.bot.MovementKind;
import com.personalfinance.application.bot.TaughtWord;
import com.personalfinance.application.port.VocabularyStore;
import com.personalfinance.domain.ledger.Account;
import com.personalfinance.domain.ledger.AccountType;
import com.personalfinance.domain.ledger.ArchivedAccountException;
import com.personalfinance.domain.ledger.UnexpectedAccountTypeException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El bot recuerda una palabra: «frisby» en un gasto es Alimentación.
 *
 * <p>Una palabra de gasto va a una categoría de gasto, abierta; de ingreso, a
 * una de ingreso. Es lo que el dueño eligió en un botón, pero el botón lo armó
 * el bot con datos que pueden haber cambiado mientras tanto.
 *
 * <p>Sin candado: no es una escritura del libro, ninguna regla cruza filas y la
 * bitácora es del libro, no del diccionario del dueño.
 */
@Service
public class TeachWord {

    private final BookLoader loader;
    private final VocabularyStore vocabulary;

    TeachWord(BookLoader loader, VocabularyStore vocabulary) {
        this.loader = loader;
        this.vocabulary = vocabulary;
    }

    @Transactional
    public void execute(TaughtWord word) {
        Account category = loader.load().chart().require(word.category());
        AccountType expected = word.kind() == MovementKind.INCOME
                ? AccountType.INCOME
                : AccountType.EXPENSE;
        if (category.type() != expected) {
            throw new UnexpectedAccountTypeException(category, expected);
        }
        if (category.isArchived()) {
            throw new ArchivedAccountException(category);
        }
        vocabulary.teach(word);
    }
}
