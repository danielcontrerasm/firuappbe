package com.example.pettracker.repository;

import com.example.pettracker.entity.WalkRequest;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WalkRequestRepository extends JpaRepository<WalkRequest, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from WalkRequest r where r.id = :id")
    Optional<WalkRequest> findForUpdateById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from WalkRequest r where r.id = (select w.walkRequest.id from DogWalk w where w.id = :id)")
    Optional<WalkRequest> findForUpdateByDogWalkId(@Param("id") Long id);

    @EntityGraph(attributePaths = {"owner", "walkerProfile", "walkerProfile.user", "pet"})
    List<WalkRequest> findByOwnerIdOrderByCreatedAtDesc(Long ownerId);

    @EntityGraph(attributePaths = {"owner", "walkerProfile", "walkerProfile.user", "pet"})
    List<WalkRequest> findByOwnerIdOrderByCreatedAtDesc(Long ownerId, Pageable pageable);

    @EntityGraph(attributePaths = {"owner", "walkerProfile", "walkerProfile.user", "pet"})
    List<WalkRequest> findByWalkerProfileUserIdOrderByCreatedAtDesc(Long userId);

    @EntityGraph(attributePaths = {"owner", "walkerProfile", "walkerProfile.user", "pet"})
    List<WalkRequest> findByWalkerProfileUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    @EntityGraph(attributePaths = {"owner", "walkerProfile", "walkerProfile.user", "pet"})
    List<WalkRequest> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"owner", "walkerProfile", "walkerProfile.user", "pet"})
    Optional<WalkRequest> findById(Long id);
}
