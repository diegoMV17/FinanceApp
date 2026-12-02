package com.personalfinance.application.bot;

import static com.personalfinance.application.bot.BotFixture.DAVIVIENDA;
import static com.personalfinance.application.bot.BotFixture.EFECTIVO;
import static com.personalfinance.application.bot.BotFixture.PEDRO;
import static com.personalfinance.application.bot.BotFixture.TARJETA_LULO;
import static com.personalfinance.application.bot.BotFixture.TODAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.personalfinance.application.BookBusyException;
import com.personalfinance.application.Outcome;
import com.personalfinance.application.command.ConfirmProposalCommand;
import com.personalfinance.application.port.BotLedger;
import com.personalfinance.domain.ledger.Account;
import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.AccountType;
import com.personalfinance.domain.ledger.Operations;
import com.personalfinance.domain.ledger.SameAccountTransferException;
import com.personalfinance.domain.ledger.Transaction;
import com.personalfinance.domain.shared.Money;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * W4–W14. La conversación del bot, sin Telegram: lo que contesta a cada mensaje
 * y a cada botón.
 *
 * <p>El bot propone y nunca registra solo (HU29): nada llega al libro sin un
 * «Sí» del dueño sobre una propuesta sin preguntas pendientes.
 */
@DisplayName("La conversación del bot")
class ConversationTest {

    private static final long CHAT = 5550001L;
    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    private MutableClock clock;
    private FakeLedger ledger;
    private Conversation conversation;

    @BeforeEach
    void start() {
        clock = new MutableClock(TODAY.atTime(12, 0).atZone(BOGOTA).toInstant());
        ledger = new FakeLedger();
        conversation = new Conversation(ledger, clock, BOGOTA);
    }

    // ---- ayudas ---------------------------------------------------------

    private Reply say(String text) {
        List<Reply> replies = conversation.onText(CHAT, text);
        assertThat(replies).hasSize(1);
        return replies.get(0);
    }

    private Reply tap(Reply on, String label) {
        Button button = buttonOf(on, label);
        List<Reply> replies = conversation.onButton(CHAT, 77L, button.data());
        assertThat(replies).hasSize(1);
        return replies.get(0);
    }

