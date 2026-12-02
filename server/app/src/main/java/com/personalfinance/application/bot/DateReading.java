package com.personalfinance.application.bot;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * La fecha de una frase, o vacía si hay que preguntarla, y los tramos que
 * ocupaba todo lo que sonaba a fecha.
 */
public record DateReading(Optional<LocalDate> date, List<Span> used) {

    public DateReading {
        Objects.requireNonNull(date, "date");
        used = List.copyOf(used);
    }
}
