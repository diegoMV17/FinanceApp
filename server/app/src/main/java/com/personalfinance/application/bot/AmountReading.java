package com.personalfinance.application.bot;

import com.personalfinance.domain.shared.Money;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * El monto de una frase, si había uno solo y se pudo leer, y los tramos que
 * ocupaban todos los candidatos, se hayan leído o no.
 */
public record AmountReading(Optional<Money> amount, List<Span> used) {

    public AmountReading {
        Objects.requireNonNull(amount, "amount");
        used = List.copyOf(used);
    }

    @Override
    public String toString() {
        return "AmountReading[found=" + amount.isPresent() + ", used=" + used.size() + "]";
    }
}
