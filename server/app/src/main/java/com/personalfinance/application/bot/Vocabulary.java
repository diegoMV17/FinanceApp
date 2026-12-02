package com.personalfinance.application.bot;

import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.PersonId;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Lo que el parser sabe del libro y del dueño: cómo se llaman sus cuentas, sus
 * personas y sus categorías, y qué palabras suyas significan qué.
 *
 * <p>Todo se guarda plegado, igual que la frase que se lee. Un nombre que choca
 * con otro al plegarse («Lucía» y «Lucia») no se descarta: guarda los dos, y
 * el parser pregunta en vez de elegir uno.
 *
 * <p>Las palabras y los alias son datos del dueño — comercios y nombres son su
 * vida — y por eso salen de la base, nunca del código.
 */
public final class Vocabulary {

    /** Una cuenta que el parser puede nombrar, y si es una tarjeta de crédito. */
    record AccountRef(AccountId id, boolean card) {
    }

    private final Map<String, Set<AccountRef>> aliases;
    private final List<String> aliasesLongestFirst;
    private final Map<String, Set<PersonId>> people;
    private final Map<MovementKind, Map<String, Set<AccountId>>> words;
    private final AccountId defaultAccount;
    private final AccountId cashAccount;

    private Vocabulary(Builder builder) {
        Map<String, Set<AccountRef>> merged = new HashMap<>(builder.names);
        merged.putAll(builder.aliases);
        this.aliases = Map.copyOf(merged);
        this.aliasesLongestFirst = aliases.keySet().stream()
                .sorted(Comparator.comparingInt(String::length).reversed()
                        .thenComparing(Comparator.naturalOrder()))
                .toList();
        this.people = Map.copyOf(builder.people);
        this.words = new EnumMap<>(MovementKind.class);
        builder.words.forEach((kind, map) -> this.words.put(kind, Map.copyOf(map)));
        this.defaultAccount = builder.defaultAccount;
        this.cashAccount = builder.cashAccount;
    }

    public static Builder builder() {
        return new Builder();
    }

    List<String> aliasesLongestFirst() {
        return aliasesLongestFirst;
    }

    Set<AccountRef> accountsCalled(String foldedAlias) {
        return aliases.getOrDefault(foldedAlias, Set.of());
    }

    /** Por el nombre plegado y sin espacios: «pedroluis» es «Pedro Luis». */
    Set<PersonId> peopleCalled(String foldedWithoutSpaces) {
        return people.getOrDefault(foldedWithoutSpaces, Set.of());
    }

    Map<String, Set<AccountId>> wordsFor(MovementKind kind) {
        return words.getOrDefault(kind, Map.of());
    }

    AccountId defaultAccount() {
        return defaultAccount;
    }

    AccountId cashAccount() {
        return cashAccount;
    }

    /** Sin nombres, a propósito: son del dueño. */
    @Override
    public String toString() {
        return "Vocabulary[aliases=" + aliases.size() + ", people=" + people.size() + "]";
    }

    static String fold(String text) {
        return Phrase.of(text).folded().strip();
    }

    public static final class Builder {

        private final Map<String, Set<AccountRef>> names = new HashMap<>();
        private final Map<String, Set<AccountRef>> aliases = new HashMap<>();
        private final Map<String, Set<PersonId>> people = new HashMap<>();
        private final Map<MovementKind, Map<String, Set<AccountId>>> words =
                new EnumMap<>(MovementKind.class);
        private AccountId defaultAccount;
        private AccountId cashAccount;

        private Builder() {
        }

        /**
         * Una cuenta de plata o una tarjeta: su nombre ya es un alias, salvo
         * que el dueño le haya enseñado esa misma palabra para otra cuenta.
         */
        public Builder account(AccountId id, String name, boolean card) {
            Objects.requireNonNull(id, "id");
            add(names, name, new AccountRef(id, card));
            return this;
        }

        /**
         * Una palabra que el dueño enseñó. Le gana al nombre de una cuenta: si
         * tiene una cuenta «NU» y una «Tarjeta NU», y enseñó que «nu» es la
         * tarjeta, «nu» es la tarjeta.
         */
        public Builder alias(String alias, AccountId id, boolean card) {
            Objects.requireNonNull(id, "id");
            add(aliases, alias, new AccountRef(id, card));
            return this;
        }

        private static void add(Map<String, Set<AccountRef>> into, String word, AccountRef ref) {
            String folded = fold(word);
            if (!folded.isEmpty()) {
                into.computeIfAbsent(folded, key -> new LinkedHashSet<>()).add(ref);
            }
        }

        public Builder person(PersonId id, String name) {
            Objects.requireNonNull(id, "id");
            String folded = fold(name).replace(" ", "");
            if (!folded.isEmpty()) {
                people.computeIfAbsent(folded, key -> new LinkedHashSet<>()).add(id);
            }
            return this;
        }

        /** Una categoría de gasto o de ingreso: su nombre ya es una palabra. */
        public Builder category(MovementKind kind, AccountId id, String name) {
            return word(kind, name, id);
        }

        public Builder word(MovementKind kind, String word, AccountId category) {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(category, "category");
            String folded = fold(word);
            if (!folded.isEmpty()) {
                words.computeIfAbsent(kind, key -> new HashMap<>())
                        .computeIfAbsent(folded, key -> new LinkedHashSet<>())
                        .add(category);
            }
            return this;
        }

        public Builder defaultAccount(AccountId id) {
            this.defaultAccount = id;
            return this;
        }

        public Builder cashAccount(AccountId id) {
            this.cashAccount = id;
            return this;
        }

        public Vocabulary build() {
            return new Vocabulary(this);
        }
    }
}
