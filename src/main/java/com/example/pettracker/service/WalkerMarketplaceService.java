package com.example.pettracker.service;

import com.example.pettracker.dto.WalkerMarketplaceDtos.AdminWalkerUpsertRequest;
import com.example.pettracker.dto.WalkerMarketplaceDtos.CurrentUserResponse;
import com.example.pettracker.dto.WalkerMarketplaceDtos.DogWalkResponse;
import com.example.pettracker.dto.WalkerMarketplaceDtos.WalkDecisionRequest;
import com.example.pettracker.dto.WalkerMarketplaceDtos.WalkMessageRequest;
import com.example.pettracker.dto.WalkerMarketplaceDtos.WalkMessageResponse;
import com.example.pettracker.dto.WalkerMarketplaceDtos.WalkPositionRequest;
import com.example.pettracker.dto.WalkerMarketplaceDtos.WalkPositionResponse;
import com.example.pettracker.dto.WalkerMarketplaceDtos.WalkQuoteRequest;
import com.example.pettracker.dto.WalkerMarketplaceDtos.WalkRequestCreateRequest;
import com.example.pettracker.dto.WalkerMarketplaceDtos.WalkRequestResponse;
import com.example.pettracker.dto.WalkerMarketplaceDtos.WalkStopRequest;
import com.example.pettracker.dto.WalkerMarketplaceDtos.WalkStopResponse;
import com.example.pettracker.dto.WalkerMarketplaceDtos.WalkerApplicationRequest;
import com.example.pettracker.dto.WalkerMarketplaceDtos.WalkerCardResponse;
import com.example.pettracker.entity.DogWalk;
import com.example.pettracker.entity.DogWalkPosition;
import com.example.pettracker.entity.DogWalkStop;
import com.example.pettracker.entity.DogWalkerProfile;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.User;
import com.example.pettracker.entity.WalkMessage;
import com.example.pettracker.entity.WalkRequest;
import com.example.pettracker.repository.DogWalkPositionRepository;
import com.example.pettracker.repository.DogWalkRepository;
import com.example.pettracker.repository.DogWalkStopRepository;
import com.example.pettracker.repository.DogWalkerProfileRepository;
import com.example.pettracker.repository.PetRepository;
import com.example.pettracker.repository.UserRepository;
import com.example.pettracker.repository.WalkMessageRepository;
import com.example.pettracker.repository.WalkRequestRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
@Slf4j
public class WalkerMarketplaceService {
    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int DEFAULT_POSITION_PAGE_SIZE = 500;
    private static final int MAX_PAGE_SIZE = 200;
    private static final int MAX_POSITION_PAGE_SIZE = 2_000;

    private final DogWalkerProfileRepository dogWalkerProfileRepository;
    private final WalkRequestRepository walkRequestRepository;
    private final WalkMessageRepository walkMessageRepository;
    private final DogWalkRepository dogWalkRepository;
    private final DogWalkPositionRepository dogWalkPositionRepository;
    private final DogWalkStopRepository dogWalkStopRepository;
    private final UserRepository userRepository;
    private final PetRepository petRepository;
    private final CurrentUserService currentUserService;
    private final PasswordEncoder passwordEncoder;

