package com.personalfinance.infrastructure.telegram;

/**
 * Lo único que el bot lee de una actualización de Telegram: quién escribe,
 * desde qué chat y qué. Todo lo demás que manda Telegram se descarta al leer.
 */
sealed interface TelegramUpdate {

    long updateId();

    /** Un mensaje. El texto es {@code null} si no era texto (una foto, un sticker). */
    record Message(long updateId, long chatId, String chatType, long fromId, String text)
            implements TelegramUpdate {

        @Override
        public String toString() {
            return "Message[update=" + updateId + ", chat=" + chatId + "]";
        }
    }

    /** El toque de un botón, sobre el mensaje {@code messageId}. */
    record Callback(long updateId, String callbackId, long chatId, String chatType, long fromId,
                    long messageId, String data) implements TelegramUpdate {

        @Override
        public String toString() {
            return "Callback[update=" + updateId + ", chat=" + chatId + "]";
        }
    }

    /** Cualquier otra cosa: un mensaje editado, un canal. Solo cuenta para el offset. */
    record Other(long updateId) implements TelegramUpdate {
    }
}
