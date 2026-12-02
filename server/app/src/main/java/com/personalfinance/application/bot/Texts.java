package com.personalfinance.application.bot;

import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.shared.Money;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/**
 * Cómo el bot escribe en español lo que propone y lo que pregunta.
 *
 * <p>Todo es texto plano. El dueño lo lee antes de decir «Sí», así que cada
 * propuesta muestra todo lo que va a quedar en el libro: el tipo, el monto, las
 * dos cuentas y la fecha.
 */
final class Texts {

    static final String HELP = """
            Escríbeme un movimiento y te propongo cómo registrarlo. Por ejemplo:
            • gasté 18000 en el almuerzo
            • le presté 50 mil a Pedro
            • me pagaron 200000 de salario
            • pagué la tarjeta 300000
            Nada queda en el libro hasta que toques «Sí».""";

    static final String NOT_UNDERSTOOD =
            "No entendí qué movimiento es. " + HELP.substring(HELP.indexOf("Por ejemplo"));

    static final String TOO_LONG =
            "Es muy larga: escríbela en " + Phrase.MAX_LENGTH + " caracteres o menos.";

    static final String GONE = "Esa propuesta ya no está. Escríbeme el movimiento de nuevo.";
    static final String EXPIRED = "Esa propuesta venció. Escríbeme el movimiento de nuevo.";
    static final String DISCARDED = "Descartado. No registré nada.";
    static final String RECORDED = "Registrado ✅";
    static final String ALREADY_RECORDED = "Ya estaba registrado ✅";
    static final String BUSY = "El libro está ocupado en este momento. Toca «Sí» otra vez.";
    static final String REFUSED =
            "El libro no lo aceptó, así que no registré nada. Revisa las cuentas en la app.";
    static final String CONFIRM = "¿Lo registro?";
    static final String LEARN = "¿Quieres que lo recuerde para la próxima?";
    static final String TYPE_A_NAME = "Escribe el nombre de la persona.";

    private static final Map<MovementKind, String> KINDS = Map.of(
            MovementKind.EXPENSE, "Gasto",
            MovementKind.INCOME, "Ingreso",
            MovementKind.LEND, "Le presté",
            MovementKind.BORROW, "Me prestaron",
            MovementKind.REPAY_DEBT, "Pagué una deuda",
            MovementKind.COLLECT_LOAN, "Me pagaron un préstamo",
            MovementKind.PAY_CARD, "Pago de tarjeta",
            MovementKind.TRANSFER, "Transferencia");

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d/M/yyyy");

    static String kind(MovementKind kind) {
        return KINDS.get(kind);
    }

    /** Pesos con punto de miles, y centavos solo si los hay: $18.000, $1.250,50. */
    static String money(Money amount) {
        long cents = Math.abs(amount.cents());
        String pesos = String.format(Locale.ROOT, "%,d", cents / 100).replace(',', '.');
        long rest = cents % 100;
        String sign = amount.isNegative() ? "-" : "";
        return sign + "$" + pesos + (rest == 0 ? "" : String.format(Locale.ROOT, ",%02d", rest));
    }

    static String date(LocalDate date, LocalDate today) {
        if (date.equals(today)) {
            return "hoy";
        }
        if (date.equals(today.minusDays(1))) {
            return "ayer";
        }
        if (date.equals(today.minusDays(2))) {
            return "antier";
        }
        return date.format(DAY);
    }

    /** Lo que va a quedar en el libro, una línea por campo; lo que falta, con «?». */
    static String summary(Proposal p, BotBook book, LocalDate today) {
        StringBuilder out = new StringBuilder(kind(p.kind()));
        out.append(p.amount() == null ? " (falta el monto)" : " de " + money(p.amount()));

        switch (p.kind().counterpart()) {
            case CATEGORY -> line(out, "Categoría", name(book, p.category()));
            case PERSON -> line(out, "Persona", person(book, p.person()));
            default -> line(out, p.kind() == MovementKind.PAY_CARD ? "Tarjeta" : "Hacia",
                    name(book, p.destination()));
        }
        line(out, moneyComesIn(p.kind()) ? "A" : "Desde", name(book, p.account()));
        line(out, "Fecha", p.date() == null ? "?" : date(p.date(), today));
        return out.toString();
    }

    static String question(Gap gap, MovementKind kind) {
        return switch (gap) {
            case KIND -> "¿Qué fue?";
            case AMOUNT -> "¿Cuánto fue? Escríbelo, por ejemplo 18000 o 18 mil.";
            case ACCOUNT -> moneyComesIn(kind) ? "¿A qué cuenta llegó?" : "¿De qué cuenta salió?";
            case DESTINATION -> kind == MovementKind.PAY_CARD
                    ? "¿Qué tarjeta pagaste?"
                    : "¿A qué cuenta fue?";
            case CATEGORY -> "¿En qué categoría?";
            case PERSON -> "¿Con quién? Elige o escribe el nombre.";
            case DATE -> "¿Cuándo fue? Elige o escribe la fecha (15/11).";
        };
    }

    /** Si la plata llega a la cuenta propia en vez de salir de ella. */
    private static boolean moneyComesIn(MovementKind kind) {
        return kind == MovementKind.INCOME
                || kind == MovementKind.BORROW
                || kind == MovementKind.COLLECT_LOAN;
    }

    private static String name(BotBook book, AccountId account) {
        if (account == null) {
            return "?";
        }
        String name = book.nameOf(account);
        return name == null ? "?" : name;
    }

    private static String person(BotBook book, PersonRef person) {
        return switch (person) {
            case null -> "?";
            case PersonRef.Known known -> {
                String name = book.nameOf(known.id());
                yield name == null ? "?" : name;
            }
            case PersonRef.Newcomer newcomer ->
                    newcomer.name() + " (nueva: se crea con su cuenta)";
        };
    }

    private static void line(StringBuilder out, String label, String value) {
        out.append('\n').append(label).append(": ").append(value);
    }

    private Texts() {
    }
}
