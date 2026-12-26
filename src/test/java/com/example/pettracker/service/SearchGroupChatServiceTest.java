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
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SearchGroupChatServiceTest {

    private static final Sort ORDER = Sort.by("createdAt", "id");
    private final SearchGroupMessageRepository messageRepository = mock(SearchGroupMessageRepository.class);
    private final SearchGroupRepository groupRepository = mock(SearchGroupRepository.class);
    private final CurrentUserService currentUserService = mock(CurrentUserService.class);
    private final SearchGroupChatService service = new SearchGroupChatService(
            messageRepository, groupRepository, currentUserService);

    private final Authentication authentication = mock(Authentication.class);
    private final User member = User.builder().id(2L).name("Member").role(User.Role.USER).build();
    private final SearchGroup group = SearchGroup.builder().id(50L).build();

    @BeforeEach
    void setUp() {
        when(currentUserService.require(authentication)).thenReturn(member);
        when(messageRepository.lockGroupForSend(50L)).thenReturn(Optional.of(50L));
        when(messageRepository.findAccessibleStatus(50L, 2L, User.Role.ADMIN))
                .thenReturn(Optional.of(SearchGroup.STATUS_ACTIVE));
    }

    @Test
    void sendLocksGroupBeforeCheckingMembershipAndSavingMessage() {
        when(groupRepository.getReferenceById(50L)).thenReturn(group);
        when(messageRepository.save(any(SearchGroupMessage.class))).thenAnswer(invocation -> {
            SearchGroupMessage entity = invocation.getArgument(0);
            assertEquals(group, entity.getSearchGroup());
            assertEquals(member, entity.getSender());
            entity.setId(9L);
            return entity;
        });

        var message = service.addMessage(authentication, 50L, new SearchGroupMessageRequest("  Found a lead  "));

        assertEquals("Found a lead", message.body());
        assertEquals(9L, message.id());
        assertEquals(50L, message.searchGroupId());
        assertEquals(2L, message.senderId());
        assertEquals("Member", message.senderName());
        var calls = inOrder(messageRepository, groupRepository);
        calls.verify(messageRepository).lockGroupForSend(50L);
        calls.verify(messageRepository).findAccessibleStatus(50L, 2L, User.Role.ADMIN);
        calls.verify(groupRepository).getReferenceById(50L);
        calls.verify(messageRepository).save(any(SearchGroupMessage.class));
    }

    @Test
    void closedGroupStillAllowsMemberToReadHistoryButRejectsNewMessages() {
        when(messageRepository.findAccessibleStatus(50L, 2L, User.Role.ADMIN))
                .thenReturn(Optional.of(SearchGroup.STATUS_CLOSED));
        var oldMessage = new SearchGroupMessageDto(9L, 50L, 2L, "Member", "Earlier update", Instant.EPOCH);
        when(messageRepository.findMessages(50L, PageRequest.of(0, 50, ORDER))).thenReturn(List.of(oldMessage));
        when(messageRepository.findMessages(50L, PageRequest.of(0, 1, ORDER.descending())))
                .thenReturn(List.of(oldMessage));
        when(messageRepository.countBySearchGroupId(50L)).thenReturn(1L);

        var messages = service.listMessages(authentication, 50L, 0, 50);
        var latest = service.listLatestMessages(authentication, 50L, 50);
        var exception = assertThrows(ResponseStatusException.class,
                () -> service.addMessage(authentication, 50L, new SearchGroupMessageRequest("New update")));

        assertEquals(List.of(oldMessage), messages);
        assertEquals(messages, latest.messages());
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(messageRepository, never()).save(any(SearchGroupMessage.class));
    }

    @ParameterizedTest
    @CsvSource({"20, 20, 0, 20", "21, 20, 1, 1", "40, 20, 1, 20", "51, 0, 1, 1", "201, 201, 1, 1", "200, 201, 0, 200"})
    void latestMessagesUseTheSamePageBoundariesAsHistory(
            long messageCount, int requestedSize, int expectedPage, int expectedSize) {
        when(messageRepository.countBySearchGroupId(50L)).thenReturn(messageCount);
        var newest = new SearchGroupMessageDto(messageCount, 50L, 2L, "Member", "Latest update", Instant.EPOCH);
        when(messageRepository.findMessages(50L, PageRequest.of(0, expectedSize, ORDER.descending())))
                .thenReturn(List.of(newest));

        var latest = service.listLatestMessages(authentication, 50L, requestedSize);

        assertEquals(expectedPage, latest.page());
        assertEquals(List.of(newest), latest.messages());
    }

    @Test
    void emptyHistoryHasAnEmptyLatestPageAtIndexZero() {
        var latest = service.listLatestMessages(authentication, 50L, 20);

        assertEquals(0, latest.page());
        assertEquals(List.of(), latest.messages());
        verify(messageRepository, never()).findMessages(any(), any());
    }

    @Test
    void deniedAccessHidesHistoryAndPreventsSends() {
        when(messageRepository.findAccessibleStatus(50L, 2L, User.Role.ADMIN)).thenReturn(Optional.empty());

        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> service.listLatestMessages(authentication, 50L, 20)).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> service.listMessages(authentication, 50L, 0, 20)).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> service.addMessage(authentication, 50L, new SearchGroupMessageRequest("No"))).getStatusCode());

        verify(messageRepository, never()).countBySearchGroupId(any());
        verify(messageRepository, never()).findMessages(any(), any());
        verify(messageRepository, never()).save(any());
    }

    @Test
    void excessivePageOffsetDoesNotReachJpa() {
        var exception = assertThrows(ResponseStatusException.class,
                () -> service.listMessages(authentication, 50L, Integer.MAX_VALUE, 200));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(messageRepository, never()).findMessages(any(), any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \n", "before\0after"})
    void rejectsInvalidBodies(String body) {
        assertInvalidBody(body);
    }

    @Test
    void bodyLengthLimitAppliesAfterTrimming() {
        String body = "x".repeat(2000);
        assertInvalidBody(body + "x");
        when(messageRepository.save(any(SearchGroupMessage.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var message = service.addMessage(authentication, 50L, new SearchGroupMessageRequest(" " + body + " "));
        assertEquals(body, message.body());
    }

    private void assertInvalidBody(String body) {
        var exception = assertThrows(ResponseStatusException.class,
                () -> service.addMessage(authentication, 50L, new SearchGroupMessageRequest(body)));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(messageRepository, never()).save(any());
    }
}
