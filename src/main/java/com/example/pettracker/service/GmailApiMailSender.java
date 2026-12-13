package com.example.pettracker.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Properties;

import static java.nio.charset.StandardCharsets.UTF_8;

@Component
@ConditionalOnProperty(name = "notifications.email.provider", havingValue = "gmail-api")
@Slf4j
class GmailApiMailSender {

    private static final URI TOKEN_ENDPOINT = URI.create("https://oauth2.googleapis.com/token");
    private static final URI SEND_ENDPOINT = URI.create("https://gmail.googleapis.com/gmail/v1/users/me/messages/send");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient http;
    private final ObjectMapper mapper;
    private final URI tokenEndpoint;
    private final URI sendEndpoint;
    private final Clock clock;
    private final String refreshForm;
    private final InternetAddress from;
    private final Session mailSession = Session.getInstance(new Properties());

    private String accessToken;
    private Instant expiresAt = Instant.MIN;

    @Autowired
    GmailApiMailSender(ObjectMapper mapper,
                       @Value("${notifications.email.gmail.client-id:}") String clientId,
                       @Value("${notifications.email.gmail.client-secret:}") String clientSecret,
                       @Value("${notifications.email.gmail.refresh-token:}") String refreshToken,
                       @Value("${notifications.email.from:}") String from) {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(), mapper,
                TOKEN_ENDPOINT, SEND_ENDPOINT, Clock.systemUTC(), clientId, clientSecret, refreshToken, from);
    }

    GmailApiMailSender(HttpClient http, ObjectMapper mapper, URI tokenEndpoint, URI sendEndpoint,
                       Clock clock, String clientId, String clientSecret, String refreshToken, String from) {
        if (!StringUtils.hasText(clientId) || !StringUtils.hasText(clientSecret) || !StringUtils.hasText(refreshToken)) {
            throw new IllegalArgumentException("Gmail API requires GMAIL_CLIENT_ID, GMAIL_CLIENT_SECRET and GMAIL_REFRESH_TOKEN");
        }
        try {
            this.from = mailbox(from);
        } catch (AddressException invalidFrom) {
            throw new IllegalArgumentException("Gmail API requires a valid NOTIFICATIONS_EMAIL_FROM mailbox");
        }
        this.http = http;
        this.mapper = mapper;
        this.tokenEndpoint = tokenEndpoint;
        this.sendEndpoint = sendEndpoint;
        this.clock = clock;
        this.refreshForm = "grant_type=refresh_token&client_id=" + URLEncoder.encode(clientId, UTF_8)
                + "&client_secret=" + URLEncoder.encode(clientSecret, UTF_8)
                + "&refresh_token=" + URLEncoder.encode(refreshToken, UTF_8);
    }

    boolean send(String to, String subject, String body) {
        if (!StringUtils.hasText(body) || !StringUtils.hasText(subject) || containsLineBreak(subject)) {
            return false;
        }
        try {
            MimeMessage message = new MimeMessage(mailSession);
            message.setFrom(from);
            message.setRecipient(Message.RecipientType.TO, mailbox(to));
            message.setSubject(subject, UTF_8.name());
            message.setText(body, UTF_8.name());
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            message.writeTo(bytes);
            String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
            String payload = mapper.writeValueAsString(Map.of("raw", raw));

            String token = accessToken();
            if (token == null) {
                return false;
            }
            HttpRequest request = HttpRequest.newBuilder(sendEndpoint).timeout(REQUEST_TIMEOUT)
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(UTF_8));
            if (response.statusCode() == 401) {
                invalidateToken(token);
            }
            if (response.statusCode() / 100 != 2) {
                log.warn("Gmail API rejected message submission (HTTP {})", response.statusCode());
                return false;
            }
            JsonNode confirmation = mapper.readTree(response.body());
            return confirmation != null && StringUtils.hasText(confirmation.path("id").textValue());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (MessagingException | IOException | RuntimeException failure) {
            // Exception messages may contain credentials, mail content or Google response bodies.
            log.warn("Gmail API submission failed ({})", failure.getClass().getSimpleName());
            return false;
        }
    }

    private synchronized String accessToken() throws IOException, InterruptedException {
        Instant now = clock.instant();
        if (accessToken != null && now.plusSeconds(30).isBefore(expiresAt)) {
            return accessToken;
        }
        HttpRequest request = HttpRequest.newBuilder(tokenEndpoint).timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(refreshForm)).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(UTF_8));
        if (response.statusCode() / 100 != 2) {
            log.warn("Gmail OAuth token refresh failed (HTTP {})", response.statusCode());
            return null;
        }
        JsonNode json = mapper.readTree(response.body());
        String token = json == null ? null : json.path("access_token").textValue();
        if (!StringUtils.hasText(token)) {
            log.warn("Gmail OAuth returned no access token");
            return null;
        }
        expiresAt = now.plusSeconds(json.path("expires_in").asLong(0));
        accessToken = token;
        return token;
    }

    private synchronized void invalidateToken(String rejected) {
        if (rejected.equals(accessToken)) {
            accessToken = null;
        }
    }

    private static InternetAddress mailbox(String value) throws AddressException {
        if (!StringUtils.hasText(value) || containsLineBreak(value)) {
            throw new AddressException("Expected a single mailbox");
        }
        InternetAddress address = new InternetAddress(value, true);
        if (address.isGroup()) {
            throw new AddressException("Expected a single mailbox");
        }
        address.validate();
        return address;
    }

    private static boolean containsLineBreak(String value) {
        return value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0;
    }
}
