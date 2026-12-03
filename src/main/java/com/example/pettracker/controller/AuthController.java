package com.example.pettracker.controller;

import com.example.pettracker.dto.AuthDTOs.LoginRequest;
import com.example.pettracker.dto.AuthDTOs.RegisterRequest;
import com.example.pettracker.dto.AuthDTOs.ResendVerificationRequest;
import com.example.pettracker.dto.AuthDTOs.TokenResponse;
import com.example.pettracker.entity.User;
import com.example.pettracker.security.JwtProvider;
import com.example.pettracker.service.EmailAddressValidator;
import com.example.pettracker.service.UserService;
import com.example.pettracker.service.LoginDemoDataService;
import com.example.pettracker.service.EmailVerificationService;
import com.example.pettracker.dto.AuthDTOs.MessageResponse;
import com.example.pettracker.dto.AuthDTOs.EmailActionResponse;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserService userService;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;
    private final LoginDemoDataService loginDemoDataService;
    private final EmailVerificationService emailVerificationService;

    public AuthController(
            UserService userService,
            PasswordEncoder passwordEncoder,
            JwtProvider jwtProvider,
            LoginDemoDataService loginDemoDataService,
            EmailVerificationService emailVerificationService) {
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
        this.jwtProvider = jwtProvider;
        this.loginDemoDataService = loginDemoDataService;
        this.emailVerificationService = emailVerificationService;
    }

    @PostMapping("/register")
    public ResponseEntity<EmailActionResponse> register(@RequestBody RegisterRequest request) {
        String email = EmailAddressValidator.requireValid(request.getEmail());
        String name = request.getName() == null ? "" : request.getName().strip();
        if (name.isEmpty() || name.length() > 255) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name must have between 1 and 255 characters");
        }
        String password = request.getPassword();
        if (password == null || password.isBlank() || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password is required and must be at most 72 bytes");
        }
        String phone = request.getPhone();
        if (phone != null && phone.length() > 255) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Phone must be at most 255 characters");
        }
        if (userService.findByEmail(email).isPresent()) {
            throw registrationConflict();
        }

        User user = User.builder()
                .name(name)
                .email(email)
                .password(passwordEncoder.encode(password))
                .phone(phone)
                .role(User.Role.USER)
                .plan(request.getPlan() == null ? User.Plan.BASIC : request.getPlan())
                .emailVerified(false)
                .build();

        User saved;
        try {
            saved = userService.save(user);
        } catch (DataIntegrityViolationException exception) {
            if (userService.findByEmail(email).isPresent()) {
                throw registrationConflict();
            }
            throw exception;
        }
        boolean emailSent = emailVerificationService.sendVerificationEmail(saved);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new EmailActionResponse(emailSent, emailSent
                        ? "Account created. Check your inbox and spam folder for the confirmation link."
                        : "Account created, but we could not send the confirmation email. Please try Resend confirmation email before signing in."));
    }

    @GetMapping("/verify-email")
    public ResponseEntity<MessageResponse> verifyEmail(@RequestParam String token) {
        emailVerificationService.verify(token);
        return ResponseEntity.ok(new MessageResponse("Email verified. You can now sign in."));
    }

    @PostMapping("/resend-verification")
    public ResponseEntity<MessageResponse> resendVerification(@RequestBody ResendVerificationRequest request) {
        userService.findByEmail(EmailAddressValidator.requireValid(request.email()))
                .filter(user -> !user.isEmailVerified())
                .ifPresent(emailVerificationService::sendVerificationEmail);
        return ResponseEntity.ok(new MessageResponse(
                "If the address is eligible, a confirmation email will be sent. Check your inbox and spam folder."));
    }

    @PostMapping("/login")
    public TokenResponse login(@RequestBody LoginRequest request) {
        String email = request.getEmail();
        if (email == null || email.isBlank()) {
            throw invalidCredentials();
        }
        User user = userService.findByEmail(email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(this::invalidCredentials);

        String password = request.getPassword();
        if (password == null || password.isBlank() || !passwordEncoder.matches(password, user.getPassword())) {
            throw invalidCredentials();
        }
        if (!user.isEmailVerified()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Please verify your email before signing in");
        }

        loginDemoDataService.seedForLogin(user);
        return new TokenResponse(jwtProvider.generateToken(user.getEmail()));
    }

    private ResponseStatusException registrationConflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Unable to create an account with these details");
    }

    private ResponseStatusException invalidCredentials() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
    }
}
