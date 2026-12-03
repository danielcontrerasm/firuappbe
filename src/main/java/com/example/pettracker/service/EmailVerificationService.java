package com.example.pettracker.service;

import com.example.pettracker.entity.EmailVerificationToken;
import com.example.pettracker.entity.User;
import com.example.pettracker.repository.EmailVerificationTokenRepository;
import com.example.pettracker.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class EmailVerificationService {
    private static final String INVALID_LINK = "Verification link is invalid or expired";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private final EmailVerificationTokenRepository tokenRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final String verificationBaseUrl;
    private final TransactionTemplate transactions;

    public EmailVerificationService(
            EmailVerificationTokenRepository tokenRepository,
            UserRepository userRepository,
            NotificationService notificationService,
            PlatformTransactionManager transactionManager,
            @Value("${app.verification-base-url:http://localhost:8080}") String verificationBaseUrl) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.verificationBaseUrl = verificationBaseUrl;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public boolean sendVerificationEmail(User user) {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String link = UriComponentsBuilder.fromUriString(verificationBaseUrl)
                .path("/api/auth/verify-email")
                .queryParam("token", token)
                .build()
                .toUriString();
        VerificationRecipient recipient = transactions.execute(status -> prepareDelivery(user.getId()));
        if (recipient == null) {
            return false;
        }
        boolean sent = notificationService.sendEmail(
                recipient.email(),
                "Confirm your FiruApp email",
                "Hi " + (recipient.name() == null ? "there" : recipient.name())
                        + ",\n\nConfirm your email by opening this link within 24 hours:\n" + link
                        + "\n\nIf you did not create this account, you can ignore this email.");
        if (!sent) {
            return false;
        }

        String tokenHash = hash(token);
        return Boolean.TRUE.equals(transactions.execute(status -> publishToken(recipient, tokenHash)));
    }

    private VerificationRecipient prepareDelivery(Long userId) {
        User user = userRepository.findByIdForUpdate(userId).orElse(null);
        if (user == null || user.isEmailVerified()) {
            return null;
        }

        String currentTokenHash = tokenRepository.findByUserId(userId)
                .map(EmailVerificationToken::getTokenHash)
                .orElse(null);
        return new VerificationRecipient(userId, user.getName(), user.getEmail(), currentTokenHash);
    }

    private boolean publishToken(VerificationRecipient recipient, String tokenHash) {
        User user = userRepository.findByIdForUpdate(recipient.userId()).orElse(null);
        if (user == null || user.isEmailVerified() || !recipient.email().equals(user.getEmail())) {
            return false;
        }

        EmailVerificationToken verificationToken = tokenRepository.findByUserId(recipient.userId())
                .orElseGet(EmailVerificationToken::new);
        // Another successful delivery may have replaced the token while SMTP was in progress.
        String currentTokenHash = verificationToken.getTokenHash();
        if (currentTokenHash != null && !currentTokenHash.equals(recipient.currentTokenHash())) {
            return false;
        }

        verificationToken.setUser(user);
        verificationToken.setTokenHash(tokenHash);
        verificationToken.setExpiresAt(Instant.now().plus(24, ChronoUnit.HOURS));
        tokenRepository.save(verificationToken);
        return true;
    }

    public void verify(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException(INVALID_LINK);
        }
        String tokenHash = hash(rawToken);
        if (!Boolean.TRUE.equals(transactions.execute(status -> consumeToken(tokenHash)))) {
            throw new IllegalArgumentException(INVALID_LINK);
        }
    }

    private boolean consumeToken(String tokenHash) {
        Long userId = tokenRepository.findUserIdByTokenHash(tokenHash).orElse(null);
        if (userId == null) {
            return false;
        }
        User user = userRepository.findByIdForUpdate(userId).orElse(null);
        if (user == null) {
            return false;
        }

        // Resolve the token again under the same user lock taken by resend.
        EmailVerificationToken token = tokenRepository.findByUserId(userId).orElse(null);
        if (token == null || !tokenHash.equals(token.getTokenHash())) {
            return false;
        }
        tokenRepository.delete(token);
        if (!token.getExpiresAt().isAfter(Instant.now())) {
            return false;
        }
        user.setEmailVerified(true);
        return true;
    }

    private String hash(String value) {
        try {
            return Base64.getEncoder().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private record VerificationRecipient(Long userId, String name, String email, String currentTokenHash) {
    }
}
