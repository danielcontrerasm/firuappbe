package com.example.pettracker.config;

import com.example.pettracker.repository.UserRepository;
import com.example.pettracker.security.JwtProvider;
import io.jsonwebtoken.JwtException;
import java.security.Principal;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/** SockJS opens a public HTTP connection. Authenticate the STOMP session before subscribing. */
@Component
public class AlertChannelInterceptor implements ChannelInterceptor {
    private static final String TOPIC = "/topic/alerts/";
    private final JwtProvider jwt;
    private final UserRepository users;

    public AlertChannelInterceptor(JwtProvider jwt, UserRepository users) {
        this.jwt = jwt;
        this.users = users;
    }

    private record Owner(Long id, String email) implements Principal {
        @Override public String getName() { return id.toString(); }
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor headers = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (headers == null) return message;
        StompCommand command = headers.getCommand();
        if (command == StompCommand.CONNECT || command == StompCommand.STOMP) {
            String bearer = headers.getFirstNativeHeader(HttpHeaders.AUTHORIZATION);
            headers.removeNativeHeader(HttpHeaders.AUTHORIZATION);
            headers.setUser(authenticate(bearer));
        } else if (command == StompCommand.SUBSCRIBE) {
            if (!(headers.getUser() instanceof Owner owner)) throw denied();
            String destination = TOPIC + owner.id();
            // Previously installed clients use the email from JWT sub.
            if ((TOPIC + owner.email()).equals(headers.getDestination())) {
                headers.setDestination(destination);
            } else if (!destination.equals(headers.getDestination())) {
                throw denied();
            }
        } else if (command == StompCommand.SEND) {
            // The only broker destinations are server-published notifications.
            throw denied();
        }
        return message;
    }

    private Owner authenticate(String bearer) {
        if (bearer == null || !bearer.startsWith("Bearer ")) throw denied();
        try {
            String email = jwt.getSubject(bearer.substring(7));
            if (email == null || email.isBlank()) throw denied();
            return users.findByEmail(email)
                    .map(user -> new Owner(user.getId(), user.getEmail()))
                    .orElseThrow(AlertChannelInterceptor::denied);
        } catch (JwtException | IllegalArgumentException ex) {
            throw denied();
        }
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Acceso denegado al canal de alertas");
    }
}
