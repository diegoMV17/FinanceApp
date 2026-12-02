package com.personalfinance.application.bot;

import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.Account;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Una palabra que el dueño le enseñó al bot: «frisby» en un gasto es
 * Alimentación.
 *
 * <p>Una sola palabra plegada (minúsculas sin tildes, letras y dígitos), que es
 * como el parser parte la frase: algo guardado de otra forma no calzaría nunca y
 * el dueño creería que el bot aprendió. Solo de gasto o de ingreso, porque los
 * demás tipos no tienen categoría. El largo es el de un nombre de cuenta, y la
 * V9 lo repite en SQL.
 */
public record TaughtWord(String word, MovementKind kind, AccountId category) {

    public static final int MAX_LENGTH = Account.MAX_NAME_LENGTH;

    private static final Pattern FOLDED_WORD = Pattern.compile("[a-z0-9]{1," + MAX_LENGTH + "}");

    public TaughtWord {
        Objects.requireNonNull(word, "word");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(category, "category");
        if (!FOLDED_WORD.matcher(word).matches()) {
            throw new IllegalArgumentException("una palabra enseñada va plegada y sola");
        }
        if (kind.counterpart() != Gap.CATEGORY) {
            throw new IllegalArgumentException("solo los gastos y los ingresos tienen categoría");
        }
    }

    /** Sin la palabra, a propósito: es del dueño. */
    @Override
    public String toString() {
        return "TaughtWord[kind=" + kind + "]";
    }
}
