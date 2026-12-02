package com.personalfinance.infrastructure.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import com.personalfinance.infrastructure.PostgresIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * W19. El bot en la aplicación de verdad, con la configuración de los tests,
 * que no trae token: el sondeo existe y no arranca. Es lo que pasa en el
 * servidor que ya está en uso el día que se actualiza sin crear el bot.
 */
@DisplayName("El bot dentro de la aplicación")
class BotWiringTest extends PostgresIntegrationTest {

    @Autowired
    private TelegramPoller poller;

    @Autowired
    private BotProperties properties;

    @Test
    @DisplayName("W19 · sin TELEGRAM_BOT_TOKEN no hay bot: ni hilo, ni peticiones")
    void withoutATokenThereIsNoBot() {
        assertThat(properties.enabled()).isFalse();
        assertThat(poller.isRunning()).isFalse();
        assertThat(Thread.getAllStackTraces().keySet())
                .noneMatch(thread -> thread.getName().equals(TelegramPoller.THREAD_NAME));
    }
}
