package com.personalfinance.infrastructure.telegram;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Un Telegram de mentira en 127.0.0.1, con el servidor HTTP que trae el JDK.
 *
 * <p>Anota cada petición (ruta y cuerpo) y contesta lo que el test le haya
 * puesto en fila; sin nada en fila, contesta {@code {"ok":true,"result":[]}}
 * después de una pausa corta, como un long polling vacío.
 */
final class FakeTelegram implements AutoCloseable {

    record Request(String method, String path, String body) {
    }

    record Answer(int status, String body, String location) {

        static Answer ok(String result) {
            return new Answer(200, "{\"ok\":true,\"result\":" + result + "}", null);
        }
    }

    private final HttpServer server;
    final List<Request> requests = new CopyOnWriteArrayList<>();
    final Queue<Answer> answers = new ConcurrentLinkedQueue<>();

    FakeTelegram() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(new Request(
                    exchange.getRequestMethod(), exchange.getRequestURI().getPath(), body));

            Answer answer = answers.poll();
            if (answer == null) {
                pause();
                answer = Answer.ok(exchange.getRequestURI().getPath().endsWith("/getUpdates")
                        ? "[]" : "true");
            }
            if (answer.location() != null) {
                exchange.getResponseHeaders().add("Location", answer.location());
            }
            byte[] bytes = answer.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(answer.status(), bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
    }

    URI uri() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    List<Request> calls(String method) {
        List<Request> out = new ArrayList<>();
        for (Request request : requests) {
            if (request.path().endsWith("/" + method)) {
                out.add(request);
            }
        }
        return out;
    }

    private static void pause() {
        try {
            Thread.sleep(50);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
