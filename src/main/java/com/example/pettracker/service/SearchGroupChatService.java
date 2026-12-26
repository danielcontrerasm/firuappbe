package com.example.pettracker.service;

import com.example.pettracker.dto.SearchGroupMessageDto;
import com.example.pettracker.dto.SearchGroupMessageRequest;
import com.example.pettracker.entity.SearchGroup;
import com.example.pettracker.entity.SearchGroupMessage;
import com.example.pettracker.entity.User;
import com.example.pettracker.repository.SearchGroupMessageRepository;
import com.example.pettracker.repository.SearchGroupRepository;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Slf4j
@Service
@RequiredArgsConstructor
public class SearchGroupChatService {

    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 200;
    private static final int MAX_BODY_LENGTH = 2000;
    private static final Sort CHRONOLOGICAL = Sort.by("createdAt", "id");

    private final SearchGroupMessageRepository messageRepository;
    private final SearchGroupRepository searchGroupRepository;
    private final CurrentUserService currentUserService;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<SearchGroupMessageDto> listMessages(
            Authentication authentication,
            Long searchGroupId,
            int page,
            int size) {
        requireChatAccess(currentUserService.require(authentication), searchGroupId);
        return readMessages(searchGroupId, Math.max(page, 0), pageSize(size));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MessagePage listLatestMessages(Authentication authentication, Long searchGroupId, int size) {
        requireChatAccess(currentUserService.require(authentication), searchGroupId);

        int pageSize = pageSize(size);
        long count = messageRepository.countBySearchGroupId(searchGroupId);
        if (count == 0) {
            return new MessagePage(0, List.of());
        }
        // Fetch only the last (possibly partial) page without walking a deep OFFSET.
        int page = Math.toIntExact((count - 1) / pageSize);
        int rows = (int) ((count - 1) % pageSize) + 1;
        List<SearchGroupMessageDto> newest = messageRepository.findMessages(
                searchGroupId, PageRequest.of(0, rows, CHRONOLOGICAL.descending()));
        return new MessagePage(page, newest.reversed());
    }

    public record MessagePage(int page, List<SearchGroupMessageDto> messages) {
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SearchGroupMessageDto addMessage(
            Authentication authentication,
            Long searchGroupId,
            SearchGroupMessageRequest request) {
        User current = currentUserService.require(authentication);
        long started = System.nanoTime();
        messageRepository.lockGroupForSend(searchGroupId).orElseThrow(this::groupNotFound);
        log.debug("Group chat lock acquired durationMs={}", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
        // A separate statement sees membership changes committed while waiting for the lock.
        String status = requireChatAccess(current, searchGroupId);
        if (SearchGroup.STATUS_CLOSED.equalsIgnoreCase(status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This search group is closed");
        }

        String body = validateBody(request);
        SearchGroupMessage message = messageRepository.save(SearchGroupMessage.builder()
                .searchGroup(searchGroupRepository.getReferenceById(searchGroupId))
                .sender(current)
                .body(body)
                .createdAt(Instant.now())
                .build());
        return new SearchGroupMessageDto(message.getId(), searchGroupId, current.getId(),
                current.getName(), message.getBody(), message.getCreatedAt());
    }

    private String validateBody(SearchGroupMessageRequest request) {
        if (request == null || request.body() == null || request.body().indexOf('\0') >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid message body is required");
        }
        String body = request.body().trim();
        if (body.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message body is required");
        }
        if (body.length() > MAX_BODY_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message body cannot exceed 2000 characters");
        }
        return body;
    }

    private String requireChatAccess(User current, Long searchGroupId) {
        return messageRepository.findAccessibleStatus(searchGroupId, current.getId(), User.Role.ADMIN)
                .orElseThrow(this::groupNotFound);
    }

    private ResponseStatusException groupNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Search group not found");
    }

    private int pageSize(int size) {
        return size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
    }

    private List<SearchGroupMessageDto> readMessages(Long searchGroupId, int page, int size) {
        PageRequest request = PageRequest.of(page, size, CHRONOLOGICAL);
        if (request.getOffset() > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message page is out of range");
        }
        List<SearchGroupMessageDto> messages = messageRepository.findMessages(searchGroupId, request);
        log.debug("Group chat history page={} size={} rows={}", page, size, messages.size());
        return messages;
    }
}
