package com.personalfinance.application.bot;

import com.personalfinance.application.bot.Vocabulary.AccountRef;
import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.PersonId;
import com.personalfinance.domain.shared.Money;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HU28. De una frase de chat a una propuesta de movimiento, con reglas y un
 * diccionario, sin LLM.
 *
 * <p>La tubería es la que midió el spike, en este orden, y cada paso borra lo
 * que usó para que el siguiente no lo vuelva a leer:
 * <ol>
 *   <li>fechas: hoy, ayer, antier; lo demás que suena a fecha se pregunta;
 *   <li>monto: uno solo, o se pregunta;
 *   <li>verbo → tipo, de lo específico a lo general. Ninguno, o dos que se
 *       contradicen, y el bot no entendió;
 *   <li>cuentas por alias, el más largo primero. Un «con X» desconocido
 *       pregunta la cuenta en vez de usar la de omisión;
 *   <li>persona por nombre exacto plegado y sin espacios, nunca por prefijo;
 *   <li>categoría por tipo de movimiento, exacta antes que con un error de
 *       tipeo;
 *   <li><strong>lo que sobra</strong>: una palabra de gasto en un préstamo, o
 *       una persona conocida en un ingreso, preguntan el tipo.
 * </ol>
 *
 * <p>La regla que hizo pasar el corpus adversario de siete equivocadas sin
 * avisar a cero: <strong>lo que sobra se pregunta, nunca se adivina</strong>.
 * La red de atrás es la confirmación, que no se salta nunca.
 */
public final class PhraseParser {

    private enum Verb {
        PAY_CARD(MovementKind.PAY_CARD, "\\bpague +(?:a +)?(?:la +)?tarjeta\\b"),
        TRANSFER(MovementKind.TRANSFER, "\\btransferi\\b|\\bconsigne\\b"),
        WITHDRAW(MovementKind.TRANSFER, "\\bsaque\\b"),
        REPAY_DEBT(MovementKind.REPAY_DEBT,
                "\\b(?:le +)?pague\\b(?= +a +(?!la\\b|el\\b|los\\b|las\\b)[a-z])"),
        BORROW(MovementKind.BORROW,
                "\\b(?:le +)?pedi +prestado\\b|\\bme +prestaron\\b|\\bme +presto\\b"
                        + "|\\b(?:le +)?debo\\b"),
        LEND(MovementKind.LEND, "\\b(?:le +)?preste\\b"),
        COLLECT_LOAN(MovementKind.COLLECT_LOAN, "\\bme +(?:pago|devolvio)\\b"),
        INCOME(MovementKind.INCOME,
                "\\bme +pagaron\\b|\\bme +consignaron\\b|\\bme +llegaron?\\b|\\brecibi\\b"
                        + "|\\bgane\\b"),
        EXPENSE(MovementKind.EXPENSE, "\\bgaste\\b|\\bme +toco +pagar\\b|\\bpague\\b|\\bcompre\\b");

        private final MovementKind kind;
        private final Pattern pattern;

        Verb(MovementKind kind, String regex) {
            this.kind = kind;
            this.pattern = Pattern.compile(regex);
        }
    }

    private static final Set<String> STOPWORDS = Set.of(
            "el", "la", "los", "las", "un", "una", "unos", "unas", "en", "de", "del", "a", "al",
            "con", "por", "para", "y", "o", "que", "mi", "mis", "me", "le", "lo", "se", "es",
            "fue", "hoy", "plata", "pesos", "platica", "su", "sus", "este", "esta", "cuenta",
            "tarjeta", "manana", "tarde", "noche", "otra", "otro", "vez", "porque", "pues",
            "ya", "ahi", "tambien", "mas", "solo", "desde", "hacia", "cajero");

    private static final Set<String> ARTICLES = Set.of("la", "el", "mi", "los", "las", "un", "una");

    /**
     * «con tarjeta» o «con la cuenta» sin decir cuál: dicen que no es la cuenta
     * de omisión, así que se pregunta en vez de usarla.
     */
    private static final Set<String> ACCOUNT_HINTS = Set.of("tarjeta", "cuenta");

    private static final Pattern ATM = Pattern.compile("\\b(?:del? +)?cajero\\b");

