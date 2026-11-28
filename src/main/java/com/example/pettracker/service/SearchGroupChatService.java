package com.example.pettracker.service;

import com.example.pettracker.dto.SearchGroupMessageDto;
import com.example.pettracker.dto.SearchGroupMessageRequest;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.SearchGroup;
import com.example.pettracker.entity.SearchGroupMessage;
import com.example.pettracker.entity.User;
import com.example.pettracker.entity.Volunteer;
import com.example.pettracker.repository.SearchGroupMessageRepository;
import com.example.pettracker.repository.SearchGroupRepository;
import com.example.pettracker.repository.VolunteerRepository;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SearchGroupChatService {

    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 200;

    private final SearchGroupMessageRepository messageRepository;
    private final SearchGroupRepository searchGroupRepository;
    private final VolunteerRepository volunteerRepository;
    private final CurrentUserService currentUserService;

    public SearchGroupChatService(
            SearchGroupMessageRepository messageRepository,
            SearchGroupRepository searchGroupRepository,
            VolunteerRepository volunteerRepository,
            CurrentUserService currentUserService) {
        this.messageRepository = messageRepository;
        this.searchGroupRepository = searchGroupRepository;
        this.volunteerRepository = volunteerRepository;
        this.currentUserService = currentUserService;
    }

    // REVIEWED
    @Transactional(readOnly = true)
    public List<SearchGroupMessageDto> listMessages(
            Authentication authentication,
            Long searchGroupId,
            int page,
            int size) {
        requireChatAccess(currentUserService.require(authentication), findGroup(searchGroupId));
        return readMessages(searchGroupId, PageRequest.of(Math.max(page, 0), pageSize(size)));
    }

    // REVIEWED
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MessagePage listLatestMessages(Authentication authentication, Long searchGroupId, int size) {
        requireChatAccess(currentUserService.require(authentication), findGroup(searchGroupId));

        int pageSize = pageSize(size);
        long count = messageRepository.countBySearchGroupId(searchGroupId);
        int page = Math.toIntExact(Math.max(0, count - 1) / pageSize);
        List<SearchGroupMessageDto> messages = count == 0
                ? List.of()
                : readMessages(searchGroupId, PageRequest.of(page, pageSize));
        return new MessagePage(page, messages);
    }

    public record MessagePage(int page, List<SearchGroupMessageDto> messages) {
    }

    // REVIEWED
    @Transactional
    public SearchGroupMessageDto addMessage(
            Authentication authentication,
            Long searchGroupId,
            SearchGroupMessageRequest request) {
        User current = currentUserService.require(authentication);
        SearchGroup group = searchGroupRepository.findByIdForUpdate(searchGroupId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Search group not found"));
        requireChatAccess(current, group);
        if (SearchGroup.STATUS_CLOSED.equalsIgnoreCase(group.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This search group is closed");
        }

        if (request == null || request.body() == null || request.body().isBlank()) {
            throw new RuntimeException("Message body is required");
        }
        String body = request.body().trim();
        if (body.length() > 2000) {
            throw new RuntimeException("Message body cannot exceed 2000 characters");
        }

        SearchGroupMessage message = messageRepository.save(SearchGroupMessage.builder()
                .searchGroup(group)
                .sender(current)
                .body(body)
                .createdAt(Instant.now())
                .build());
        return toDto(message);
    }

    // REVIEWED
    private SearchGroup findGroup(Long searchGroupId) {
        return searchGroupRepository.findById(searchGroupId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Search group not found"));
    }

    // REVIEWED
    private void requireChatAccess(User current, SearchGroup group) {
        if (current.getRole() == User.Role.ADMIN) {
            return;
        }

        boolean creator = group.getCreatedBy() != null
                && current.getId().equals(group.getCreatedBy().getId());
        Pet pet = group.getPet();
        boolean petOwner = pet != null
                && pet.getOwner() != null
                && current.getId().equals(pet.getOwner().getId());
        Volunteer membership = volunteerRepository.findByUserIdAndSearchGroupId(current.getId(), group.getId());
        boolean activeMember = membership != null && Boolean.TRUE.equals(membership.getActive())
                && !Boolean.TRUE.equals(membership.getRevoked());

        if (!creator && !petOwner && !activeMember) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Search group not found");
        }
    }

    // REVIEWED
    private int pageSize(int size) {
        return size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
    }

    // REVIEWED
    private List<SearchGroupMessageDto> readMessages(Long searchGroupId, Pageable pageable) {
        return messageRepository.findBySearchGroupIdOrderByCreatedAtAscIdAsc(searchGroupId, pageable)
                .stream()
                .map(this::toDto)
                .toList();
    }

    // REVIEWED
    private SearchGroupMessageDto toDto(SearchGroupMessage message) {
        User sender = message.getSender();
        SearchGroup group = message.getSearchGroup();
        return new SearchGroupMessageDto(
                message.getId(),
                group == null ? null : group.getId(),
                sender == null ? null : sender.getId(),
                sender == null ? null : sender.getName(),
                message.getBody(),
                message.getCreatedAt());
    }
}
