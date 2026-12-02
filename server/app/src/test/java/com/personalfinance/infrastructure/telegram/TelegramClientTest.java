package com.personalfinance.infrastructure.telegram;

import static com.personalfinance.infrastructure.telegram.BotPropertiesTest.TOKEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.personalfinance.application.bot.Button;
import com.personalfinance.application.bot.Reply;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * W15–W16. El cliente de la API de Telegram, contra un Telegram de mentira.
 *
 * <p>El token va en la ruta de cada URL ({@code /bot<token>/getUpdates}),
 * porque así lo diseñó Telegram. HTTPS cifra la ruta en el camino; lo que queda
 * de nuestro lado es que ningún mensaje de error, ninguna excepción y ninguna
 * traza la repitan.
 */
@DisplayName("El cliente de Telegram")
class TelegramClientTest {

    private static final String SECRET = TOKEN.substring(TOKEN.indexOf(':') + 1);

    private FakeTelegram telegram;
    private TelegramClient client;

    @BeforeEach
    void start() throws Exception {
        telegram = new FakeTelegram();
        client = new TelegramClient(telegram.uri(), TOKEN);
    }

    @AfterEach
    void stop() {
        telegram.close();
    }

    @Nested
    @DisplayName("lo que manda")
    class WhatItSends {

        @Test
        @DisplayName("W15 · un mensaje en texto plano, con sus botones y sin parse_mode")
        void aPlainMessage() {
            client.send(new Reply.Send(5550001L, "Gasto de $18.000 <b>",
                    List.of(List.of(new Button("Sí", "abcd1234:y")))));

            FakeTelegram.Request sent = telegram.calls("sendMessage").get(0);
            assertThat(sent.method()).isEqualTo("POST");
            assertThat(sent.path()).isEqualTo("/bot" + TOKEN + "/sendMessage");
            assertThat(sent.body())
                    .contains("\"chat_id\":5550001")
                    .contains("Gasto de $18.000 <b>")
                    .contains("\"inline_keyboard\"")
                    .contains("\"callback_data\":\"abcd1234:y\"")
                    .doesNotContain("parse_mode");
        }

        @Test
        @DisplayName("W15 · un mensaje cambiado, y la respuesta a un botón")
        void anEditAndAnAnswer() {
            client.edit(new Reply.Edit(5550001L, 77L, "Registrado", List.of()));
            client.answer("cb-1");

            assertThat(telegram.calls("editMessageText").get(0).body())
                    .contains("\"message_id\":77")
                    .contains("\"inline_keyboard\":[]");
            assertThat(telegram.calls("answerCallbackQuery").get(0).body())
                    .contains("\"callback_query_id\":\"cb-1\"");
        }

        @Test
        @DisplayName("W15 · pide solo mensajes y botones, desde el offset")
        void asksForMessagesAndButtonsFromTheOffset() {
            client.getUpdates(42L, Duration.ofSeconds(1));

            assertThat(telegram.calls("getUpdates").get(0).body())
                    .contains("\"offset\":42")
                    .contains("\"timeout\":1")
                    .contains("\"allowed_updates\":[\"message\",\"callback_query\"]");
        }
    }

    @Nested
    @DisplayName("lo que lee")
    class WhatItReads {

        @Test
        @DisplayName("W15 · un mensaje de texto y un toque de botón")
        void aMessageAndAButton() {
            telegram.answers.add(FakeTelegram.Answer.ok("""
                    [{"update_id":10,"message":{"message_id":5,"text":"gasté 18000",
                      "chat":{"id":5550001,"type":"private"},"from":{"id":5550001,"is_bot":false}}},
                     {"update_id":11,"callback_query":{"id":"cb-9","data":"abcd1234:y",
                      "from":{"id":5550001},
                      "message":{"message_id":7,"chat":{"id":5550001,"type":"private"}}}},
                     {"update_id":12,"edited_message":{"message_id":5}}]"""));

            List<TelegramUpdate> updates = client.getUpdates(0L, Duration.ofSeconds(1));

            assertThat(updates).containsExactly(
                    new TelegramUpdate.Message(10, 5550001L, "private", 5550001L, "gasté 18000"),
                    new TelegramUpdate.Callback(11, "cb-9", 5550001L, "private", 5550001L, 7L,
                            "abcd1234:y"),
                    new TelegramUpdate.Other(12));
        }