    private static final Pattern WITH_ACCOUNT =
            Pattern.compile("\\b(?:con|desde) +(?:(?:la|el|mi) +)?([a-z0-9]+)");
    private static final Pattern FROM_ACCOUNT =
            Pattern.compile("\\b(?:con|desde|de|del) +(?:(?:la|el|mi) +)?([a-z0-9]+)");

    private static final Pattern GOING_TO =
            Pattern.compile("\\b(?:a|al|para|hacia)(?: +(?:la|el|mi))? +$");
    private static final Pattern COMING_FROM =
            Pattern.compile("\\b(?:de|del|desde)(?: +(?:la|el|mi))? +$");

    private static final Pattern NAME_BEFORE = Pattern.compile(
            "\\b([a-z]+) +me +(?:pago|devolvio|presto|prestaron)\\b");
    private static final Pattern NAME_AFTER = Pattern.compile(
            "\\bme +(?:pago|devolvio|presto) +([a-z]+)(?: +([a-z]+))?");
    private static final Pattern TO_SOMEONE = Pattern.compile("\\ba +([a-z]+)(?: +([a-z]+))?");

    private static final Pattern TOKEN = Pattern.compile("[a-z0-9]+");

    /** Un error de tipeo solo cuenta en palabras de cinco letras o más. */
    private static final int TYPO_MIN_LENGTH = 5;

    public static Reading read(Phrase phrase, Vocabulary vocabulary, LocalDate today) {
        if (phrase.isEmpty()) {
            return new Reading.NotUnderstood();
        }
        return new Run(phrase, vocabulary, today).read();
    }

    /** Una lectura: el texto que se va borrando y lo que se va sabiendo. */
    private static final class Run {

        private final Phrase phrase;
        private final Vocabulary vocabulary;
        private final LocalDate today;
        private final StringBuilder text;
        private final Set<Gap> gaps = EnumSet.noneOf(Gap.class);
        private String categoryWord;
        private String accountWord;

        private Run(Phrase phrase, Vocabulary vocabulary, LocalDate today) {
            this.phrase = phrase;
            this.vocabulary = vocabulary;
            this.today = today;
            this.text = new StringBuilder(phrase.folded());
        }

        private Reading read() {
            DateReading dateReading = DateReader.read(text.toString(), today);
            blank(dateReading.used());
            LocalDate date = dateReading.date().orElse(null);
            if (date == null) {
                gaps.add(Gap.DATE);
            }

            AmountReading amountReading = AmountReader.read(text.toString());
            blank(amountReading.used());
            Money amount = amountReading.amount().orElse(null);
            if (amount == null) {
                gaps.add(Gap.AMOUNT);
            }

            String beforeVerbs = text.toString();
            Set<Verb> verbs = EnumSet.noneOf(Verb.class);
            for (Verb verb : Verb.values()) {
                if (!collect(verb.pattern).isEmpty()) {
                    verbs.add(verb);
                }
            }
            if (verbs.size() != 1) {
                return new Reading.NotUnderstood();
            }
            Verb verb = verbs.iterator().next();
            if (verb == Verb.WITHDRAW) {
                collect(ATM);
            }

            List<Found> found = findAccounts();
            boolean unresolved = unresolvedAccount(found, verb);
            found.forEach(each -> blank(List.of(each.span)));

            return switch (verb.kind) {
                case EXPENSE, INCOME -> withCategory(verb.kind, amount, date, found, unresolved);
                case LEND, BORROW, REPAY_DEBT, COLLECT_LOAN ->
                        withPerson(verb.kind, amount, date, found, unresolved, beforeVerbs);
                case PAY_CARD, TRANSFER -> verb == Verb.WITHDRAW
                        ? withdrawal(amount, date, found, unresolved)
                        : betweenAccounts(verb.kind, amount, date, found, unresolved);
            };
        }

        // ---- los tipos -------------------------------------------------------

        private Reading withCategory(
                MovementKind kind, Money amount, LocalDate date,
                List<Found> found, boolean unresolved) {

            boolean cardsAllowed = kind == MovementKind.EXPENSE;
            AccountId account = singleAccount(found, cardsAllowed, unresolved);
            AccountId category = category(kind);

            if (kind == MovementKind.INCOME && mentionsAKnownPerson()) {
                gaps.add(Gap.KIND);
            }
            return understood(kind, amount, date, account, category, null, null);
        }

