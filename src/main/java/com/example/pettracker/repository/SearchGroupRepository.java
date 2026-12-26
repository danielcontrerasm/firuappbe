package com.example.pettracker.repository;

import com.example.pettracker.dto.SearchGroupCard;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.User;
import com.example.pettracker.entity.SearchGroup;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface SearchGroupRepository extends JpaRepository<SearchGroup, Long> {

    // REVIEWED
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM SearchGroup g WHERE g.id = :id")
    Optional<SearchGroup> findByIdForUpdate(@Param("id") Long id);

    // The unique (user_id, search_group_id) key keeps pagination at one row per group.
    @Query("""
            SELECT new com.example.pettracker.dto.SearchGroupCard(
                g.id, g.groupName,
                CASE WHEN UPPER(g.visibility) = 'PUBLIC' THEN 'PUBLIC' ELSE 'PRIVATE' END,
                g.description, g.status, g.area, g.city, p.name,
                (SELECT COUNT(m) FROM Volunteer m WHERE m.searchGroup = g AND m.active = true
                    AND COALESCE(m.revoked, false) = false),
                CASE WHEN g.createdBy.id = :userId THEN true ELSE false END,
                CASE WHEN actor.role = :admin OR g.createdBy.id = :userId OR p.owner.id = :userId
                    THEN true ELSE false END,
                CASE WHEN actor.role = :admin OR p.owner.id = :userId THEN true ELSE false END,
                CASE WHEN v.active = true AND COALESCE(v.revoked, false) = false THEN true ELSE false END,
                COALESCE(v.revoked, false))
            FROM SearchGroup g
            JOIN User actor ON actor.id = :userId
            LEFT JOIN g.pet p
            LEFT JOIN Volunteer v ON v.searchGroup = g AND v.user.id = :userId
            WHERE actor.role = :admin
               OR (UPPER(COALESCE(g.status, 'ACTIVE')) = 'ACTIVE' AND UPPER(g.visibility) = 'PUBLIC')
               OR (v.active = true AND COALESCE(v.revoked, false) = false
                   AND UPPER(COALESCE(g.status, 'ACTIVE')) IN ('ACTIVE', 'CLOSED'))
            """)
    List<SearchGroupCard> findCards(@Param("userId") Long userId, @Param("admin") User.Role admin,
                                    Pageable pageable);

    // No row hides a private group (404). A visible group can still have a restricted roster (403).
    @Query("""
            SELECT CASE WHEN actor.role = :admin OR p.owner.id = :userId THEN true ELSE false END
            FROM SearchGroup g
            JOIN User actor ON actor.id = :userId
            LEFT JOIN g.pet p
            LEFT JOIN Volunteer v ON v.searchGroup = g AND v.user.id = :userId
            WHERE g.id = :groupId
              AND (actor.role = :admin OR p.owner.id = :userId OR g.createdBy.id = :userId
                   OR (UPPER(g.visibility) = 'PUBLIC' AND UPPER(COALESCE(g.status, 'ACTIVE')) <> 'CLOSED')
                   OR (v.active = true AND COALESCE(v.revoked, false) = false))
            """)
    Optional<Boolean> findRosterPermission(@Param("groupId") Long groupId, @Param("userId") Long userId,
                                           @Param("admin") User.Role admin);

    boolean existsByIdAndCreatedById(Long id, Long createdById);

    List<SearchGroup> findByPet(Pet pet);

    List<SearchGroup> findByPetId(Long petId);

    List<SearchGroup> findByPetId(Long petId, Pageable pageable);

    boolean existsByPetId(Long petId);

    long countByCreatedById(Long userId);

    @Query("""
            SELECT DISTINCT g
            FROM SearchGroup g
            JOIN Volunteer v ON v.searchGroup = g
            WHERE v.user.id = :userId
              AND v.active = true AND COALESCE(v.revoked, false) = false
            """)
    List<SearchGroup> findByActiveVolunteerUserId(
            @Param("userId") Long userId,
            Pageable pageable);

    @Query("""
            SELECT DISTINCT g
            FROM SearchGroup g
            JOIN Volunteer v ON v.searchGroup = g
            WHERE g.pet.id = :petId
              AND v.user.id = :userId
              AND v.active = true AND COALESCE(v.revoked, false) = false
            """)
    List<SearchGroup> findByPetIdAndActiveVolunteerUserId(
            @Param("petId") Long petId,
            @Param("userId") Long userId,
            Pageable pageable);

    @Query("""
            SELECT DISTINCT g
            FROM SearchGroup g
            LEFT JOIN Volunteer v ON v.searchGroup = g
                AND v.user.id = :userId
                AND v.active = true AND COALESCE(v.revoked, false) = false
            WHERE (UPPER(COALESCE(g.status, 'ACTIVE')) = 'ACTIVE'
                   AND (UPPER(COALESCE(g.visibility, 'PRIVATE')) = 'PUBLIC'
                        OR v.id IS NOT NULL))
               OR (UPPER(COALESCE(g.status, 'ACTIVE')) = 'CLOSED'
                   AND v.id IS NOT NULL)
            """)
    List<SearchGroup> findDiscoverableForUser(@Param("userId") Long userId, Pageable pageable);

}
