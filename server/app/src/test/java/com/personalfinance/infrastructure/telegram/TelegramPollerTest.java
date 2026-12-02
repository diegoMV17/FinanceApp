package com.personalfinance.infrastructure.telegram;

import static com.personalfinance.infrastructure.telegram.BotPropertiesTest.TOKEN;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * W18. El sondeo: un solo hilo que le pregunta a Telegram, avanza el offset y
 * no se cae porque la red se caiga.
 */
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("El sondeo de Telegram")
class TelegramPollerTest {

    private static final BotProperties ON =
            new BotProperties(TOKEN, Set.of(5550001L), "Banco", "Efectivo");

    private FakeTelegram telegram;
    private TelegramPoller poller;
    private final List<TelegramUpdate> handled = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws Exception {
        telegram = new FakeTelegram();
    }

    @AfterEach
    void stop() {
        if (poller != null) {
            poller.stop();
        }
        telegram.close();
    }

    private TelegramPoller pollerOn(BotProperties properties) {
        return new TelegramPoller(properties,
                () -> new TelegramClient(telegram.uri(), TOKEN),
                client -> handled::add,
                Duration.ofSeconds(1), Duration.ofMillis(20));
    }

    @Test
    @DisplayName("W18 · avanza el offset después de cada tanda")
    void advancesTheOffset() {
        telegram.answers.add(FakeTelegram.Answer.ok("""
                [{"update_id":40,"message":{"message_id":1,"text":"a",
                  "chat":{"id":5550001,"type":"private"},"from":{"id":5550001}}},
                 {"update_id":41,"message":{"message_id":2,"text":"b",
                  "chat":{"id":5550001,"type":"private"},"from":{"id":5550001}}}]"""));
        poller = pollerOn(ON);

        poller.start();

        waitUntil(() -> telegram.calls("getUpdates").size() >= 2);
        assertThat(handled).hasSize(2);
        assertThat(telegram.calls("getUpdates").get(1).body()).contains("\"offset\":42");
    }

    @Test
    @DisplayName("W18 · un fallo de Telegram no tumba el hilo, y no deja el token en el log")
    void survivesFailures(CapturedOutput output) {
        telegram.answers.add(new FakeTelegram.Answer(502, "Bad Gateway", null));
        telegram.answers.add(new FakeTelegram.Answer(200, "no es json", null));
        poller = pollerOn(ON);

        poller.start();

        waitUntil(() -> telegram.calls("getUpdates").size() >= 3);
        assertThat(poller.isRunning()).isTrue();
        assertThat(output).doesNotContain(TOKEN.substring(TOKEN.indexOf(':') + 1));
    }

    @Test
    @DisplayName("W18 · un mensaje que revienta al manejarse no se vuelve a pedir")
    void aPoisonMessageIsNotFetchedAgain() {
        telegram.answers.add(FakeTelegram.Answer.ok("""
                [{"update_id":7,"message":{"message_id":1,"text":"a",
                  "chat":{"id":5550001,"type":"private"},"from":{"id":5550001}}}]"""));
        poller = new TelegramPoller(ON,
                () -> new TelegramClient(telegram.uri(), TOKEN),
                client -> update -> {
                    throw new IllegalStateException("boom");
                },
                Duration.ofSeconds(1), Duration.ofMillis(20));

        poller.start();

        waitUntil(() -> telegram.calls("getUpdates").size() >= 2);
        assertThat(telegram.calls("getUpdates").get(1).body()).contains("\"offset\":8");
    }

    @Test
    @DisplayName("W18 · se detiene cuando se le pide")
    void stops() {
        poller = pollerOn(ON);
        poller.start();
        waitUntil(() -> !telegram.calls("getUpdates").isEmpty());

        poller.stop();

        assertThat(poller.isRunning()).isFalse();
        int calls = telegram.calls("getUpdates").size();
        sleep(300);
        assertThat(telegram.calls("getUpdates").size()).isLessThanOrEqualTo(calls + 1);
    }

    @Test
    @DisplayName("W18 · sin token no arranca ningún hilo ni le habla a nadie")
    void withoutATokenNothingStarts() {
        poller = pollerOn(new BotProperties(null, null, null, null));

        poller.start();
        sleep(200);

        assertThat(poller.isRunning()).isFalse();
        assertThat(telegram.requests).isEmpty();
        assertThat(Thread.getAllStackTraces().keySet())
                .noneMatch(thread -> thread.getName().equals(TelegramPoller.THREAD_NAME));
    }

    private static void waitUntil(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("no pasó a tiempo");
            }
            sleep(20);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