        private Reading withPerson(
                MovementKind kind, Money amount, LocalDate date,
                List<Found> found, boolean unresolved, String beforeVerbs) {

            AccountId account = singleAccount(found, false, unresolved);
            PersonRef person = person(kind, beforeVerbs);

            if (mentionsAnExpenseWord()) {
                gaps.add(Gap.KIND);
            }
            return understood(kind, amount, date, account, null, person, null);
        }

        private Reading betweenAccounts(
                MovementKind kind, Money amount, LocalDate date,
                List<Found> found, boolean unresolved) {

            List<AccountRef> sources = new ArrayList<>();
            List<AccountRef> destinations = new ArrayList<>();
            boolean unknownRole = false;

            for (Found each : found) {
                String before = text.substring(0, each.span.start());
                boolean card = each.refs.size() == 1 && each.refs.iterator().next().card();
                if (kind == MovementKind.PAY_CARD) {
                    (card ? destinations : sources).addAll(each.refs);
                } else if (GOING_TO.matcher(before).find()) {
                    destinations.addAll(each.refs);
                } else if (COMING_FROM.matcher(before).find()) {
                    sources.addAll(each.refs);
                } else {
                    unknownRole = true;
                }
            }

            AccountRef destination = destinations.size() == 1 ? destinations.get(0) : null;
            if (destination != null && destination.card()) {
                kind = MovementKind.PAY_CARD;
            } else if (kind == MovementKind.PAY_CARD) {
                destination = null;
            }

            AccountId account = null;
            if (unknownRole || unresolved || sources.size() > 1) {
                gaps.add(Gap.ACCOUNT);
            } else if (sources.size() == 1) {
                account = sources.get(0).card() ? null : sources.get(0).id();
            } else {
                account = vocabulary.defaultAccount();
            }
            if (account == null) {
                gaps.add(Gap.ACCOUNT);
            }

            AccountId to = destination == null || unknownRole ? null : destination.id();
            if (to != null && to.equals(account)) {
                to = null;
            }
            if (to == null) {
                gaps.add(Gap.DESTINATION);
            }
            return understood(kind, amount, date, account, null, null, to);
        }

        private Reading withdrawal(
                Money amount, LocalDate date, List<Found> found, boolean unresolved) {

            AccountId account = singleAccount(found, false, unresolved);
            AccountId cash = vocabulary.cashAccount();
            if (cash != null && cash.equals(account)) {
                cash = null;
            }
            if (cash == null) {
                gaps.add(Gap.DESTINATION);
            }
            return understood(MovementKind.TRANSFER, amount, date, account, null, null, cash);
        }

        private Reading understood(
                MovementKind kind, Money amount, LocalDate date, AccountId account,
                AccountId category, PersonRef person, AccountId destination) {

            if (account == null) {
                gaps.add(Gap.ACCOUNT);
            }
            Proposal proposal = new Proposal(
                    kind, amount, date, account, category, person, destination,
                    phrase.cleaned(), gaps);
            return new Reading.Understood(
                    proposal,
                    gaps.contains(Gap.CATEGORY) ? categoryWord : null,
                    gaps.contains(Gap.ACCOUNT) ? accountWord : null);
        }

        // ---- cuentas ---------------------------------------------------------

        private record Found(Set<AccountRef> refs, Span span) {
        }

        private List<Found> findAccounts() {
            List<Found> found = new ArrayList<>();
            StringBuilder scratch = new StringBuilder(text);
            for (String alias : vocabulary.aliasesLongestFirst()) {
                Matcher matcher = Pattern.compile(
                        "(?<![a-z0-9])" + Pattern.quote(alias) + "(?![a-z0-9])").matcher(scratch);
                List<Span> spans = new ArrayList<>();
                while (matcher.find()) {
                    spans.add(new Span(matcher.start(), matcher.end()));
                }
                for (Span span : spans) {
                    found.add(new Found(vocabulary.accountsCalled(alias), span));
                    blank(scratch, span);
                }
            }
            return found;
        }