    public WalkerMarketplaceService(
            DogWalkerProfileRepository dogWalkerProfileRepository,
            WalkRequestRepository walkRequestRepository,
            WalkMessageRepository walkMessageRepository,
            DogWalkRepository dogWalkRepository,
            DogWalkPositionRepository dogWalkPositionRepository,
            DogWalkStopRepository dogWalkStopRepository,
            UserRepository userRepository,
            PetRepository petRepository,
            CurrentUserService currentUserService,
            PasswordEncoder passwordEncoder) {
        this.dogWalkerProfileRepository = dogWalkerProfileRepository;
        this.walkRequestRepository = walkRequestRepository;
        this.walkMessageRepository = walkMessageRepository;
        this.dogWalkRepository = dogWalkRepository;
        this.dogWalkPositionRepository = dogWalkPositionRepository;
        this.dogWalkStopRepository = dogWalkStopRepository;
        this.userRepository = userRepository;
        this.petRepository = petRepository;
        this.currentUserService = currentUserService;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public List<WalkerCardResponse> listPublicWalkers() {
        return listPublicWalkers(0, DEFAULT_PAGE_SIZE);
    }

    @Transactional(readOnly = true)
    public List<WalkerCardResponse> listPublicWalkers(int page, int size) {
        return dogWalkerProfileRepository
                .findByApprovalStatusAndActiveTrueOrderByCreatedAtDesc(
                        DogWalkerProfile.ApprovalStatus.APPROVED,
                        pageRequest(page, size, MAX_PAGE_SIZE)
                )
                .stream()
                .map(this::toWalkerCard)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<WalkerCardResponse> listAllWalkers() {
        return listAllWalkers(0, DEFAULT_PAGE_SIZE);
    }

    @Transactional(readOnly = true)
    public List<WalkerCardResponse> listAllWalkers(int page, int size) {
        return dogWalkerProfileRepository.findAllByOrderByCreatedAtDesc(pageRequest(page, size, MAX_PAGE_SIZE)).stream()
                .map(this::toWalkerCard)
                .toList();
    }

    public WalkerCardResponse createWalkerApplication(WalkerApplicationRequest request) {
        String email = EmailAddressValidator.requireValid(request.getEmail());
        validateNewUser(email, request.getPassword());

        User user = userRepository.save(User.builder()
                .name(request.getName())
                .email(email)
                .password(passwordEncoder.encode(request.getPassword()))
                .phone(request.getPhone())
                .role(User.Role.WALKER)
                .build());

        DogWalkerProfile profile = dogWalkerProfileRepository.save(DogWalkerProfile.builder()
                .user(user)
                .bio(request.getBio())
                .neighborhood(request.getNeighborhood())
                .experienceYears(request.getExperienceYears())
                .basePrice(request.getBasePrice())
                .priceNotes(request.getPriceNotes())
                .services(request.getServices())
                .availability(request.getAvailability())
                .active(Boolean.TRUE)
                .approvalStatus(DogWalkerProfile.ApprovalStatus.PENDING)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build());

        return toWalkerCard(profile);
    }

    public WalkerCardResponse createWalkerByAdmin(AdminWalkerUpsertRequest request) {
        String email = normalizeEmail(request.getEmail());
        validateNewUser(email, request.getPassword());

        User user = userRepository.save(User.builder()
                .name(request.getName())
                .email(email)
                .password(passwordEncoder.encode(request.getPassword()))
                .phone(request.getPhone())
                .role(User.Role.WALKER)
                .build());

        DogWalkerProfile profile = dogWalkerProfileRepository.save(DogWalkerProfile.builder()
                .user(user)
                .bio(request.getBio())
                .neighborhood(request.getNeighborhood())
                .experienceYears(request.getExperienceYears())
                .basePrice(request.getBasePrice())
                .priceNotes(request.getPriceNotes())
                .services(request.getServices())
                .availability(request.getAvailability())
                .active(request.getActive() == null ? Boolean.TRUE : request.getActive())
                .approvalStatus(request.getApprovalStatus() == null
                        ? DogWalkerProfile.ApprovalStatus.APPROVED
                        : request.getApprovalStatus())
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build());
        return toWalkerCard(profile);
    }

    public WalkerCardResponse updateWalkerByAdmin(Long profileId, AdminWalkerUpsertRequest request) {
        DogWalkerProfile profile = findWalkerProfile(profileId);
        User user = profile.getUser();

        if (request.getName() != null && !request.getName().isBlank()) {
            user.setName(request.getName());
        }
        if (request.getEmail() != null && !request.getEmail().isBlank()) {
            String email = normalizeEmail(request.getEmail());
            if (!email.equalsIgnoreCase(user.getEmail())) {
                userRepository.findByEmail(email).ifPresent(existing -> {
                    throw new RuntimeException("User already exists with email: " + email);
                });
                user.setEmail(email);
            }
        }
        if (request.getPassword() != null && !request.getPassword().isBlank()) {
            user.setPassword(passwordEncoder.encode(request.getPassword()));
        }
        if (request.getPhone() != null) {
            user.setPhone(request.getPhone());
        }
        user.setRole(User.Role.WALKER);
        userRepository.save(user);

        profile.setBio(request.getBio());
        profile.setNeighborhood(request.getNeighborhood());
        profile.setExperienceYears(request.getExperienceYears());
        profile.setBasePrice(request.getBasePrice());
        profile.setPriceNotes(request.getPriceNotes());
        profile.setServices(request.getServices());
        profile.setAvailability(request.getAvailability());
        profile.setActive(request.getActive() == null ? profile.getActive() : request.getActive());
        profile.setApprovalStatus(request.getApprovalStatus() == null ? profile.getApprovalStatus() : request.getApprovalStatus());
        profile.setUpdatedAt(Instant.now());

        return toWalkerCard(dogWalkerProfileRepository.save(profile));
    }

    public void deleteWalkerByAdmin(Long profileId) {
        DogWalkerProfile profile = findWalkerProfile(profileId);
        try {
            dogWalkerProfileRepository.delete(profile);
            userRepository.delete(profile.getUser());
            userRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot delete a walker account with related records", exception);
        }
    }

    @Transactional(readOnly = true)
    public CurrentUserResponse currentUser(Authentication authentication) {
        User user = currentUserService.require(authentication);
        Long walkerProfileId = dogWalkerProfileRepository.findByUserId(user.getId())
                .map(DogWalkerProfile::getId)
                .orElse(null);
        return new CurrentUserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getPhone(),
                user.getRole(),
                user.getPlan(),
                walkerProfileId
        );
    }

    @Transactional(readOnly = true)
    public WalkerCardResponse getMyWalkerProfile(Authentication authentication) {
        User current = currentUserService.require(authentication);
        return dogWalkerProfileRepository.findByUserId(current.getId())
                .map(this::toWalkerCard)
                .orElse(null);
    }

    public WalkRequestResponse createWalkRequest(Authentication authentication, WalkRequestCreateRequest request) {
        User owner = currentUserService.require(authentication);
        DogWalkerProfile walkerProfile = findWalkerProfile(request.getWalkerProfileId());
        if (!Boolean.TRUE.equals(walkerProfile.getActive())
                || walkerProfile.getApprovalStatus() != DogWalkerProfile.ApprovalStatus.APPROVED) {
            throw new RuntimeException("Walker is not available for requests");
        }

        Pet pet = null;
        if (request.getPetId() != null) {
            pet = petRepository.findById(request.getPetId())
                    .orElseThrow(() -> new RuntimeException("Pet not found"));
            if (pet.getOwner() == null || !pet.getOwner().getId().equals(owner.getId())) {
                throw new RuntimeException("Pet does not belong to current user");
            }
        }

        Integer durationMinutes = request.getDurationMinutes();
        if (durationMinutes != null && durationMinutes <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La duración debe ser mayor que cero");
        }
        if (pet != null && durationMinutes == null) {
            durationMinutes = WalkRequest.DEFAULT_DURATION_MINUTES;
        }
        WalkRequest walkRequest = walkRequestRepository.save(WalkRequest.builder()
                .owner(owner)
                .walkerProfile(walkerProfile)
                .pet(pet)
                .requestedStart(request.getRequestedStart())
                .durationMinutes(durationMinutes)
                .ownerBudget(request.getOwnerBudget())
                .serviceAddress(request.getServiceAddress())
                .notes(request.getNotes())
                .status(WalkRequest.Status.PENDING)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build());

        if (request.getNotes() != null && !request.getNotes().isBlank()) {
            walkMessageRepository.save(WalkMessage.builder()
                    .walkRequest(walkRequest)
                    .sender(owner)
                    .body(request.getNotes())
                    .createdAt(Instant.now())
                    .build());
        }

        return toWalkRequestResponse(walkRequest);
    }

    @Transactional(readOnly = true)
    public List<WalkRequestResponse> listMyWalkRequests(Authentication authentication) {
        return listMyWalkRequests(authentication, 0, DEFAULT_PAGE_SIZE);
    }

    @Transactional(readOnly = true)
    public List<WalkRequestResponse> listMyWalkRequests(Authentication authentication, int page, int size) {
        User current = currentUserService.require(authentication);
        List<WalkRequest> requests;
        if (current.getRole() == User.Role.ADMIN) {
            requests = walkRequestRepository.findAllByOrderByCreatedAtDesc(
                    pageRequest(page, size, MAX_PAGE_SIZE)
            );
        } else if (current.getRole() == User.Role.WALKER) {
            requests = walkRequestRepository.findByWalkerProfileUserIdOrderByCreatedAtDesc(
                    current.getId(),
                    pageRequest(page, size, MAX_PAGE_SIZE)
            );
        } else {
            requests = walkRequestRepository.findByOwnerIdOrderByCreatedAtDesc(
                    current.getId(),
                    pageRequest(page, size, MAX_PAGE_SIZE)
            );
        }
        return toWalkRequestResponses(requests);
    }

    @Transactional(readOnly = true)
    public WalkRequestResponse getWalkRequest(Authentication authentication, Long walkRequestId) {
        User current = currentUserService.require(authentication);
        WalkRequest walkRequest = findWalkRequest(walkRequestId);
        assertRequestAccess(current, walkRequest);
        return toWalkRequestResponse(walkRequest);
    }

    public WalkRequestResponse quoteWalkRequest(Authentication authentication, Long walkRequestId, WalkQuoteRequest request) {
        User current = currentUserService.require(authentication);
        WalkRequest walkRequest = lockWalkRequest(walkRequestId);
        assertWalkerOwnsRequest(current, walkRequest);

        WalkRequest.Status status = request.getStatus() == null ? WalkRequest.Status.NEGOTIATING : request.getStatus();
        if (status != WalkRequest.Status.NEGOTIATING && status != WalkRequest.Status.REJECTED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El paseador puede cotizar o rechazar la solicitud");
        }
        if (status == WalkRequest.Status.REJECTED && walkRequest.getStatus() == status) {
            return toWalkRequestResponse(walkRequest);
        }
        if (!isAwaitingDecision(walkRequest)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La solicitud ya no admite cotizaciones");
        }
        walkRequest.setWalkerQuotedPrice(request.getWalkerQuotedPrice());
        walkRequest.setStatus(status);
        walkRequest.setUpdatedAt(Instant.now());
        return toWalkRequestResponse(walkRequestRepository.save(walkRequest));
    }

    public WalkRequestResponse decideWalkRequest(Authentication authentication, Long walkRequestId, WalkDecisionRequest request) {
        User current = currentUserService.require(authentication);
        WalkRequest walkRequest = lockWalkRequest(walkRequestId);
        assertOwnerOwnsRequest(current, walkRequest);

        WalkRequest.Status status = request.getStatus();
        if (status != WalkRequest.Status.ACCEPTED && status != WalkRequest.Status.REJECTED
                && status != WalkRequest.Status.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Decisión de paseo inválida");
        }
        if (status == WalkRequest.Status.ACCEPTED && !current.getId().equals(walkRequest.getOwner().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo el dueño puede confirmar el paseo");
        }
        WalkRequest.Status previous = walkRequest.getStatus();
        if (previous == status && (status != WalkRequest.Status.ACCEPTED || walkRequest.getOwnerConfirmedAt() != null)) {
            return toWalkRequestResponse(walkRequest);
        }
        if (!isAwaitingDecision(walkRequest) && previous != WalkRequest.Status.ACCEPTED
                && !(previous == WalkRequest.Status.IN_PROGRESS && status == WalkRequest.Status.CANCELLED)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La solicitud ya no admite esta decisión");
        }

        Instant now = Instant.now();
        if (status == WalkRequest.Status.ACCEPTED) {
            if (dogWalkRepository.findByWalkRequestId(walkRequestId).isPresent()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "El paseo ya se inició");
            }
            walkRequest.setOwnerConfirmedAt(now);
        } else {
            dogWalkRepository.findByWalkRequestId(walkRequestId)
                    .filter(walk -> walk.getStatus() == DogWalk.Status.IN_PROGRESS)
                    .ifPresent(walk -> {
                        walk.setStatus(DogWalk.Status.CANCELLED);
                        walk.setPausedAt(null);
                        walk.setCompletedAt(now);
                    });
        }

        walkRequest.setStatus(status);
        walkRequest.setUpdatedAt(now);
        return toWalkRequestResponse(walkRequestRepository.save(walkRequest));
    }

    public WalkMessageResponse addMessage(Authentication authentication, Long walkRequestId, WalkMessageRequest request) {
        User current = currentUserService.require(authentication);
        WalkRequest walkRequest = lockWalkRequest(walkRequestId);
        assertRequestAccess(current, walkRequest);

        if (request.getBody() == null || request.getBody().isBlank()) {
            throw new RuntimeException("Message body is required");
        }

        WalkMessage message = walkMessageRepository.save(WalkMessage.builder()
                .walkRequest(walkRequest)
                .sender(current)
                .body(request.getBody())
                .createdAt(Instant.now())
                .build());
        walkRequest.setUpdatedAt(Instant.now());
        walkRequestRepository.save(walkRequest);
        return toWalkMessageResponse(message);
    }

    @Transactional(readOnly = true)
    public List<WalkMessageResponse> listMessages(Authentication authentication, Long walkRequestId) {
        return listMessages(authentication, walkRequestId, 0, DEFAULT_PAGE_SIZE);
    }

    @Transactional(readOnly = true)
    public List<WalkMessageResponse> listMessages(Authentication authentication, Long walkRequestId, int page, int size) {
        User current = currentUserService.require(authentication);
        WalkRequest walkRequest = findWalkRequest(walkRequestId);
        assertRequestAccess(current, walkRequest);
        return walkMessageRepository.findByWalkRequestIdOrderByCreatedAtAsc(
                        walkRequestId,
                        pageRequest(page, size, MAX_PAGE_SIZE)
                )
                .stream()
                .map(this::toWalkMessageResponse)
                .toList();
    }

    public DogWalkResponse startWalk(Authentication authentication, Long walkRequestId) {
        User current = currentUserService.require(authentication);
        WalkRequest walkRequest = lockWalkRequest(walkRequestId);
        assertWalkerOwnsRequest(current, walkRequest);

        Optional<DogWalk> existing = dogWalkRepository.findByWalkRequestId(walkRequestId);
        if (existing.isPresent() && walkRequest.getStatus() == WalkRequest.Status.IN_PROGRESS
                && existing.get().getStatus() == DogWalk.Status.IN_PROGRESS) {
            return toDogWalkResponse(existing.get());
        }
        if (walkRequest.getStatus() != WalkRequest.Status.ACCEPTED || existing.isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Solo se puede iniciar un paseo aceptado y sin iniciar");
        }
        if (walkRequest.getPet() != null) {
            Long petId = walkRequest.getPet().getId();
            petRepository.findForWalkUpdate(petId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Mascota no encontrada"));
            if (dogWalkRepository.findFirstByPetIdAndStatusOrderByIdDesc(petId, DogWalk.Status.IN_PROGRESS).isPresent()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "La mascota ya tiene un paseo en curso");
            }
        }
        Instant now = Instant.now();
        DogWalk dogWalk = DogWalk.builder()
                .walkRequest(walkRequest)
                .owner(walkRequest.getOwner())
                .walkerProfile(walkRequest.getWalkerProfile())
                .pet(walkRequest.getPet())
                .agreedPrice(walkRequest.getWalkerQuotedPrice() != null
                        ? walkRequest.getWalkerQuotedPrice()
                        : walkRequest.getOwnerBudget())
                .startedAt(now)
                .status(DogWalk.Status.IN_PROGRESS)
                .build();
        DogWalk saved = dogWalkRepository.save(dogWalk);

        walkRequest.setStatus(WalkRequest.Status.IN_PROGRESS);
        walkRequest.setUpdatedAt(now);
        walkRequestRepository.save(walkRequest);
        return toDogWalkResponse(saved);
    }

    public DogWalkResponse setWalkPaused(Authentication authentication, Long dogWalkId, boolean paused) {
        DogWalk walk = lockAssignedWalk(authentication, dogWalkId);
        requireActive(walk);
        if ((walk.getPausedAt() != null) != paused) {
            Instant now = Instant.now();
            walk.setPausedAt(paused ? now : null);
            walk.getWalkRequest().setUpdatedAt(now);
        }
        return toDogWalkResponse(walk);
    }

    public WalkStopResponse addWalkStop(Authentication authentication, Long dogWalkId, WalkStopRequest request) {
        DogWalk walk = lockAssignedWalk(authentication, dogWalkId);
        String note = request.note() == null ? "" : request.note().strip();
        if (note.isEmpty() || note.length() > 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La nota debe tener entre 1 y 1000 caracteres");
        }
        Double latitude = request.latitude();
        Double longitude = request.longitude();
        if ((latitude == null) != (longitude == null) || (latitude != null &&
                (!Double.isFinite(latitude) || Math.abs(latitude) > 90
                        || !Double.isFinite(longitude) || Math.abs(longitude) > 180))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Coordenadas de parada inválidas");
        }
        String key = request.clientRequestId();
        if (key != null) {
            if (key.isBlank() || key.length() > 64) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identificador de parada inválido");
            }
            // A successful response may have been lost before the walk ended.
            var previous = dogWalkStopRepository.findByDogWalkIdAndClientRequestId(dogWalkId, key);
            if (previous.isPresent()) {
                DogWalkStop stop = previous.get();
                if (!note.equals(stop.getNote()) || !Objects.equals(latitude, stop.getLatitude())
                        || !Objects.equals(longitude, stop.getLongitude())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "La parada ya se registró con otros datos");
                }
                return toWalkStopResponse(stop);
            }
        }
        requireActive(walk);
        DogWalkStop stop = dogWalkStopRepository.save(DogWalkStop.builder()
                .dogWalk(walk).clientRequestId(key).note(note).latitude(latitude).longitude(longitude)
                .recordedAt(Instant.now()).build());
        return toWalkStopResponse(stop);
    }

    public DogWalkResponse completeWalk(Authentication authentication, Long dogWalkId) {
        DogWalk dogWalk = lockAssignedWalk(authentication, dogWalkId);
        WalkRequest walkRequest = dogWalk.getWalkRequest();
        if (dogWalk.getStatus() == DogWalk.Status.COMPLETED && walkRequest.getStatus() == WalkRequest.Status.COMPLETED) {
            return toDogWalkResponse(dogWalk);
        }
        requireActive(dogWalk);
        Instant now = Instant.now();
        dogWalk.setStatus(DogWalk.Status.COMPLETED);
        dogWalk.setPausedAt(null);
        dogWalk.setCompletedAt(now);
        DogWalk saved = dogWalkRepository.save(dogWalk);

        walkRequest.setStatus(WalkRequest.Status.COMPLETED);
        walkRequest.setUpdatedAt(now);
        walkRequestRepository.save(walkRequest);

        return toDogWalkResponse(saved);
    }

    public WalkPositionResponse addWalkPosition(Authentication authentication, Long dogWalkId, WalkPositionRequest request) {
        DogWalk dogWalk = lockAssignedWalk(authentication, dogWalkId);
        requireActive(dogWalk);
        if (dogWalk.getPausedAt() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Reanuda el paseo antes de enviar la posición");
        }

        DogWalkPosition position = dogWalkPositionRepository.save(DogWalkPosition.builder()
                .dogWalk(dogWalk)
                .latitude(request.getLatitude())
                .longitude(request.getLongitude())
                .recordedAt(Instant.now())
                .build());
        return toWalkPositionResponse(position);
    }

    @Transactional(readOnly = true)
    public DogWalkResponse getDogWalk(Authentication authentication, Long dogWalkId) {
        User current = currentUserService.require(authentication);
        DogWalk dogWalk = findDogWalk(dogWalkId);
        assertDogWalkAccess(current, dogWalk);
        List<WalkStopResponse> stops = dogWalkStopRepository.findByDogWalkIdOrderByIdAsc(dogWalkId)
                .stream().map(this::toWalkStopResponse).toList();
        return toDogWalkResponse(dogWalk, stops);
    }

    @Transactional(readOnly = true)
    public List<DogWalkResponse> listMyDogWalks(Authentication authentication) {
        return listMyDogWalks(authentication, 0, DEFAULT_PAGE_SIZE);
    }

    @Transactional(readOnly = true)
    public List<DogWalkResponse> listMyDogWalks(Authentication authentication, int page, int size) {
        User current = currentUserService.require(authentication);
        List<DogWalk> dogWalks;
        if (current.getRole() == User.Role.ADMIN) {
            dogWalks = dogWalkRepository.findAllByOrderByStartedAtDesc(
                    pageRequest(page, size, MAX_PAGE_SIZE)
            );
        } else if (current.getRole() == User.Role.WALKER) {
            dogWalks = dogWalkRepository.findForWalkerOrDirectOwner(
                    current.getId(),
                    pageRequest(page, size, MAX_PAGE_SIZE)
            );
        } else {
            dogWalks = dogWalkRepository.findByOwnerIdOrderByStartedAtDesc(
                    current.getId(),
                    pageRequest(page, size, MAX_PAGE_SIZE)
            );
        }
        return toDogWalkResponses(dogWalks);
    }

    @Transactional(readOnly = true)
    public List<WalkPositionResponse> listWalkPositions(Authentication authentication, Long dogWalkId) {
        return listWalkPositions(authentication, dogWalkId, 0, DEFAULT_POSITION_PAGE_SIZE);
    }

    @Transactional(readOnly = true)
    public List<WalkPositionResponse> listWalkPositions(Authentication authentication, Long dogWalkId, int page, int size) {
        User current = currentUserService.require(authentication);
        DogWalk dogWalk = findDogWalk(dogWalkId);
        assertDogWalkAccess(current, dogWalk);
        return dogWalkPositionRepository.findByDogWalkIdOrderByRecordedAtAsc(
                        dogWalkId,
                        pageRequest(page, size, MAX_POSITION_PAGE_SIZE)
                )
                .stream()
                .map(this::toWalkPositionResponse)
                .toList();
    }

    private PageRequest pageRequest(int page, int size, int maxSize) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), maxSize);
        return PageRequest.of(safePage, safeSize);
    }

    private void validateNewUser(String email, String password) {
        String normalizedEmail = normalizeEmail(email);
        if (normalizedEmail.isBlank()) {
            throw new RuntimeException("Email is required");
        }
        if (password == null || password.isBlank()) {
            throw new RuntimeException("Password is required");
        }
        userRepository.findByEmail(normalizedEmail).ifPresent(existing -> {
            throw new RuntimeException("User already exists with email: " + normalizedEmail);
        });
    }

    private String normalizeEmail(String email) {
        if (email == null) {
            throw new RuntimeException("Email is required");
        }
        return email.trim().toLowerCase();
    }

    private DogWalkerProfile findWalkerProfile(Long walkerProfileId) {
        return dogWalkerProfileRepository.findById(walkerProfileId)
                .orElseThrow(() -> new RuntimeException("Walker profile not found"));
    }

    private WalkRequest findWalkRequest(Long walkRequestId) {
        return walkRequestRepository.findById(walkRequestId)
                .orElseThrow(() -> new RuntimeException("Walk request not found"));
    }

    private WalkRequest lockWalkRequest(Long walkRequestId) {
        return walkRequestRepository.findForUpdateById(walkRequestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Solicitud de paseo no encontrada"));
    }

    private DogWalk lockAssignedWalk(Authentication authentication, Long dogWalkId) {
        User current = currentUserService.require(authentication);
        // All marketplace writes, including owner cancellation, serialize on the booking.
        WalkRequest booking = walkRequestRepository.findForUpdateByDogWalkId(dogWalkId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Paseo no encontrado"));
        assertWalkerOwnsRequest(current, booking);
        return findDogWalk(dogWalkId);
    }

    private void requireActive(DogWalk walk) {
        if (walk.getStatus() != DogWalk.Status.IN_PROGRESS || walk.getWalkRequest().getStatus() != WalkRequest.Status.IN_PROGRESS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El paseo no está en curso");
        }
    }

    private boolean isAwaitingDecision(WalkRequest request) {
        return request.getStatus() == WalkRequest.Status.PENDING || request.getStatus() == WalkRequest.Status.NEGOTIATING;
    }

    private DogWalk findDogWalk(Long dogWalkId) {
        return dogWalkRepository.findById(dogWalkId)
                .orElseThrow(() -> new RuntimeException("Dog walk not found"));
    }

    private void assertRequestAccess(User current, WalkRequest walkRequest) {
        if (current.getRole() == User.Role.ADMIN) {
            return;
        }
        Long currentId = current.getId();
        if (walkRequest.getOwner() != null && currentId.equals(walkRequest.getOwner().getId())) {
            return;
        }
        if (walkRequest.getWalkerProfile() != null
                && walkRequest.getWalkerProfile().getUser() != null
                && currentId.equals(walkRequest.getWalkerProfile().getUser().getId())) {
            return;
        }
        throw new RuntimeException("You do not have access to this walk request");
    }

    private void assertDogWalkAccess(User current, DogWalk dogWalk) {
        if (current.getRole() == User.Role.ADMIN) {
            return;
        }
        Long currentId = current.getId();
        if (dogWalk.getOwner() != null && currentId.equals(dogWalk.getOwner().getId())) {
            return;
        }
        if (dogWalk.getWalkerProfile() != null
                && dogWalk.getWalkerProfile().getUser() != null
                && currentId.equals(dogWalk.getWalkerProfile().getUser().getId())) {
            return;
        }
        throw new RuntimeException("You do not have access to this dog walk");
    }

    private void assertWalkerOwnsRequest(User current, WalkRequest walkRequest) {
        if (current.getRole() == User.Role.ADMIN) {
            return;
        }
        if (walkRequest.getWalkerProfile() == null
                || walkRequest.getWalkerProfile().getUser() == null
                || !current.getId().equals(walkRequest.getWalkerProfile().getUser().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo el paseador asignado puede gestionar el paseo");
        }
    }

    private void assertOwnerOwnsRequest(User current, WalkRequest walkRequest) {
        if (current.getRole() == User.Role.ADMIN) {
            return;
        }
        if (walkRequest.getOwner() == null || !current.getId().equals(walkRequest.getOwner().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo el dueño puede decidir sobre esta solicitud");
        }
    }

    private WalkerCardResponse toWalkerCard(DogWalkerProfile profile) {
        User user = profile.getUser();
        return new WalkerCardResponse(
                profile.getId(),
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getPhone(),
                profile.getBio(),
                profile.getNeighborhood(),
                profile.getExperienceYears(),
                profile.getBasePrice(),
                profile.getPriceNotes(),
                profile.getServices(),
                profile.getAvailability(),
                profile.getActive(),
                profile.getApprovalStatus()
        );
    }

    private List<WalkRequestResponse> toWalkRequestResponses(List<WalkRequest> walkRequests) {
        if (walkRequests.isEmpty()) {
            return List.of();
        }

        List<Long> walkRequestIds = walkRequests.stream()
                .map(WalkRequest::getId)
                .toList();
        Map<Long, Long> activeDogWalkIdsByRequestId = dogWalkRepository.findByWalkRequestIdIn(walkRequestIds).stream()
                .collect(Collectors.toMap(
                        dogWalk -> dogWalk.getWalkRequest().getId(),
                        DogWalk::getId,
                        (first, second) -> first
                ));

        return walkRequests.stream()
                .map(walkRequest -> toWalkRequestResponse(walkRequest, activeDogWalkIdsByRequestId))
                .toList();
    }

    private WalkRequestResponse toWalkRequestResponse(WalkRequest walkRequest) {
        return toWalkRequestResponse(
                walkRequest,
                dogWalkRepository.findByWalkRequestId(walkRequest.getId())
                        .map(dogWalk -> Map.of(walkRequest.getId(), dogWalk.getId()))
                        .orElseGet(Map::of)
        );
    }

    private WalkRequestResponse toWalkRequestResponse(WalkRequest walkRequest, Map<Long, Long> activeDogWalkIdsByRequestId) {
        Long activeDogWalkId = activeDogWalkIdsByRequestId.get(walkRequest.getId());
        return new WalkRequestResponse(
                walkRequest.getId(),
                walkRequest.getWalkerProfile().getId(),
                walkRequest.getWalkerProfile().getUser().getName(),
                walkRequest.getOwner().getId(),
                walkRequest.getOwner().getName(),
                walkRequest.getPet() == null ? null : walkRequest.getPet().getId(),
                walkRequest.getPet() == null ? null : walkRequest.getPet().getName(),
                walkRequest.getRequestedStart(),
                walkRequest.effectiveDurationMinutes(),
                walkRequest.getOwnerBudget(),
                walkRequest.getWalkerQuotedPrice(),
                walkRequest.getServiceAddress(),
                walkRequest.getNotes(),
                walkRequest.getStatus(),
                walkRequest.getCreatedAt(),
                walkRequest.getUpdatedAt(),
                activeDogWalkId,
                walkRequest.getOwnerConfirmedAt()
        );
    }

    private WalkMessageResponse toWalkMessageResponse(WalkMessage message) {
        return new WalkMessageResponse(
                message.getId(),
                message.getWalkRequest().getId(),
                message.getSender().getId(),
                message.getSender().getName(),
                message.getBody(),
                message.getCreatedAt()
        );
    }

    private DogWalkResponse toDogWalkResponse(DogWalk dogWalk) {
        return toDogWalkResponse(dogWalk, null);
    }

    private DogWalkResponse toDogWalkResponse(DogWalk dogWalk, List<WalkStopResponse> stops) {
        DogWalkPosition last = dogWalkPositionRepository.findTopByDogWalkIdOrderByRecordedAtDesc(dogWalk.getId())
                .orElse(null);
        return toDogWalkResponse(dogWalk, last, stops);
    }

    private List<DogWalkResponse> toDogWalkResponses(List<DogWalk> dogWalks) {
        if (dogWalks.isEmpty()) {
            return List.of();
        }

        List<Long> dogWalkIds = dogWalks.stream()
                .map(DogWalk::getId)
                .toList();
        Map<Long, DogWalkPosition> latestPositionsByWalkId = dogWalkPositionRepository.findLatestByDogWalkIds(dogWalkIds).stream()
                .collect(Collectors.toMap(
                        position -> position.getDogWalk().getId(),
                        Function.identity(),
                        (first, second) -> first
                ));

        return dogWalks.stream()
                .map(dogWalk -> toDogWalkResponse(dogWalk, latestPositionsByWalkId.get(dogWalk.getId()), null))
                .toList();
    }

    private DogWalkResponse toDogWalkResponse(DogWalk dogWalk, DogWalkPosition last, List<WalkStopResponse> stops) {
        return new DogWalkResponse(
                dogWalk.getId(),
                dogWalk.getWalkRequest() == null ? null : dogWalk.getWalkRequest().getId(),
                dogWalk.getWalkerProfile() == null ? null : dogWalk.getWalkerProfile().getId(),
                dogWalk.getStartedBy() != null ? dogWalk.getStartedBy().getName() : dogWalk.getWalkerProfile().getUser().getName(),
                dogWalk.getOwner().getId(),
                dogWalk.getOwner().getName(),
                dogWalk.getPet() == null ? null : dogWalk.getPet().getId(),
                dogWalk.getPet() == null ? null : dogWalk.getPet().getName(),
                dogWalk.getAgreedPrice(),
                dogWalk.getStartedAt(),
                dogWalk.getCompletedAt(),
                dogWalk.getPausedAt() == null ? dogWalk.getStatus().name() : "PAUSED",
                last == null ? null : toWalkPositionResponse(last),
                stops
        );
    }

    private WalkStopResponse toWalkStopResponse(DogWalkStop stop) {
        return new WalkStopResponse(stop.getId(), stop.getNote(), stop.getLatitude(), stop.getLongitude(),
                stop.getRecordedAt());
    }

    private WalkPositionResponse toWalkPositionResponse(DogWalkPosition position) {
        return new WalkPositionResponse(
                position.getId(),
                position.getLatitude(),
                position.getLongitude(),
                position.getRecordedAt()
        );
    }
}
