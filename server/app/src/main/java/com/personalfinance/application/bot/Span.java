package com.personalfinance.application.bot;

/**
 * Un tramo {@code [start, end)} de la frase plegada que un lector ya usó, para
 * que el siguiente no lo vuelva a leer como otra cosa.
 */
public record Span(int start, int end) {

    public Span {
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("tramo inválido");
        }
    }
}