    private static Button buttonOf(Reply reply, String label) {
        return reply.keyboard().stream()
                .flatMap(List::stream)
                .filter(button -> button.label().equals(label))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "no hay botón «" + label + "» en " + labels(reply)));
    }

    private static List<String> labels(Reply reply) {
        return reply.keyboard().stream().flatMap(List::stream).map(Button::label).toList();
    }

    private ConfirmProposalCommand onlyConfirmation() {
        assertThat(ledger.confirmed).hasSize(1);
        return ledger.confirmed.get(0);
    }

    // ---- frases ---------------------------------------------------------

    @Nested
    @DisplayName("una frase")
    class APhrase {

        @Test
        @DisplayName("W4 · se propone, en texto plano, con «Sí» y «No»")
        void isProposed() {
            Reply proposal = say("gasté 18000 en el almuerzo");

            assertThat(proposal).isInstanceOf(Reply.Send.class);
            assertThat(proposal.text())
                    .contains("Gasto", "$18.000", "Alimentación", "Davivienda", "hoy");
            assertThat(labels(proposal)).contains("Sí", "No");
            assertThat(ledger.confirmed).isEmpty();
        }

        @Test
        @DisplayName("W4 · lo que no entiende se dice, se cuenta y no se guarda")
        void notUnderstood() {
            Reply help = say("hola, ¿cómo vas?");

            assertThat(help.text()).contains("No entendí");
            assertThat(help.keyboard()).isEmpty();
            assertThat(conversation.notUnderstood()).isEqualTo(1);
        }

        @Test
        @DisplayName("W4 · una frase demasiado larga no se lee")
        void tooLong() {
            Reply refused = say("gaste 18000 en " + "a".repeat(Phrase.MAX_LENGTH));

            assertThat(refused.text()).contains("muy larga");
            assertThat(refused.keyboard()).isEmpty();
        }

        @Test
        @DisplayName("W4 · /start explica cómo hablarle")
        void start() {
            assertThat(say("/start").text()).contains("Sí");
        }
    }

    // ---- el «Sí» ---------------------------------------------------------

    @Nested
    @DisplayName("el «Sí»")
    class TheYes {

        @Test
        @DisplayName("W5 · «Sí» registra lo propuesto, una vez")
        void yesRecords() {
            Reply proposal = say("gasté 18000 en el almuerzo");

            Reply done = tap(proposal, "Sí");

            ConfirmProposalCommand yes = onlyConfirmation();
            assertThat(yes.proposal().amount()).isEqualTo(Money.ofUnits(18_000));
            assertThat(yes.proposal().account()).isEqualTo(DAVIVIENDA);
            assertThat(done).isInstanceOf(Reply.Edit.class);
            assertThat(done.text()).contains("Registrado");
        }

        @Test
        @DisplayName("W5 · el mismo botón otra vez no vuelve a registrar")
        void theSameButtonTwiceDoesNotRecordTwice() {
            Reply proposal = say("gasté 18000 en el almuerzo");
            Button yes = buttonOf(proposal, "Sí");

            conversation.onButton(CHAT, 77L, yes.data());
            List<Reply> again = conversation.onButton(CHAT, 77L, yes.data());

            assertThat(ledger.confirmed).hasSize(1);
            assertThat(again.get(0).text()).contains("ya no está");
        }

        @Test
        @DisplayName("W5 · «No» no registra nada")
        void noRecordsNothing() {
            Reply done = tap(say("gasté 18000 en el almuerzo"), "No");

            assertThat(ledger.confirmed).isEmpty();
            assertThat(done.text()).contains("No registré nada");
        }

        @Test
        @DisplayName("W5 · una frase nueva reemplaza la propuesta anterior")
        void aNewPhraseReplacesTheOldProposal() {
            Reply first = say("gasté 18000 en el almuerzo");
            say("gasté 5000 en el bus");

            Reply stale = conversation.onButton(CHAT, 77L, buttonOf(first, "Sí").data()).get(0);

            assertThat(stale.text()).contains("ya no está");
            assertThat(ledger.confirmed).isEmpty();
        }

        @Test
        @DisplayName("W6 · «Efectivo» cambia la cuenta de omisión antes del «Sí»")
        void cashSwitchesTheDefaultAccount() {
            Reply proposal = say("gasté 18000 en el almuerzo");

            Reply switched = tap(proposal, "Efectivo");
            assertThat(switched.text()).contains("Efectivo");
            assertThat(labels(switched)).doesNotContain("Efectivo");

            tap(switched, "Sí");
            assertThat(onlyConfirmation().proposal().account()).isEqualTo(EFECTIVO);
        }

        @Test
        @DisplayName("W6 · sin la cuenta de omisión no hay botón «Efectivo»")
        void noCashButtonWhenAnAccountWasNamed() {
            assertThat(labels(say("gaste 20000 en almuerzo con la lulo")))
                    .doesNotContain("Efectivo");
        }

        @Test
        @DisplayName("W12 · si el libro dice que no, lo dice y la propuesta sigue ahí")
        void theBookSaysNo() {
            ledger.failure = () -> new SameAccountTransferException(Account.open(AccountType.ASSET, "Davivienda"));
            Reply proposal = say("gasté 18000 en el almuerzo");

            Reply refused = tap(proposal, "Sí");

            assertThat(refused.text()).contains("no lo aceptó");
            ledger.failure = null;
            tap(refused, "Sí");
            assertThat(ledger.confirmed).hasSize(2);
        }

        @Test
        @DisplayName("W12 · si el libro está ocupado, pide tocar «Sí» otra vez")
        void theBookIsBusy() {
            ledger.failure = () -> new BookBusyException(Duration.ofSeconds(5));

            Reply busy = tap(say("gasté 18000 en el almuerzo"), "Sí");

            assertThat(busy.text()).contains("ocupado");
            assertThat(labels(busy)).contains("Sí");
        }
    }

    // ---- las preguntas ---------------------------------------------------

    @Nested
    @DisplayName("las preguntas")
    class Questions {

        @Test
        @DisplayName("W7 · sin monto, lo pide y se escribe; hasta entonces no hay «Sí»")
        void theAmountIsTyped() {
            Reply asked = say("pague spotify con la lulo");
            assertThat(asked.text()).contains("¿Cuánto");
            assertThat(labels(asked)).doesNotContain("Sí");

            Reply complete = say("25 mil");

            assertThat(complete.text()).contains("$25.000", "Tarjeta Lulo", "Suscripciones");
            tap(complete, "Sí");
            assertThat(onlyConfirmation().proposal().account()).isEqualTo(TARJETA_LULO);
        }

        @Test
        @DisplayName("W7 · la categoría se elige, y después ofrece recordar la palabra")
        void theCategoryIsPickedAndTheWordOffered() {
            Reply asked = say("gaste 5000 en pan");
            assertThat(asked.text()).contains("¿En qué categoría");

            Reply complete = tap(asked, "Alimentación");
            Reply done = tap(complete, "Sí");

            assertThat(done.text()).contains("Registrado");
            Reply remembered = tap(done, "Recordar «pan» → Alimentación");
            assertThat(remembered.text()).contains("pan");
            assertThat(ledger.words).containsExactly(new TaughtWord(
                    "pan", MovementKind.EXPENSE, BotFixture.category("Alimentación")));
        }

        @Test
        @DisplayName("W7 · y también se puede escribir el nombre de la opción")
        void anOptionCanBeTyped() {
            say("gaste 5000 en pan");

            Reply complete = say("alimentacion");

            assertThat(complete.text()).contains("Alimentación");
            assertThat(labels(complete)).contains("Sí");
        }

        @Test
        @DisplayName("W7 · la cuenta desconocida se elige y se ofrece recordarla")
        void theUnknownAccountIsPickedAndOffered() {
            Reply asked = say("gaste 20000 en almuerzo con nequi");
            assertThat(asked.text()).contains("¿De qué cuenta");

            Reply done = tap(tap(asked, "Lulo"), "Sí");
            tap(done, "Recordar «nequi» → Lulo");

            assertThat(ledger.aliases)
                    .containsExactly(new TaughtAlias("nequi", BotFixture.LULO));
        }

        @Test
        @DisplayName("W7 · «No, gracias» no enseña nada")
        void noThanksTeachesNothing() {
            Reply done = tap(tap(say("gaste 5000 en pan"), "Alimentación"), "Sí");

            tap(done, "No, gracias");

            assertThat(ledger.words).isEmpty();
        }

        @Test
        @DisplayName("W8 · una persona dudosa se elige de la lista")
        void aDoubtfulPersonIsPicked() {
            Reply asked = say("le preste 10000 a pedro gomez");
            assertThat(asked.text()).contains("¿Con quién");

            tap(tap(asked, "Pedro"), "Sí");

            assertThat(onlyConfirmation().proposal().person())
                    .isEqualTo(new PersonRef.Known(PEDRO));
        }

        @Test
        @DisplayName("W8 · o se escribe una nueva, que se crea en el mismo «Sí»")
        void orANewOneIsTyped() {
            Reply asked = say("le preste 10000 a pedro gomez");

            Reply typeIt = tap(asked, "Otra persona");
            assertThat(typeIt.text()).contains("nombre");
            Reply complete = say("Pedro Gómez");

            assertThat(complete.text()).contains("Pedro Gómez", "nueva");
            tap(complete, "Sí");
            assertThat(onlyConfirmation().proposal().person())
                    .isEqualTo(new PersonRef.Newcomer("Pedro Gómez"));
        }

        @Test
        @DisplayName("W8 · el tipo dudoso se elige, y lo que cambia se vuelve a preguntar")
        void aDoubtfulKindIsPicked() {
            Reply asked = say("pagué 20000 a pedro por el almuerzo");
            assertThat(asked.text()).contains("¿Qué fue");

            Reply category = tap(asked, "Gasto");
            assertThat(category.text()).contains("¿En qué categoría");
            tap(tap(category, "Alimentación"), "Sí");

            assertThat(onlyConfirmation().proposal().kind()).isEqualTo(MovementKind.EXPENSE);
        }

        @Test
        @DisplayName("W9 · una fecha que no sabe leer se elige o se escribe")
        void anUnreadableDate() {
            Reply asked = say("gaste 20000 en almuerzo el lunes");
            assertThat(asked.text()).contains("¿Cuándo");

            Reply yesterday = tap(asked, "Ayer");
            assertThat(yesterday.text()).contains("ayer");

            say("gaste 20000 en almuerzo el 15");
            Reply typed = say("15/11");
            assertThat(typed.text()).contains("15/11/2026");
            tap(typed, "Sí");
            assertThat(onlyConfirmation().proposal().date()).isEqualTo(TODAY.withMonth(11).withDayOfMonth(15));
        }

        @Test
        @DisplayName("W9 · una respuesta que no se entiende vuelve a preguntar")
        void anUnclearAnswerAsksAgain() {
            say("pague spotify con la lulo");

            Reply again = say("muchísimo");

            assertThat(again.text()).contains("¿Cuánto");
        }

        @Test
        @DisplayName("W9 · el cajero propone una transferencia al efectivo")
        void theAtm() {
            Reply proposal = say("saqué 50000 del cajero");

            assertThat(proposal.text()).contains("Transferencia", "Davivienda", "Efectivo");
            assertThat(labels(proposal)).doesNotContain("Efectivo");
        }
    }

    // ---- botones viejos y raros -----------------------------------------

    @Nested
    @DisplayName("los botones")
    class Buttons {

        @Test
        @DisplayName("W10 · una propuesta vencida no se confirma")
        void anExpiredProposal() {
            Reply proposal = say("gasté 18000 en el almuerzo");
            clock.advance(Conversation.TIME_TO_LIVE.plusSeconds(1));

            Reply expired = tap(proposal, "Sí");

            assertThat(expired.text()).contains("venció");
            assertThat(ledger.confirmed).isEmpty();
        }

        @Test
        @DisplayName("W11 · un botón que no es de esta conversación no hace nada")
        void aForeignButtonDoesNothing() {
            say("gasté 18000 en el almuerzo");

            for (String data : List.of("", "x", "abc:y", "::::", "zzzzzz:y", "é:y", "a".repeat(200))) {
                List<Reply> replies = conversation.onButton(CHAT, 77L, data);
                assertThat(replies).singleElement()
                        .satisfies(reply -> assertThat(reply.text()).contains("ya no está"));
            }
            assertThat(ledger.confirmed).isEmpty();
        }

        @Test
        @DisplayName("W11 · y los botones de un chat no sirven en otro")
        void buttonsDoNotCrossChats() {
            Reply proposal = say("gasté 18000 en el almuerzo");

            conversation.onButton(CHAT + 1, 77L, buttonOf(proposal, "Sí").data());

            assertThat(ledger.confirmed).isEmpty();
        }

        @Test
        @DisplayName("W13 · los datos de un botón caben en los 64 bytes de Telegram")
        void buttonDataFits() {
            Reply asked = say("gaste 5000 en pan");

            asked.keyboard().stream().flatMap(List::stream)
                    .forEach(button -> assertThat(button.data().getBytes()).hasSizeLessThanOrEqualTo(64));
        }

        @Test
        @DisplayName("W14 · el texto de las respuestas no lleva formato que Telegram interprete")
        void plainText() {
            // Sin parse_mode: un nombre como «<b>Juan</b>» o «*Juan*» se ve tal cual.
            Reply asked = say("le preste 10000 a pedro gomez");
            Reply complete = say("<b>Juan</b>");

            assertThat(complete.text()).contains("<b>Juan</b>");
        }
    }

    // ---- dobles ----------------------------------------------------------

    private static final class FakeLedger implements BotLedger {

        final List<ConfirmProposalCommand> confirmed = new ArrayList<>();
        final List<TaughtWord> words = new ArrayList<>();
        final List<TaughtAlias> aliases = new ArrayList<>();
        Supplier<RuntimeException> failure;

        @Override
        public BotBook book() {
            return BotFixture.BOOK;
        }

        @Override
        public Outcome<Transaction> confirm(ConfirmProposalCommand command) {
            if (failure != null) {
                confirmed.add(command);
                throw failure.get();
            }
            confirmed.add(command);
            return Outcome.applied(Operations.expense(
                    command.movement(), TODAY, "x",
                    Account.open(AccountType.ASSET, "a"),
                    Account.open(AccountType.EXPENSE, "b"),
                    Money.ofUnits(1)));
        }

        @Override
        public void teach(TaughtWord word) {
            words.add(word);
        }

        @Override
        public void teach(TaughtAlias alias) {
            aliases.add(alias);
        }
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

}
