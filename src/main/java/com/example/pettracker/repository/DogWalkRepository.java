package com.example.pettracker.repository;

import com.example.pettracker.entity.DogWalk;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DogWalkRepository extends JpaRepository<DogWalk, Long> {

    Optional<DogWalk> findFirstByPetIdAndStatusOrderByIdDesc(Long petId, DogWalk.Status status);

    Optional<DogWalk> findByIdAndPetId(Long id, Long petId);

    @Query("""
            select w from DogWalk w
            where w.pet.id = :petId and w.startedBy is not null and w.status = :status
            and w.completedAt is not null and w.startedAt >= coalesce(:since, w.startedAt)
            order by w.startedAt desc, w.id desc
            """)
    List<DogWalk> findDirectHistory(@Param("petId") Long petId, @Param("status") DogWalk.Status status,
                                    @Param("since") Instant since);

    @EntityGraph(attributePaths = {"walkRequest", "owner", "walkerProfile", "walkerProfile.user", "pet"})
    Optional<DogWalk> findByWalkRequestId(Long walkRequestId);

    @EntityGraph(attributePaths = {"walkRequest", "owner", "walkerProfile", "walkerProfile.user", "pet"})
    List<DogWalk> findByWalkRequestIdIn(List<Long> walkRequestIds);

    @EntityGraph(attributePaths = {"walkRequest", "owner", "walkerProfile", "walkerProfile.user", "pet"})
    List<DogWalk> findByOwnerIdOrderByStartedAtDesc(Long ownerId);

    @EntityGraph(attributePaths = {"walkRequest", "owner", "walkerProfile", "walkerProfile.user", "pet"})
    List<DogWalk> findByOwnerIdOrderByStartedAtDesc(Long ownerId, Pageable pageable);

    @EntityGraph(attributePaths = {"walkRequest", "owner", "walkerProfile", "walkerProfile.user", "pet"})
    List<DogWalk> findByWalkerProfileUserIdOrderByStartedAtDesc(Long userId);

    @EntityGraph(attributePaths = {"walkRequest", "owner", "walkerProfile", "walkerProfile.user", "pet"})
    @Query("""
            select w from DogWalk w left join w.walkerProfile profile
            where profile.user.id = :userId or (w.startedBy is not null and w.owner.id = :userId)
            order by w.startedAt desc
            """)
    List<DogWalk> findForWalkerOrDirectOwner(@Param("userId") Long userId, Pageable pageable);

    @EntityGraph(attributePaths = {"walkRequest", "owner", "walkerProfile", "walkerProfile.user", "pet"})
    List<DogWalk> findAllByOrderByStartedAtDesc(Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"walkRequest", "owner", "walkerProfile", "walkerProfile.user", "pet"})
    Optional<DogWalk> findById(Long id);
}
