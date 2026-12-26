package com.example.pettracker.controller;

import com.example.pettracker.entity.User;
import com.example.pettracker.repository.EmailVerificationTokenRepository;
import com.example.pettracker.repository.UserRepository;
import com.example.pettracker.security.JwtProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "gps.listener.port=0",
        "notifications.email.provider=smtp",
        "demo.walkers.enabled=false",
        "geocoding.nominatim.enabled=false"
})
@AutoConfigureMockMvc
class AuthRegistrationIntegrationTest {

    private static final String PASSWORD = "correct-pet-owner-password";
    private static final Pattern TOKEN_IN_EMAIL = Pattern.compile("[?&]token=([A-Za-z0-9_-]+)");

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private EmailVerificationTokenRepository verificationTokens;
    @Autowired private PasswordEncoder passwords;
    @Autowired private JwtProvider jwt;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transactions;
    @MockBean private JavaMailSender mailSender;

    private final String email = UUID.randomUUID() + "@example.test";

    @AfterEach
    void deleteTestAccount() {
        transactions.executeWithoutResult(transaction -> users.findByEmail(email).ifPresent(user -> {
            verificationTokens.findByUserId(user.getId()).ifPresent(verificationTokens::delete);
            verificationTokens.flush();
            users.delete(user);
        }));
    }

