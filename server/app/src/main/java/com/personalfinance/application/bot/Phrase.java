package com.personalfinance.application.bot;

import com.personalfinance.domain.ledger.Transaction;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Objects;

/**
 * Una frase del dueño, limpia y plegada.
 *
 * <p>El texto del bot es entrada no confiable y se limpia aquí, antes del
 * dominio, que no lo hace por él. La API rechaza lo invisible; el bot lo
 * limpia, porque a la API le escribe un programa y al bot una persona que no va
 * a volver a redactar el mensaje.
 *
 * <ul>
 *   <li><strong>Limpia</strong> ({@link #cleaned()}): compuesta en NFC, con los
 *       controles, los invisibles de formato (U+202E, U+200B y toda la
 *       categoría {@code Cf}), U+2028 y U+2029 cambiados por espacios, y los
 *       espacios juntados. Conserva tildes y mayúsculas: es la descripción del
 *       movimiento y de ella sale el nombre de una persona nueva.
 *   <li><strong>Plegada</strong> ({@link #folded()}): la limpia sin tildes ni
 *       mayúsculas, que es la que se lee. Mide exactamente un {@code char} por
 *       cada code point de la limpia, así que una posición en la plegada es una
 *       posición en la limpia ({@link #original}). Lo que no se pliega a una
 *       sola letra (un emoji) queda como espacio.
 * </ul>
 */
public final class Phrase {

    /** Lo mismo que mide una descripción del libro, en code points. */
    public static final int MAX_LENGTH = Transaction.MAX_DESCRIPTION_LENGTH;

    private final String cleaned;
    private final String folded;

    private Phrase(String cleaned, String folded) {
        this.cleaned = cleaned;
        this.folded = folded;
    }

    public static Phrase of(String raw) {
        Objects.requireNonNull(raw, "raw");
        String cleaned = clean(Normalizer.normalize(raw, Normalizer.Form.NFC));
        return new Phrase(cleaned, fold(cleaned));
    }

    public String cleaned() {
        return cleaned;
    }

    public String folded() {
        return folded;
    }

    public boolean isEmpty() {
        return cleaned.isEmpty();
    }

    /** Más larga que una descripción: el libro la rechazaría, así que el bot no la lee. */
    public boolean isTooLong() {
        return cleaned.codePointCount(0, cleaned.length()) > MAX_LENGTH;
    }

    /**
     * El tramo de la frase limpia que corresponde a {@code [start, end)} de la
     * plegada: «lucia» en la plegada es «Lucía» aquí.
     */
    public String original(int start, int end) {
        return cleaned.substring(
                cleaned.offsetByCodePoints(0, start), cleaned.offsetByCodePoints(0, end));
    }

    /** Sin la frase, a propósito: es la plata y las palabras del dueño. */
    @Override
    public String toString() {
        return "Phrase[(oculta)]";
    }

    private static String clean(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        boolean pendingSpace = false;
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (isSpaceLike(cp)) {
                pendingSpace = !out.isEmpty();
                continue;
            }
            if (pendingSpace) {
                out.append(' ');
                pendingSpace = false;
            }
            out.appendCodePoint(cp);
        }
        return out.toString();
    }

    private static boolean isSpaceLike(int cp) {
        int type = Character.getType(cp);
        return Character.isWhitespace(cp)
                || Character.isSpaceChar(cp)
                || type == Character.CONTROL
                || type == Character.FORMAT
                || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR
                || type == Character.SURROGATE;
    }

    private static String fold(String cleaned) {
        StringBuilder out = new StringBuilder(cleaned.length());
        cleaned.codePoints().forEach(cp -> out.append(foldOne(cp)));
        return out.toString();
    }

    private static char foldOne(int cp) {
        String base = Normalizer.normalize(Character.toString(cp), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        return base.length() == 1 && !Character.isSurrogate(base.charAt(0))
                ? base.charAt(0)
                : ' ';
    }
}
