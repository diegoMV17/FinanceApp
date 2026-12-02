package com.personalfinance.application.bot;

import com.personalfinance.domain.ledger.AccountId;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Un alias que el dueño le enseñó al bot: «nu» es la tarjeta.
 *
 * <p>Una o varias palabras plegadas separadas por un solo espacio («tarjeta de
 * nu»), que es como el parser las busca. Le gana al nombre automático de una
 * cuenta, ver {@link Vocabulary.Builder#alias}.
 */
public record TaughtAlias(String alias, AccountId account) {

    private static final Pattern FOLDED_ALIAS = Pattern.compile("[a-z0-9]+(?: [a-z0-9]+)*");

    public TaughtAlias {
        Objects.requireNonNull(alias, "alias");
        Objects.requireNonNull(account, "account");
        if (alias.length() > TaughtWord.MAX_LENGTH || !FOLDED_ALIAS.matcher(alias).matches()) {
            throw new IllegalArgumentException("un alias enseñado va plegado");
        }
    }

    /** Sin el alias, a propósito: es del dueño. */
    @Override
    public String toString() {
        return "TaughtAlias[(oculto)]";
    }
}
