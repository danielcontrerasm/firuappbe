package com.example.pettracker.dto;

/** Fields used by the dashboard list and its inline editor. */
public record SearchGroupCard(
        Long id,
        String groupName,
        String visibility,
        String description,
        String status,
        String area,
        String city,
        String petName,
        long membersCount,
        boolean canClose,
        boolean canManageMembers,
        boolean canViewRoster,
        boolean activeMember,
        boolean revokedMember) {
}
