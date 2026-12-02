package com.personalfinance.infrastructure.telegram;

import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * El bot de Telegram: su token, a quién le obedece y qué cuentas usa por omisión.
 *
 * <p><strong>Sin token, el bot no existe.</strong> Es el único interruptor: así
 * el servidor que ya guarda datos reales se actualiza sin tener que crear un
 * bot primero, y en los tests no hay nada que apagar. Con token, todo lo demás
 * es obligatorio y se comprueba aquí, al arrancar:
 *
 * <ul>
 *   <li>la whitelist de {@code chat_id}, que no es opcional: un bot encendido
 *       sin ella le obedece a cualquiera que encuentre su nombre en Telegram;
 *   <li>solo ids positivos, que en Telegram son chats privados. Un grupo tiene
 *       id negativo y en él escribe cualquiera de sus miembros;
 *   <li>la cuenta por omisión y la de efectivo, por nombre. Son datos del dueño
 *       y por eso viven en su {@code .env}, nunca en el repositorio, que es
 *       público. Se resuelven contra el catálogo en cada uso, no aquí: una
 *       cuenta renombrada no debe impedir que arranque la API.
 * </ul>
 *
 * <p>El token va en la ruta de cada URL de la API de Telegram
 * ({@code /bot<token>/getUpdates}), así que su forma se comprueba entera: una
 * barra o un signo de interrogación cambiarían a dónde se manda la petición. Y
 * como en {@code ApiTokenProperties}, un salto de línea se rechaza en vez de
 * recortarse, y ningún mensaje ni el {@code toString} lo repiten.
 */
@ConfigurationProperties("finance.bot")
public record BotProperties(
        String token,
        Set<Long> allowedChats,
        String defaultAccount,
        String cashAccount) {

    /** El id numérico del bot, dos puntos y el secreto en base64url, como lo da BotFather. */
    private static final Pattern TOKEN_SHAPE = Pattern.compile("[0-9]{1,20}:[A-Za-z0-9_-]{30,64}");

    public BotProperties {
        if (token != null && !token.isBlank()) {
            requireTheShapeOf(token);
            allowedChats = requirePrivateChats(allowedChats);
            requireNamed(defaultAccount, "finance.bot.default-account", "BOT_DEFAULT_ACCOUNT");
            requireNamed(cashAccount, "finance.bot.cash-account", "BOT_CASH_ACCOUNT");
            if (defaultAccount.strip().equalsIgnoreCase(cashAccount.strip())) {
                throw new IllegalArgumentException(
                        "BOT_DEFAULT_ACCOUNT y BOT_CASH_ACCOUNT no pueden ser la misma cuenta: "
                                + "el botón «Efectivo» no haría nada");
            }
            defaultAccount = defaultAccount.strip();
            cashAccount = cashAccount.strip();
        } else {
            token = null;
            allowedChats = Set.of();
        }
    }

    /** Si hay bot. Sin token, ningún hilo sondea Telegram. */
    public boolean enabled() {
        return token != null;
    }

    /** Si este chat puede hablarle al bot. Apagado, nadie. */
    public boolean allows(long chatId) {
        return allowedChats.contains(chatId);
    }

    /** Sin el token, a propósito: ver {@code ApiTokenProperties#toString}. */
    @Override
    public String toString() {
        return "BotProperties[enabled=" + enabled() + ", token=(oculto), allowedChats="
                + allowedChats.size() + "]";
    }

    private static void requireTheShapeOf(String token) {
        if (token.startsWith("${") && token.endsWith("}")) {
            throw new IllegalArgumentException(
                    "finance.bot.token quedó sin resolver: defina TELEGRAM_BOT_TOKEN");
        }
        if (!TOKEN_SHAPE.matcher(token).matches()) {
            throw new IllegalArgumentException(
                    "finance.bot.token no tiene la forma de un token de BotFather "
                            + "(revise si llegó con un espacio o un salto de línea)");
        }
    }

    private static Set<Long> requirePrivateChats(Set<Long> chats) {
        if (chats == null || chats.isEmpty()) {
            throw new IllegalArgumentException(
                    "con TELEGRAM_BOT_TOKEN, TELEGRAM_ALLOWED_CHAT_IDS es obligatoria: "
                            + "un bot sin whitelist le obedece a cualquiera");
        }
        if (chats.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new IllegalArgumentException(
                    "TELEGRAM_ALLOWED_CHAT_IDS solo admite chats privados (ids positivos)");
        }
        return Set.copyOf(chats);
    }

    private static void requireNamed(String name, String property, String variable) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(
                    "con TELEGRAM_BOT_TOKEN, " + property + " es obligatoria: defina " + variable);
        }
    }
}
