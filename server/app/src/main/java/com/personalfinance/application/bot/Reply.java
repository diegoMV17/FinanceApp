package com.personalfinance.application.bot;

import java.util.List;
import java.util.Objects;

/**
 * Lo que el bot contesta: un mensaje nuevo, o el mensaje cuyo botón se tocó,
 * cambiado. Siempre texto plano: el adaptador lo manda sin {@code parse_mode},
 * así que un nombre con {@code <b>} o asteriscos se ve tal cual.
 */
public sealed interface Reply {

    long chat();

    String text();

    List<List<Button>> keyboard();

    record Send(long chat, String text, List<List<Button>> keyboard) implements Reply {

        public Send {
            Objects.requireNonNull(text, "text");
            keyboard = copy(keyboard);
        }
    }

    record Edit(long chat, long message, String text, List<List<Button>> keyboard)
            implements Reply {

        public Edit {
            Objects.requireNonNull(text, "text");
            keyboard = copy(keyboard);
        }
    }

    private static List<List<Button>> copy(List<List<Button>> keyboard) {
        return keyboard.stream().map(List::copyOf).toList();
    }
}
