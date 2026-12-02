package com.personalfinance.infrastructure.telegram;

import static com.personalfinance.infrastructure.telegram.BotPropertiesTest.TOKEN;
import static org.assertj.core.api.Assertions.assertThat;

import com.personalfinance.application.Outcome;
import com.personalfinance.application.bot.BotBook;
import com.personalfinance.application.bot.Conversation;
import com.personalfinance.application.bot.MovementKind;
import com.personalfinance.application.bot.TaughtAlias;
import com.personalfinance.application.bot.TaughtWord;
import com.personalfinance.application.bot.Vocabulary;
import com.personalfinance.application.command.ConfirmProposalCommand;
import com.personalfinance.application.port.BotLedger;
import com.personalfinance.domain.ledger.Account;
import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.AccountType;
import com.personalfinance.domain.ledger.Operations;
import com.personalfinance.domain.ledger.Transaction;
import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * W17. Quién puede hablarle al bot: la whitelist, antes que cualquier otra cosa.
 *
 * <p>Un chat que no está en la lista no recibe nada, ni siquiera la respuesta
 * que quita el reloj de un botón: contestarle le confirmaría que el bot existe
 * y que el mensaje llegó. Solo chats privados, y del mismo que escribe.
 */
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("El manejador de mensajes")
class UpdateHandlerTest {

    private static final long OWNER = 5550001L;
    private static final long STRANGER = 6660001L;
    private static final AccountId BANK = AccountId.generate();
    private static final AccountId FOOD = AccountId.generate();

    private FakeTelegram telegram;
    private RecordingLedger ledger;
    private UpdateHandler handler;

    @BeforeEach
    void start() throws Exception {
        telegram = new FakeTelegram();
        ledger = new RecordingLedger();
        BotProperties properties = new BotProperties(TOKEN, Set.of(OWNER), "Banco", "Efectivo");
        handler = new UpdateHandler(properties,
                new Conversation(ledger, Clock.systemUTC(), ZoneId.of("America/Bogota")),
                new TelegramClient(telegram.uri(), TOKEN));
    }

    @AfterEach
    void stop() {
        telegram.close();
    }

    private static TelegramUpdate text(long chat, String type, long from, String text) {
        return new TelegramUpdate.Message(1, chat, type, from, text);
    }

    @Test
    @DisplayName("W17 · el dueño escribe y el bot propone")
    void theOwnerWrites() {
        handler.handle(text(OWNER, "private", OWNER, "gasté 18000 en el almuerzo"));

        assertThat(telegram.calls("sendMessage")).singleElement()
                .satisfies(sent -> assertThat(sent.body()).contains("$18.000"));
    }

    @Test
    @DisplayName("W17 · un desconocido no recibe nada, y su texto no se lee")
    void aStrangerGetsNothing(CapturedOutput output) {
        handler.handle(text(STRANGER, "private", STRANGER, "gasté 18000 en el almuerzo"));

        assertThat(telegram.requests).isEmpty();
        assertThat(ledger.booksRead).isZero();
        assertThat(output).contains(Long.toString(STRANGER));
        assertThat(output).doesNotContain("almuerzo");
    }

    @Test
    @DisplayName("W17 · ni en un grupo, aunque el id sea el del dueño")
    void notInAGroup() {
        handler.handle(text(OWNER, "group", OWNER, "gasté 18000"));
        handler.handle(text(OWNER, "private", STRANGER, "gasté 18000"));

        assertThat(telegram.requests).isEmpty();
    }

    @Test
    @DisplayName("W17 · el botón de un desconocido no se contesta ni se lee")
    void aStrangersButton() {
        handler.handle(new TelegramUpdate.Callback(
                2, "cb-1", STRANGER, "private", STRANGER, 7L, "abcd1234:y"));

        assertThat(telegram.requests).isEmpty();
    }

    @Test
    @DisplayName("W17 · el botón del dueño se contesta y cambia su mensaje")
    void theOwnersButton() {
        handler.handle(text(OWNER, "private", OWNER, "gasté 18000 en el almuerzo"));
        String yes = callbackData(telegram.calls("sendMessage").get(0).body(), "Sí");

        handler.handle(new TelegramUpdate.Callback(2, "cb-1", OWNER, "private", OWNER, 7L, yes));

        assertThat(telegram.calls("answerCallbackQuery")).hasSize(1);
        assertThat(telegram.calls("editMessageText")).singleElement()
                .satisfies(edit -> assertThat(edit.body()).contains("Registrado"));
        assertThat(ledger.confirmed).hasSize(1);
    }

    @Test
    @DisplayName("W17 · un mensaje sin texto recibe la ayuda")
    void aMessageWithoutText() {
        handler.handle(text(OWNER, "private", OWNER, null));

        assertThat(telegram.calls("sendMessage")).singleElement()
                .satisfies(sent -> assertThat(sent.body()).contains("Escríbeme"));
    }

    @Test
    @DisplayName("W17 · si algo revienta adentro, se dice sin detalles y no se loguea el texto")
    void aFailureInsideIsReportedWithoutDetails(CapturedOutput output) {
        ledger.explode = true;

        handler.handle(text(OWNER, "private", OWNER, "gasté 18000 en el almuerzo"));

        assertThat(telegram.calls("sendMessage")).singleElement()
                .satisfies(sent -> assertThat(sent.body()).contains("Algo falló"));
        assertThat(output).doesNotContain("almuerzo").doesNotContain("secreto del libro");
    }

    private static String callbackData(String body, String label) {
        Matcher matcher = Pattern.compile(
                "\"text\":\"" + label + "\",\"callback_data\":\"([^\"]+)\"").matcher(body);
        assertThat(matcher.find()).as(body).isTrue();
        return matcher.group(1);
    }

    private static final class RecordingLedger implements BotLedger {

        final List<ConfirmProposalCommand> confirmed = new ArrayList<>();
        int booksRead;
        boolean explode;

        @Override
        public BotBook book() {
            booksRead++;
            if (explode) {
                throw new IllegalStateException("secreto del libro");
            }
            Vocabulary vocabulary = Vocabulary.builder()
                    .account(BANK, "Banco", false)
                    .category(MovementKind.EXPENSE, FOOD, "Alimentación")
                    .word(MovementKind.EXPENSE, "almuerzo", FOOD)
                    .defaultAccount(BANK)
                    .build();
            return new BotBook(vocabulary, BANK, null, List.of(BANK), List.of(),
                    List.of(FOOD), List.of(), List.of(),
                    Map.of(BANK, "Banco", FOOD, "Alimentación"), Map.of());
        }

        @Override
        public Outcome<Transaction> confirm(ConfirmProposalCommand command) {
            confirmed.add(command);
            return Outcome.applied(Operations.expense(
                    command.movement(), command.proposal().date(), "x",
                    Account.open(AccountType.ASSET, "a"),
                    Account.open(AccountType.EXPENSE, "b"),
                    command.proposal().amount()));
        }

        @Override
        public void teach(TaughtWord word) {
        }

        @Override
        public void teach(TaughtAlias alias) {
        }
    }
}
