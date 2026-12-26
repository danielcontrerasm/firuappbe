package com.example.pettracker.service;

import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.SearchGroup;
import com.example.pettracker.entity.User;
import com.example.pettracker.entity.Volunteer;
import com.example.pettracker.entity.VolunteerRejoinRequest;
import com.example.pettracker.event.SearchGroupCreatedEvent;
import com.example.pettracker.event.VolunteerJoinedGroupEvent;
import com.example.pettracker.event.VolunteerAddedToGroupEvent;
import com.example.pettracker.event.VolunteerRejoinRequestedEvent;
import com.example.pettracker.event.VolunteerRejoinResolvedEvent;
import com.example.pettracker.repository.VolunteerRepository;
import com.example.pettracker.repository.VolunteerRejoinRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class VolunteerNotificationService {

    // Use UTF-16 length so the phone body stays comfortably within Twilio's Unicode SMS limit.
    private static final int MAX_PHONE_ALERT_LENGTH = 640;

    private final NotificationService notificationService;
    private final VolunteerRepository volunteerRepository;
    private final VolunteerRejoinRequestRepository rejoinRequestRepository;

    // REVIEWED
    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void notifyGroupMembersWhenCreated(SearchGroupCreatedEvent event) {
        List<Volunteer> members = volunteerRepository
                .findByActiveTrueAndSearchGroupId(event.searchGroupId());
        String pet = event.petName() == null || event.petName().isBlank() ? "your pet" : event.petName();
        String petType = event.petType() == null || event.petType().isBlank() ? "pet" : event.petType();
        String subject = "Volunteer group created: " + event.groupName();
        String message = "You are a member of the volunteer group '" + event.groupName() + "' for "
                + petType + " " + pet + "."
                + (event.area() == null || event.area().isBlank() ? "" : " Area: " + event.area())
                + (event.city() == null || event.city().isBlank() ? "" : ", " + event.city())
                + " Open FiruApp to coordinate with the group.";

        for (Volunteer membership : members) {
            var user = membership.getUser();
            if (user == null) {
                continue;
            }
            try {
                if (user.getEmail() != null && !user.getEmail().isBlank()) {
                    notificationService.sendEmail(user.getEmail(), subject, message);
                }
                if (user.getPhone() != null && !user.getPhone().isBlank()) {
                    notificationService.sendPhoneNotification(user.getPhone(), message);
                }
            } catch (Exception exception) {
                log.warn("Could not notify group member userId={} searchGroupId={}",
                        user.getId(), event.searchGroupId(), exception);
            }
        }
        log.info("Sent group-created notifications to {} active members of search group {}",
                members.size(), event.searchGroupId());
    }

    // REVIEWED
    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void notifyOwnerWhenVolunteerJoins(VolunteerJoinedGroupEvent event) {
        Volunteer membership = volunteerRepository.findByUserIdAndSearchGroupId(
                event.volunteerUserId(), event.searchGroupId());
        if (membership == null || !Boolean.TRUE.equals(membership.getActive())
                || membership.getUser() == null || membership.getSearchGroup() == null) {
            return;
        }

        SearchGroup group = membership.getSearchGroup();
        Pet pet = group.getPet();
        User volunteer = membership.getUser();
        User owner = pet == null ? null : pet.getOwner();
        if (owner == null) {
            return;
        }

        String volunteerName = volunteer.getName();
        String petName = pet.getName();
        String ownerName = owner.getName();
        String greeting = ownerName == null || ownerName.isBlank() ? "Hello," : "Hello " + ownerName + ",";
        String message = "%s has joined the volunteer group '%s' for %s. Thank you for the help."
                .formatted(volunteerName == null || volunteerName.isBlank() ? "A volunteer" : volunteerName,
                        group.getGroupName(), petName == null || petName.isBlank() ? "your pet" : petName);
        String emailBody = "%s\n\n%s\n\nYou can coordinate with the volunteer in FiruApp."
                .formatted(greeting, message);

        try {
            if (owner.getPhone() != null && !owner.getPhone().isBlank()) {
                notificationService.sendPhoneNotification(owner.getPhone(), message);
            }
            if (owner.getEmail() != null && !owner.getEmail().isBlank()) {
                notificationService.sendEmail(owner.getEmail(), "New volunteer joined your group", emailBody);
            }
            log.info("Notified group owner userId={} after volunteer userId={} joined groupId={}",
                    owner.getId(), volunteer.getId(), group.getId());
        } catch (Exception exception) {
            log.warn("Could not notify group owner after volunteer joined groupId={}", group.getId(), exception);
        }
    }

    // REVIEWED
    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void notifyVolunteerWhenAdded(VolunteerAddedToGroupEvent event) {
        Volunteer membership = volunteerRepository.findByUserIdAndSearchGroupId(
                event.volunteerUserId(), event.searchGroupId());
        if (membership == null || !Boolean.TRUE.equals(membership.getActive())
                || membership.getUser() == null || membership.getSearchGroup() == null) {
            return;
        }

        User volunteer = membership.getUser();
        SearchGroup group = membership.getSearchGroup();
        String message = "You were added to search group '" + group.getGroupName() + "'.";
        try {
            if (volunteer.getPhone() != null && !volunteer.getPhone().isBlank()) {
                notificationService.sendPhoneNotification(volunteer.getPhone(), message);
            }
            if (volunteer.getEmail() != null && !volunteer.getEmail().isBlank()) {
                notificationService.sendEmail(volunteer.getEmail(), "Pet search group", message);
            }
        } catch (Exception exception) {
            log.warn("Could not notify added volunteer userId={} searchGroupId={}",
                    volunteer.getId(), group.getId(), exception);
        }
    }

    // REVIEWED
    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void notifyCreatorAboutRejoinRequest(VolunteerRejoinRequestedEvent event) {
        VolunteerRejoinRequest request = rejoinRequestRepository
                .findWithDetailsById(event.requestId())
                .orElse(null);
        if (request == null || request.getStatus() != VolunteerRejoinRequest.Status.PENDING
                || request.getSearchGroup().getCreatedBy() == null) {
            return;
        }

        User creator = request.getSearchGroup().getCreatedBy();
        User volunteer = request.getVolunteer().getUser();
        if (volunteer == null) {
            return;
        }
        String volunteerName = volunteer.getName() == null || volunteer.getName().isBlank()
                ? "Un voluntario"
                : volunteer.getName();
        String groupName = request.getSearchGroup().getGroupName();
        String message = volunteerName + " solicita volver al grupo '" + groupName
                + "'. Revisa las solicitudes pendientes en FiruApp."
                + " Solicitud: " + request.getId()
                + ". Endpoints: GET /api/search-groups/" + request.getSearchGroup().getId()
                + "/rejoin-requests; POST /api/search-groups/" + request.getSearchGroup().getId()
                + "/rejoin-requests/" + request.getId() + "/approve o /reject.";
        try {
            if (creator.getEmail() != null && !creator.getEmail().isBlank()) {
                notificationService.sendEmail(creator.getEmail(), "Solicitud para volver al grupo " + groupName, message);
            }
            if (creator.getPhone() != null && !creator.getPhone().isBlank()) {
                notificationService.sendPhoneNotification(creator.getPhone(), message);
            }
        } catch (Exception exception) {
            log.warn("Could not notify creator about rejoin requestId={} groupId={}",
                    request.getId(), request.getSearchGroup().getId(), exception);
        }
    }

    // REVIEWED
    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void notifyVolunteerAboutRejoinDecision(VolunteerRejoinResolvedEvent event) {
        VolunteerRejoinRequest request = rejoinRequestRepository
                .findWithDetailsById(event.requestId())
                .orElse(null);
        if (request == null || request.getVolunteer().getUser() == null) {
            return;
        }

        User volunteer = request.getVolunteer().getUser();
        String groupName = request.getSearchGroup().getGroupName();
        boolean approved = request.getStatus() == VolunteerRejoinRequest.Status.APPROVED;
        String message = approved
                ? "Tu solicitud fue aprobada. Ya eres miembro activo del grupo '" + groupName + "'."
                : "El creador rechazó tu solicitud para volver al grupo '" + groupName + "'.";
        try {
            if (volunteer.getEmail() != null && !volunteer.getEmail().isBlank()) {
                notificationService.sendEmail(
                        volunteer.getEmail(),
                        approved ? "Solicitud de reingreso aprobada" : "Solicitud de reingreso rechazada",
                        message);
            }
            if (volunteer.getPhone() != null && !volunteer.getPhone().isBlank()) {
                notificationService.sendPhoneNotification(volunteer.getPhone(), message);
            }
        } catch (Exception exception) {
            log.warn("Could not notify volunteer about rejoin decision requestId={}", request.getId(), exception);
        }
    }

    // REVIEWED
    @Async("notificationExecutor")
    @Transactional(readOnly = true)
    public void notifyPetGroupMembers(Pet pet, String alertType) {
        if (pet == null || pet.getId() == null) {
            return;
        }
        Map<Long, List<Volunteer>> membershipsByUser = volunteerRepository
                .findActiveMembersOfActiveGroupsByPetId(pet.getId()).stream()
                .filter(membership -> membership.getUser() != null && membership.getUser().getId() != null
                        && membership.getSearchGroup() != null)
                .collect(Collectors.groupingBy(membership -> membership.getUser().getId()));
        if (membershipsByUser.isEmpty()) {
            log.debug("No active group members to notify for pet {}", pet.getId());
            return;
        }

        String petName = pet.getName() == null || pet.getName().isBlank() ? "your pet" : pet.getName();
        boolean lost = "LOST".equalsIgnoreCase(alertType);
        String eventDetail = lost
                ? " has been marked as lost. Please open FiruApp to coordinate with your group."
                : " triggered a geofence alert. Please open FiruApp to coordinate with your group.";
        String eventMessage = petName + eventDetail;
        String phoneSummary = eventMessage.length() <= MAX_PHONE_ALERT_LENGTH ? eventMessage : "Your pet" + eventDetail;
        String subject = (lost ? "Lost pet update: " : "Geofence alert: ") + petName;

        for (List<Volunteer> memberships : membershipsByUser.values()) {
            User user = memberships.getFirst().getUser();
            List<String> groupNames = memberships.stream()
                    .map(membership -> Objects.toString(membership.getSearchGroup().getGroupName(), "Search group"))
                    .distinct()
                    .sorted()
                    .toList();
            String groups = (groupNames.size() == 1 ? "Group '" : "Groups '") + String.join("', '", groupNames) + "'";
            String message = groups + ": " + eventMessage;
            try {
                if (user.getEmail() != null && !user.getEmail().isBlank()) {
                    notificationService.sendEmail(user.getEmail(), subject, message);
                }
                if (user.getPhone() != null && !user.getPhone().isBlank()) {
                    String phoneMessage = message.length() <= MAX_PHONE_ALERT_LENGTH ? message : phoneSummary;
                    notificationService.sendPhoneNotification(user.getPhone(), phoneMessage);
                }
            } catch (Exception exception) {
                log.warn("Could not notify group member userId={} petId={}", user.getId(), pet.getId(), exception);
            }
        }
        log.info("Processed {} group notification recipients for pet {} after {}",
                membershipsByUser.size(), pet.getId(), alertType);
    }
}
