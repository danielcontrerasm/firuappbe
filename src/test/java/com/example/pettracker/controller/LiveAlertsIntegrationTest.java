package com.example.pettracker.controller;

import com.example.pettracker.entity.User;
import com.example.pettracker.repository.UserRepository;
import com.example.pettracker.security.JwtProvider;
import com.example.pettracker.service.NotificationService;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LiveAlertsIntegrationTest {
    @LocalServerPort int port;
    @Autowired UserRepository users;
    @Autowired JwtProvider jwt;
    @Autowired NotificationService notifications;

    private final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
    private WebSocketSession socket;
    private User owner;

    @BeforeEach
    void open() throws Exception {
        owner = users.save(User.builder().email(UUID.randomUUID() + "@example.test")
                .password("unused").role(User.Role.USER).build());
        socket = new StandardWebSocketClient().execute(new TextWebSocketHandler() {
            @Override
            protected void handleTextMessage(WebSocketSession session, TextMessage message) {
                frames.add(message.getPayload());
            }
        }, "ws://127.0.0.1:" + port + "/ws/websocket").get(5, TimeUnit.SECONDS);
    }

    @AfterEach
    void close() throws Exception {
        if (socket != null) socket.close();
        if (owner != null) users.deleteById(owner.getId());
    }

    private void send(String frame) throws Exception {
        socket.sendMessage(new TextMessage(frame + "\n\n\0"));
    }

    private void login() throws Exception {
        send("CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer " + jwt.generateToken(owner.getEmail()));
        assertThat(frames.poll(5, TimeUnit.SECONDS)).startsWith("CONNECTED");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void receivesOwnerAlertsIncludingFromPreviouslyInstalledClients(boolean legacy) throws Exception {
        login();
        send("SUBSCRIBE\nid:mine\ndestination:/topic/alerts/" + (legacy ? owner.getEmail() : owner.getId()));
        // Broker subscription registration is asynchronous.
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            notifications.sendRealtimeAlert(owner, "Luna salió del parque");
            assertThat(frames.poll(200, TimeUnit.MILLISECONDS)).startsWith("MESSAGE")
                    .contains("subscription:mine", "Luna salió del parque");
        });
    }

    @Test
    void rejectsUnsignedConnections() throws Exception {
        send("CONNECT\naccept-version:1.2\nhost:localhost");
        assertThat(frames.poll(5, TimeUnit.SECONDS)).startsWith("ERROR");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SUBSCRIBE\nid:other\ndestination:/topic/alerts/0",
            "SUBSCRIBE\nid:all\ndestination:/topic/alerts/*", "SEND\ndestination:/topic/alerts/1"})
    void rejectsOtherAccountsWildcardsAndClientNotifications(String command) throws Exception {
        login();
        send(command);
        assertThat(frames.poll(5, TimeUnit.SECONDS)).startsWith("ERROR");
    }
}
