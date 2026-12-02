package com.personalfinance.application.bot;

import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.shared.Money;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Lo que el bot le propone al dueño a partir de una frase, antes del «Sí».
 *
 * <p>La invariante es la otra mitad de «lo que sobra se pregunta»: un campo que
 * el tipo necesita está lleno o tiene su pregunta en {@link #gaps()}, nunca las
 * dos cosas y nunca ninguna. Sin eso, el bot podría ofrecer confirmar un gasto
 * sin saber de dónde salió la plata, o mostrar una cifra y preguntar por ella
 * en el mismo mensaje. Los campos que el tipo no usa van vacíos.
 *
 * <p>{@link Gap#KIND} es la excepción: el tipo nunca queda vacío, porque el bot
 * siempre tiene una lectura; la pregunta dice que hay otra posible.
 *
 * @param account     de dónde sale la plata, o a dónde llega en un ingreso
 * @param category    la categoría de un gasto o un ingreso
 * @param person      la persona de un préstamo o una deuda
 * @param destination la cuenta a la que va una transferencia o la tarjeta que se paga
 * @param description la frase del dueño, limpia: es la descripción del movimiento
 */
public record Proposal(
        MovementKind kind,
        Money amount,
        LocalDate date,
        AccountId account,
        AccountId category,
        PersonRef person,
        AccountId destination,
        String description,
        Set<Gap> gaps) {

    public Proposal {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(gaps, "gaps");
        gaps = gaps.isEmpty()
                ? Set.of()
                : Set.copyOf(EnumSet.copyOf(gaps));

        filledOrAsked(Gap.AMOUNT, amount, gaps);
        filledOrAsked(Gap.DATE, date, gaps);
        filledOrAsked(Gap.ACCOUNT, account, gaps);

        Gap counterpart = kind.counterpart();
        belongsOnlyTo(Gap.CATEGORY, category, counterpart, gaps);
        belongsOnlyTo(Gap.PERSON, person, counterpart, gaps);
        belongsOnlyTo(Gap.DESTINATION, destination, counterpart, gaps);

        if (amount != null && !amount.isPositive()) {
            throw new IllegalArgumentException("el monto de una propuesta es positivo");
        }
        if (destination != null && destination.equals(account)) {
            throw new IllegalArgumentException("la plata no va a la misma cuenta de la que sale");
        }
    }

    /** Nada que preguntar: lo único que falta es el «Sí». */
    public boolean isComplete() {
        return gaps.isEmpty();
    }

    /**
     * Sin la frase, el monto ni las cuentas, a propósito: una propuesta lleva
     * la plata y las palabras del dueño, y un record imprime todo lo que trae.
     */
    @Override
    public String toString() {
        return "Proposal[kind=" + kind + ", gaps=" + gaps + "]";
    }

    private static void filledOrAsked(Gap gap, Object value, Set<Gap> gaps) {
        boolean asked = gaps.contains(gap);
        if (value == null && !asked) {
            throw new IllegalArgumentException(gap + " vacío sin su pregunta");
        }
        if (value != null && asked) {
            throw new IllegalArgumentException(gap + " lleno y preguntado a la vez");
        }
    }

    private static void belongsOnlyTo(Gap gap, Object value, Gap counterpart, Set<Gap> gaps) {
        if (gap == counterpart) {
            filledOrAsked(gap, value, gaps);
        } else if (value != null || gaps.contains(gap)) {
            throw new IllegalArgumentException(gap + " no le toca a este tipo de movimiento");
        }
    }
}
