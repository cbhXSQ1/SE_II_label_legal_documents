package com.seii.legal.function.support.ai;

import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.data.entity.AiModels.AiProvider;
import com.seii.legal.function.support.ProviderUrlPolicy;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenAiCompatibleAiGatewayTest {

    private final List<HttpServer> servers = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (HttpServer server : servers) {
            server.stop(0);
        }
        servers.clear();
    }

    @Test
    void openCodeRequestsReuseStableSessionIdPerConversation() throws Exception {
        List<String> sessions = new ArrayList<>();
        List<String> authorizations = new ArrayList<>();
        HttpServer server = startServer(exchange -> {
            sessions.add(exchange.getRequestHeaders().getFirst("x-opencode-session"));
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, 200, "{\"model\":\"m1\",\"choices\":[{\"message\":{\"content\":\"ok\"}}]}");
        });
        OpenAiCompatibleAiGateway gateway = new OpenAiCompatibleAiGateway(new ProviderUrlPolicy());
        AiProvider provider = provider("http://localhost:" + server.getAddress().getPort(), "OPENCODE", null);

        AiGateway.Completion first = gateway.complete(provider, "sk-test", "aiconv_1",
                List.of(AiGateway.ChatMessage.user("hi")), List.of());
        gateway.complete(provider, "sk-test", "aiconv_1",
                List.of(AiGateway.ChatMessage.user("again")), List.of());
        gateway.complete(provider, "sk-test", "aiconv_2",
                List.of(AiGateway.ChatMessage.user("other")), List.of());

        assertEquals("ok", first.content());
        assertEquals(3, sessions.size());
        assertNotNull(sessions.get(0));
        assertEquals(sessions.get(0), sessions.get(1));
        assertNotEquals(sessions.get(0), sessions.get(2));
        assertNotNull(UUID.fromString(sessions.get(0)));
        assertEquals("Bearer sk-test", authorizations.get(0));
        assertEquals(OpenAiCompatibleAiGateway.stableSessionId("aiconv_1", provider),
                OpenAiCompatibleAiGateway.stableSessionId("aiconv_1", provider));
    }

    @Test
    void gatewayDoesNotFollowRedirectsAndSanitizesUpstreamErrors() throws Exception {
        AtomicInteger leakedHits = new AtomicInteger();
        HttpServer server = startServer(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if ("/redirect/chat/completions".equals(path)) {
                exchange.getResponseHeaders().add("Location", "/leaked");
                respond(exchange, 302, "redirecting");
            } else if ("/leaked".equals(path)) {
                leakedHits.incrementAndGet();
                respond(exchange, 200, "{\"choices\":[{\"message\":{\"content\":\"leaked\"}}]}");
            } else if ("/error/chat/completions".equals(path)) {
                respond(exchange, 500, "SECRET_UPSTREAM_BODY token=abc");
            } else if ("/error/models".equals(path)) {
                respond(exchange, 502, "SECRET_MODELS_BODY");
            } else {
                respond(exchange, 200, "{\"data\":[{\"id\":\"m1\"}]}");
            }
        });
        OpenAiCompatibleAiGateway gateway = new OpenAiCompatibleAiGateway(new ProviderUrlPolicy());
        int port = server.getAddress().getPort();

        AiProvider redirectProvider = provider("http://localhost:" + port + "/redirect", "OPENAI_COMPAT", null);
        BusinessException redirectError = assertThrows(BusinessException.class,
                () -> gateway.complete(redirectProvider, "sk", "conv",
                        List.of(AiGateway.ChatMessage.user("hi")), List.of()));
        assertEquals(0, leakedHits.get());
        assertFalse(redirectError.getMessage().contains("leaked"));

        AiProvider errorProvider = provider("http://localhost:" + port + "/error", "OPENAI_COMPAT", null);
        BusinessException chatError = assertThrows(BusinessException.class,
                () -> gateway.complete(errorProvider, "sk", "conv",
                        List.of(AiGateway.ChatMessage.user("hi")), List.of()));
        assertFalse(chatError.getMessage().contains("SECRET_UPSTREAM_BODY"));
        assertTrue(chatError.getMessage().contains("AI 模型调用失败"));

        BusinessException modelsError = assertThrows(BusinessException.class,
                () -> gateway.listModels(errorProvider, "sk"));
        assertFalse(modelsError.getMessage().contains("SECRET_MODELS_BODY"));
        assertTrue(modelsError.getMessage().contains("获取模型列表失败"));
    }

    @Test
    void gatewayFiltersLegacySensitiveHeadersAndListsModels() throws Exception {
        AtomicReference<String> seenAuth = new AtomicReference<>();
        AtomicReference<String> seenCookie = new AtomicReference<>();
        AtomicReference<String> seenTitle = new AtomicReference<>();
        HttpServer server = startServer(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/models")) {
                seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                seenCookie.set(exchange.getRequestHeaders().getFirst("Cookie"));
                seenTitle.set(exchange.getRequestHeaders().getFirst("x-title"));
                respond(exchange, 200, "{\"data\":[{\"id\":\"m1\"},{\"id\":\"m2\"}]}");
            } else {
                respond(exchange, 200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}");
            }
        });
        String extra = "{\"headers\":{\"Authorization\":\"Bearer injected\",\"Cookie\":\"sid=bad\","
                + "\"X-Title\":\"Legal\"},\"thinking\":true,\"reasoningEffort\":\"high\"}";
        AiProvider provider = provider("http://localhost:" + server.getAddress().getPort(),
                "OPENCODE", extra);
        OpenAiCompatibleAiGateway gateway = new OpenAiCompatibleAiGateway(new ProviderUrlPolicy());

        List<String> models = gateway.listModels(provider, "sk-real");
        assertEquals(List.of("m1", "m2"), models);
        assertEquals("Bearer sk-real", seenAuth.get());
        assertEquals(null, seenCookie.get());
        assertEquals("Legal", seenTitle.get());
    }

    private HttpServer startServer(ThrowingHandler handler) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                handler.handle(exchange);
            } catch (Exception exception) {
                respond(exchange, 500, "handler-error");
            }
        });
        server.start();
        servers.add(server);
        return server;
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static AiProvider provider(String baseUrl, String adapter, String extraConfig) {
        LocalDateTime now = LocalDateTime.now();
        return new AiProvider("aip_test", null, "测试供应商", adapter, baseUrl, null, null,
                List.of("m1"), "m1", true, false, extraConfig, "u1", now, now);
    }

    @FunctionalInterface
    private interface ThrowingHandler {
        void handle(HttpExchange exchange) throws Exception;
    }
}
