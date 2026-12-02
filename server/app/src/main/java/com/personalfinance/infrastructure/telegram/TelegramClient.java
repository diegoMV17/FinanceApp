package com.personalfinance.infrastructure.telegram;

import com.personalfinance.application.bot.Button;
import com.personalfinance.application.bot.Reply;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lo mínimo de la API de Bots de Telegram: pedir actualizaciones, mandar un
 * mensaje, cambiarlo y contestar el toque de un botón.
 *
 * <p>Propio y no una librería: son cuatro llamadas, y escribirlas aquí deja
 * controlar lo que importa del token, que Telegram exige en la ruta de cada URL
 * ({@code /bot<token>/getUpdates}). HTTPS cifra esa ruta en el camino; de este
 * lado:
 * <ul>
 *   <li>ninguna excepción lleva la URL, ni una causa que la lleve
 *       ({@link TelegramException});
 *   <li>no se siguen redirecciones: una respuesta {@code 302} llevaría la
 *       petición, token incluido, a donde ella diga;
 *   <li>no se registra nada: ni las URLs, ni los cuerpos;
 *   <li>la respuesta se lee con tope, para que un servidor roto no llene la
 *       memoria.
 * </ul>
 *
 * <p>Los mensajes van sin {@code parse_mode}: texto plano, así que un nombre con
 * {@code <b>} o asteriscos se ve tal cual y no cambia el formato del mensaje.
 */
final class TelegramClient {

    /** Dos megas: cien actualizaciones de 4096 caracteres caben de sobra. */
    static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration CALL_TIMEOUT = Duration.ofSeconds(15);

    private final URI api;
    private final String token;
    private final HttpClient http;
    private final JsonMapper json = JsonMapper.builder().build();

    TelegramClient(URI api, String token) {
        this.api = Objects.requireNonNull(api, "api");
        this.token = Objects.requireNonNull(token, "token");
        this.http = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * Long polling: espera hasta {@code wait} a que haya algo nuevo desde
     * {@code offset}. Pedir con un offset confirma todo lo anterior, y
     * Telegram ya no lo vuelve a entregar.
     */
    List<TelegramUpdate> getUpdates(long offset, Duration wait) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("offset", offset);
        body.put("timeout", wait.toSeconds());
        body.put("allowed_updates", List.of("message", "callback_query"));

        JsonNode result = call("getUpdates", body, wait.plus(CALL_TIMEOUT));
        if (!result.isArray()) {
            throw new TelegramException("getUpdates: la respuesta no trae una lista");
        }
        List<TelegramUpdate> updates = new ArrayList<>();
        for (JsonNode update : result) {
            updates.add(updateFrom(update));
        }
        return updates;
    }

    void send(Reply.Send reply) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chat_id", reply.chat());
        body.put("text", reply.text());
        body.put("reply_markup", keyboardOf(reply.keyboard()));
        call("sendMessage", body, CALL_TIMEOUT);
    }

    void edit(Reply.Edit reply) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chat_id", reply.chat());
        body.put("message_id", reply.message());
        body.put("text", reply.text());
        body.put("reply_markup", keyboardOf(reply.keyboard()));
        call("editMessageText", body, CALL_TIMEOUT);
    }

    /** Quita el reloj de un botón tocado. Sin texto: lo que pasó lo dice el mensaje. */
    void answer(String callbackId) {
        call("answerCallbackQuery", Map.of("callback_query_id", callbackId), CALL_TIMEOUT);
    }

    /** Sin el token, a propósito. */
    @Override
    public String toString() {
        return "TelegramClient[token=(oculto)]";
    }

    private JsonNode call(String method, Map<String, Object> body, Duration timeout) {
        HttpRequest request = HttpRequest.newBuilder(api.resolve("/bot" + token + "/" + method))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)))
                .build();

        HttpResponse<InputStream> response;
        byte[] bytes;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = response.body()) {
                bytes = in.readNBytes(MAX_RESPONSE_BYTES + 1);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new TelegramException(method + ": interrumpido");
        } catch (IOException | RuntimeException failure) {
            throw new TelegramException(method + ": sin respuesta ("
                    + failure.getClass().getSimpleName() + ")");
        }

        if (bytes.length > MAX_RESPONSE_BYTES) {
            throw new TelegramException(method + ": respuesta demasiado grande");
        }
        if (response.statusCode() != 200) {
            throw new TelegramException(method + ": HTTP " + response.statusCode());
        }

        JsonNode answer;
        try {
            answer = json.readTree(bytes);
        } catch (JacksonException notJson) {
            throw new TelegramException(method + ": la respuesta no es JSON");
        }
        if (!answer.path("ok").asBoolean(false)) {
            throw new TelegramException(method + ": Telegram dijo que no");
        }
        return answer.path("result");
    }

    private static Map<String, Object> keyboardOf(List<List<Button>> keyboard) {
        List<List<Map<String, String>>> rows = keyboard.stream()
                .map(row -> row.stream()
                        .map(button -> {
                            Map<String, String> out = new LinkedHashMap<>();
                            out.put("text", button.label());
                            out.put("callback_data", button.data());
                            return out;
                        })
                        .toList())
                .toList();
        return Map.of("inline_keyboard", rows);
    }

    private static TelegramUpdate updateFrom(JsonNode update) {
        long id = update.path("update_id").asLong();

        JsonNode message = update.path("message");
        if (message.isObject()) {
            JsonNode text = message.path("text");
            return new TelegramUpdate.Message(id,
                    message.path("chat").path("id").asLong(),
                    message.path("chat").path("type").asString(""),
                    message.path("from").path("id").asLong(),
                    text.isString() ? text.stringValue() : null);
        }

        JsonNode callback = update.path("callback_query");
        if (callback.isObject()) {
            JsonNode on = callback.path("message");
            JsonNode data = callback.path("data");
            return new TelegramUpdate.Callback(id,
                    callback.path("id").asString(""),
                    on.path("chat").path("id").asLong(),
                    on.path("chat").path("type").asString(""),
                    callback.path("from").path("id").asLong(),
                    on.path("message_id").asLong(),
                    data.isString() ? data.stringValue() : "");
        }
        return new TelegramUpdate.Other(id);
    }
}
