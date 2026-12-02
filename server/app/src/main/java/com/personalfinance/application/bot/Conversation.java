package com.personalfinance.application.bot;

import com.personalfinance.application.BookBusyException;
import com.personalfinance.application.Outcome;
import com.personalfinance.application.command.ConfirmProposalCommand;
import com.personalfinance.application.port.BotLedger;
import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.LedgerException;
import com.personalfinance.domain.ledger.Person;
import com.personalfinance.domain.ledger.PersonId;
import com.personalfinance.domain.ledger.Transaction;
import com.personalfinance.domain.ledger.TransactionId;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HU29. La conversación del bot: de una frase a un «Sí», pasando por las
 * preguntas.
 *
 * <p><strong>El bot propone, nunca registra solo.</strong> Lo único que escribe
 * en el libro es el botón «Sí» sobre una propuesta sin preguntas pendientes, y
 * escribe exactamente lo que el mensaje mostraba.
 *
 * <p>Una propuesta viva por chat, en memoria: una frase nueva reemplaza la
 * anterior, y los botones de la vieja dejan de servir. Vence a los
 * {@link #TIME_TO_LIVE}; si el servidor se reinicia, se pierde, y el dueño la
 * vuelve a escribir. Los ids del movimiento (y de la persona y la cuenta, si
 * hay alguien nuevo) salen al proponer: un «Sí» repetido es un reintento.
 *
 * <p>Cada botón lleva una ficha al azar de la propuesta a la que pertenece. Un
 * botón de otra propuesta, de otro chat o con datos que no son de este bot no
 * hace nada. Quién puede escribirle al bot no se decide aquí: la whitelist la
 * aplica el adaptador de Telegram antes de llamar.
 *
 * <p>No guarda el texto de lo que no entendió: solo lo cuenta.
 */
public final class Conversation {

    /** Cuánto vive una propuesta sin respuesta. */
    public static final Duration TIME_TO_LIVE = Duration.ofMinutes(30);

    /** Un tope de chats con propuesta viva, aunque la whitelist ya los acota. */
    static final int MAX_CHATS = 16;

    /** Botones por pregunta: Telegram admite cien, y más que esto ya no se lee. */
    static final int MAX_OPTIONS = 48;

    private static final List<Gap> ASKING_ORDER = List.of(
            Gap.KIND, Gap.AMOUNT, Gap.ACCOUNT, Gap.DESTINATION, Gap.CATEGORY, Gap.PERSON, Gap.DATE);

    private static final Pattern TYPED_DATE =
            Pattern.compile("(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}))?");

    private static final Pattern TOKEN = Pattern.compile("[a-z0-9]{8}");

    private static final String NEW_PERSON = "new-person";

    private final BotLedger ledger;
    private final Clock clock;
    private final ZoneId zone;
    private final SecureRandom random = new SecureRandom();
    private final Map<Long, Pending> pending = new LinkedHashMap<>();
    private int notUnderstood;

    public Conversation(BotLedger ledger, Clock clock, ZoneId zone) {
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    /** Cuántas frases no entendió desde que arrancó. Es lo único que se guarda de ellas. */
    public synchronized int notUnderstood() {
        return notUnderstood;
    }

    // ---- mensajes de texto ----------------------------------------------

    public synchronized List<Reply> onText(long chat, String raw) {
        Phrase phrase = Phrase.of(raw);
        if (phrase.isEmpty() || phrase.cleaned().startsWith("/")) {
            return send(chat, Texts.HELP);
        }
        if (phrase.isTooLong()) {
            return send(chat, Texts.TOO_LONG);
        }

        LocalDate today = today();
        BotBook book = ledger.book();
        Pending current = live(chat);

        if (current != null && !current.recorded && current.asking != null) {
            Optional<List<Reply>> answered = answer(chat, current, phrase, book, today);
            if (answered.isPresent()) {
                return answered.get();
            }
        }
        return propose(chat, phrase, book, today);
    }

    private List<Reply> propose(long chat, Phrase phrase, BotBook book, LocalDate today) {
        Reading reading = PhraseParser.read(phrase, book.vocabulary(), today);
        if (!(reading instanceof Reading.Understood understood)) {
            notUnderstood++;
            return send(chat, Texts.NOT_UNDERSTOOD);
        }

        Pending fresh = new Pending(token(), understood, clock.instant());
        remember(chat, fresh);
        Rendered rendered = render(fresh, book, today);
        return List.of(new Reply.Send(chat, rendered.text, rendered.keyboard));
    }

    /**
     * Un mensaje escrito mientras el bot espera una respuesta. Si no responde
     * la pregunta pero es otro movimiento, no se contesta aquí: es una frase
     * nueva. Si no es ninguna de las dos, se vuelve a preguntar.
     */
    private Optional<List<Reply>> answer(
            long chat, Pending current, Phrase phrase, BotBook book, LocalDate today) {

        Optional<Proposal> answered = switch (current.asking) {
            case AMOUNT -> AmountReader.read(phrase.folded()).amount()
                    .map(current.proposal::withAmount);
            case DATE -> typedDate(phrase, today).map(current.proposal::withDate);
            case PERSON -> typedPerson(current, phrase, book);
            default -> typedOption(current, phrase, book);
        };

        if (answered.isEmpty()) {
            boolean aMovement = PhraseParser.read(phrase, book.vocabulary(), today)
                    instanceof Reading.Understood;
            if (aMovement && !current.typingName) {
                return Optional.empty();
            }
            Rendered again = render(current, book, today);
            return Optional.of(List.of(new Reply.Send(chat,
                    "No entendí la respuesta.\n\n" + again.text, again.keyboard)));
        }

        current.proposal = answered.get();
        current.typingName = false;
        Rendered rendered = render(current, book, today);
        return Optional.of(List.of(new Reply.Send(chat, rendered.text, rendered.keyboard)));
    }

    private Optional<LocalDate> typedDate(Phrase phrase, LocalDate today) {
        Matcher typed = TYPED_DATE.matcher(phrase.cleaned());
        if (typed.matches()) {
            try {
                int year = typed.group(3) == null ? today.getYear() : Integer.parseInt(typed.group(3));
                LocalDate date = LocalDate.of(
                        year, Integer.parseInt(typed.group(2)), Integer.parseInt(typed.group(1)));
                boolean inTheBook = !date.isBefore(Transaction.EARLIEST_DATE)
                        && !date.isAfter(Transaction.LATEST_DATE);
                return inTheBook ? Optional.of(date) : Optional.empty();
            } catch (DateTimeException notADate) {
                return Optional.empty();
            }
        }
        DateReading words = DateReader.read(phrase.folded(), today);
        return words.used().isEmpty() ? Optional.empty() : words.date();
    }

    /**
     * Un nombre escrito: alguien del directorio si se llama exactamente así, o
     * alguien nuevo con el nombre tal como lo escribió. Si el texto es otro
     * movimiento, no es un nombre.
     */
    private Optional<Proposal> typedPerson(Pending current, Phrase phrase, BotBook book) {
        String folded = phrase.folded().replace(" ", "");
        Set<PersonId> known = book.vocabulary().peopleCalled(folded);
        if (known.size() == 1) {
            return Optional.of(current.proposal.withPerson(
                    new PersonRef.Known(known.iterator().next())));
        }
        boolean aMovement = PhraseParser.read(phrase, book.vocabulary(), today())
                instanceof Reading.Understood;
        if (aMovement && !current.typingName) {
            return Optional.empty();
        }
        String name = phrase.cleaned();
        if (name.codePointCount(0, name.length()) > Person.MAX_NAME_LENGTH || !known.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(current.proposal.withPerson(new PersonRef.Newcomer(name)));
    }

    /** El nombre de una de las opciones ofrecidas, escrito en vez de tocado. */
    private Optional<Proposal> typedOption(Pending current, Phrase phrase, BotBook book) {
        String folded = phrase.folded().strip();
        for (int i = 0; i < current.offered.size(); i++) {
            String label = labelOf(current.offered.get(i), book);
            if (Vocabulary.fold(label).equals(folded)) {
                return Optional.of(apply(current, current.offered.get(i), book));
            }
        }
        return Optional.empty();
    }

    // ---- botones ---------------------------------------------------------

    public synchronized List<Reply> onButton(long chat, long message, String data) {
        String[] parts = data == null ? new String[0] : data.split(":", 3);
        Pending current = pending.get(chat);

        if (parts.length < 2 || current == null || !TOKEN.matcher(parts[0]).matches()
                || !current.token.equals(parts[0])) {
            return edit(chat, message, Texts.GONE);
        }
        if (expired(current)) {
            pending.remove(chat);
            return edit(chat, message, Texts.EXPIRED);
        }

        LocalDate today = today();
        BotBook book = ledger.book();
        String arg = parts.length > 2 ? parts[2] : "";

        return switch (parts[1]) {
            case "y" -> current.recorded || !current.proposal.isComplete()
                    ? edit(chat, message, Texts.GONE)
                    : confirm(chat, message, current, book, today);
            case "n" -> {
                pending.remove(chat);
                yield edit(chat, message, current.recorded ? "Listo." : Texts.DISCARDED);
            }
            case "e" -> switchToCash(chat, message, current, book, today);
            case "o" -> pick(chat, message, current, arg, book, today);
            case "r" -> learn(chat, message, current, arg, book);
            default -> edit(chat, message, Texts.GONE);
        };
    }

    private List<Reply> confirm(
            long chat, long message, Pending current, BotBook book, LocalDate today) {

        String summary = Texts.summary(current.proposal, book, today);
        Outcome<Transaction> outcome;
        try {
            outcome = ledger.confirm(new ConfirmProposalCommand(
                    current.proposal, current.movement, current.newPerson, current.newAccount));
        } catch (BookBusyException busy) {
            return List.of(new Reply.Edit(chat, message,
                    summary + "\n\n" + Texts.BUSY, confirmKeyboard(current, book)));
        } catch (LedgerException refused) {
            return List.of(new Reply.Edit(chat, message,
                    summary + "\n\n" + Texts.REFUSED, confirmKeyboard(current, book)));
        }

        String done = summary + "\n\n"
                + (outcome.wasApplied() ? Texts.RECORDED : Texts.ALREADY_RECORDED);
        current.recorded = true;
        current.lessons.removeIf(lesson -> !stillMeant(lesson, current.proposal));
        if (current.lessons.isEmpty()) {
            pending.remove(chat);
            return edit(chat, message, done);
        }
        return List.of(new Reply.Edit(chat, message,
                done + "\n\n" + Texts.LEARN, lessonKeyboard(current, book)));
    }

    private List<Reply> switchToCash(
            long chat, long message, Pending current, BotBook book, LocalDate today) {

        if (current.recorded || !offersCash(current.proposal, book)) {
            return edit(chat, message, Texts.GONE);
        }
        current.proposal = current.proposal.withAccount(book.cashAccount());
        Rendered rendered = render(current, book, today);
        return List.of(new Reply.Edit(chat, message, rendered.text, rendered.keyboard));
    }

    private List<Reply> pick(
            long chat, long message, Pending current, String arg, BotBook book, LocalDate today) {

        Integer index = index(arg, current.offered.size());
        if (current.recorded || current.asking == null || index == null) {
            return edit(chat, message, Texts.GONE);
        }
        Object chosen = current.offered.get(index);
        if (NEW_PERSON.equals(chosen)) {
            current.typingName = true;
            return List.of(new Reply.Edit(chat, message,
                    Texts.summary(current.proposal, book, today) + "\n\n" + Texts.TYPE_A_NAME,
                    List.of(List.of(cancel(current)))));
        }
        current.proposal = apply(current, chosen, book);
        Rendered rendered = render(current, book, today);
        return List.of(new Reply.Edit(chat, message, rendered.text, rendered.keyboard));
    }

    /** Llena la pregunta en curso con lo elegido, y anota lo que se puede recordar. */
    private Proposal apply(Pending current, Object chosen, BotBook book) {
        Proposal p = current.proposal;
        return switch (current.asking) {
            case KIND -> {
                Proposal next = p.withKind((MovementKind) chosen);
                boolean cardNotAllowed = next.account() != null
                        && book.cards().contains(next.account())
                        && next.kind() != MovementKind.EXPENSE;
                yield cardNotAllowed ? next.withoutAccount() : next;
            }
            case ACCOUNT -> {
                AccountId account = (AccountId) chosen;
                if (current.accountWord != null) {
                    current.lessons.add(new TaughtAlias(current.accountWord, account));
                }
                yield p.withAccount(account);
            }
            case DESTINATION -> p.withDestination((AccountId) chosen);
            case CATEGORY -> {
                AccountId category = (AccountId) chosen;
                if (current.categoryWord != null) {
                    current.lessons.add(new TaughtWord(current.categoryWord, p.kind(), category));
                }
                yield p.withCategory(category);
            }
            case PERSON -> p.withPerson(new PersonRef.Known((PersonId) chosen));
            case DATE -> p.withDate(today().minusDays((Integer) chosen));
            case AMOUNT -> p;
        };
    }

    private List<Reply> learn(long chat, long message, Pending current, String arg, BotBook book) {
        if (!current.recorded) {
            return edit(chat, message, Texts.GONE);
        }
        Integer index = index(arg, current.lessons.size());
        if (index == null) {
            pending.remove(chat);
            return edit(chat, message, "Listo.");
        }

        Object lesson = current.lessons.remove((int) index);
        String learnt;
        try {
            learnt = switch (lesson) {
                case TaughtWord word -> {
                    ledger.teach(word);
                    yield "Listo: la próxima vez «" + word.word() + "» es "
                            + book.nameOf(word.category()) + ".";
                }
                case TaughtAlias alias -> {
                    ledger.teach(alias);
                    yield "Listo: la próxima vez «" + alias.alias() + "» es "
                            + book.nameOf(alias.account()) + ".";
                }
                default -> throw new IllegalStateException("una lección desconocida");
            };
        } catch (LedgerException refused) {
            learnt = "No pude recordarlo: esa cuenta ya no se puede usar.";
        }

        if (current.lessons.isEmpty()) {
            pending.remove(chat);
            return edit(chat, message, learnt);
        }
        return List.of(new Reply.Edit(chat, message,
                learnt + "\n\n" + Texts.LEARN, lessonKeyboard(current, book)));
    }

    // ---- lo que se muestra -----------------------------------------------

    private record Rendered(String text, List<List<Button>> keyboard) {
    }

    /** El resumen, y la siguiente pregunta o el «¿Lo registro?». */
    private Rendered render(Pending current, BotBook book, LocalDate today) {
        Proposal p = current.proposal;
        String summary = Texts.summary(p, book, today);

        if (p.isComplete()) {
            current.asking = null;
            current.offered = List.of();
            return new Rendered(summary + "\n\n" + Texts.CONFIRM, confirmKeyboard(current, book));
        }

        Gap next = ASKING_ORDER.stream().filter(p.gaps()::contains).findFirst().orElseThrow();
        current.asking = next;
        current.offered = options(next, p, book);

        List<Button> buttons = new ArrayList<>();
        for (int i = 0; i < current.offered.size(); i++) {
            buttons.add(new Button(labelOf(current.offered.get(i), book),
                    current.token + ":o:" + i));
        }
        List<List<Button>> keyboard = new ArrayList<>(rows(buttons, 2));
        keyboard.add(List.of(cancel(current)));
        return new Rendered(summary + "\n\n" + Texts.question(next, p.kind()), keyboard);
    }

    private List<Object> options(Gap gap, Proposal p, BotBook book) {
        List<Object> options = new ArrayList<>();
        switch (gap) {
            case KIND -> options.addAll(List.of(MovementKind.values()));
            case ACCOUNT -> {
                options.addAll(book.moneyAccounts());
                if (p.kind() == MovementKind.EXPENSE) {
                    options.addAll(book.cards());
                }
                options.remove(p.destination());
            }
            case DESTINATION -> {
                options.addAll(p.kind() == MovementKind.PAY_CARD ? book.cards() : book.moneyAccounts());
                options.remove(p.account());
            }
            case CATEGORY -> options.addAll(book.categoriesFor(p.kind()));
            case PERSON -> {
                options.addAll(book.people());
                options.add(NEW_PERSON);
            }
            case DATE -> options.addAll(List.of(0, 1, 2));
            case AMOUNT -> {
            }
        }
        return options.size() > MAX_OPTIONS ? List.copyOf(options.subList(0, MAX_OPTIONS)) : options;
    }

    private String labelOf(Object option, BotBook book) {
        return switch (option) {
            case MovementKind kind -> Texts.kind(kind);
            case AccountId account -> Objects.requireNonNullElse(book.nameOf(account), "?");
            case PersonId person -> Objects.requireNonNullElse(book.nameOf(person), "?");
            case Integer daysAgo -> daysAgo == 0 ? "Hoy" : daysAgo == 1 ? "Ayer" : "Antier";
            default -> "Otra persona";
        };
    }

    private List<List<Button>> confirmKeyboard(Pending current, BotBook book) {
        List<List<Button>> keyboard = new ArrayList<>();
        keyboard.add(List.of(
                new Button("Sí", current.token + ":y"),
                new Button("No", current.token + ":n")));
        if (offersCash(current.proposal, book)) {
            keyboard.add(List.of(new Button(
                    Objects.requireNonNullElse(book.nameOf(book.cashAccount()), "Efectivo"),
                    current.token + ":e")));
        }
        return keyboard;
    }

    private List<List<Button>> lessonKeyboard(Pending current, BotBook book) {
        List<List<Button>> keyboard = new ArrayList<>();
        for (int i = 0; i < current.lessons.size(); i++) {
            String label = switch (current.lessons.get(i)) {
                case TaughtWord word -> "Recordar «" + word.word() + "» → "
                        + book.nameOf(word.category());
                case TaughtAlias alias -> "Recordar «" + alias.alias() + "» → "
                        + book.nameOf(alias.account());
                default -> "?";
            };
            keyboard.add(List.of(new Button(label, current.token + ":r:" + i)));
        }
        keyboard.add(List.of(new Button("No, gracias", current.token + ":r:x")));
        return keyboard;
    }

    /**
     * «Cuenta no nombrada → la de omisión, con un botón para cambiar a
     * efectivo». Solo si la cuenta es la de omisión y el efectivo no es ya la
     * otra punta del movimiento.
     */
    private static boolean offersCash(Proposal p, BotBook book) {
        AccountId cash = book.cashAccount();
        return p.isComplete()
                && cash != null
                && p.account() != null
                && p.account().equals(book.defaultAccount())
                && !cash.equals(p.account())
                && !cash.equals(p.destination());
    }

    /** Una lección sigue en pie si el movimiento confirmado todavía usa lo que se eligió. */
    private static boolean stillMeant(Object lesson, Proposal confirmed) {
        return switch (lesson) {
            case TaughtWord word -> word.category().equals(confirmed.category())
                    && word.kind() == confirmed.kind();
            case TaughtAlias alias -> alias.account().equals(confirmed.account());
            default -> false;
        };
    }

    private static Button cancel(Pending current) {
        return new Button("Cancelar", current.token + ":n");
    }

    private static List<List<Button>> rows(List<Button> buttons, int perRow) {
        List<List<Button>> rows = new ArrayList<>();
        for (int i = 0; i < buttons.size(); i += perRow) {
            rows.add(List.copyOf(buttons.subList(i, Math.min(i + perRow, buttons.size()))));
        }
        return rows;
    }

    // ---- estado ----------------------------------------------------------

    private static final class Pending {

        final String token;
        final TransactionId movement = TransactionId.generate();
        final PersonId newPerson = PersonId.generate();
        final AccountId newAccount = AccountId.generate();
        final Instant since;
        final String categoryWord;
        final String accountWord;
        final List<Object> lessons = new ArrayList<>();

        Proposal proposal;
        Gap asking;
        List<Object> offered = List.of();
        boolean typingName;
        boolean recorded;

        Pending(String token, Reading.Understood reading, Instant since) {
            this.token = token;
            this.proposal = reading.proposal();
            this.categoryWord = reading.categoryWord();
            this.accountWord = reading.accountWord();
            this.since = since;
        }
    }

    private Pending live(long chat) {
        Pending current = pending.get(chat);
        if (current != null && expired(current)) {
            pending.remove(chat);
            return null;
        }
        return current;
    }

    private boolean expired(Pending current) {
        return clock.instant().isAfter(current.since.plus(TIME_TO_LIVE));
    }

    private void remember(long chat, Pending fresh) {
        pending.remove(chat);
        pending.values().removeIf(this::expired);
        Iterator<Long> oldest = pending.keySet().iterator();
        while (pending.size() >= MAX_CHATS && oldest.hasNext()) {
            oldest.next();
            oldest.remove();
        }
        pending.put(chat, fresh);
    }

    private String token() {
        String alphabet = "abcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder token = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            token.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return token.toString();
    }

    private static Integer index(String arg, int size) {
        if (arg == null || !arg.matches("\\d{1,3}")) {
            return null;
        }
        int index = Integer.parseInt(arg);
        return index < size ? index : null;
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), zone);
    }

    private static List<Reply> send(long chat, String text) {
        return List.of(new Reply.Send(chat, text, List.of()));
    }

    private static List<Reply> edit(long chat, long message, String text) {
        return List.of(new Reply.Edit(chat, message, text, List.of()));
    }
}
