package com.personalfinance.application.bot;

import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.PersonId;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * El libro de mentira contra el que se leen los corpus: las mismas cuentas,
 * personas y palabras que usó el spike. Los nombres están anonimizados como las
 * frases (Davivienda y Lulo no son los bancos del dueño), y por eso pueden
 * vivir en el repositorio.
 */
final class BotFixture {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

    static final AccountId DAVIVIENDA = AccountId.generate();
    static final AccountId EFECTIVO = AccountId.generate();
    static final AccountId LULO = AccountId.generate();
    static final AccountId TARJETA_LULO = AccountId.generate();

    static final PersonId PEDRO = PersonId.generate();
    static final PersonId PEDRO_LUIS = PersonId.generate();
    static final PersonId TONO = PersonId.generate();

    /** Los nombres de todo lo que tiene id, para juzgar por nombre como el corpus. */
    static final Map<Object, String> NAMES = new LinkedHashMap<>();

    static final Map<MovementKind, List<AccountId>> CATEGORIES = new EnumMap<>(MovementKind.class);

    static final Vocabulary VOCABULARY = vocabulary();

    /** Lo mismo, como lo ve la conversación: con las listas que ofrece y los nombres. */
    static final BotBook BOOK = book();

    private static BotBook book() {
        Map<AccountId, String> accounts = new HashMap<>();
        Map<PersonId, String> people = new HashMap<>();
        NAMES.forEach((id, name) -> {
            if (id instanceof AccountId account) {
                accounts.put(account, name);
            } else if (id instanceof PersonId person) {
                people.put(person, name);
            }
        });
        return new BotBook(VOCABULARY, DAVIVIENDA, EFECTIVO,
                List.of(DAVIVIENDA, EFECTIVO, LULO), List.of(TARJETA_LULO),
                CATEGORIES.get(MovementKind.EXPENSE), CATEGORIES.get(MovementKind.INCOME),
                List.of(PEDRO, PEDRO_LUIS, TONO), accounts, people);
    }

    /** El id de una categoría por su nombre, como la escribe el corpus. */
    static AccountId category(String name) {
        return NAMES.entrySet().stream()
                .filter(entry -> entry.getValue().equals(name) && entry.getKey() instanceof AccountId)
                .map(entry -> (AccountId) entry.getKey())
                .findFirst()
                .orElseThrow();
    }

    private static Vocabulary vocabulary() {
        Vocabulary.Builder book = Vocabulary.builder()
                .defaultAccount(DAVIVIENDA)
                .cashAccount(EFECTIVO);

        account(book, DAVIVIENDA, "Davivienda", false);
        account(book, EFECTIVO, "Efectivo", false);
        account(book, LULO, "Lulo", false);
        account(book, TARJETA_LULO, "Tarjeta Lulo", true);
        book.alias("banco", DAVIVIENDA, false)
                .alias("cuenta lulo", LULO, false)
                .alias("ahorros lulo", LULO, false)
                // «La NU» sola es la tarjeta: aquí, «lulo» solo es la tarjeta.
                .alias("lulo", TARJETA_LULO, true)
                .alias("tarjeta de lulo", TARJETA_LULO, true);

        person(book, PEDRO, "Pedro");
        person(book, PEDRO_LUIS, "Pedro Luis");
        person(book, TONO, "Toño");

        category(book, MovementKind.EXPENSE, "Alimentación",
                "almuerzo", "desayuno", "comida", "empanada", "arepa", "frisby", "cafe");
        category(book, MovementKind.EXPENSE, "Mercado", "d1", "ara", "mercado", "exito");
        category(book, MovementKind.EXPENSE, "Transporte",
                "indrive", "cabify", "taxi", "bus", "transporte");
        category(book, MovementKind.EXPENSE, "Servicios", "servicios", "luz", "agua", "gas");
        category(book, MovementKind.EXPENSE, "Internet", "internet");
        category(book, MovementKind.EXPENSE, "Celular", "celular");
        category(book, MovementKind.EXPENSE, "Suscripciones", "spotify", "netflix", "suscripcion");
        category(book, MovementKind.INCOME, "Cocina", "desayunos", "almuerzos", "cocina");
        category(book, MovementKind.INCOME, "InDrive", "indrive");
        category(book, MovementKind.INCOME, "Cabify", "cabify");

        return book.build();
    }

    private static void account(Vocabulary.Builder book, AccountId id, String name, boolean card) {
        NAMES.put(id, name);
        book.account(id, name, card);
    }

    private static void person(Vocabulary.Builder book, PersonId id, String name) {
        NAMES.put(id, name);
        book.person(id, name);
    }

    private static void category(
            Vocabulary.Builder book, MovementKind kind, String name, String... words) {

        AccountId id = AccountId.generate();
        NAMES.put(id, name);
        CATEGORIES.computeIfAbsent(kind, key -> new ArrayList<>()).add(id);
        book.category(kind, id, name);
        for (String word : words) {
            book.word(kind, word, id);
        }
    }

    static Reading read(String phrase) {
        return PhraseParser.read(Phrase.of(phrase), VOCABULARY, TODAY);
    }

    private BotFixture() {
    }
}