        /**
         * Un «con X» (o, en una transferencia, un «de X») que no es una cuenta,
         * ni una persona, ni una palabra vacía. Usar la cuenta de omisión ahí
         * sería adivinar de dónde salió la plata.
         */
        private boolean unresolvedAccount(List<Found> found, Verb verb) {
            boolean between = verb.kind == MovementKind.TRANSFER;
            Matcher matcher = (between ? FROM_ACCOUNT : WITH_ACCOUNT).matcher(text);
            while (matcher.find()) {
                String word = matcher.group(1);
                Span span = new Span(matcher.start(1), matcher.end(1));
                boolean isAnAccount = found.stream().anyMatch(each -> overlaps(each.span, span));
                boolean empty = between
                        ? ARTICLES.contains(word)
                        : STOPWORDS.contains(word) && !ACCOUNT_HINTS.contains(word);
                if (isAnAccount || empty || !vocabulary.peopleCalled(word).isEmpty()) {
                    continue;
                }
                if (!ACCOUNT_HINTS.contains(word) && !STOPWORDS.contains(word)) {
                    accountWord = word;
                }
                return true;
            }
            return false;
        }

        /** La única cuenta de plata de la frase, la de omisión, o ninguna: se pregunta. */
        private AccountId singleAccount(List<Found> found, boolean cardsAllowed, boolean unresolved) {
            Set<AccountRef> refs = new LinkedHashSet<>();
            found.forEach(each -> refs.addAll(each.refs));

            if (unresolved || refs.size() > 1) {
                return null;
            }
            if (refs.size() == 1) {
                AccountRef only = refs.iterator().next();
                return only.card() && !cardsAllowed ? null : only.id();
            }
            return vocabulary.defaultAccount();
        }

        // ---- personas --------------------------------------------------------

        /** Un nombre en la frase: una palabra, y quizá un apellido detrás. */
        private record Named(String first, String second, int start, int end) {
        }

        private PersonRef person(MovementKind kind, String beforeVerbs) {
            List<Named> named = new ArrayList<>();
            if (kind == MovementKind.COLLECT_LOAN || kind == MovementKind.BORROW) {
                Matcher before = NAME_BEFORE.matcher(beforeVerbs);
                Matcher after = NAME_AFTER.matcher(beforeVerbs);
                if (before.find() && !STOPWORDS.contains(before.group(1))) {
                    named.add(new Named(before.group(1), null, before.start(1), before.end(1)));
                } else if (after.find()) {
                    named.add(named(after));
                }
            }
            if (named.isEmpty()) {
                Matcher to = TO_SOMEONE.matcher(beforeVerbs);
                while (to.find()) {
                    named.add(named(to));
                }
            }

            long distinct = named.stream().map(Named::first).distinct().count();
            if (distinct != 1) {
                gaps.add(Gap.PERSON);
                return null;
            }
            return resolve(named.get(0));
        }

        /** El apellido solo cuenta si no es una palabra vacía ni una cuenta: «a pedro con efectivo». */
        private Named named(Matcher match) {
            String second = match.group(2);
            boolean surname = second != null
                    && !STOPWORDS.contains(second)
                    && vocabulary.accountsCalled(second).isEmpty();
            return surname
                    ? new Named(match.group(1), second, match.start(1), match.end(2))
                    : new Named(match.group(1), null, match.start(1), match.end(1));
        }

        private PersonRef resolve(Named name) {
            if (STOPWORDS.contains(name.first())) {
                gaps.add(Gap.PERSON);
                return null;
            }

            Set<PersonId> joined = name.second() == null
                    ? Set.of()
                    : vocabulary.peopleCalled(name.first() + name.second());
            Set<PersonId> single = vocabulary.peopleCalled(name.first());

            if (joined.size() == 1) {
                return new PersonRef.Known(joined.iterator().next());
            }
            // «pedro gomez» con Pedro en el directorio: puede ser él o alguien nuevo.
            boolean surnameOfSomeoneKnown = name.second() != null && !single.isEmpty();
            if (joined.size() > 1 || surnameOfSomeoneKnown || single.size() > 1) {
                gaps.add(Gap.PERSON);
                return null;
            }
            if (single.size() == 1) {
                return new PersonRef.Known(single.iterator().next());
            }
            return new PersonRef.Newcomer(titled(phrase.original(name.start(), name.end())));
        }

