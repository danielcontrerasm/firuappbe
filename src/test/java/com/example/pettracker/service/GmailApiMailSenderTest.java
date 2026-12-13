package com.example.pettracker.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(OutputCaptureExtension.class)
class GmailApiMailSenderTest {

    private static final String FROM = "firu@example.invalid";
    private static final String TO = "cuidador@example.invalid";
    private static final String CLIENT_ID = "client-id-for-tests";
    private static final String CLIENT_SECRET = "secret +&=/ for tests";
    private static final String REFRESH_TOKEN = "refresh +%& for tests";
    private static final String SUBJECT = "Paseo de Peluché 🐾";
    private static final String BODY = "¡Salió de la zona segura!\nÚltima ubicación en Medellín.";

    private final ObjectMapper mapper = new ObjectMapper();
    private final List<Request> tokenRequests = new CopyOnWriteArrayList<>();
    private final List<Request> sendRequests = new CopyOnWriteArrayList<>();
    private final JavaMailSender smtp = mock(JavaMailSender.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private HttpServer server;
    private GmailApiMailSender gmail;
    private volatile int tokenStatus = 200;
    private volatile int sendStatus = 200;
    private volatile String sendResponse = "{\"id\": \"mail-123\"}";
    private volatile int expiresIn = 3600;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", exchange -> {
            tokenRequests.add(readRequest(exchange));
            String response = tokenStatus == 200
                    ? mapper.writeValueAsString(Map.of("access_token", "test-access-" + tokenRequests.size(),
                            "token_type", "Bearer", "expires_in", expiresIn))
                    : mapper.writeValueAsString(Map.of("error_description", REFRESH_TOKEN));
            respond(exchange, tokenStatus, response);
        });
        server.createContext("/messages/send", exchange -> {
            sendRequests.add(readRequest(exchange));
            respond(exchange, sendStatus, sendResponse);
        });
        server.start();
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        gmail = new GmailApiMailSender(HttpClient.newHttpClient(), mapper, base.resolve("/token"),
                base.resolve("/messages/send"), clock, CLIENT_ID, CLIENT_SECRET, REFRESH_TOKEN, FROM);
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsReadableSpanishMimeWithOauthAndReusesTheToken() throws Exception {
        NotificationService service = notifications();
        ReflectionTestUtils.setField(service, "emailProvider", "gmail-api");

        assertThat(service.sendEmail(TO, SUBJECT, BODY)).isTrue();
        assertThat(service.sendEmail(TO, SUBJECT, BODY)).isTrue();

        assertThat(tokenRequests).hasSize(1);
        Request token = tokenRequests.getFirst();
        assertThat(token.method()).isEqualTo("POST");
        assertThat(token.contentType()).startsWith("application/x-www-form-urlencoded");
        assertThat(parseForm(token.body())).containsAllEntriesOf(Map.of(
                "grant_type", "refresh_token", "client_id", CLIENT_ID,
                "client_secret", CLIENT_SECRET, "refresh_token", REFRESH_TOKEN));

        assertThat(sendRequests).hasSize(2);
        for (Request send : sendRequests) {
            assertThat(send.method()).isEqualTo("POST");
            assertThat(send.contentType()).startsWith("application/json");
            assertThat(send.authorization()).isEqualTo("Bearer test-access-1");
            JsonNode payload = mapper.readTree(send.body());
            byte[] raw = Base64.getUrlDecoder().decode(payload.required("raw").textValue());
            MimeMessage message = new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(raw));
            assertThat(((InternetAddress) message.getFrom()[0]).getAddress()).isEqualTo(FROM);
            assertThat(message.getRecipients(Message.RecipientType.TO)).containsExactly(new InternetAddress(TO));
            assertThat(message.getSubject()).isEqualTo(SUBJECT);
            assertThat(message.isMimeType("text/plain")).isTrue();
            assertThat(((String) message.getContent()).replace("\r\n", "\n").stripTrailing()).isEqualTo(BODY);
        }
        verifyNoInteractions(smtp);
    }

    @Test
    void refreshesAnExpiringTokenBeforeTheNextSend() {
        expiresIn = 10;

        assertThat(gmail.send(TO, SUBJECT, BODY)).isTrue();
        assertThat(gmail.send(TO, SUBJECT, BODY)).isTrue();

        assertThat(tokenRequests).hasSize(2);
        assertThat(sendRequests).extracting(Request::authorization)
                .containsExactly("Bearer test-access-1", "Bearer test-access-2");
    }

    @Test
    void handlesRevokedAccessTokenAndRefreshesForTheNextMessage(CapturedOutput output) throws Exception {
        NotificationService service = notifications();
        ReflectionTestUtils.setField(service, "emailProvider", "gmail-api");
        sendStatus = 401;
        sendResponse = mapper.writeValueAsString(Map.of("error", BODY + REFRESH_TOKEN + "test-access-1"));

        assertThat(service.sendEmail(TO, SUBJECT, BODY)).isFalse();
        assertThat(sendRequests).hasSize(1);

        sendStatus = 200;
        sendResponse = "{\"id\": \"mail-456\"}";
        assertThat(service.sendEmail(TO, SUBJECT, BODY)).isTrue();
        assertThat(tokenRequests).hasSize(2);
        assertThat(sendRequests).extracting(Request::authorization)
                .containsExactly("Bearer test-access-1", "Bearer test-access-2");
        assertThat(output.getAll()).doesNotContain(CLIENT_SECRET, REFRESH_TOKEN, "test-access-1", BODY, SUBJECT);
        verifyNoInteractions(smtp);
    }

    @Test
    void tokenFailureStopsDeliveryAndKeepsSecretsOutOfLogs(CapturedOutput output) {
        NotificationService service = notifications();
        ReflectionTestUtils.setField(service, "emailProvider", "gmail-api");
        tokenStatus = 400;

        assertThat(service.sendEmail(TO, SUBJECT, BODY)).isFalse();
        assertThat(tokenRequests).hasSize(1);
        assertThat(sendRequests).isEmpty();
        assertThat(output.getAll()).doesNotContain(CLIENT_SECRET, REFRESH_TOKEN, BODY, SUBJECT);
        verifyNoInteractions(smtp);
    }

    @Test
    void incompleteSendAcknowledgementIsAFailure() {
        sendResponse = "{}";
        assertThat(gmail.send(TO, SUBJECT, BODY)).isFalse();
    }

    @Test
    void usesConfiguredSpringMailSenderByDefault() {
        NotificationService service = notifications();
        ReflectionTestUtils.setField(service, "smtpUsername", FROM);

        assertThat(service.sendEmail(TO, SUBJECT, BODY)).isTrue();

        ArgumentCaptor<SimpleMailMessage> message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(smtp).send(message.capture());
        assertThat(message.getValue().getFrom()).isEqualTo(FROM);
        assertThat(message.getValue().getTo()).containsExactly(TO);
        assertThat(message.getValue().getSubject()).isEqualTo(SUBJECT);
        assertThat(message.getValue().getText()).isEqualTo(BODY);
        assertThat(tokenRequests).isEmpty();
        assertThat(sendRequests).isEmpty();
    }

    private NotificationService notifications() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("smtp", smtp);
        NotificationService service = new NotificationService(beans.getBeanProvider(JavaMailSender.class),
                null, null, null);
        service.setGmailApiMailSender(gmail);
        return service;
    }

    private static Map<String, String> parseForm(String body) {
        Map<String, String> result = new HashMap<>();
        for (String entry : body.split("&")) {
            String[] pair = entry.split("=", 2);
            result.put(URLDecoder.decode(pair[0], UTF_8), URLDecoder.decode(pair[1], UTF_8));
        }
        return result;
    }

    private static Request readRequest(HttpExchange exchange) throws IOException {
        return new Request(exchange.getRequestMethod(), exchange.getRequestHeaders().getFirst("Content-Type"),
                exchange.getRequestHeaders().getFirst("Authorization"),
                new String(exchange.getRequestBody().readAllBytes(), UTF_8));
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        try (exchange) {
            byte[] bytes = body.getBytes(UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    private record Request(String method, String contentType, String authorization, String body) {}
}
