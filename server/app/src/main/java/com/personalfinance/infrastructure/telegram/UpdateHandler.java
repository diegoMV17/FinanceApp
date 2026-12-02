package com.personalfinance.infrastructure.telegram;

import com.personalfinance.application.bot.Conversation;
import com.personalfinance.application.bot.Reply;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Una actualización de Telegram, de la whitelist a la conversación y de vuelta.
 *
 * <p><strong>La whitelist va primero, antes que cualquier otra cosa.</strong> Un
 * mensaje o un botón pasa solo si el chat está en la lista, es privado y quien
 * escribe es el mismo dueño del chat. Lo demás se descarta sin contestar —ni
 * siquiera el {@code answerCallbackQuery} que quita el reloj de un botón—,
 * porque contestar le confirmaría a un extraño que el bot existe y que leyó su
 * mensaje. Del extraño se anota solo su {@code chat_id}, una vez: es lo que el
 * dueño necesita la primera vez para saber cuál es el suyo.
 *
 * <p>Nunca se registra el texto de un mensaje, ni el de lo que contesta el bot,
 * ni el mensaje de una excepción (los del dominio nombran cuentas). Un fallo
 * adentro se anota con su clase y un id, y al dueño se le dice que algo falló.
 */
final class UpdateHandler {

    private static final Logger LOG = LoggerFactory.getLogger(UpdateHandler.class);

    /** Cuántos extraños distintos se anotan, para que una ráfaga no llene el log. */
    private static final int MAX_STRANGERS_LOGGED = 32;

    static final String SOMETHING_FAILED = "Algo falló de mi lado. Intenta otra vez en un momento.";

    private final BotProperties properties;
    private final Conversation conversation;
    private final TelegramClient client;
    private final Set<Long> strangersLogged = Collections.synchronizedSet(new LinkedHashSet<>());

    UpdateHandler(BotProperties properties, Conversation conversation, TelegramClient client) {
        this.properties = properties;
        this.conversation = conversation;
        this.client = client;
    }

    void handle(TelegramUpdate update) {
        switch (update) {
            case TelegramUpdate.Message message -> {
                if (allowed(message.chatId(), message.chatType(), message.fromId())) {
                    reply(message.chatId(), () -> conversation.onText(
                            message.chatId(), message.text() == null ? "" : message.text()));
                }
            }
            case TelegramUpdate.Callback callback -> {
                if (allowed(callback.chatId(), callback.chatType(), callback.fromId())) {
                    client.answer(callback.callbackId());
                    reply(callback.chatId(), () -> conversation.onButton(
                            callback.chatId(), callback.messageId(), callback.data()));
                }
            }
            case TelegramUpdate.Other other -> {
            }
        }
    }

    private boolean allowed(long chat, String type, long from) {
        boolean allowed = "private".equals(type) && from == chat && properties.allows(chat);
        if (!allowed && strangersLogged.size() < MAX_STRANGERS_LOGGED && strangersLogged.add(chat)) {
            LOG.warn("Mensaje de un chat fuera de la whitelist, descartado: chat_id {}", chat);
        }
        return allowed;
    }

    private interface Replies {
        List<Reply> get();
    }

    private void reply(long chat, Replies conversationStep) {
        List<Reply> replies;
        try {
            replies = conversationStep.get();
        } catch (RuntimeException failure) {
            String errorId = UUID.randomUUID().toString();
            LOG.error("El bot falló al atender un mensaje ({}), errorId {}",
                    failure.getClass().getSimpleName(), errorId);
            replies = List.of(new Reply.Send(chat, SOMETHING_FAILED, List.of()));
        }
        for (Reply reply : replies) {
            switch (reply) {
                case Reply.Send send -> client.send(send);
                case Reply.Edit edit -> client.edit(edit);
            }
        }
    }
}