        /** La primera letra de cada palabra en mayúscula; el resto, como lo escribió. */
        private static String titled(String original) {
            StringBuilder out = new StringBuilder(original.length());
            boolean start = true;
            for (int i = 0; i < original.length(); ) {
                int cp = original.codePointAt(i);
                i += Character.charCount(cp);
                out.appendCodePoint(start ? Character.toTitleCase(cp) : cp);
                start = cp == ' ';
            }
            return out.toString();
        }

        // ---- categorías y lo que sobra ---------------------------------------

        private AccountId category(MovementKind kind) {
            Map<String, Set<AccountId>> words = vocabulary.wordsFor(kind);
            Set<AccountId> exact = new LinkedHashSet<>();
            Set<AccountId> typos = new LinkedHashSet<>();

            for (String token : tokens()) {
                for (String variant : variants(token)) {
                    exact.addAll(words.getOrDefault(variant, Set.of()));
                    if (variant.length() >= TYPO_MIN_LENGTH) {
                        words.forEach((word, categories) -> {
                            if (word.length() >= TYPO_MIN_LENGTH && damerau(variant, word) == 1) {
                                typos.addAll(categories);
                            }
                        });
                    }
                }
            }

            Set<AccountId> hits = exact.isEmpty() ? typos : exact;
            if (hits.size() == 1) {
                return hits.iterator().next();
            }
            gaps.add(Gap.CATEGORY);

            // Una sola palabra que nadie conoce, donde iba la categoría: es la
            // que el bot ofrece recordar cuando el dueño elija. Con dos, no se
            // sabe cuál.
            List<String> unknown = tokens().stream()
                    .filter(token -> vocabulary.peopleCalled(token).isEmpty())
                    .toList();
            if (hits.isEmpty() && unknown.size() == 1) {
                categoryWord = unknown.get(0);
            }
            return null;
        }

        private boolean mentionsAnExpenseWord() {
            Map<String, Set<AccountId>> expenseWords = vocabulary.wordsFor(MovementKind.EXPENSE);
            return tokens().stream()
                    .flatMap(token -> variants(token).stream())
                    .anyMatch(expenseWords::containsKey);
        }

        private boolean mentionsAKnownPerson() {
            return tokens().stream().anyMatch(token -> !vocabulary.peopleCalled(token).isEmpty());
        }

        private List<String> tokens() {
            List<String> tokens = new ArrayList<>();
            Matcher matcher = TOKEN.matcher(text);
            while (matcher.find()) {
                if (!STOPWORDS.contains(matcher.group())) {
                    tokens.add(matcher.group());
                }
            }
            return tokens;
        }

        // ---- borrar lo usado -------------------------------------------------

        private List<Span> collect(Pattern pattern) {
            Matcher matcher = pattern.matcher(text);
            List<Span> spans = new ArrayList<>();
            while (matcher.find()) {
                spans.add(new Span(matcher.start(), matcher.end()));
            }
            blank(spans);
            return spans;
        }

        private void blank(List<Span> spans) {
            spans.forEach(span -> blank(text, span));
        }

        private static void blank(StringBuilder target, Span span) {
            for (int i = span.start(); i < span.end(); i++) {
                target.setCharAt(i, ' ');
            }
        }

        private static boolean overlaps(Span a, Span b) {
            return a.start() < b.end() && b.start() < a.end();
        }
    }

    /** Singular y plural: «almuerzos» busca también «almuerzo», y al revés. */
    static List<String> variants(String token) {
        List<String> out = new ArrayList<>(List.of(token));
        if (token.length() > 4 && token.endsWith("es")) {
            out.add(token.substring(0, token.length() - 2));
        }
        if (token.length() > 3 && token.endsWith("s")) {
            out.add(token.substring(0, token.length() - 1));
        } else {
            out.add(token + "s");
        }
        return out;
    }

    /** Distancia de Damerau-Levenshtein restringida: cambiar, sobrar, faltar o trocar vecinas. */
    static int damerau(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) {
            d[i][0] = i;
        }
        for (int j = 0; j <= b.length(); j++) {
            d[0][j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2)
                        && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
                }
            }
        }
        return d[a.length()][b.length()];
    }

    private PhraseParser() {
    }
}
