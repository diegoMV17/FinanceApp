package com.personalfinance.infrastructure.telegram;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * El bot en long polling: un solo hilo que le pregunta a Telegram si hay algo
 * nuevo, lo atiende y vuelve a preguntar. No abre ningún puerto de entrada.
 *
 * <p>Sin token no arranca: ni hilo, ni cliente, ni una sola petición.
 *
 * <p>El offset avanza <em>antes</em> de atender cada actualización: un mensaje
 * que revienta al atenderse no se vuelve a pedir en un bucle infinito. Lo peor
 * que pasa es que el dueño lo tenga que escribir otra vez. Si Telegram no
 * contesta, espera cada vez más (hasta un minuto) y sigue; el hilo no se cae
 * por la red. El offset vive en memoria: tras un reinicio, Telegram vuelve a
 * entregar lo que nadie confirmó, y la conversación lo trata como nuevo.
 */
final class TelegramPoller implements SmartLifecycle {

    static final String THREAD_NAME = "telegram-poller";

    private static final Logger LOG = LoggerFactory.getLogger(TelegramPoller.class);
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(1);

    private final BotProperties properties;
    private final Supplier<TelegramClient> clients;
    private final Function<TelegramClient, Consumer<TelegramUpdate>> handlers;
    private final Duration wait;
    private final Duration firstBackoff;

    private volatile boolean running;
    private Thread thread;

    /**
     * @param clients  cómo crear el cliente, solo si hay token
     * @param handlers cómo crear el manejador sobre ese cliente
     * @param wait     cuánto espera Telegram con la petición abierta
     */
    TelegramPoller(
            BotProperties properties,
            Supplier<TelegramClient> clients,
            Function<TelegramClient, Consumer<TelegramUpdate>> handlers,
            Duration wait,
            Duration firstBackoff) {

        this.properties = properties;
        this.clients = clients;
        this.handlers = handlers;
        this.wait = wait;
        this.firstBackoff = firstBackoff;
    }

    @Override
    public synchronized void start() {
        if (running || !properties.enabled()) {
            return;
        }
        TelegramClient client = clients.get();
        Consumer<TelegramUpdate> handler = handlers.apply(client);
        running = true;
        thread = new Thread(() -> poll(client, handler), THREAD_NAME);
        thread.setDaemon(true);
        thread.start();
        LOG.info("Bot de Telegram encendido, {} chat(s) en la whitelist",
                properties.allowedChats().size());
    }

    @Override
    public synchronized void stop() {
        running = false;
        if (thread != null) {
            thread.interrupt();
            try {
                thread.join(Duration.ofSeconds(5));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            thread = null;
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void poll(TelegramClient client, Consumer<TelegramUpdate> handler) {
        long offset = 0;
        Duration backoff = firstBackoff;
        while (running) {
            List<TelegramUpdate> updates;
            try {
                updates = client.getUpdates(offset, wait);
                backoff = firstBackoff;
            } catch (TelegramException failure) {
                if (!running) {
                    return;
                }
                LOG.warn("Telegram no respondió ({}); reintento en {} s",
                        failure.getMessage(), backoff.toSeconds());
                if (!sleep(backoff)) {
                    return;
                }
                backoff = backoff.multipliedBy(2).compareTo(MAX_BACKOFF) > 0
                        ? MAX_BACKOFF
                        : backoff.multipliedBy(2);
                continue;
            }

            for (TelegramUpdate update : updates) {
                offset = Math.max(offset, update.updateId() + 1);
                try {
                    handler.accept(update);
                } catch (RuntimeException failure) {
                    LOG.error("No se pudo atender una actualización de Telegram ({}), errorId {}",
                            failure.getClass().getSimpleName(), UUID.randomUUID());
                }
            }
        }
    }

    private boolean sleep(Duration duration) {
        try {
            Thread.sleep(duration);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
