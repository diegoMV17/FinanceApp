package com.personalfinance.infrastructure.telegram;

import com.personalfinance.application.bot.Conversation;
import com.personalfinance.application.usecase.ConfirmProposal;
import com.personalfinance.application.usecase.ReadBotBook;
import com.personalfinance.application.usecase.TeachAlias;
import com.personalfinance.application.usecase.TeachWord;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * El bot, armado. Sin token, el sondeo existe pero no arranca, y nada más se
 * crea: ni cliente, ni conversación.
 *
 * <p>La dirección de Telegram es fija y no una propiedad: una variable que la
 * cambiara mandaría el token a otra parte.
 */
@Configuration
class TelegramConfiguration {

    static final URI TELEGRAM = URI.create("https://api.telegram.org");

    /** Lo que Telegram retiene una petición abierta esperando mensajes. */
    private static final Duration LONG_POLL = Duration.ofSeconds(50);

    private static final Duration FIRST_BACKOFF = Duration.ofSeconds(1);

    @Bean
    TelegramPoller telegramPoller(
            BotProperties properties,
            ReadBotBook readBotBook,
            ConfirmProposal confirmProposal,
            TeachWord teachWord,
            TeachAlias teachAlias,
            Clock clock,
            ZoneId timezone) {

        return new TelegramPoller(
                properties,
                () -> new TelegramClient(TELEGRAM, properties.token()),
                client -> new UpdateHandler(
                        properties,
                        new Conversation(
                                new BotLedgerAdapter(
                                        properties, readBotBook, confirmProposal, teachWord, teachAlias),
                                clock,
                                timezone),
                        client)::handle,
                LONG_POLL,
                FIRST_BACKOFF);
    }
}
