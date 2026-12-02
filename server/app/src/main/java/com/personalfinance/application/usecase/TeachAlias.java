package com.personalfinance.application.usecase;

import com.personalfinance.application.BookLoader;
import com.personalfinance.application.bot.TaughtAlias;
import com.personalfinance.application.port.VocabularyStore;
import com.personalfinance.domain.ledger.Account;
import com.personalfinance.domain.ledger.AccountType;
import com.personalfinance.domain.ledger.ArchivedAccountException;
import com.personalfinance.domain.ledger.UnexpectedAccountTypeException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El bot recuerda un alias: «nequi» es esa cuenta, «nu» es la tarjeta.
 *
 * <p>Solo cuentas de plata o tarjetas, abiertas: son las únicas de las que sale
 * o a las que llega plata en una frase. Sin candado, por lo mismo que
 * {@link TeachWord}.
 */
@Service
public class TeachAlias {

    private final BookLoader loader;
    private final VocabularyStore vocabulary;

    TeachAlias(BookLoader loader, VocabularyStore vocabulary) {
        this.loader = loader;
        this.vocabulary = vocabulary;
    }

    @Transactional
    public void execute(TaughtAlias alias) {
        Account account = loader.load().chart().require(alias.account());
        if (account.type() != AccountType.ASSET && account.type() != AccountType.CREDIT_CARD) {
            throw new UnexpectedAccountTypeException(
                    account, AccountType.ASSET, AccountType.CREDIT_CARD);
        }
        if (account.isArchived()) {
            throw new ArchivedAccountException(account);
        }
        vocabulary.teach(alias);
    }
}
