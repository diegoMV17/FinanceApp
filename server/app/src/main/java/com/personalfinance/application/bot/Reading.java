package com.personalfinance.application.bot;

import java.util.Objects;

/** Lo que el parser sacó de una frase: una propuesta, o que no la entendió. */
public sealed interface Reading {

    record Understood(Proposal proposal) implements Reading {

        public Understood {
            Objects.requireNonNull(proposal, "proposal");
        }
    }

    /**
     * Sin verbo conocido, o con dos que se contradicen. No lleva la frase: el
     * bot no guarda el texto de lo que no entendió.
     */
    record NotUnderstood() implements Reading {
    }
}