        @Test
        @DisplayName("W15 · un mensaje sin texto (una foto) llega sin texto")
        void aMessageWithoutText() {
            telegram.answers.add(FakeTelegram.Answer.ok("""
                    [{"update_id":10,"message":{"message_id":5,
                      "chat":{"id":5550001,"type":"private"},"from":{"id":5550001}}}]"""));

            assertThat(client.getUpdates(0L, Duration.ofSeconds(1)))
                    .containsExactly(new TelegramUpdate.Message(10, 5550001L, "private", 5550001L, null));
        }
    }

    @Nested
    @DisplayName("el token")
    class TheToken {

        @Test
        @DisplayName("W16 · no aparece cuando Telegram contesta un error")
        void notInAnErrorAnswer() {
            telegram.answers.add(new FakeTelegram.Answer(500, "boom " + TOKEN, null));

            assertTokenNotIn(catchThrowable(() -> client.getUpdates(0L, Duration.ofSeconds(1))));
        }

        @Test
        @DisplayName("W16 · ni cuando Telegram dice ok:false")
        void notInANotOk() {
            telegram.answers.add(new FakeTelegram.Answer(
                    401, "{\"ok\":false,\"description\":\"Unauthorized\"}", null));

            Throwable thrown = catchThrowable(() -> client.answer("cb-1"));
            assertTokenNotIn(thrown);
            assertThat(thrown).hasMessageContaining("401");
        }

        @Test
        @DisplayName("W16 · ni cuando la respuesta no es JSON")
        void notInGarbage() {
            telegram.answers.add(new FakeTelegram.Answer(200, "<html>" + TOKEN, null));

            assertTokenNotIn(catchThrowable(() -> client.getUpdates(0L, Duration.ofSeconds(1))));
        }

        @Test
        @DisplayName("W16 · ni cuando no hay nadie al otro lado")
        void notWhenNobodyAnswers() {
            URI closed = telegram.uri();
            telegram.close();

            Throwable thrown = catchThrowable(() -> new TelegramClient(closed, TOKEN)
                    .getUpdates(0L, Duration.ofSeconds(1)));

            assertThat(thrown).isInstanceOf(TelegramException.class);
            assertTokenNotIn(thrown);
        }

        @Test
        @DisplayName("W16 · y una redirección no se sigue: el token iría a otra parte")
        void redirectsAreNotFollowed() {
            telegram.answers.add(new FakeTelegram.Answer(302, "", telegram.uri() + "/elsewhere"));

            Throwable thrown = catchThrowable(() -> client.answer("cb-1"));

            assertThat(thrown).isInstanceOf(TelegramException.class);
            assertTokenNotIn(thrown);
            assertThat(telegram.requests).hasSize(1);
        }

        @Test
        @DisplayName("W16 · ni el cliente lo imprime")
        void theClientDoesNotPrintIt() {
            assertThat(client.toString()).doesNotContain(SECRET);
        }

        @Test
        @DisplayName("W16 · una respuesta enorme se corta antes de leerla entera")
        void aHugeAnswerIsCut() {
            telegram.answers.add(FakeTelegram.Answer.ok(
                    "[\"" + "a".repeat(TelegramClient.MAX_RESPONSE_BYTES) + "\"]"));

            Throwable thrown = catchThrowable(() -> client.getUpdates(0L, Duration.ofSeconds(1)));

            assertThat(thrown).isInstanceOf(TelegramException.class);
        }

        private void assertTokenNotIn(Throwable thrown) {
            assertThat(thrown).isInstanceOf(TelegramException.class);
            StringWriter trace = new StringWriter();
            thrown.printStackTrace(new PrintWriter(trace));
            assertThat(trace.toString()).doesNotContain(SECRET);
            assertThat(thrown.getCause()).isNull();
        }
    }
}
