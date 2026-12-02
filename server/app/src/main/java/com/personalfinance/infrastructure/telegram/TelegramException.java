package com.personalfinance.infrastructure.telegram;

/**
 * Telegram no contestó, o contestó algo que no sirve.
 *
 * <p><strong>Nunca lleva causa ni la URL.</strong> El token va en la ruta de
 * cada petición, y una excepción del cliente HTTP o del parser puede repetir la
 * URL o el cuerpo: encadenarla como causa la dejaría en cada traza que se
 * imprima. El mensaje dice solo qué método falló y por qué, en pocas palabras.
 */
final class TelegramException extends RuntimeException {

    TelegramException(String message) {
        super(message, null, false, true);
    }
}
