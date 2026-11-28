package com.example.pettracker.service;

import com.example.pettracker.dto.SearchGroupMessageRequest;
import com.example.pettracker.entity.SearchGroup;
import com.example.pettracker.entity.SearchGroupMessage;
import com.example.pettracker.entity.User;
import com.example.pettracker.entity.Volunteer;
import com.example.pettracker.repository.SearchGroupMessageRepository;
import com.example.pettracker.repository.SearchGroupRepository;
import com.example.pettracker.repository.VolunteerRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.domain.PageRequest;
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

    private final SearchGroupMessageRepository messageRepository = mock(SearchGroupMessageRepository.class);
    private final SearchGroupRepository groupRepository = mock(SearchGroupRepository.class);
    private final VolunteerRepository volunteerRepository = mock(VolunteerRepository.class);
    private final CurrentUserService currentUserService = mock(CurrentUserService.class);
    private final SearchGroupChatService service = new SearchGroupChatService(
            messageRepository, groupRepository, volunteerRepository, currentUserService);

    private final Authentication authentication = mock(Authentication.class);
    private final User member = User.builder().id(2L).name("Member").role(User.Role.USER).build();
    private final SearchGroup group = SearchGroup.builder().id(50L).build();
    private final Volunteer membership = Volunteer.builder().user(member).searchGroup(group).build();

    @BeforeEach
    void setUp() {
        when(currentUserService.require(authentication)).thenReturn(member);
        when(volunteerRepository.findByUserIdAndSearchGroupId(2L, 50L)).thenReturn(membership);
    }

    @Test
    void sendLocksGroupBeforeCheckingMembershipAndSavingMessage() {
        when(groupRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(group));
        when(messageRepository.save(any(SearchGroupMessage.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var message = service.addMessage(authentication, 50L, new SearchGroupMessageRequest("  Found a lead  "));

        assertEquals("Found a lead", message.body());
        var calls = inOrder(groupRepository, volunteerRepository, messageRepository);
        calls.verify(groupRepository).findByIdForUpdate(50L);
        calls.verify(volunteerRepository).findByUserIdAndSearchGroupId(2L, 50L);
        calls.verify(messageRepository).save(any(SearchGroupMessage.class));
    }

    @Test
    void closedGroupStillAllowsMemberToReadHistoryButRejectsNewMessages() {
        group.setStatus(SearchGroup.STATUS_CLOSED);
        when(groupRepository.findById(50L)).thenReturn(Optional.of(group));
        when(groupRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(group));
        SearchGroupMessage oldMessage = SearchGroupMessage.builder()
                .id(9L).searchGroup(group).sender(member).body("Earlier update").build();
        when(messageRepository.findBySearchGroupIdOrderByCreatedAtAscIdAsc(50L, PageRequest.of(0, 50)))
                .thenReturn(List.of(oldMessage));
        when(messageRepository.countBySearchGroupId(50L)).thenReturn(1L);

        var messages = service.listMessages(authentication, 50L, 0, 50);
        var latest = service.listLatestMessages(authentication, 50L, 50);
        var exception = assertThrows(ResponseStatusException.class,
                () -> service.addMessage(authentication, 50L, new SearchGroupMessageRequest("New update")));

        assertEquals(List.of("Earlier update"), messages.stream().map(message -> message.body()).toList());
        assertEquals(messages, latest.messages());
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(messageRepository, never()).save(any(SearchGroupMessage.class));
    }

    @ParameterizedTest
    @CsvSource({"20, 20, 0, 20", "21, 20, 1, 20", "40, 20, 1, 20", "51, 0, 1, 50", "201, 201, 1, 200"})
    void latestMessagesUseTheSamePageBoundariesAsHistory(
            long messageCount, int requestedSize, int expectedPage, int expectedSize) {
        when(groupRepository.findById(50L)).thenReturn(Optional.of(group));
        when(messageRepository.countBySearchGroupId(50L)).thenReturn(messageCount);
        SearchGroupMessage newest = SearchGroupMessage.builder()
                .id(messageCount).searchGroup(group).sender(member).body("Latest update").build();
        when(messageRepository.findBySearchGroupIdOrderByCreatedAtAscIdAsc(
                50L, PageRequest.of(expectedPage, expectedSize))).thenReturn(List.of(newest));

        var latest = service.listLatestMessages(authentication, 50L, requestedSize);

        assertEquals(expectedPage, latest.page());
        assertEquals(List.of(messageCount), latest.messages().stream().map(message -> message.id()).toList());
    }

    @Test
    void emptyHistoryHasAnEmptyLatestPageAtIndexZero() {
        when(groupRepository.findById(50L)).thenReturn(Optional.of(group));

        var latest = service.listLatestMessages(authentication, 50L, 20);

        assertEquals(0, latest.page());
        assertEquals(List.of(), latest.messages());
        verify(messageRepository, never()).findBySearchGroupIdOrderByCreatedAtAscIdAsc(any(), any());
    }

    @Test
    void revokedMemberOfPublicGroupCannotReadLatestMessages() {
        group.setVisibility("PUBLIC");
        membership.setActive(false);
        membership.setRevoked(true);
        when(groupRepository.findById(50L)).thenReturn(Optional.of(group));

        var exception = assertThrows(ResponseStatusException.class,
                () -> service.listLatestMessages(authentication, 50L, 20));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verify(messageRepository, never()).countBySearchGroupId(any());
    }
}
