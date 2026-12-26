package com.example.pettracker.repository;

import com.example.pettracker.entity.DogWalkPosition;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface DogWalkPositionRepository extends JpaRepository<DogWalkPosition, Long> {

    List<DogWalkPosition> findByDogWalkIdOrderByRecordedAtAsc(Long dogWalkId);

    List<DogWalkPosition> findByDogWalkIdOrderByRecordedAtAsc(Long dogWalkId, Pageable pageable);

    Optional<DogWalkPosition> findTopByDogWalkIdOrderByRecordedAtDesc(Long dogWalkId);

    @Query("""
            SELECT position
            FROM DogWalkPosition position
            WHERE position.dogWalk.id IN :dogWalkIds
              AND position.recordedAt = (
                  SELECT MAX(latest.recordedAt)
                  FROM DogWalkPosition latest
                  WHERE latest.dogWalk.id = position.dogWalk.id
              )
            """)
    List<DogWalkPosition> findLatestByDogWalkIds(@Param("dogWalkIds") List<Long> dogWalkIds);

    record WalkPoint(Long petId, Long walkId, Instant recordedAt, double latitude, double longitude) {}

    @QueryHints(@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "256"))
    @Query("""
            SELECT NEW com.example.pettracker.repository.DogWalkPositionRepository$WalkPoint(
                dogWalk.pet.id, dogWalk.id, position.recordedAt, position.latitude, position.longitude)
            FROM DogWalkPosition position
            JOIN position.dogWalk dogWalk
            WHERE dogWalk.pet.id IN :petIds
              AND position.recordedAt >= :from
              AND position.recordedAt < :to
            ORDER BY dogWalk.id, position.recordedAt, position.id
            """)
    Stream<WalkPoint> streamWalkPoints(
            @Param("petIds") List<Long> petIds,
            @Param("from") Instant from,
            @Param("to") Instant to
    );
}
