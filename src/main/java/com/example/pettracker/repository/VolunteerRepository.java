package com.example.pettracker.repository;

import com.example.pettracker.dto.VolunteerCard;
import com.example.pettracker.dto.VolunteerDto;
import com.example.pettracker.entity.Volunteer;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface VolunteerRepository extends JpaRepository<Volunteer, Long> {

    @Query("""
            SELECT new com.example.pettracker.dto.VolunteerCard(
                u.id, u.name, CASE WHEN g.createdBy.id = u.id THEN false ELSE true END)
            FROM Volunteer v
            JOIN v.user u
            JOIN v.searchGroup g
            WHERE g.id = :groupId AND v.active = true AND COALESCE(v.revoked, false) = false
            """)
    List<VolunteerCard> findRosterCards(@Param("groupId") Long groupId, Pageable pageable);

    @Query("""
            SELECT new com.example.pettracker.dto.VolunteerDto(
                v.id, u.id, u.name, u.email, u.phone, g.id, g.groupName, p.id, p.name, v.joinedAt, v.active)
            FROM Volunteer v
            LEFT JOIN v.user u
            JOIN v.searchGroup g
            LEFT JOIN g.pet p
            WHERE g.id = :groupId AND v.active = true AND COALESCE(v.revoked, false) = false
            """)
    List<VolunteerDto> findRoster(@Param("groupId") Long groupId, Pageable pageable);

    Volunteer findByUserIdAndSearchGroupId(Long userId, Long searchGroupId);

    List<Volunteer> findByUserIdAndSearchGroupIdIn(Long userId, Collection<Long> searchGroupIds);

    List<Volunteer> findBySearchGroupIdInAndActiveTrueOrderByJoinedAtAsc(Collection<Long> searchGroupIds);

    @Query("""
            SELECT v.searchGroup.id AS groupId, COUNT(v) AS memberCount
            FROM Volunteer v
            WHERE v.searchGroup.id IN :groupIds AND v.active = true
            GROUP BY v.searchGroup.id
            """)
    // REVIEWED
    List<ActiveMemberCount> findActiveMemberCounts(@Param("groupIds") Collection<Long> groupIds);

    interface ActiveMemberCount {
        Long getGroupId();

        Long getMemberCount();
    }

    List<Volunteer> findBySearchGroupIdAndActiveTrue(Long searchGroupId);

    List<Volunteer> findBySearchGroupIdAndActiveTrueOrderByJoinedAtAsc(Long searchGroupId);

    List<Volunteer> findByUserIdAndActiveTrue(Long userId);

    List<Volunteer> findByUserIdAndActiveTrue(Long userId, Pageable pageable);

    List<Volunteer> findBySearchGroupId(Long searchGroupId);

    List<Volunteer> findByActiveTrueAndSearchGroupId(Long searchGroupId);

    long countBySearchGroupIdAndActiveTrue(Long searchGroupId);

    List<Volunteer> findBySearchGroup_PetIdAndActiveTrue(Long petId);

    @Query("""
            SELECT v
            FROM Volunteer v
            JOIN FETCH v.user
            JOIN FETCH v.searchGroup g
            WHERE g.pet.id = :petId
              AND v.active = true
              AND UPPER(COALESCE(g.status, 'ACTIVE')) = 'ACTIVE'
            """)
    // REVIEWED
    List<Volunteer> findActiveMembersOfActiveGroupsByPetId(@Param("petId") Long petId);
}
