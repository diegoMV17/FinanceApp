package com.personalfinance.application.bot;

import com.personalfinance.domain.ledger.PersonId;
import java.util.Objects;

/**
 * Con quién es un préstamo: alguien del directorio, o alguien que el bot ofrece
 * escribir en él dentro de la misma confirmación.
 */
public sealed interface PersonRef {

    /** Alguien que ya está en el directorio. */
    record Known(PersonId id) implements PersonRef {

        public Known {
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * Alguien nuevo. El nombre sale del texto original, con su tilde y su
     * mayúscula («Lucía»), no del normalizado. El largo lo acota {@code Person}
     * en el dominio, al confirmar.
     */
    record Newcomer(String name) implements PersonRef {

        public Newcomer {
            Objects.requireNonNull(name, "name");
            if (name.isBlank()) {
                throw new IllegalArgumentException("una persona nueva necesita nombre");
            }
        }

        @Override
        public String toString() {
            return "Newcomer[name=(oculto)]";
        }
    }
}
