package com.example.pettracker.service;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class EmailAddressValidator {
    private EmailAddressValidator() {
    }

    public static String requireValid(String email) {
        String normalized = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
        if (normalized.length() <= 255 && normalized.contains("@")) {
            try {
                InternetAddress address = new InternetAddress(normalized, true);
                address.validate();
                if (normalized.equals(address.getAddress())) {
                    return normalized;
                }
            } catch (AddressException ignored) {
                // Report the same message for every malformed address.
            }
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid email address is required");
    }
}