    @Test
    void registersAnUnverifiedUserWithoutIssuingAToken() throws Exception {
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive())
                    .as("SMTP runs outside the token transaction")
                    .isFalse();
            assertThat(users.findByEmail(email)).isPresent();
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));

        register(registration().put("email", "  " + email.toUpperCase(Locale.ROOT) + "  ")
                        .put("name", "  Pet Owner  "))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.emailSent").value(true))
                .andExpect(jsonPath("$.token").doesNotHaveJsonPath());

        User account = users.findByEmail(email).orElseThrow();
        assertThat(account.getEmail()).isEqualTo(email);
        assertThat(account.getRole()).isEqualTo(User.Role.USER);
        assertThat(account.getPlan()).isEqualTo(User.Plan.BASIC);
        assertThat(account.isEmailVerified()).isFalse();
        assertThat(passwords.matches(PASSWORD, account.getPassword())).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"malformed email", "blank name", "blank password", "oversized name", "oversized password"})
    void rejectsInvalidRegistrationBeforeEmailDelivery(String invalidField) throws Exception {
        ObjectNode request = registration();
        String unexpectedInput = switch (invalidField) {
            case "malformed email" -> email.replace("@", "-");
            case "blank name", "blank password" -> "   ";
            case "oversized name", "oversized password" -> "x".repeat(1024);
            default -> throw new IllegalArgumentException(invalidField);
        };
        String field = invalidField.substring(invalidField.indexOf(' ') + 1);

        register(request.put(field, unexpectedInput))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty())
                .andExpect(jsonPath("$.token").doesNotHaveJsonPath());

        assertThat(users.findByEmail(email)).isEmpty();
        verifyNoInteractions(mailSender);
    }

    @Test
    void rejectsDuplicateRegistrationWithoutReturningAccountDetails() throws Exception {
        register(registration()).andExpect(status().isCreated());
        String response = register(registration().put("email", email.toUpperCase(Locale.ROOT)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").isNotEmpty())
                .andExpect(jsonPath("$.token").doesNotHaveJsonPath())
                .andReturn().getResponse().getContentAsString();

        assertThat(response).doesNotContainIgnoringCase(email);
        assertThat(response).doesNotContain(PASSWORD, "constraint", "org.hibernate");
        verify(mailSender).send(any(SimpleMailMessage.class));
        verifyNoMoreInteractions(mailSender);
    }

    @Test
    void publicWalkerApplicationUsesTheSameEmailValidationAsRegistration() throws Exception {
        String legacyAddress = email.replace("@", "-");

        postJson("/api/walker-applications", registration().put("email", legacyAddress))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("A valid email address is required"));

        assertThat(users.findByEmail(legacyAddress)).isEmpty();
    }

    @Test
    void smtpFailureLeavesPendingAccountAndResendEnablesSingleUseVerification() throws Exception {
        doThrow(new MailSendException("SMTP transport unavailable"))
                .doNothing().when(mailSender).send(any(SimpleMailMessage.class));

        register(registration())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.emailSent").value(false))
                .andExpect(jsonPath("$.token").doesNotHaveJsonPath());
        assertThat(users.findByEmail(email).orElseThrow().isEmailVerified()).isFalse();

        login(email, PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.token").doesNotHaveJsonPath());

        ArgumentCaptor<SimpleMailMessage> emails = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(emails.capture());
        String firstToken = extractToken(emails.getValue());
        Long userId = users.findByEmail(email).orElseThrow().getId();
        assertThat(verificationTokens.findByUserId(userId)).isEmpty();

        String response = resend(email)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.emailSent").doesNotHaveJsonPath())
                .andReturn().getResponse().getContentAsString();
        resend("not-registered-" + email)
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEqualTo(response));

        verify(mailSender, times(2)).send(emails.capture());
        String currentToken = extractToken(emails.getValue());
        assertThat(currentToken).isNotEqualTo(firstToken);
        assertThat(verificationTokens.findUserIdByTokenHash(hash(firstToken))).isEmpty();
        var tokenRow = verificationTokens.findByUserId(userId).orElseThrow();
        assertThat(tokenRow.getTokenHash()).isEqualTo(hash(currentToken));
        assertThat(tokenRow.getExpiresAt()).isAfter(Instant.now());
        confirm(firstToken).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").isNotEmpty());

        confirm(currentToken).andExpect(status().isOk()).andExpect(jsonPath("$.message").isNotEmpty());
        assertThat(users.findByEmail(email).orElseThrow().isEmailVerified()).isTrue();
        assertThat(verificationTokens.findByUserId(userId)).isEmpty();
        confirm(currentToken).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").isNotEmpty());

        String orphanedToken = jwt.generateToken("deleted-account-" + email);
        String loginResponse = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + orphanedToken)
                        .content(loginBody(email, PASSWORD).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(get("/api/me").accept(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + json.readTree(loginResponse).get("token").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void overlappingSmtpFailuresPreserveTheLastDeliveredLink() throws Exception {
        register(registration()).andExpect(status().isCreated());
        ArgumentCaptor<SimpleMailMessage> firstEmail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(firstEmail.capture());
        String originalToken = extractToken(firstEmail.getValue());
        Long userId = users.findByEmail(email).orElseThrow().getId();
        Instant originalExpiry = verificationTokens.findByUserId(userId).orElseThrow().getExpiresAt();

        var waitingForDelivery = new CountDownLatch(2);
        var finishDeliveries = new CountDownLatch(1);
        var failedTokens = new ConcurrentLinkedQueue<String>();
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            failedTokens.add(extractToken(invocation.getArgument(0)));
            waitingForDelivery.countDown();
            assertThat(finishDeliveries.await(10, TimeUnit.SECONDS)).isTrue();
            throw new MailSendException("SMTP transport unavailable");
        }).when(mailSender).send(any(SimpleMailMessage.class));

        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> resend(email).andExpect(status().isOk()));
            var second = workers.submit(() -> resend(email).andExpect(status().isOk()));
            try {
                assertThat(waitingForDelivery.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(verificationTokens.findUserIdByTokenHash(hash(originalToken))).contains(userId);
            } finally {
                finishDeliveries.countDown();
            }
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }

        assertThat(failedTokens).hasSize(2).doesNotContain(originalToken);
        for (String failedToken : failedTokens) {
            confirm(failedToken).andExpect(status().isBadRequest());
        }
        assertThat(verificationTokens.findByUserId(userId).orElseThrow().getExpiresAt()).isEqualTo(originalExpiry);
        confirm(originalToken).andExpect(status().isOk());
        confirm(originalToken).andExpect(status().isBadRequest());
    }

    @Test
    void slowerSuccessfulResendCannotOverwriteAnAlreadyPublishedLink() throws Exception {
        register(registration()).andExpect(status().isCreated());
        var earlierDeliveryStarted = new CountDownLatch(1);
        var finishEarlierDelivery = new CountDownLatch(1);
        var resendTokens = new ConcurrentLinkedQueue<String>();
        doAnswer(invocation -> {
            resendTokens.add(extractToken(invocation.getArgument(0)));
            earlierDeliveryStarted.countDown();
            assertThat(finishEarlierDelivery.await(10, TimeUnit.SECONDS)).isTrue();
            return null;
        }).doAnswer(invocation -> {
            resendTokens.add(extractToken(invocation.getArgument(0)));
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));

        try (var workers = Executors.newSingleThreadExecutor()) {
            var earlier = workers.submit(() -> resend(email).andExpect(status().isOk()));
            try {
                assertThat(earlierDeliveryStarted.await(10, TimeUnit.SECONDS)).isTrue();
                resend(email).andExpect(status().isOk());
            } finally {
                finishEarlierDelivery.countDown();
            }
            earlier.get(10, TimeUnit.SECONDS);
        }

        assertThat(resendTokens).hasSize(2);
        confirm(resendTokens.remove()).andExpect(status().isBadRequest());
        confirm(resendTokens.remove()).andExpect(status().isOk());
    }

    @Test
    void invalidCredentialsReturnTheSameResponseForKnownAndUnknownAccounts() throws Exception {
        register(registration()).andExpect(status().isCreated());

        String response = login(email, "wrong-password")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Invalid credentials"))
                .andReturn().getResponse().getContentAsString();
        login("not-registered-" + email, PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEqualTo(response));
    }

    @Test
    void previouslyVerifiedWalkerCanSignInWithItsLegacyAddress() throws Exception {
        String legacyAddress = email.replace("@", "-");
        User account = users.save(User.builder().name("Legacy Walker")
                .email(legacyAddress)
                .password(passwords.encode(PASSWORD))
                .role(User.Role.WALKER)
                .emailVerified(true)
                .build());
        try {
            String submittedAddress = " " + legacyAddress.toUpperCase(Locale.ROOT) + " ";
            login(submittedAddress, "wrong-password").andExpect(status().isUnauthorized());
            String loginResponse = login(submittedAddress, PASSWORD)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.token").isNotEmpty())
                    .andReturn().getResponse().getContentAsString();
            String token = json.readTree(loginResponse).get("token").asText();
            mvc.perform(get("/api/me").accept(MediaType.APPLICATION_JSON)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").value(legacyAddress))
                    .andExpect(jsonPath("$.role").value("WALKER"));
        } finally {
            users.deleteById(account.getId());
        }
    }

    @Test
    void expiredVerificationHasTheSameSafeErrorAsAnUnknownToken() throws Exception {
        register(registration()).andExpect(status().isCreated());
        ArgumentCaptor<SimpleMailMessage> sentEmail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(sentEmail.capture());
        String token = extractToken(sentEmail.getValue());
        assertThat(jdbc.update("UPDATE email_verification_token SET expires_at = ? WHERE token_hash = ?",
                Timestamp.from(Instant.now().minus(Duration.ofHours(1))), hash(token))).isOne();

        String expiredResponse = confirm(token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        confirm("unrecognized-verification-token")
                .andExpect(status().isBadRequest())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEqualTo(expiredResponse));
        assertThat(expiredResponse).doesNotContain(token, hash(token));
        assertThat(users.findByEmail(email).orElseThrow().isEmailVerified()).isFalse();
        assertThat(verificationTokens.findUserIdByTokenHash(hash(token))).isEmpty();
    }

    private ObjectNode registration() {
        return json.createObjectNode().put("name", "Pet Owner").put("email", email).put("password", PASSWORD);
    }

    private ResultActions register(ObjectNode body) throws Exception {
        return postJson("/api/auth/register", body);
    }

    private ResultActions login(String address, String password) throws Exception {
        return postJson("/api/auth/login", loginBody(address, password));
    }

    private ObjectNode loginBody(String address, String password) {
        return json.createObjectNode().put("email", address).put("password", password);
    }

    private ResultActions resend(String address) throws Exception {
        return postJson("/api/auth/resend-verification", json.createObjectNode().put("email", address));
    }

    private ResultActions confirm(String token) throws Exception {
        return mvc.perform(get("/api/auth/verify-email").param("token", token).accept(MediaType.APPLICATION_JSON));
    }

    private ResultActions postJson(String path, ObjectNode body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON).content(body.toString()));
    }

    private static String extractToken(SimpleMailMessage message) {
        var match = TOKEN_IN_EMAIL.matcher(message.getText());
        assertThat(match.find()).as("verification link was included in the email").isTrue();
        return match.group(1);
    }

    private static String hash(String token) throws Exception {
        byte[] bytes = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(bytes);
    }
}
