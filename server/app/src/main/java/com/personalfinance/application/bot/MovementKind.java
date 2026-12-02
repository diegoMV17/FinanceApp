package com.personalfinance.application.bot;

/**
 * Lo que el bot sabe proponer: los movimientos que una frase de chat describe.
 *
 * <p>No son los doce tipos del libro. Los de fondos de terceros y el saldo
 * inicial no salen de una frase suelta, y se registran desde la app.
 *
 * <p>Cada tipo lleva la plata de una cuenta propia ({@link Gap#ACCOUNT}) y una
 * sola contraparte: la categoría de un gasto, la persona de un préstamo o la
 * cuenta a la que va una transferencia.
 */
public enum MovementKind {

    EXPENSE(Gap.CATEGORY),
    INCOME(Gap.CATEGORY),
    LEND(Gap.PERSON),
    BORROW(Gap.PERSON),
    REPAY_DEBT(Gap.PERSON),
    COLLECT_LOAN(Gap.PERSON),
    PAY_CARD(Gap.DESTINATION),
    TRANSFER(Gap.DESTINATION);

    private final Gap counterpart;

    MovementKind(Gap counterpart) {
        this.counterpart = counterpart;
    }

    /** El campo, además de monto, fecha y cuenta, que este tipo necesita. */
    public Gap counterpart() {
        return counterpart;
    }
}
