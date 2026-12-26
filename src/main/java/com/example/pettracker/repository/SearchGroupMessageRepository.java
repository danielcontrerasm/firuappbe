package com.example.pettracker.repository;

import com.example.pettracker.dto.SearchGroupMessageDto;
import com.example.pettracker.entity.SearchGroupMessage;
import com.example.pettracker.entity.User;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SearchGroupMessageRepository extends JpaRepository<SearchGroupMessage, Long> {

    long countBySearchGroupId(Long searchGroupId);

    // Lock the same row as membership changes without selecting the group's image.
    @Query(value = "SELECT id FROM search_group WHERE id = :groupId FOR UPDATE", nativeQuery = true)
    Optional<Long> lockGroupForSend(@Param("groupId") Long groupId);

    @Query("""
            SELECT COALESCE(g.status, 'ACTIVE')
            FROM SearchGroup g
            LEFT JOIN g.pet p
            JOIN User actor ON actor.id = :userId
            WHERE g.id = :groupId
              AND (actor.role = :adminRole OR g.createdBy.id = :userId OR p.owner.id = :userId
                   OR EXISTS (
                       SELECT v.id FROM Volunteer v
                       WHERE v.searchGroup = g AND v.user.id = :userId
                         AND v.active = true AND COALESCE(v.revoked, false) = false
                   ))
            """)
    Optional<String> findAccessibleStatus(@Param("groupId") Long groupId,
                                          @Param("userId") Long userId,
                                          @Param("adminRole") User.Role adminRole);

    @Query("""
            SELECT new com.example.pettracker.dto.SearchGroupMessageDto(
                m.id, m.searchGroup.id, sender.id, sender.name, m.body, m.createdAt)
            FROM SearchGroupMessage m
            JOIN m.sender sender
            WHERE m.searchGroup.id = :groupId
            """)
    List<SearchGroupMessageDto> findMessages(@Param("groupId") Long groupId, Pageable pageable);
}
