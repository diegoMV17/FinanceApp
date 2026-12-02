package com.personalfinance.application.bot;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Un botón bajo un mensaje del bot.
 *
 * <p>Los datos son lo que Telegram devuelve al tocarlo, y Telegram admite como
 * mucho 64 bytes: un botón que no cabe lo rechazaría el mensaje entero. Solo
 * ASCII imprimible, para que el adaptador no tenga nada que escapar.
 */
public record Button(String label, String data) {

    public static final int MAX_DATA_BYTES = 64;

    public Button {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(data, "data");
        if (data.isEmpty() || data.getBytes(StandardCharsets.UTF_8).length > MAX_DATA_BYTES
                || !data.chars().allMatch(c -> c > 0x20 && c < 0x7F)) {
            throw new IllegalArgumentException("los datos de un botón no caben en Telegram");
        }
    }
}
